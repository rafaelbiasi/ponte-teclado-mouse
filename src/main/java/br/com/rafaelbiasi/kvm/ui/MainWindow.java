package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.Main;
import br.com.rafaelbiasi.kvm.adapter.AdapterLink;
import br.com.rafaelbiasi.kvm.adapter.ConnectionManager.Parameters;
import br.com.rafaelbiasi.kvm.adapter.ConnectionManager.Phase;
import br.com.rafaelbiasi.kvm.adapter.LocalChannel;
import br.com.rafaelbiasi.kvm.adapter.SerialTransport;
import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.base.Version;
import br.com.rafaelbiasi.kvm.channel.Endpoint;
import br.com.rafaelbiasi.kvm.config.Notify;
import br.com.rafaelbiasi.kvm.config.OnClose;
import br.com.rafaelbiasi.kvm.config.OnMinimize;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.core.ControlState;
import br.com.rafaelbiasi.kvm.core.Controller;
import br.com.rafaelbiasi.kvm.core.Monitor;
import br.com.rafaelbiasi.kvm.core.RemoteInfo;
import br.com.rafaelbiasi.kvm.core.RemotePointer;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import br.com.rafaelbiasi.kvm.local.Application;
import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.util.UIScale;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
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
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.ImageIcon;
import javax.swing.JButton;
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
import javax.swing.UIManager;
import javax.swing.WindowConstants;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

/** Janela principal (seção 6). */
public final class MainWindow {
    /** Espaço entre os cartões. */
    private static final int GAP = 10;

    private final Application app;
    private final Controller controller;
    private final JFrame frame = new JFrame(Main.title() + " " + Version.number());
    private final Tray tray;
    private final Timer timer;

    private final JComboBox<String> port = new JComboBox<>();
    private final JComboBox<Integer> baud =
            new JComboBox<>(SettingDefs.BAUDS.toArray(Integer[]::new));
    private final JTextField address = new JTextField(4);
    private final JButton connect = new JButton(Texts.get("mainWindow.connect"));
    private final JButton disconnect = new JButton(Texts.get("mainWindow.disconnect"));
    private final JButton locate = new JButton(Texts.get("mainWindow.locate"));

    private final JLabel emergency = new JLabel();
    private final JButton arm = new JButton(Texts.get("mainWindow.arm"));

    private final JLabel state = new JLabel();
    private final JLabel origin = new JLabel();
    private final JLabel screen = new JLabel();
    private final JLabel position = new JLabel();
    private final JLabel commands = new JLabel();
    private final JLabel leds = new JLabel();
    private final JLabel channel = new JLabel();
    private final JLabel jiggleState = new JLabel();
    private final JLabel message = new JLabel();
    private final JLabel stateIcon = new JLabel();
    private String shownIcon = "";

    private final JButton ctrlAltDel = new JButton(Texts.get("mainWindow.ctrlAltDel"));
    private final JButton recenter = new JButton(Texts.get("mainWindow.recenter"));
    private final JButton calibrate = new JButton(Texts.get("mainWindow.calibrate"));
    private final JButton adapterBaud = new JButton(Texts.get("mainWindow.adapterBaud"));
    private final JButton jiggle = new JButton(Texts.get("mainWindow.jiggleStart"));
    private final JTextArea monitors = new JTextArea(3, 40);
    private final JTextArea log = new JTextArea(10, 70);

    private final TransfersPanel transfers;
    private Parameters shownParameters;
    private long shownLog = -1;
    private final PairingPrompt pairing = new PairingPrompt(false);

    public MainWindow(Application app) {
        this.app = app;
        this.controller = app.controller;
        transfers = new TransfersPanel(frame, app.clipboard, app.files, null);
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
        if (!app.settings.get(SettingDefs.START_MINIMIZED) || tray == null) {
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
        log.putClientProperty(FlatClientProperties.STYLE_CLASS, "monospaced");
        monitors.putClientProperty(FlatClientProperties.STYLE_CLASS, "monospaced");
        state.putClientProperty(FlatClientProperties.STYLE_CLASS, "h2");
        emergency.putClientProperty(FlatClientProperties.STYLE, "foreground: $" + Appearance.MUTED);
        Appearance.primary(arm);
        Appearance.primary(connect);

        JButton release = new JButton(Texts.get("mainWindow.release"));
        release.addActionListener(e -> releaseControl());
        JButton configure = new JButton(Texts.get("mainWindow.settings"));
        configure.addActionListener(e -> new SettingsDialog(frame, app).open());

        // A mesma largura nos dois textos, para a linha não mudar ao armar e desarmar.
        sameWidth(arm, Texts.get("mainWindow.disarm"));
        sameWidth(jiggle, Texts.get("mainWindow.jiggleStop"));

        JPanel top = Appearance.clear(null);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.add(header(release));
        top.add(Box.createVerticalStrut(GAP));
        top.add(
                Appearance.card(
                        Texts.get("mainWindow.connection"),
                        row(
                                Appearance.muted(Texts.get("mainWindow.port")),
                                port,
                                Appearance.muted(Texts.get("mainWindow.baud")),
                                baud,
                                Appearance.muted(Texts.get("mainWindow.address")),
                                address,
                                Box.createHorizontalStrut(GAP),
                                connect,
                                disconnect,
                                locate)));
        top.add(Box.createVerticalStrut(GAP));
        top.add(details());
        top.add(Box.createVerticalStrut(GAP));
        top.add(Appearance.card(Texts.get("mainWindow.transfers"), transfers.component()));
        top.add(Box.createVerticalStrut(GAP));
        JPanel actions = Appearance.clear(new BorderLayout());
        actions.add(row(ctrlAltDel, recenter, jiggle, calibrate, adapterBaud), BorderLayout.WEST);
        actions.add(row(configure), BorderLayout.EAST);
        top.add(Appearance.card(Texts.get("mainWindow.actions"), actions));
        top.add(Box.createVerticalStrut(GAP));

        JPanel content = new JPanel(new BorderLayout());
        content.setBorder(BorderFactory.createEmptyBorder(GAP, GAP, GAP, GAP));
        content.add(top, BorderLayout.NORTH);
        content.add(
                Appearance.card(Texts.get("mainWindow.log"), new JScrollPane(log)),
                BorderLayout.CENTER);
        frame.setContentPane(content);
        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
    }

    /** O botão fica com a largura do maior dos dois textos, o atual e {@code other}. */
    private static void sameWidth(JButton button, String other) {
        Dimension current = button.getPreferredSize();
        String text = button.getText();
        button.setText(other);
        Dimension alternative = button.getPreferredSize();
        button.setText(text);
        button.setPreferredSize(
                new Dimension(
                        Math.max(current.width, alternative.width),
                        Math.max(current.height, alternative.height)));
    }

    private static JPanel row(Component... items) {
        JPanel p = Appearance.clear(new FlowLayout(FlowLayout.LEFT, 6, 0));
        for (Component c : items) {
            p.add(c);
        }
        return p;
    }

    /**
     * Estado em destaque, com a última mensagem e o atalho de emergência, e os botões que mexem no
     * controle: armar os portais e liberar o controle (RF-27 e RF-87).
     */
    private JComponent header(JButton release) {
        JPanel text = Appearance.clear(null);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        // A mensagem não deve alargar a janela.
        int line = message.getFontMetrics(message.getFont()).getHeight() + 4;
        message.setPreferredSize(new Dimension(10, line));
        message.setMaximumSize(new Dimension(Integer.MAX_VALUE, line));
        for (JComponent c : List.<JComponent>of(state, message, emergency)) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            text.add(c);
        }
        JPanel buttons = Appearance.clear(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(0, 6, 0, 0);
        buttons.add(arm, c);
        buttons.add(release, c);
        Appearance.Card header = new Appearance.Card(new BorderLayout(14, 0));
        header.add(stateIcon, BorderLayout.WEST);
        header.add(text, BorderLayout.CENTER);
        header.add(buttons, BorderLayout.EAST);
        return header;
    }

    /** Situação detalhada, ao lado dos monitores locais. */
    private JComponent details() {
        JPanel p = Appearance.clear(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.BOTH;
        c.weightx = 0.6;
        c.weighty = 1;
        p.add(Appearance.card(Texts.get("mainWindow.situation"), situation()), c);
        c.weightx = 0.4;
        c.insets = new Insets(0, GAP, 0, 0);
        p.add(Appearance.card(Texts.get("mainWindow.monitors"), new JScrollPane(monitors)), c);
        return p;
    }

    private JPanel situation() {
        JPanel p = Appearance.clear(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(2, 0, 2, 12);
        c.anchor = GridBagConstraints.WEST;
        Object[][] cells = {
            {Texts.get("mainWindow.origin"), origin, Texts.get("mainWindow.commands"), commands},
            {Texts.get("mainWindow.screen"), screen, Texts.get("mainWindow.leds"), leds},
            {Texts.get("mainWindow.position"), position, Texts.get("mainWindow.program"), channel},
            {Texts.get("mainWindow.jiggle"), jiggleState, "", new JLabel()}
        };
        for (int i = 0; i < cells.length; i++) {
            c.gridy = i;
            for (int j = 0; j < 4; j++) {
                c.gridx = j;
                c.weightx = j % 2;
                c.fill = j % 2 == 1 ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
                p.add(
                        cells[i][j] instanceof String s
                                ? Appearance.muted(s)
                                : (JLabel) cells[i][j],
                        c);
            }
        }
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
        arm.addActionListener(e -> {
            boolean on = !controller.armed();
            app.control(() -> controller.arm(on));
        });
        ctrlAltDel.addActionListener(e -> app.control(controller::sendCtrlAltDel));
        recenter.addActionListener(e -> app.control(controller::recenter));
        jiggle.addActionListener(e -> toggleJiggle());
        calibrate.addActionListener(e -> new CalibrationDialog(frame, app).open());
        adapterBaud.addActionListener(e -> changeAdapterBaud());
        frame.addWindowListener(
                new WindowAdapter() {
                    @Override
                    public void windowClosing(WindowEvent e) {
                        if (tray != null
                                && app.settings.get(SettingDefs.ON_CLOSE) == OnClose.TRAY) {
                            frame.setVisible(false);
                        } else {
                            frame.setVisible(false);
                            app.exit();
                        }
                    }

                    @Override
                    public void windowIconified(WindowEvent e) {
                        if (tray != null
                                && app.settings.get(SettingDefs.ON_MINIMIZE) == OnMinimize.TRAY) {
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

    /** Liga ou desliga o movimento automático (RF-169). */
    void toggleJiggle() {
        boolean on = !controller.jiggling();
        app.control(() -> controller.jiggle(on));
    }

    private void withParameters(Consumer<Parameters> action) {
        try {
            Object speed = baud.getEditor().getItem();
            action.accept(
                    new Parameters(
                            SettingDefs.PORT.parse(String.valueOf(port.getSelectedItem())),
                            SettingDefs.BAUD.parse(String.valueOf(speed)),
                            SettingDefs.ADDRESS.parse(address.getText())));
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
                                            SettingDefs.BAUDS.toArray(),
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
        Notify wanted = app.settings.get(SettingDefs.NOTIFICATIONS);
        boolean failure = level == EventLog.Level.FAILURE;
        if (tray != null && (wanted == Notify.ALL || wanted == Notify.FAILURES && failure)) {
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
        timer.setDelay(1000 / app.settings.get(SettingDefs.REFRESH_RATE));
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
                        app.settings.get(SettingDefs.HOTKEY_EMERGENCY).label()));
        arm.setText(Texts.get(controller.armed() ? "mainWindow.disarm" : "mainWindow.arm"));
        arm.setEnabled(healthy);

        String portals =
                healthy
                        ? Texts.get(
                                controller.armed()
                                        ? "mainWindow.portalsArmed"
                                        : "mainWindow.portalsDisarmed")
                        : "";
        String lock = controller.locked() ? Texts.get("mainWindow.locked") : "";
        state.setText(s.label() + portals + lock);
        Palette colors = Appearance.palette();
        state.setForeground(colors.state(s));
        String icon = s + "/" + controller.armed() + "/" + Appearance.applied();
        if (!icon.equals(shownIcon)) {
            shownIcon = icon;
            int size = UIScale.scale(40);
            stateIcon.setIcon(
                    new ImageIcon(StateIcon.draw(s, controller.armed(), size, colors.state(s))));
        }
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
        boolean jiggling = controller.jiggling();
        jiggle.setText(Texts.get(jiggling ? "mainWindow.jiggleStop" : "mainWindow.jiggleStart"));
        jiggleState.setText(
                !jiggling
                        ? Texts.get("mainWindow.jiggleOff")
                        : !healthy
                                ? Texts.get("mainWindow.jiggleWaiting")
                                : Texts.get("mainWindow.jiggleNext", controller.secondsToJiggle()));
        LocalChannel current = app.channel();
        if (current != null) {
            pairing.check(frame, current.pairingRequest(), current::confirmPairing);
        }
        // Copiar e colar e arquivos, com o progresso e o cancelamento de cada um (RF-163).
        transfers.refresh();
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
        message.setForeground(
                s == ControlState.FAILED ? colors.error() : UIManager.getColor("Label.foreground"));

        ctrlAltDel.setEnabled(healthy);
        recenter.setEnabled(healthy);
        adapterBaud.setEnabled(phase == Phase.CONNECTED && healthy && s == ControlState.LOCAL);
        calibrate.setEnabled(controller.calibrationAllowed());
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
        if (!app.settings.get(SettingDefs.CHANNEL_ENABLED)) {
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
