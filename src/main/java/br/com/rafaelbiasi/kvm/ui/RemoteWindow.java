package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.Main;
import br.com.rafaelbiasi.kvm.Version;
import br.com.rafaelbiasi.kvm.channel.Endpoint;
import br.com.rafaelbiasi.kvm.channel.Message;
import br.com.rafaelbiasi.kvm.clipboard.ClipboardSync;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.core.Labeled;
import br.com.rafaelbiasi.kvm.i18n.Language;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import br.com.rafaelbiasi.kvm.remote.RemoteAgent;
import br.com.rafaelbiasi.kvm.remote.RemoteApplication;
import java.awt.AWTException;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics2D;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.RenderingHints;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.stream.Collectors;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.Timer;
import javax.swing.WindowConstants;

/**
 * Janela e ícone da bandeja no papel de computador remoto: mostra se há conexão com o computador
 * local (RF-111).
 */
public final class RemoteWindow {
    private final RemoteApplication app;
    private final JFrame frame =
            new JFrame(Texts.get("remoteWindow.title", Main.title(), Version.number()));
    private final JLabel state = new JLabel();
    private final JLabel device = new JLabel();
    private final JLabel control = new JLabel();
    private final JTextArea screens = new JTextArea(4, 50);
    private final JTextArea log = new JTextArea(10, 60);
    private final JComboBox<Settings.ClipboardMode> clipboardMode =
            new JComboBox<>(Settings.ClipboardMode.values());
    private final JLabel clipboard = new JLabel();
    private final JButton sendCopy = new JButton(Texts.get("mainWindow.sendCopy"));
    private final JButton cancelCopy = new JButton(Texts.get("mainWindow.cancelCopy"));
    private TrayIcon icon;
    private RemoteAgent.State shown;
    private long shownLog = -1;
    private final PairingPrompt pairing = new PairingPrompt(true);

    public RemoteWindow(RemoteApplication app, boolean minimized) {
        this.app = app;
        build();
        installTray();
        new Timer(250, e -> refresh()).start();
        refresh();
        frame.pack();
        frame.setLocationRelativeTo(null);
        if (!minimized || icon == null) {
            frame.setVisible(true);
        }
    }

    /** A janela, para as imagens da documentação ({@code DocumentationImages}). */
    JFrame frame() {
        return frame;
    }

    private void build() {
        state.setFont(state.getFont().deriveFont(Font.BOLD, state.getFont().getSize() * 1.4f));
        Font mono = new Font(Font.MONOSPACED, Font.PLAIN, log.getFont().getSize());
        screens.setEditable(false);
        screens.setFont(mono);
        log.setEditable(false);
        log.setLineWrap(true);
        log.setWrapStyleWord(true);
        log.setFont(mono);

        JPanel situation = new JPanel();
        situation.setLayout(new BoxLayout(situation, BoxLayout.Y_AXIS));
        situation.add(state);
        situation.add(device);
        situation.add(control);
        situation.add(new JLabel(Texts.get("remoteWindow.receives")));

        JButton local = new JButton(Texts.get("remoteWindow.useAsLocal"));
        local.addActionListener(e -> {
            if (JOptionPane.showConfirmDialog(
                            frame,
                            Texts.get("remoteWindow.useAsLocalQuestion"),
                            Main.title(),
                            JOptionPane.YES_NO_OPTION)
                    == JOptionPane.YES_OPTION) {
                app.becomeLocal();
            }
        });
        JButton exit = new JButton(Texts.get("tray.exit"));
        exit.addActionListener(e -> app.exit());
        JButton erase = new JButton(Texts.get("settingsDialog.erase"));
        erase.addActionListener(e -> {
            if (EraseConfirmation.ask(frame, app.directory())) {
                frame.setVisible(false);
                app.eraseAndExit();
            }
        });
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        actions.add(local);
        actions.add(exit);
        actions.add(erase);
        actions.add(new JLabel(Texts.get("remoteWindow.language")));
        actions.add(language());

        // Sem a janela de configurações neste papel, a permissão é escolhida aqui (RF-134).
        clipboardMode.setRenderer(labels());
        clipboardMode.setSelectedItem(app.settings.get(Settings.CLIPBOARD));
        clipboardMode.addActionListener(e -> {
            Settings.ClipboardMode mode = (Settings.ClipboardMode) clipboardMode.getSelectedItem();
            try {
                app.settings.set(Settings.CLIPBOARD, mode);
            } catch (IOException ex) {
                app.log.warn(Texts.get("remoteWindow.notSaved", ex.getMessage()));
            }
        });
        sendCopy.addActionListener(e -> app.clipboard.sendWaiting());
        cancelCopy.addActionListener(e -> app.clipboard.cancel());
        JPanel copy = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        copy.add(new JLabel(Texts.get("remoteWindow.clipboardMode")));
        copy.add(clipboardMode);
        copy.add(clipboard);
        copy.add(sendCopy);
        copy.add(cancelCopy);

        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.add(section(Texts.get("mainWindow.situation"), situation));
        top.add(section(Texts.get("remoteWindow.screens"), new JScrollPane(screens)));
        top.add(section(Texts.get("mainWindow.clipboard"), copy));
        top.add(section(Texts.get("mainWindow.actions"), actions));
        JPanel content = new JPanel(new BorderLayout());
        content.setBorder(BorderFactory.createEmptyBorder(6, 8, 8, 8));
        content.add(top, BorderLayout.NORTH);
        content.add(
                section(Texts.get("mainWindow.log"), new JScrollPane(log)), BorderLayout.CENTER);
        frame.setContentPane(content);
        frame.setMinimumSize(new Dimension(560, 420));
        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(
                new WindowAdapter() {
                    @Override
                    public void windowClosing(WindowEvent e) {
                        frame.setVisible(false);
                        if (icon == null) {
                            app.exit();
                        }
                    }
                });
    }

    /**
     * Sem a janela de configurações neste papel, o idioma também é escolhido aqui. Ele vale ao
     * reabrir (RF-149).
     */
    private JComboBox<Language> language() {
        JComboBox<Language> box = new JComboBox<>(Language.values());
        box.setRenderer(labels());
        box.setSelectedItem(app.settings.get(Settings.LANGUAGE));
        box.addActionListener(e -> {
            Language chosen = (Language) box.getSelectedItem();
            if (chosen == null || chosen == app.settings.get(Settings.LANGUAGE)) {
                return;
            }
            try {
                app.settings.set(Settings.LANGUAGE, chosen);
            } catch (IOException ex) {
                app.log.warn(Texts.get("remoteWindow.notSaved", ex.getMessage()));
                return;
            }
            if (JOptionPane.showConfirmDialog(
                            frame,
                            Texts.get("settingsDialog.reopenLanguage"),
                            Main.title(),
                            JOptionPane.YES_NO_OPTION)
                    == JOptionPane.YES_OPTION) {
                app.reopen();
            }
        });
        return box;
    }

    /** Mostra as opções pelo texto no idioma em uso. */
    private static DefaultListCellRenderer labels() {
        return new DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(
                    JList<?> list, Object value, int index, boolean selected, boolean focus) {
                return super.getListCellRendererComponent(
                        list,
                        value instanceof Labeled l ? l.label() : value,
                        index,
                        selected,
                        focus);
            }
        };
    }

    private static JPanel section(String title, java.awt.Component content) {
        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(BorderFactory.createTitledBorder(title));
        p.add(content);
        return p;
    }

    /** O programa fica na bandeja; fechar a janela não o encerra. */
    private void installTray() {
        if (!SystemTray.isSupported()) {
            return;
        }
        MenuItem open = new MenuItem(Texts.get("tray.open"));
        open.addActionListener(e -> open());
        MenuItem exit = new MenuItem(Texts.get("tray.exit"));
        exit.addActionListener(e -> app.exit());
        PopupMenu menu = new PopupMenu();
        menu.add(open);
        menu.addSeparator();
        menu.add(exit);
        icon = new TrayIcon(dot(StateIcon.GRAY), frame.getTitle(), menu);
        icon.setImageAutoSize(true);
        icon.addActionListener(e -> open());
        try {
            SystemTray.getSystemTray().add(icon);
        } catch (AWTException e) {
            icon = null;
        }
    }

    private void open() {
        frame.setExtendedState(frame.getExtendedState() & ~Frame.ICONIFIED);
        frame.setVisible(true);
        frame.toFront();
    }

    private static Color color(RemoteAgent.State s) {
        return switch (s) {
            case NO_ADAPTER -> StateIcon.GRAY;
            case WAITING, PAIRING -> new Color(0xB45309);
            case CONNECTED -> StateIcon.GREEN;
            case INCOMPATIBLE, REJECTED, BLOCKED -> StateIcon.RED;
        };
    }

    private static BufferedImage dot(Color c) {
        BufferedImage image = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(c);
        g.fill(new Ellipse2D.Double(4, 4, 24, 24));
        g.dispose();
        return image;
    }

    private void refresh() {
        RemoteAgent agent = app.agent;
        RemoteAgent.State s = agent.state();
        if (s != shown) {
            shown = s;
            state.setText(s.label());
            state.setForeground(color(s));
            if (icon != null) {
                icon.setImage(dot(color(s)));
                icon.setToolTip(frame.getTitle() + "\n" + s.label());
            }
        }
        Endpoint.PairingRequest request = agent.pairingRequest();
        pairing.check(frame, request, agent::confirmPairing);
        if (request != null && request.confirmedHere()) {
            state.setText(Texts.get("remoteWindow.pairingWaiting"));
            shown = null;
        }
        String problem = agent.problem();
        device.setText(
                s == RemoteAgent.State.NO_ADAPTER
                        ? problem.isEmpty() ? Texts.get("remoteWindow.searching") : problem
                        : Texts.get("remoteWindow.adapter", agent.device()));
        control.setText(
                s == RemoteAgent.State.CONNECTED
                        ? agent.controlActive()
                                ? Texts.get("remoteWindow.controlHere")
                                : Texts.get("remoteWindow.controlLocal")
                        : " ");
        ClipboardSync.Status copy = app.clipboard.status();
        clipboard.setText(copy.text());
        sendCopy.setVisible(copy.canSend());
        cancelCopy.setVisible(copy.canCancel());
        String list =
                agent.screens().stream()
                        .map(RemoteWindow::describe)
                        .collect(Collectors.joining("\n"));
        if (!list.equals(screens.getText())) {
            screens.setText(list);
        }
        long version = app.log.version();
        if (version != shownLog) {
            shownLog = version;
            log.setText(app.log.text());
            log.setCaretPosition(log.getDocument().getLength());
        }
    }

    private static String describe(Message.ScreenInfo i) {
        return Texts.get(
                        i.primary() ? "remoteWindow.screenPrimary" : "remoteWindow.screen",
                        i.name(),
                        i.x(),
                        i.y(),
                        i.w(),
                        i.h(),
                        i.scale())
                + (i.monitor().isEmpty() ? "" : ", " + i.monitor());
    }
}
