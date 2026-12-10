package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.Application;
import br.com.rafaelbiasi.kvm.Main;
import br.com.rafaelbiasi.kvm.adapter.ConnectionManager.Phase;
import br.com.rafaelbiasi.kvm.core.ControlState;
import java.awt.AWTException;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;

/** Ícone da bandeja e seu menu (RF-88 e RF-89). */
final class Tray {
    private final TrayIcon icon;
    private final MenuItem connect = new MenuItem();
    private final MenuItem arm = new MenuItem();
    private final MenuItem ctrlAltDel = new MenuItem("Enviar Ctrl+Alt+Del");
    private String shown = "";

    private Tray(Application app, MainWindow window) throws AWTException {
        MenuItem open = new MenuItem("Abrir");
        open.addActionListener(e -> window.open());
        connect.addActionListener(e -> {
            if (app.connection.phase() == Phase.IDLE) {
                app.connection.connect(app.connection.target());
            } else {
                app.connection.disconnect();
            }
        });
        arm.addActionListener(e -> app.control(() -> app.controller.arm(!app.controller.armed())));
        MenuItem release = new MenuItem("Liberar controle");
        release.addActionListener(e -> window.releaseControl());
        ctrlAltDel.addActionListener(e -> app.control(app.controller::sendCtrlAltDel));
        MenuItem exit = new MenuItem("Encerrar");
        exit.addActionListener(e -> app.exit());

        PopupMenu menu = new PopupMenu();
        menu.add(open);
        menu.addSeparator();
        menu.add(connect);
        menu.add(arm);
        menu.add(release);
        menu.add(ctrlAltDel);
        menu.addSeparator();
        menu.add(exit);
        icon = new TrayIcon(StateIcon.draw(ControlState.DISCONNECTED, false, 32), Main.TITLE, menu);
        icon.setImageAutoSize(true);
        icon.addActionListener(e -> window.open());
        SystemTray.getSystemTray().add(icon);
    }

    /** Nulo se o sistema não tiver bandeja. */
    static Tray install(Application app, MainWindow window) {
        try {
            return SystemTray.isSupported() ? new Tray(app, window) : null;
        } catch (AWTException e) {
            app.log.warn("O ícone da bandeja não pôde ser criado.");
            return null;
        }
    }

    void update(Application app) {
        ControlState state = app.controller.state();
        boolean armed = app.controller.armed();
        boolean idle = app.connection.phase() == Phase.IDLE;
        boolean healthy = app.controller.healthy();
        String now = state + "/" + armed + "/" + idle + "/" + healthy;
        if (now.equals(shown)) {
            return;
        }
        shown = now;
        icon.setImage(StateIcon.draw(state, armed, 32));
        icon.setToolTip(
                Main.TITLE
                        + "\n"
                        + state.label()
                        + (armed ? ", portais armados" : ", portais desarmados"));
        connect.setLabel(idle ? "Conectar" : "Desconectar");
        arm.setLabel(armed ? "Desarmar portais" : "Armar portais");
        arm.setEnabled(healthy);
        ctrlAltDel.setEnabled(healthy);
    }

    void notify(String message, boolean failure) {
        icon.displayMessage(
                Main.TITLE,
                message,
                failure ? TrayIcon.MessageType.ERROR : TrayIcon.MessageType.INFO);
    }
}
