package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.core.Calibration;
import br.com.rafaelbiasi.kvm.core.ScreenLayout;
import br.com.rafaelbiasi.kvm.core.Side;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import br.com.rafaelbiasi.kvm.local.Application;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.Timer;
import javax.swing.WindowConstants;

/** Assistente que obtém a relação entre unidades de deslocamento e pixels de cada tela (RF-102). */
final class CalibrationDialog {
    private final Application app;
    private final JDialog dialog;
    private final JLabel text = new JLabel();
    private final JSpinner units = new JSpinner(new SpinnerNumberModel(1000, 1, 160_000, 1));
    private final JButton next = new JButton();

    /** Espera o usuário parar de ajustar antes de mover o ponteiro de novo. */
    private final Timer send = new Timer(300, e -> sendStep());

    private final List<Integer> order;
    private ScreenLayout layout;
    private Calibration step;
    private int index;

    CalibrationDialog(JFrame owner, Application app) {
        this.app = app;
        layout = app.settings.get(SettingDefs.SCREENS);
        order = Calibration.order(layout);
        send.setRepeats(false);
        units.addChangeListener(e -> send.restart());

        JPanel adjust = new JPanel(new FlowLayout(FlowLayout.CENTER));
        adjust.add(new JLabel(Texts.get("calibration.units")));
        for (int delta : new int[] {-100, -10}) {
            adjust.add(delta(delta));
        }
        adjust.add(units);
        for (int delta : new int[] {10, 100}) {
            adjust.add(delta(delta));
        }
        JButton repeat = new JButton(Texts.get("calibration.repeat"));
        repeat.addActionListener(e -> sendStep());
        next.addActionListener(e -> advance());
        JButton cancel = new JButton(Texts.get("settingsDialog.cancel"));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(repeat);
        buttons.add(next);
        buttons.add(cancel);

        dialog = new JDialog(owner, Texts.get("calibration.title"), true);
        dialog.getRootPane().setDefaultButton(next);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        cancel.addActionListener(e -> dialog.dispose());
        dialog.addWindowListener(
                new WindowAdapter() {
                    @Override
                    public void windowClosed(WindowEvent e) {
                        send.stop();
                        boolean finished = index >= order.size();
                        app.control(() -> app.controller.endCalibration(finished));
                    }
                });
        text.setBorder(BorderFactory.createEmptyBorder(12, 16, 8, 16));
        dialog.add(text, BorderLayout.NORTH);
        dialog.add(adjust, BorderLayout.CENTER);
        dialog.add(buttons, BorderLayout.SOUTH);
        showStep();
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
    }

    void open() {
        app.control(app.controller::startCalibration);
        dialog.setVisible(true);
    }

    private JButton delta(int amount) {
        JButton b = new JButton((amount > 0 ? "+" : "−") + Math.abs(amount));
        b.addActionListener(
                e -> units.setValue(Math.clamp((Integer) units.getValue() + amount, 1, 160_000)));
        return b;
    }

    private void showStep() {
        step = Calibration.of(layout, order.get(index));
        boolean primary = layout.screens().get(step.index()).primary();
        text.setText(
                Texts.get(
                        "calibration.step",
                        Texts.get(
                                primary ? "layoutEditor.screenPrimary" : "layoutEditor.screen",
                                step.index() + 1),
                        index + 1,
                        order.size(),
                        edge(step.direction().opposite()),
                        edge(step.direction())));
        next.setText(
                Texts.get(index == order.size() - 1 ? "calibration.finish" : "calibration.next"));
        units.setValue(step.initialUnits());
        send.restart();
    }

    private static String edge(Side side) {
        return switch (side) {
            case LEFT -> Texts.get("calibration.edge.left");
            case RIGHT -> Texts.get("calibration.edge.right");
            case UP -> Texts.get("calibration.edge.top");
            case DOWN -> Texts.get("calibration.edge.bottom");
        };
    }

    private void sendStep() {
        Calibration c = step;
        int amount = (Integer) units.getValue();
        app.control(() -> app.controller.calibrationStep(c, amount));
    }

    private void advance() {
        send.stop();
        layout = step.apply((Integer) units.getValue());
        if (++index < order.size()) {
            showStep();
            return;
        }
        try {
            app.settings.set(SettingDefs.SCREENS, layout);
        } catch (IOException e) {
            JOptionPane.showMessageDialog(
                    dialog,
                    Texts.get("calibration.notSaved", e.getMessage()),
                    Texts.get("mainWindow.calibrate"),
                    JOptionPane.WARNING_MESSAGE);
        }
        dialog.dispose();
    }
}
