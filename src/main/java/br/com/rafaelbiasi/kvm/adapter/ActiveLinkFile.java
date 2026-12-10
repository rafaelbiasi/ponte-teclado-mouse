package br.com.rafaelbiasi.kvm.adapter;

import br.com.rafaelbiasi.kvm.core.Report;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Marca que existe uma conexão em uso. Se a aplicação for encerrada à força, o arquivo permanece e
 * permite levar o computador remoto ao estado neutro depois (RF-82).
 */
public final class ActiveLinkFile {
    private final Path file;

    public ActiveLinkFile(Path directory) {
        file = directory.resolve("conexao.ativa");
    }

    public boolean exists() {
        return Files.exists(file);
    }

    /** {@code absoluteButtons}: os botões podem ter sido pressionados por mensagens absolutas. */
    void write(String port, int baud, int address, boolean absoluteButtons) throws IOException {
        Properties p = new Properties();
        p.setProperty("porta", port);
        p.setProperty("velocidade", String.valueOf(baud));
        p.setProperty("endereco", String.valueOf(address));
        p.setProperty("absoluto", String.valueOf(absoluteButtons));
        Files.createDirectories(file.getParent());
        try (Writer w = Files.newBufferedWriter(file)) {
            p.store(w, null);
        }
    }

    public void clear() {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            // Na próxima execução, apenas repete o estado neutro.
        }
    }

    /** Solta teclas e botões usando os dados do arquivo; falso se não foi possível. */
    public boolean release() {
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(file)) {
            p.load(r);
        } catch (IOException e) {
            return false;
        }
        try (Transport t =
                new SerialTransport(
                        p.getProperty("porta"), Integer.parseInt(p.getProperty("velocidade")))) {
            t.open();
            t.discardInput();
            Exchange x = new Exchange(t, Integer.parseInt(p.getProperty("endereco")), 500);
            x.call(Ch9329.KEYBOARD, Ch9329.data(Report.Keyboard.NEUTRAL));
            x.call(Ch9329.MOUSE_RELATIVE, Ch9329.data(new Report.Relative(0, 0, 0, 0, false)));
            if (Boolean.parseBoolean(p.getProperty("absoluto"))) {
                x.call(
                        Ch9329.MOUSE_ABSOLUTE,
                        Ch9329.data(new Report.Absolute(2048, 2048, 0, 0, false)));
            }
            try {
                x.call(Ch9329.MEDIA, Ch9329.data(Report.Media.NEUTRAL));
            } catch (AdapterException e) {
                // Nem todo adaptador aceita teclas multimídia.
            }
            clear();
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
