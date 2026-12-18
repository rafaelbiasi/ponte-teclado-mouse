package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.Main;
import br.com.rafaelbiasi.kvm.adapter.ConnectionManager.Phase;
import br.com.rafaelbiasi.kvm.core.ControlState;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import br.com.rafaelbiasi.kvm.local.Application;
import java.awt.AWTException;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;

/** Ícone da bandeja e seu menu (RF-88, RF-89 e RF-169). */
final class Tray {
    private final TrayIcon icon;
    private final MenuItem connect = new MenuItem();
    private final MenuItem arm = new MenuItem();
    private final MenuItem ctrlAltDel = new MenuItem(Texts.get("mainWindow.ctrlAltDel"));
    private final MenuItem jiggle = new MenuItem();
    private String shown = "";

    private Tray(Application app, MainWindow window) throws AWTException {
        MenuItem open = new MenuItem(Texts.get("tray.open"));
        open.addActionListener(e -> window.open());
        connect.addActionListener(e -> {
            if (app.connection.phase() == Phase.IDLE) {
                app.connection.connect(app.connection.target());
            } else {
                app.connection.disconnect();
            }
        });
        arm.addActionListener(e -> app.control(() -> app.controller.arm(!app.controller.armed())));
        MenuItem release = new MenuItem(Texts.get("mainWindow.release"));
        release.addActionListener(e -> window.releaseControl());
        ctrlAltDel.addActionListener(e -> app.control(app.controller::sendCtrlAltDel));
        jiggle.addActionListener(e -> window.toggleJiggle());
        MenuItem exit = new MenuItem(Texts.get("tray.exit"));
        exit.addActionListener(e -> app.exit());

        PopupMenu menu = new PopupMenu();
        menu.add(open);
        menu.addSeparator();
        menu.add(connect);
        menu.add(arm);
        menu.add(release);
        menu.add(ctrlAltDel);
        menu.add(jiggle);
        menu.addSeparator();
        menu.add(exit);
        icon =
                new TrayIcon(
                        StateIcon.draw(ControlState.DISCONNECTED, false, 32), Main.title(), menu);
        icon.setImageAutoSize(true);
        icon.addActionListener(e -> window.open());
        SystemTray.getSystemTray().add(icon);
    }

    /** Nulo se o sistema não tiver bandeja. */
    static Tray install(Application app, MainWindow window) {
        try {
            return SystemTray.isSupported() ? new Tray(app, window) : null;
        } catch (AWTException e) {
            app.log.warn(Texts.get("tray.failed"));
            return null;
        }
    }

    void update(Application app) {
        ControlState state = app.controller.state();
        boolean armed = app.controller.armed();
        boolean idle = app.connection.phase() == Phase.IDLE;
        boolean healthy = app.controller.healthy();
        boolean locked = app.controller.locked();
        boolean jiggling = app.controller.jiggling();
        String now =
                state + "/" + armed + "/" + idle + "/" + healthy + "/" + locked + "/" + jiggling;
        if (now.equals(shown)) {
            return;
        }
        shown = now;
        icon.setImage(StateIcon.draw(state, armed, 32));
        icon.setToolTip(
                Main.title()
                        + "\n"
                        + state.label()
                        + Texts.get(
                                armed ? "mainWindow.portalsArmed" : "mainWindow.portalsDisarmed")
                        + (locked ? Texts.get("mainWindow.locked") : ""));
        jiggle.setLabel(Texts.get(jiggling ? "mainWindow.jiggleStop" : "mainWindow.jiggleStart"));
        connect.setLabel(Texts.get(idle ? "mainWindow.connect" : "mainWindow.disconnect"));
        arm.setLabel(Texts.get(armed ? "mainWindow.disarm" : "mainWindow.arm"));
        arm.setEnabled(healthy);
        ctrlAltDel.setEnabled(healthy);
    }

    void notify(String message, boolean failure) {
        icon.displayMessage(
                Main.title(),
                message,
                failure ? TrayIcon.MessageType.ERROR : TrayIcon.MessageType.INFO);
    }
}
