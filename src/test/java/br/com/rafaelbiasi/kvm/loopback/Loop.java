package br.com.rafaelbiasi.kvm.loopback;

import br.com.rafaelbiasi.kvm.adapter.ActiveLinkFile;
import br.com.rafaelbiasi.kvm.adapter.LoopbackConnection;
import br.com.rafaelbiasi.kvm.channel.Pairing;
import br.com.rafaelbiasi.kvm.windows.Guard;
import br.com.rafaelbiasi.kvm.windows.SingleInstance;
import br.com.rafaelbiasi.kvm.windows.WindowsHidPort;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Properties;
import java.util.stream.Stream;
import org.opentest4j.TestAbortedException;

/**
 * Sessão dos testes em laço: confere o equipamento antes de bloquear qualquer coisa, ativa a
 * blindagem e, no fim, solta o adaptador e só então devolve o teclado e o mouse.
 *
 * <p>A porta, a velocidade e o endereço vêm de {@code kvm.laco.porta}, {@code kvm.laco.velocidade}
 * e {@code kvm.laco.endereco} ou, sem elas, das configurações da Ponte, que são só lidas.
 */
final class Loop implements AutoCloseable {
    final String port;
    final int baud;
    final int address;
    final LoopbackConnection plug;
    final Shield shield;
    final Path directory;

    /** Identidades dos dois lados, mantidas entre os testes, como em dois computadores (RF-142). */
    final Pairing localPairing = Pairing.inMemory();

    final Pairing remotePairing = Pairing.inMemory();

    /** Computador remoto em uso; recebe o mouse do adaptador. */
    volatile VirtualRemote remote;

    private boolean instance;

    private Loop(String port, int baud, int address, Path directory, Shield shield) {
        this.port = port;
        this.baud = baud;
        this.address = address;
        this.directory = directory;
        this.shield = shield;
        plug =
                new LoopbackConnection(
                        port, baud, reason -> shield.cancel("quadro recusado: " + reason));
    }

    static Loop start() throws Exception {
        Properties saved = new Properties();
        Path file =
                Path.of(System.getenv("APPDATA"), "PonteTecladoMouse", "configuracoes.properties");
        if (Files.exists(file)) {
            try (Reader r = Files.newBufferedReader(file)) {
                saved.load(r);
            }
        }
        String port = System.getProperty("kvm.laco.porta", saved.getProperty("porta", "COM3"));
        int baud =
                Integer.parseInt(
                        System.getProperty(
                                "kvm.laco.velocidade", saved.getProperty("velocidade", "115200")));
        int address =
                Integer.parseInt(
                        System.getProperty(
                                "kvm.laco.endereco", saved.getProperty("endereco", "0")));
        long limit = Long.parseLong(System.getProperty("kvm.laco.limite", "900"));

        // Tudo é conferido antes de bloquear o teclado e o mouse.
        if (!SingleInstance.acquire()) {
            throw new TestAbortedException("Feche a Ponte antes dos testes em laço.");
        }
        LoopbackConnection probe = new LoopbackConnection(port, baud, reason -> {});
        try {
            byte[] info;
            try {
                info = probe.info(address);
            } catch (IOException e) {
                throw new TestAbortedException(
                        "O adaptador não respondeu em "
                                + port
                                + " a "
                                + baud
                                + ": "
                                + e.getMessage());
            }
            if (info[1] != 1) {
                throw new TestAbortedException(
                        "O USB do adaptador não está ligado: a outra ponta do cabo precisa estar"
                                + " neste computador.");
            }
            WindowsHidPort hid = new WindowsHidPort();
            try {
                hid.open();
            } catch (IOException e) {
                throw new TestAbortedException(
                        "O canal do adaptador não foi encontrado neste computador: "
                                + e.getMessage());
            } finally {
                hid.close();
            }
            System.out.printf(
                    "Laço: adaptador em %s a %d, versão %02X, travas %d%n",
                    port, baud, info[0], info[2] & 7);
        } catch (RuntimeException e) {
            SingleInstance.release();
            throw e;
        }
        Path directory = Files.createTempDirectory("kvm-laco");
        Shield shield;
        try {
            shield = Shield.start(limit);
        } catch (Exception | Error e) {
            SingleInstance.release();
            throw e;
        }
        Loop loop = new Loop(port, baud, address, directory, shield);
        loop.instance = true;
        shield.onCancel(loop.plug::cancel);
        shield.onMouse(m -> {
            VirtualRemote r = loop.remote;
            if (r != null) {
                r.mouse(m);
            }
        });
        try {
            // Se este processo for finalizado à força, o auxiliar da Ponte solta o adaptador
            // (RF-82).
            Guard.launch(directory);
        } catch (IOException e) {
            System.out.println("Laço: auxiliar não iniciado: " + e.getMessage());
        }
        return loop;
    }

    /** Solta o adaptador, espera os últimos eventos e só então desfaz a blindagem. */
    @Override
    public void close() {
        plug.replug();
        plug.cancel();
        boolean released = plug.neutralize(address);
        try {
            Thread.sleep(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        new ActiveLinkFile(directory).clear();
        shield.close();
        if (instance) {
            SingleInstance.release();
        }
        if (!released) {
            System.out.println(
                    "Laço: o adaptador não confirmou o estado neutro; desligue o cabo se algo"
                            + " ficou pressionado.");
        }
        if (!plug.violations().isEmpty()) {
            System.out.println("Laço: quadros recusados pelo filtro: " + plug.violations());
        }
        try (Stream<Path> files = Files.walk(directory)) {
            files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException e) {
            // Pasta temporária.
        }
    }
}
