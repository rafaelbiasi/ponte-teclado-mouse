package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.Application;
import br.com.rafaelbiasi.kvm.Main;
import br.com.rafaelbiasi.kvm.adapter.SerialTransport;
import br.com.rafaelbiasi.kvm.config.Setting;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.core.ButtonMode;
import br.com.rafaelbiasi.kvm.core.Hotkey;
import br.com.rafaelbiasi.kvm.core.Labeled;
import br.com.rafaelbiasi.kvm.core.Monitor;
import br.com.rafaelbiasi.kvm.core.PortalEdges;
import br.com.rafaelbiasi.kvm.core.RemoteInfo;
import br.com.rafaelbiasi.kvm.core.Screen;
import br.com.rafaelbiasi.kvm.core.ScreenLayout;
import br.com.rafaelbiasi.kvm.core.Side;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;

/** Janela de configurações: itens da seção 5, com padrão, limites e restauração (RF-85 e RF-86). */
final class SettingsDialog {
    /** Componente de edição de um item. {@code read} pode recusar o valor com uma explicação. */
    private record Editor(JComponent component, Supplier<Object> read, Consumer<Object> write) {}

    private final Application app;
    private final JDialog dialog;
    private final Map<Setting<?>, Editor> editors = new LinkedHashMap<>();
    private final Map<Setting<?>, List<Component>> rows = new HashMap<>();
    private final LayoutEditor layout;

    /** Telas informadas pelo programa do computador remoto em uso (RF-125). */
    private final boolean automatic;

    SettingsDialog(JFrame owner, Application app) {
        this.app = app;
        dialog = new JDialog(owner, "Configurações", true);
        layout =
                new LayoutEditor(app.controller::monitors, this::previewPortals, this::sideDragged);

        JTabbedPane tabs = new JTabbedPane();
        Map<String, JPanel> groups = new LinkedHashMap<>();
        for (Setting<?> s : Settings.ALL) {
            JPanel panel = groups.computeIfAbsent(s.group, k -> new JPanel(new GridBagLayout()));
            editors.put(s, editor(s));
            addRow(panel, s);
        }
        groups.forEach((name, panel) -> {
            JPanel top = new JPanel(new BorderLayout());
            top.add(panel, BorderLayout.NORTH);
            JScrollPane scroll = new JScrollPane(top);
            scroll.setBorder(BorderFactory.createEmptyBorder());
            scroll.getVerticalScrollBar().setUnitIncrement(16);
            tabs.addTab(name, scroll);
        });

        JButton restore = new JButton("Restaurar todos os padrões");
        restore.addActionListener(
                e -> Settings.ALL.forEach(s -> editors.get(s).write().accept(s.defaultValue)));
        JButton erase = new JButton("Apagar dados e encerrar");
        erase.addActionListener(e -> {
            if (EraseConfirmation.ask(dialog, app.directory())) {
                dialog.dispose();
                app.eraseAndExit();
            }
        });
        JButton save = new JButton("Salvar");
        save.addActionListener(e -> save());
        JButton cancel = new JButton("Cancelar");
        cancel.addActionListener(e -> dialog.dispose());
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        right.add(save);
        right.add(cancel);
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT));
        left.add(restore);
        left.add(erase);
        JPanel buttons = new JPanel(new BorderLayout());
        buttons.add(left, BorderLayout.WEST);
        buttons.add(right, BorderLayout.EAST);

        dialog.add(tabs, BorderLayout.CENTER);
        dialog.add(buttons, BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(save);
        Map<Setting<?>, Object> current = app.settings.snapshot();
        Settings.ALL.forEach(s -> editors.get(s).write().accept(current.get(s)));
        // Com as telas informadas pelo computador remoto, o que servia para estimá-las fica oculto
        // (RF-125).
        RemoteInfo remote = app.controller.remoteInfo();
        automatic = remote != null && remote.layout() != null;
        if (automatic) {
            layout.automatic(remote.layout());
            for (Setting<?> s : List.of(Settings.ABSOLUTE_REACH, Settings.EXTRA_PUSH)) {
                rows.get(s).forEach(c -> c.setVisible(false));
            }
        }
        dialog.setSize(960, 700);
        dialog.setLocationRelativeTo(owner);
    }

    /** A janela, para as imagens da documentação ({@code DocumentationImages}). */
    JDialog dialog() {
        return dialog;
    }

    void open() {
        dialog.setVisible(true);
    }

    private void addRow(JPanel panel, Setting<?> s) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = panel.getComponentCount();
        c.insets = new Insets(3, 8, 3, 8);
        c.anchor = GridBagConstraints.WEST;
        JButton reset = new JButton("Padrão");
        reset.setToolTipText("Restaurar o padrão de: " + s.label);
        reset.addActionListener(e -> editors.get(s).write().accept(s.defaultValue));
        JComponent component = editors.get(s).component();
        if (s.kind == Setting.Kind.SCREENS) {
            c.gridwidth = 4;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            JPanel box = new JPanel(new BorderLayout());
            box.add(component, BorderLayout.CENTER);
            JPanel line = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 2));
            line.add(hint(hintText(s) + ".  "));
            line.add(reset);
            box.add(line, BorderLayout.SOUTH);
            panel.add(box, c);
            rows.put(s, List.of(box));
            return;
        }
        JLabel label = new JLabel(s.label);
        panel.add(label, c);
        panel.add(component, c);
        c.weightx = 1;
        JLabel limits = hint(hintText(s));
        panel.add(limits, c);
        c.weightx = 0;
        panel.add(reset, c);
        rows.put(s, List.of(label, component, limits, reset));
    }

    /**
     * Padrão e limites mostrados ao lado da configuração. Também conferido com as imagens da
     * documentação ({@code DocumentationImagesCurrentTest}).
     */
    static String hintText(Setting<?> s) {
        if (s.kind == Setting.Kind.SCREENS) {
            return "Padrão: uma tela de 1920 × 1080. Limites: " + s.limits;
        }
        String def = s.kind == Setting.Kind.MONITORS ? "Todos" : s.display(s.defaultValue);
        return "Padrão: "
                + (def.isEmpty() ? "Nenhuma" : def)
                + (s.kind == Setting.Kind.TOGGLE || s.kind == Setting.Kind.CHOICE
                        ? ""
                        : ". Limites: " + s.limits);
    }

    private static JLabel hint(String text) {
        JLabel l = new JLabel(text);
        l.setForeground(Color.DARK_GRAY);
        return l;
    }

    // ---------------------------------------------------------------- editores

    private Editor editor(Setting<?> s) {
        return switch (s.kind) {
            case TOGGLE -> {
                JCheckBox box = new JCheckBox("Ligado");
                yield new Editor(box, box::isSelected, v -> box.setSelected((Boolean) v));
            }
            case CHOICE -> choice(s);
            case HOTKEY -> hotkey(s);
            case PORT -> {
                JComboBox<String> box = new JComboBox<>();
                yield new Editor(
                        box,
                        () -> s.parse(String.valueOf(box.getSelectedItem())),
                        v -> {
                            Set<String> names = new LinkedHashSet<>(SerialTransport.available());
                            names.add((String) v);
                            box.removeAllItems();
                            names.forEach(box::addItem);
                            box.setSelectedItem(v);
                        });
            }
            case BAUD -> {
                JComboBox<Object> box = new JComboBox<>(Settings.BAUDS.toArray());
                box.setEditable(true);
                yield new Editor(
                        box,
                        () -> s.parse(String.valueOf(box.getEditor().getItem())),
                        box::setSelectedItem);
            }
            case MONITORS -> monitors();
            case SCREENS ->
                    new Editor(
                            layout, layout::layoutValue, v -> layout.layoutValue((ScreenLayout) v));
            case TEXT, PORT_LIST -> {
                JTextField field = new JTextField(s.kind == Setting.Kind.TEXT ? 8 : 18);
                field.addActionListener(e -> layout.repaint());
                yield new Editor(
                        field,
                        () -> s.parse(field.getText()),
                        v -> {
                            field.setText(s.formatObject(v));
                            layout.repaint();
                        });
            }
        };
    }

    private Editor choice(Setting<?> s) {
        JComboBox<Object> box = new JComboBox<>(s.choices.toArray());
        box.setRenderer(
                new DefaultListCellRenderer() {
                    @Override
                    public Component getListCellRendererComponent(
                            JList<?> list,
                            Object value,
                            int index,
                            boolean selected,
                            boolean focus) {
                        return super.getListCellRendererComponent(
                                list,
                                value instanceof Labeled l ? l.label() : value,
                                index,
                                selected,
                                focus);
                    }
                });
        box.addActionListener(e -> {
            if (s == Settings.SIDE && box.getSelectedItem() != null) {
                layout.side((Side) box.getSelectedItem());
            }
            layout.repaint();
        });
        return new Editor(box, box::getSelectedItem, box::setSelectedItem);
    }

    private Editor hotkey(Setting<?> s) {
        JCheckBox ctrl = new JCheckBox("Ctrl");
        JCheckBox alt = new JCheckBox("Alt");
        JCheckBox shift = new JCheckBox("Shift");
        JComboBox<String> key = new JComboBox<>();
        if (s != Settings.HOTKEY_EMERGENCY) {
            key.addItem("Nenhum");
        }
        Hotkey.KEYS.values().forEach(key::addItem);
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        panel.add(ctrl);
        panel.add(alt);
        panel.add(shift);
        panel.add(key);
        return new Editor(
                panel,
                () -> {
                    String name = (String) key.getSelectedItem();
                    return s.parse(
                            "Nenhum".equals(name)
                                    ? name
                                    : (ctrl.isSelected() ? "Ctrl+" : "")
                                            + (alt.isSelected() ? "Alt+" : "")
                                            + (shift.isSelected() ? "Shift+" : "")
                                            + name);
                },
                v -> {
                    Hotkey h = (Hotkey) v;
                    ctrl.setSelected((h.modifiers() & Hotkey.CTRL) != 0);
                    alt.setSelected((h.modifiers() & Hotkey.ALT) != 0);
                    shift.setSelected((h.modifiers() & Hotkey.SHIFT) != 0);
                    key.setSelectedItem(h.none() ? "Nenhum" : Hotkey.KEYS.get(h.vk()));
                });
    }

    /** Lista vazia significa todos, inclusive os que forem conectados depois. */
    private Editor monitors() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        JCheckBox all = new JCheckBox("Todos");
        panel.add(all);
        Map<String, JCheckBox> boxes = new LinkedHashMap<>();
        for (Monitor m : app.controller.monitors()) {
            boxes.put(m.id(), new JCheckBox(m.name().replace("DISPLAY", "Monitor ")));
        }
        // Escolhidos que não estão conectados agora são preservados.
        List<String> absent = new ArrayList<>();
        Runnable refresh =
                () -> {
                    boxes.values().forEach(b -> b.setEnabled(!all.isSelected()));
                    layout.repaint();
                };
        all.addActionListener(e -> refresh.run());
        boxes.values()
                .forEach(b -> {
                    panel.add(b);
                    b.addActionListener(e -> refresh.run());
                });
        return new Editor(
                panel,
                () -> {
                    List<String> chosen = new ArrayList<>();
                    if (!all.isSelected()) {
                        boxes.forEach((id, b) -> {
                            if (b.isSelected()) {
                                chosen.add(id);
                            }
                        });
                        chosen.addAll(absent);
                        if (chosen.isEmpty()) {
                            throw new IllegalArgumentException(
                                    "Monitores participantes: escolha ao menos um ou marque Todos.");
                        }
                    }
                    return List.copyOf(chosen);
                },
                v -> {
                    List<?> chosen = (List<?>) v;
                    all.setSelected(chosen.isEmpty());
                    boxes.forEach(
                            (id, b) -> b.setSelected(chosen.isEmpty() || chosen.contains(id)));
                    absent.clear();
                    chosen.stream()
                            .map(String::valueOf)
                            .filter(id -> !boxes.containsKey(id))
                            .forEach(absent::add);
                    refresh.run();
                });
    }

    private void sideDragged() {
        editors.get(Settings.SIDE).write().accept(layout.side());
    }

    /** Trechos de portal conforme os valores em edição; vazio enquanto houver algo inválido. */
    @SuppressWarnings("unchecked")
    private PortalEdges previewPortals() {
        Side side = layout.side();
        try {
            return PortalEdges.of(
                    app.controller.monitors(),
                    side,
                    (PortalEdges.Scope) editors.get(Settings.PORTAL_SCOPE).read().get(),
                    (List<String>) editors.get(Settings.MONITORS).read().get(),
                    (Integer) editors.get(Settings.CORNER).read().get());
        } catch (IllegalArgumentException e) {
            return new PortalEdges(side, List.of());
        }
    }

    // ---------------------------------------------------------------- gravação

    private void save() {
        Map<Setting<?>, Object> values = new HashMap<>();
        try {
            editors.forEach((s, editor) -> values.put(s, editor.read().get()));
        } catch (IllegalArgumentException e) {
            warn(e.getMessage());
            return;
        }
        String conflict = Settings.conflict(values, app.controller.monitors());
        if (conflict != null) {
            warn(conflict);
            return;
        }
        ScreenLayout before = app.settings.get(Settings.SCREENS);
        ButtonMode modeBefore = app.settings.get(Settings.BUTTON_MODE);
        Settings.Role roleBefore = app.settings.get(Settings.ROLE);
        try {
            app.settings.update(values);
        } catch (IOException e) {
            warn("As alterações valem agora, mas não puderam ser gravadas: " + e.getMessage());
        }
        ScreenLayout now = (ScreenLayout) values.get(Settings.SCREENS);
        boolean several =
                !automatic
                        && !now.single()
                        && values.get(Settings.ABSOLUTE_REACH) == Settings.Reach.PRIMARY;
        if (several && !boxes(before).equals(boxes(now))) {
            JOptionPane.showMessageDialog(
                    dialog,
                    """
                    Para que o ponteiro seja preciso em todas as telas, desligue no Windows do computador remoto:

                    •  "Aumentar a precisão do ponteiro"
                    •  "Facilitar o movimento do cursor entre telas"

                    Se preferir mantê-las ligadas, reduza o "Deslocamento máximo por mensagem", em Avançadas.
                    Em seguida, use "Calibrar telas" na janela principal.\
                    """,
                    "Várias telas",
                    JOptionPane.INFORMATION_MESSAGE);
        }
        if (several
                && values.get(Settings.BUTTON_MODE) == ButtonMode.ABSOLUTE
                && (modeBefore != ButtonMode.ABSOLUTE || before.single())) {
            warn(
                    "Com o envio absoluto dos botões, não é possível arrastar itens entre as telas do computador remoto.");
        }
        dialog.dispose();
        if (values.get(Settings.ROLE) != roleBefore
                && JOptionPane.showConfirmDialog(
                                dialog.getOwner(),
                                "O papel vale ao reabrir a aplicação. Reabrir agora como "
                                        + ((Settings.Role) values.get(Settings.ROLE))
                                                .label()
                                                .toLowerCase()
                                        + "?",
                                "Configurações",
                                JOptionPane.YES_NO_OPTION)
                        == JOptionPane.YES_OPTION) {
            Main.restart();
        }
    }

    private static List<?> boxes(ScreenLayout l) {
        return l.screens().stream().map(Screen::box).toList();
    }

    private void warn(String text) {
        JOptionPane.showMessageDialog(dialog, text, "Configurações", JOptionPane.WARNING_MESSAGE);
    }
}
