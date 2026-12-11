package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.Application;
import br.com.rafaelbiasi.kvm.EventLog;
import br.com.rafaelbiasi.kvm.Main;
import br.com.rafaelbiasi.kvm.Version;
import br.com.rafaelbiasi.kvm.adapter.AdapterLink;
import br.com.rafaelbiasi.kvm.adapter.ConnectionManager.Parameters;
import br.com.rafaelbiasi.kvm.adapter.ConnectionManager.Phase;
import br.com.rafaelbiasi.kvm.adapter.SerialTransport;
import br.com.rafaelbiasi.kvm.channel.Endpoint;
import br.com.rafaelbiasi.kvm.channel.LocalChannel;
import br.com.rafaelbiasi.kvm.clipboard.ClipboardSync;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.core.ControlState;
import br.com.rafaelbiasi.kvm.core.Controller;
import br.com.rafaelbiasi.kvm.core.DiagnosticTest;
import br.com.rafaelbiasi.kvm.core.Monitor;
import br.com.rafaelbiasi.kvm.core.RemoteInfo;
import br.com.rafaelbiasi.kvm.core.RemotePointer;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.lang.reflect.InvocationTargetException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.WindowConstants;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

/** Janela principal (seção 6). */
public final class MainWindow {
    private final Application app;
    private final Controller controller;
    private final JFrame frame = new JFrame(Main.title() + " " + Version.number());
    private final Tray tray;
    private final Timer timer;

    private final JComboBox<String> port = new JComboBox<>();
    private final JComboBox<Integer> baud = new JComboBox<>(Settings.BAUDS.toArray(Integer[]::new));
    private final JTextField address = new JTextField(4);
    private final JButton connect = new JButton(Texts.get("mainWindow.connect"));
    private final JButton disconnect = new JButton(Texts.get("mainWindow.disconnect"));
    private final JButton locate = new JButton(Texts.get("mainWindow.locate"));

    private final JLabel emergency = new JLabel();
    private final JCheckBox mapping = new JCheckBox(Texts.get("mainWindow.mapping"));
    private final JCheckBox armed = new JCheckBox(Texts.get("mainWindow.armed"));

    private final JLabel state = new JLabel();
    private final JLabel origin = new JLabel();
    private final JLabel screen = new JLabel();
    private final JLabel position = new JLabel();
    private final JLabel commands = new JLabel();
    private final JLabel leds = new JLabel();
    private final JLabel channel = new JLabel();
    private final JLabel clipboard = new JLabel();
    private final JLabel message = new JLabel();

    private final JButton ctrlAltDel = new JButton(Texts.get("mainWindow.ctrlAltDel"));
    private final JButton recenter = new JButton(Texts.get("mainWindow.recenter"));
    private final JButton calibrate = new JButton(Texts.get("mainWindow.calibrate"));
    private final JButton adapterBaud = new JButton(Texts.get("mainWindow.adapterBaud"));
    private final JButton sendCopy = new JButton(Texts.get("mainWindow.sendCopy"));
    private final JButton cancelCopy = new JButton(Texts.get("mainWindow.cancelCopy"));
    private final JComboBox<DiagnosticTest> tests = new JComboBox<>(DiagnosticTest.values());
    private final JButton sendTest = new JButton(Texts.get("mainWindow.sendTest"));
    private final JTextArea monitors = new JTextArea(3, 40);
    private final JTextArea log = new JTextArea(10, 70);

    private Parameters shownParameters;
    private long shownLog = -1;
    private final PairingPrompt pairing = new PairingPrompt(false);

    public MainWindow(Application app) {
        this.app = app;
        this.controller = app.controller;
        buildContent();
        tray = Tray.install(app, this);
        connectActions();
        app.log.listen(this::notifyUser);
        timer = new Timer(100, e -> refresh());
        timer.start();
        refresh();
        frame.pack();
        frame.setMinimumSize(new Dimension(Math.min(760, frame.getWidth()), 560));
        frame.setLocationRelativeTo(null);
        if (!app.settings.get(Settings.START_MINIMIZED) || tray == null) {
            frame.setVisible(true);
        }
    }

    /** A janela, para as imagens da documentação ({@code DocumentationImages}). */
    JFrame frame() {
        return frame;
    }

    // ---------------------------------------------------------------- construção

    private void buildContent() {
        baud.setEditable(true);
        port.setPrototypeDisplayValue("COM100");
        monitors.setEditable(false);
        log.setEditable(false);
        log.setLineWrap(true);
        log.setWrapStyleWord(true);
        Font mono = new Font(Font.MONOSPACED, Font.PLAIN, log.getFont().getSize());
        log.setFont(mono);
        monitors.setFont(mono);
        state.setFont(state.getFont().deriveFont(Font.BOLD, state.getFont().getSize() * 1.4f));

        JButton release = new JButton(Texts.get("mainWindow.release"));
        release.addActionListener(e -> releaseControl());
        JButton configure = new JButton(Texts.get("mainWindow.settings"));
        configure.addActionListener(e -> new SettingsDialog(frame, app).open());

        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.add(
                section(
                        Texts.get("mainWindow.connection"),
                        row(
                                new JLabel(Texts.get("mainWindow.port")),
                                port,
                                new JLabel(Texts.get("mainWindow.baud")),
                                baud,
                                new JLabel(Texts.get("mainWindow.address")),
                                address,
                                connect,
                                disconnect,
                                locate,
                                release)));
        top.add(section(Texts.get("mainWindow.safety"), row(emergency, mapping, armed)));
        top.add(section(Texts.get("mainWindow.situation"), situation()));
        top.add(
                section(
                        Texts.get("mainWindow.actions"),
                        row(
                                ctrlAltDel,
                                recenter,
                                calibrate,
                                adapterBaud,
                                configure,
                                sendCopy,
                                cancelCopy)));
        JPanel diagnostics = new JPanel(new BorderLayout());
        diagnostics.add(row(tests, sendTest), BorderLayout.NORTH);
        JLabel note = new JLabel(Texts.get("mainWindow.testNote"));
        note.setBorder(BorderFactory.createEmptyBorder(0, 6, 4, 6));
        diagnostics.add(note, BorderLayout.SOUTH);
        top.add(section(Texts.get("mainWindow.diagnostics"), diagnostics));
        top.add(section(Texts.get("mainWindow.monitors"), new JScrollPane(monitors)));

        JPanel content = new JPanel(new BorderLayout());
        content.setBorder(BorderFactory.createEmptyBorder(6, 8, 8, 8));
        content.add(top, BorderLayout.NORTH);
        content.add(
                section(Texts.get("mainWindow.log"), new JScrollPane(log)), BorderLayout.CENTER);
        frame.setContentPane(content);
        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
    }

    private static JPanel row(Component... items) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        for (Component c : items) {
            p.add(c);
        }
        return p;
    }

    private static JPanel section(String title, JComponent content) {
        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(BorderFactory.createTitledBorder(title));
        p.add(content);
        return p;
    }

    private JPanel situation() {
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(1, 8, 1, 8);
        c.anchor = GridBagConstraints.WEST;
        c.gridwidth = 4;
        p.add(state, c);
        c.gridwidth = 1;
        Object[][] cells = {
            {Texts.get("mainWindow.origin"), origin, Texts.get("mainWindow.commands"), commands},
            {Texts.get("mainWindow.screen"), screen, Texts.get("mainWindow.leds"), leds},
            {Texts.get("mainWindow.position"), position, Texts.get("mainWindow.program"), channel}
        };
        for (int i = 0; i < cells.length; i++) {
            c.gridy = i + 1;
            for (int j = 0; j < 4; j++) {
                c.gridx = j;
                c.weightx = j % 2;
                c.fill = j % 2 == 1 ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
                p.add(cells[i][j] instanceof String s ? new JLabel(s) : (JLabel) cells[i][j], c);
            }
        }
        c.gridx = 0;
        c.gridy++;
        c.weightx = 0;
        p.add(new JLabel(Texts.get("mainWindow.clipboard")), c);
        c.gridx = 1;
        c.gridwidth = 3;
        c.weightx = 1;
        p.add(clipboard, c);
        c.gridwidth = 1;
        c.gridx = 0;
        c.gridy++;
        c.weightx = 0;
        p.add(new JLabel(Texts.get("mainWindow.message")), c);
        c.gridx = 1;
        c.gridwidth = 3;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        // A mensagem não deve alargar a janela.
        message.setPreferredSize(
                new Dimension(10, message.getFontMetrics(message.getFont()).getHeight() + 4));
        p.add(message, c);
        return p;
    }

    private void connectActions() {
        port.addPopupMenuListener(
                new PopupMenuListener() {
                    @Override
                    public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
                        showPorts((String) port.getSelectedItem());
                    }

                    @Override
                    public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {}

                    @Override
                    public void popupMenuCanceled(PopupMenuEvent e) {}
                });
        connect.addActionListener(e -> withParameters(app.connection::connect));
        locate.addActionListener(e -> withParameters(app.connection::locate));
        disconnect.addActionListener(e -> app.connection.disconnect());
        mapping.addActionListener(e -> {
            boolean on = mapping.isSelected();
            app.control(() -> controller.confirmMapping(on));
        });
        armed.addActionListener(e -> {
            boolean on = armed.isSelected();
            app.control(() -> controller.arm(on));
        });
        ctrlAltDel.addActionListener(e -> app.control(controller::sendCtrlAltDel));
        recenter.addActionListener(e -> app.control(controller::recenter));
        calibrate.addActionListener(e -> new CalibrationDialog(frame, app).open());
        adapterBaud.addActionListener(e -> changeAdapterBaud());
        sendCopy.addActionListener(e -> app.clipboard.sendWaiting());
        cancelCopy.addActionListener(e -> app.clipboard.cancel());
        sendTest.addActionListener(e -> {
            DiagnosticTest t = (DiagnosticTest) tests.getSelectedItem();
            app.control(() -> controller.runTest(t));
        });
        frame.addWindowListener(
                new WindowAdapter() {
                    @Override
                    public void windowClosing(WindowEvent e) {
                        if (tray != null
                                && app.settings.get(Settings.ON_CLOSE) == Settings.OnClose.TRAY) {
                            frame.setVisible(false);
                        } else {
                            frame.setVisible(false);
                            app.exit();
                        }
                    }

                    @Override
                    public void windowIconified(WindowEvent e) {
                        if (tray != null
                                && app.settings.get(Settings.ON_MINIMIZE)
                                        == Settings.OnMinimize.TRAY) {
                            frame.setVisible(false);
                        }
                    }
                });
    }

    // ---------------------------------------------------------------- ações

    /** Traz a janela para a frente. */
    public void open() {
        frame.setExtendedState(frame.getExtendedState() & ~Frame.ICONIFIED);
        frame.setVisible(true);
        frame.toFront();
        frame.requestFocus();
    }

    void releaseControl() {
        app.control(() -> controller.release(Texts.get("mainWindow.released")));
    }

    private void withParameters(Consumer<Parameters> action) {
        try {
            Object speed = baud.getEditor().getItem();
            action.accept(
                    new Parameters(
                            Settings.PORT.parse(String.valueOf(port.getSelectedItem())),
                            Settings.BAUD.parse(String.valueOf(speed)),
                            Settings.ADDRESS.parse(address.getText())));
        } catch (IllegalArgumentException e) {
            JOptionPane.showMessageDialog(
                    frame, e.getMessage(), Main.title(), JOptionPane.WARNING_MESSAGE);
        }
    }

    /** Escolha entre vários adaptadores; chamado pela thread de conexão. */
    public Integer chooseAdapter(List<String> options) {
        int[] chosen = {-1};
        try {
            SwingUtilities.invokeAndWait(() -> {
                open();
                Object value =
                        JOptionPane.showInputDialog(
                                frame,
                                Texts.get("mainWindow.chooseAdapter"),
                                Main.title(),
                                JOptionPane.QUESTION_MESSAGE,
                                null,
                                options.toArray(),
                                options.getFirst());
                chosen[0] = options.indexOf(value);
            });
        } catch (InterruptedException | InvocationTargetException e) {
            return null;
        }
        return chosen[0] < 0 ? null : chosen[0];
    }

    private void changeAdapterBaud() {
        adapterBaud.setEnabled(false);
        app.connection
                .readBaud()
                .whenComplete((current, error) ->
                        SwingUtilities.invokeLater(() -> {
                            if (error != null) {
                                JOptionPane.showMessageDialog(
                                        frame,
                                        Texts.get("mainWindow.baudUnknown"),
                                        Main.title(),
                                        JOptionPane.WARNING_MESSAGE);
                                return;
                            }
                            Object chosen =
                                    JOptionPane.showInputDialog(
                                            frame,
                                            Texts.get("mainWindow.baudQuestion", current),
                                            Texts.get("mainWindow.adapterBaud"),
                                            JOptionPane.QUESTION_MESSAGE,
                                            null,
                                            Settings.BAUDS.toArray(),
                                            current);
                            if (chosen instanceof Integer b
                                    && !b.equals(current)
                                    && JOptionPane.showConfirmDialog(
                                                    frame,
                                                    Texts.get("mainWindow.baudConfirm", b),
                                                    Texts.get("mainWindow.adapterBaud"),
                                                    JOptionPane.YES_NO_OPTION)
                                            == JOptionPane.YES_OPTION) {
                                app.connection.changeBaud(
                                        b,
                                        result ->
                                                SwingUtilities.invokeLater(() ->
                                                        JOptionPane.showMessageDialog(
                                                                frame,
                                                                result,
                                                                Texts.get("mainWindow.adapterBaud"),
                                                                JOptionPane.INFORMATION_MESSAGE)));
                            }
                        }));
    }

    private void notifyUser(EventLog.Level level, String text) {
        Settings.Notify wanted = app.settings.get(Settings.NOTIFICATIONS);
        boolean failure = level == EventLog.Level.FAILURE;
        if (tray != null
                && (wanted == Settings.Notify.ALL
                        || wanted == Settings.Notify.FAILURES && failure)) {
            SwingUtilities.invokeLater(() -> tray.notify(text, failure));
        }
    }

    // ---------------------------------------------------------------- atualização

    private void showPorts(String selected) {
        Set<String> names = new LinkedHashSet<>(SerialTransport.available());
        if (selected != null) {
            names.add(selected);
        }
        port.setModel(new DefaultComboBoxModel<>(names.toArray(String[]::new)));
        port.setSelectedItem(selected);
    }

    private void refresh() {
        timer.setDelay(1000 / app.settings.get(Settings.REFRESH_RATE));
        if (tray != null) {
            tray.update(app);
        }
        if (!frame.isVisible() && shownParameters != null) {
            return;
        }
        Phase phase = app.connection.phase();
        ControlState s = controller.state();
        boolean healthy = controller.healthy();
        boolean editable = phase == Phase.IDLE || phase == Phase.RECONNECTING;

        Parameters p = app.connection.target();
        if (!p.equals(shownParameters)) {
            shownParameters = p;
            showPorts(p.port());
            baud.setSelectedItem(p.baud());
            address.setText(String.valueOf(p.address()));
        }
        port.setEnabled(editable);
        baud.setEnabled(editable);
        address.setEnabled(editable);
        connect.setEnabled(editable);
        locate.setEnabled(editable);
        disconnect.setEnabled(phase != Phase.IDLE || s == ControlState.FAILED);

        emergency.setText(
                Texts.get(
                        "mainWindow.emergency",
                        app.settings.get(Settings.HOTKEY_EMERGENCY).label()));
        mapping.setSelected(controller.mappingConfirmed());
        mapping.setEnabled(healthy);
        armed.setSelected(controller.armed());
        armed.setEnabled(healthy);

        String portals =
                healthy
                        ? Texts.get(
                                controller.armed()
                                        ? "mainWindow.portalsArmed"
                                        : "mainWindow.portalsDisarmed")
                        : "";
        state.setText(s.label() + portals);
        state.setForeground(StateIcon.color(s));
        Monitor from = controller.origin();
        origin.setText(from == null ? Texts.get("mainWindow.none") : from.name());
        RemotePointer pointer = controller.pointer();
        screen.setText(healthy ? screenName(pointer) : Texts.get("mainWindow.noScreen"));
        position.setText(
                healthy
                        ? Texts.get(
                                pointer.tracking()
                                        ? "mainWindow.positionReal"
                                        : pointer.exact()
                                                ? "mainWindow.positionExact"
                                                : "mainWindow.positionEstimated",
                                pointer.position().x(),
                                pointer.position().y())
                        : Texts.get("mainWindow.positionUnknown"));
        channel.setText(channelText());
        LocalChannel current = app.channel();
        if (current != null) {
            pairing.check(frame, current.pairingRequest(), current::confirmPairing);
        }
        // Texto grande copiado só vai com o pedido do usuário, que pode cancelar o envio (RF-136).
        ClipboardSync.Status copy = app.clipboard.status();
        clipboard.setText(copy.text());
        sendCopy.setVisible(copy.canSend());
        cancelCopy.setVisible(copy.canCancel());
        AdapterLink link = app.connection.link();
        commands.setText(
                link == null
                        ? Texts.get("mainWindow.none")
                        : Texts.get("mainWindow.commandCounts", link.confirmed(), link.pending()));
        leds.setText(
                link == null || !healthy
                        ? Texts.get("mainWindow.ledsUnknown")
                        : Texts.get(
                                "mainWindow.ledStates", led(link, 1), led(link, 2), led(link, 4)));
        String text =
                !controller.hint().isEmpty()
                        ? controller.hint()
                        : !app.connection.progress().isEmpty() && s != ControlState.FAILED
                                ? app.connection.progress()
                                : app.log.last()
                                        + (app.connection.progress().isEmpty()
                                                ? ""
                                                : "  " + app.connection.progress());
        if (!text.equals(message.getText())) {
            message.setText(text);
            message.setToolTipText(text);
        }
        message.setForeground(s == ControlState.FAILED ? StateIcon.RED : Color.BLACK);

        ctrlAltDel.setEnabled(healthy);
        recenter.setEnabled(healthy);
        adapterBaud.setEnabled(phase == Phase.CONNECTED && healthy && s == ControlState.LOCAL);
        sendTest.setEnabled(controller.testsAllowed());
        calibrate.setEnabled(controller.testsAllowed());
        // Com as telas informadas pelo computador remoto, a calibração não é necessária (RF-125).
        RemoteInfo remote = controller.remoteInfo();
        calibrate.setVisible(remote == null || remote.layout() == null);

        String list =
                controller.monitors().stream()
                        .map(Monitor::toString)
                        .collect(Collectors.joining("\n"));
        if (!list.equals(monitors.getText())) {
            monitors.setText(list);
            monitors.setCaretPosition(0);
        }
        long version = app.log.version();
        if (version != shownLog) {
            shownLog = version;
            log.setText(app.log.text());
            log.setCaretPosition(log.getDocument().getLength());
        }
    }

    /** Situação do canal com o programa do computador remoto (RF-115). */
    private String channelText() {
        if (!app.settings.get(Settings.CHANNEL_ENABLED)) {
            return Texts.get("mainWindow.programOff");
        }
        LocalChannel c = app.channel();
        if (c == null || app.connection.link() == null) {
            return Texts.get("mainWindow.programNoConnection");
        }
        RemoteInfo info = c.info();
        Endpoint.PairingRequest pairing = c.pairingRequest();
        if (pairing != null && pairing.confirmedHere()) {
            return Texts.get("mainWindow.pairingWaiting");
        }
        return info != null ? LocalChannel.describe(info) : c.status().label();
    }

    private static String led(AdapterLink link, int bit) {
        return Texts.get((link.leds() & bit) != 0 ? "mainWindow.ledOn" : "mainWindow.ledOff");
    }

    private static String screenName(RemotePointer pointer) {
        var current = pointer.screen();
        int index = pointer.layout().screens().indexOf(current) + 1;
        return current != null && current.primary()
                ? Texts.get("mainWindow.screenPrimary", index)
                : String.valueOf(index);
    }
}
