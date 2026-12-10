package br.com.rafaelbiasi.kvm.adapter;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.EventLog;
import br.com.rafaelbiasi.kvm.adapter.ConnectionManager.Phase;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.core.ControlState;
import br.com.rafaelbiasi.kvm.core.Controller;
import br.com.rafaelbiasi.kvm.core.LocalDesktop;
import br.com.rafaelbiasi.kvm.core.Report;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConnectionManagerTest {
    /** Mais que o intervalo entre reconexões, de 1 segundo nos testes. */
    private static final int RETRY_MILLIS = 1600;

    @TempDir Path dir;

    private final Settings settings = new Settings(null);
    private final EventLog log = new EventLog();
    // Sem travessias, as regras só pedem ao computador local que mostre o ponteiro.
    private final LocalDesktop desktop =
            (LocalDesktop)
                    Proxy.newProxyInstance(
                            getClass().getClassLoader(),
                            new Class<?>[] {LocalDesktop.class},
                            (proxy, method, args) -> null);
    private final Controller controller = new Controller(desktop, settings, log);
    private final AdapterLinkTest.Fake fake = new AdapterLinkTest.Fake();
    private final AtomicInteger opened = new AtomicInteger();
    private volatile List<String> ports = List.of("COM3");
    private volatile Runnable beforeTask = () -> {};
    private ConnectionManager manager;

    @BeforeEach
    void start() throws Exception {
        settings.set(Settings.AUTO_LOCATE, false); // a busca usaria as portas reais
        settings.set(Settings.RECONNECT_SECONDS, 1);
        settings.set(Settings.REPLY_TIMEOUT, 100);
        ConnectionManager.Capture capture =
                new ConnectionManager.Capture() {
                    @Override
                    public void ensureRunning() {}

                    @Override
                    public void post(Runnable task) {
                        beforeTask.run();
                        task.run();
                    }
                };
        manager =
                new ConnectionManager(
                        settings,
                        log,
                        controller,
                        capture,
                        new ActiveLinkFile(dir),
                        options -> null,
                        () -> ports,
                        (port, baud) -> {
                            opened.incrementAndGet();
                            return fake;
                        });
    }

    @AfterEach
    void stop() {
        manager.shutdown();
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        for (int i = 0; i < 300 && !condition.getAsBoolean(); i++) {
            Thread.sleep(10);
        }
        assertTrue(condition.getAsBoolean());
    }

    private void connect() throws InterruptedException {
        manager.connect(manager.remembered());
        await(() -> controller.state() == ControlState.LOCAL);
    }

    @Test
    void unknownAdapterIsNotRetriedUntilThePortsChange() throws Exception { // RF-109, CA-42
        fake.silent = true;
        manager.connect(manager.remembered());
        await(() -> manager.phase() == Phase.RECONNECTING);
        Thread.sleep(RETRY_MILLIS);
        assertEquals(1, opened.get());
        fake.silent = false;
        ports = List.of("COM3", "COM4");
        await(() -> controller.state() == ControlState.LOCAL);
        assertTrue(settings.get(Settings.ADAPTER_SEEN));
    }

    @Test
    void knownAdapterIsRetried() throws Exception { // RF-13
        settings.set(Settings.ADAPTER_SEEN, true);
        fake.silent = true;
        manager.connect(manager.remembered());
        await(() -> opened.get() > 1);
    }

    @Test
    void adapterWithoutUsbIsRetried() throws Exception { // CA-02
        fake.usb = false;
        manager.connect(manager.remembered());
        await(() -> controller.state() == ControlState.FAILED);
        fake.usb = true;
        await(() -> controller.state() == ControlState.LOCAL);
    }

    @Test
    void failureWhileDisconnectingDoesNotReconnect() throws Exception { // RF-07
        connect();
        beforeTask =
                () -> {
                    beforeTask = () -> {};
                    manager.fail("O cabo foi removido.", true);
                };
        manager.disconnect();
        Thread.sleep(RETRY_MILLIS);
        assertEquals(1, opened.get());
        assertEquals(Phase.IDLE, manager.phase());
        assertEquals(ControlState.DISCONNECTED, controller.state());
    }

    @Test
    void failureReconnects() throws Exception { // RF-13
        connect();
        manager.fail("O cabo foi removido.", true);
        await(() -> opened.get() == 2 && controller.state() == ControlState.LOCAL);
    }

    @Test
    void interruptedBaudChangeIsExplained() throws Exception { // RF-20
        connect();
        fake.delay = 300;
        manager.link().send(List.of(Report.Keyboard.NEUTRAL));
        CompletableFuture<String> result = new CompletableFuture<>();
        manager.changeBaud(57600, result::complete);
        await(() -> manager.link().pending() > 0);
        manager.link().close();
        String message = result.get(3, TimeUnit.SECONDS);
        assertTrue(
                message.endsWith(
                        "A conexão foi interrompida ou o adaptador não respondeu a tempo."),
                message);
    }
}
