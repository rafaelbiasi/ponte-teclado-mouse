package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.Main;
import br.com.rafaelbiasi.kvm.adapter.SerialTransport;
import br.com.rafaelbiasi.kvm.config.JiggleTiming;
import br.com.rafaelbiasi.kvm.config.Reach;
import br.com.rafaelbiasi.kvm.config.Role;
import br.com.rafaelbiasi.kvm.config.Setting;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.SettingsConflicts;
import br.com.rafaelbiasi.kvm.config.Theme;
import br.com.rafaelbiasi.kvm.core.ButtonMode;
import br.com.rafaelbiasi.kvm.core.Hotkey;
import br.com.rafaelbiasi.kvm.core.JigglePath;
import br.com.rafaelbiasi.kvm.core.JigglePattern;
import br.com.rafaelbiasi.kvm.core.Monitor;
import br.com.rafaelbiasi.kvm.core.PortalEdges;
import br.com.rafaelbiasi.kvm.core.RemoteInfo;
import br.com.rafaelbiasi.kvm.core.Screen;
import br.com.rafaelbiasi.kvm.core.ScreenLayout;
import br.com.rafaelbiasi.kvm.core.Side;
import br.com.rafaelbiasi.kvm.i18n.Labeled;
import br.com.rafaelbiasi.kvm.i18n.Language;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import br.com.rafaelbiasi.kvm.local.Application;
import com.formdev.flatlaf.FlatClientProperties;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JColorChooser;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import javax.swing.UIManager;

/** Janela de configurações: itens da seção 5, com ajuda e restauração do padrão (RF-85 e RF-86). */
final class SettingsDialog {
    /** Componente de edição de um item. {@code read} pode recusar o valor com uma explicação. */
    private record Editor(JComponent component, Supplier<Object> read, Consumer<Object> write) {}

    private final Application app;
    private final JDialog dialog;
    private final Map<Setting<?>, Editor> editors = new LinkedHashMap<>();
    private final Map<Setting<?>, List<Component>> rows = new HashMap<>();
    private final LayoutEditor layout;

    /** Monitores de saída e de chegada em edição, também trocados pelo clique no quadro. */
    private final Picks picks = new Picks();

    /** Telas informadas pelo programa do computador remoto em uso (RF-125). */
    private final boolean automatic;

    /** Com as telas informadas pelo computador remoto, o que servia para estimá-las (RF-125). */
    private static final Set<Setting<?>> ESTIMATE =
            Set.of(SettingDefs.ABSOLUTE_REACH, SettingDefs.EXTRA_PUSH);

    /** Opções avançadas à vista (RF-164). */
    private final JCheckBox showAdvanced = new JCheckBox();

    private final JTabbedPane tabs = categories();

    /** Cada aba, pelo nome, com as configurações dela; some se nenhuma estiver à vista. */
    private final Map<String, Tab> groups = new LinkedHashMap<>();

    private record Tab(JComponent pane, List<Setting<?>> settings) {}

    /** Um tema foi mostrado sem ser salvo ainda. */
    private boolean previewed;

    /** Habilitam as linhas que dependem de uma escolha; refeitas a cada valor escrito. */
    private final List<Runnable> dependencies = new ArrayList<>();

    SettingsDialog(JFrame owner, Application app) {
        this.app = app;
        dialog = new JDialog(owner, Texts.get("settingsDialog.title"), true);
        layout =
                new LayoutEditor(
                        app.controller::monitors, this::previewPortals, picks, this::sideDragged);

        Map<String, JPanel> panels = new LinkedHashMap<>();
        Map<String, List<Setting<?>>> members = new LinkedHashMap<>();
        for (Setting<?> s : SettingDefs.ALL) {
            JPanel panel = panels.computeIfAbsent(s.group(), k -> new JPanel(new GridBagLayout()));
            members.computeIfAbsent(s.group(), k -> new ArrayList<>()).add(s);
            editors.put(s, editor(s));
            addRow(panel, s);
        }
        panels.forEach((name, panel) -> {
            JPanel top = new JPanel(new BorderLayout());
            top.add(panel, BorderLayout.NORTH);
            top.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
            JScrollPane scroll = new JScrollPane(top);
            scroll.setBorder(BorderFactory.createEmptyBorder());
            scroll.getVerticalScrollBar().setUnitIncrement(16);
            groups.put(name, new Tab(scroll, List.copyOf(members.get(name))));
        });
        // Com a mesma cor nos dois computadores, a do computador remoto fica sem efeito (RF-152);
        // a ajuda continua à mão.
        JCheckBox sameColor = (JCheckBox) editors.get(SettingDefs.GLOW_SAME_COLOR).component();
        sameColor.addItemListener(e ->
                rows.get(SettingDefs.GLOW_REMOTE_COLOR).stream()
                        .filter(c -> !(c instanceof JLabel l && l.getIcon() == HELP_ICON))
                        .forEach(c -> c.setEnabled(!sameColor.isSelected())));
        // Do movimento automático, só o que a escolha usa fica habilitado (RF-167 e RF-168).
        enableWhen(
                SettingDefs.JIGGLE_PATTERN,
                v -> v == JigglePattern.CUSTOM,
                SettingDefs.JIGGLE_CUSTOM);
        enableWhen(
                SettingDefs.JIGGLE_TIMING,
                v -> v == JiggleTiming.FIXED,
                SettingDefs.JIGGLE_INTERVAL);
        enableWhen(
                SettingDefs.JIGGLE_TIMING,
                v -> v == JiggleTiming.RANDOM,
                SettingDefs.JIGGLE_MIN,
                SettingDefs.JIGGLE_MAX);

        // Restaura também as opções avançadas escondidas (RF-164).
        JButton restore = new JButton(Texts.get("settingsDialog.restoreAll"));
        restore.addActionListener(e -> {
            SettingDefs.ALL.forEach(s -> editors.get(s).write().accept(s.defaultValue));
            dependencies.forEach(Runnable::run);
            showRows();
        });
        showAdvanced.setToolTipText(Texts.get("settingsDialog.showAdvancedTip"));
        JButton erase = Appearance.danger(new JButton(Texts.get("settingsDialog.erase")));
        erase.addActionListener(e -> {
            if (EraseConfirmation.ask(dialog, app.directory())) {
                dialog.dispose();
                app.eraseAndExit();
            }
        });
        JButton save = new JButton(Texts.get("settingsDialog.save"));
        save.addActionListener(e -> save());
        JButton cancel = new JButton(Texts.get("settingsDialog.cancel"));
        cancel.addActionListener(e -> dialog.dispose());
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        right.add(save);
        right.add(cancel);
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT));
        left.add(showAdvanced);
        left.add(restore);
        left.add(erase);
        JPanel buttons = new JPanel(new BorderLayout());
        buttons.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        buttons.add(new JSeparator(), BorderLayout.NORTH);
        buttons.add(left, BorderLayout.WEST);
        buttons.add(right, BorderLayout.EAST);

        dialog.add(tabs, BorderLayout.CENTER);
        dialog.add(buttons, BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(save);
        // Sem salvar, o tema mostrado na prévia volta ao gravado (RF-157).
        dialog.addWindowListener(
                new WindowAdapter() {
                    @Override
                    public void windowClosed(WindowEvent e) {
                        if (previewed) {
                            Appearance.apply(app.settings.get(SettingDefs.THEME));
                        }
                    }
                });
        Map<Setting<?>, Object> current = app.settings.snapshot();
        SettingDefs.ALL.forEach(s -> editors.get(s).write().accept(current.get(s)));
        dependencies.forEach(Runnable::run);
        // Com as telas informadas pelo computador remoto, o que servia para estimá-las fica oculto
        // (RF-125).
        RemoteInfo remote = app.controller.remoteInfo();
        automatic = remote != null && remote.layout() != null;
        if (automatic) {
            layout.automatic(remote.layout());
        }
        // Na largura do conteúdo, com espaço para a barra de rolagem das abas mais altas. O tamanho
        // é o de tudo à vista, para não mudar ao mostrar as opções avançadas.
        showAdvanced.setSelected(true);
        showRows();
        dialog.pack();
        // Nunca mais baixa que a lista das abas, que se quebraria em colunas em uma aba curta.
        dialog.setMinimumSize(
                new Dimension(0, dialog.getHeight() - tabs.getHeight() + oneColumnHeight(tabs)));
        dialog.setSize(
                dialog.getWidth() + UIManager.getInt("ScrollBar.width"),
                Math.min(dialog.getHeight(), 700));
        dialog.setLocationRelativeTo(owner);
        showAdvanced.setSelected(app.settings.get(SettingDefs.SHOW_ADVANCED));
        showRows();
        showAdvanced.addItemListener(e -> {
            showRows();
            // A escolha é da janela, e não um item dela: vale mesmo ao cancelar (RF-164).
            try {
                app.settings.set(SettingDefs.SHOW_ADVANCED, showAdvanced.isSelected());
            } catch (IOException ex) {
                // Só a escolha da janela; a próxima gravação das configurações a inclui.
            }
        });
    }

    /**
     * As linhas {@code dependents} ficam habilitadas só quando o valor em edição de {@code source},
     * uma escolha, satisfaz {@code when}; a ajuda continua à mão.
     */
    private void enableWhen(Setting<?> source, Predicate<Object> when, Setting<?>... dependents) {
        JComboBox<?> box = (JComboBox<?>) editors.get(source).component();
        Runnable apply =
                () -> {
                    boolean on = when.test(box.getSelectedItem());
                    for (Setting<?> d : dependents) {
                        rows.get(d).stream()
                                .filter(c -> !(c instanceof JLabel l && l.getIcon() == HELP_ICON))
                                .forEach(c -> enable(c, on));
                    }
                };
        box.addActionListener(e -> apply.run());
        dependencies.add(apply);
    }

    /** Habilita o componente e o que estiver dentro dele. */
    private static void enable(Component c, boolean on) {
        c.setEnabled(on);
        if (c instanceof Container container) {
            for (Component child : container.getComponents()) {
                enable(child, on);
            }
        }
    }

    /**
     * A linha aparece: as avançadas só com elas à vista (RF-164), e sem o que o RF-125 dispensa.
     */
    private boolean visible(Setting<?> s) {
        return !(automatic && ESTIMATE.contains(s)) && (showAdvanced.isSelected() || !s.advanced);
    }

    /** Mostra as linhas e as abas conforme a escolha das opções avançadas (RF-164). */
    private void showRows() {
        Component selected = tabs.getSelectedComponent();
        rows.forEach((s, row) -> {
            boolean shown = visible(s);
            row.forEach(c -> c.setVisible(shown));
        });
        tabs.removeAll();
        groups.forEach((name, tab) -> {
            if (tab.settings().stream().anyMatch(this::visible)) {
                tabs.addTab(name, tab.pane());
            }
        });
        if (selected != null && tabs.indexOfComponent(selected) >= 0) {
            tabs.setSelectedComponent(selected);
        }
        // Escondidas e fora do padrão continuam valendo; o rodapé diz quantas são.
        Map<Setting<?>, Object> editing = new HashMap<>();
        for (Setting<?> s : SettingDefs.ALL) {
            if (s.advanced && !(automatic && ESTIMATE.contains(s))) {
                try {
                    editing.put(s, editors.get(s).read().get());
                } catch (IllegalArgumentException e) {
                    editing.put(s, e); // inválido: diferente do padrão
                }
            }
        }
        int changed = changedAdvanced(editing);
        showAdvanced.setText(
                showAdvanced.isSelected() || changed == 0
                        ? Texts.get("settingsDialog.showAdvanced")
                        : Texts.get("settingsDialog.showAdvancedChanged", changed));
        tabs.revalidate();
        tabs.repaint();
    }

    /** Quantas opções avançadas estão fora do padrão nos valores dados (RF-164). */
    static int changedAdvanced(Map<Setting<?>, ?> values) {
        return (int)
                values.entrySet().stream()
                        .filter(e -> e.getKey().advanced)
                        .filter(e -> !Objects.equals(e.getValue(), e.getKey().defaultValue))
                        .count();
    }

    /** As abas à esquerda, como uma lista de categorias. */
    static JTabbedPane categories() {
        JTabbedPane tabs = new JTabbedPane(JTabbedPane.LEFT);
        tabs.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_ALIGNMENT, "leading");
        tabs.putClientProperty(FlatClientProperties.TABBED_PANE_MINIMUM_TAB_WIDTH, 170);
        tabs.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_HEIGHT, 36);
        return tabs;
    }

    /**
     * Altura em que as abas cabem todas em uma coluna, com a margem de baixo igual à de cima. A
     * medida é feita com espaço de sobra, porque, com a lista quebrada, as abas se esticam até o
     * fim de cada coluna.
     */
    static int oneColumnHeight(JTabbedPane tabs) {
        if (tabs.getTabCount() == 0) {
            return 0;
        }
        Dimension size = tabs.getSize();
        tabs.setSize(size.width, 10_000);
        try {
            int top = Integer.MAX_VALUE;
            int sum = 0;
            for (int i = 0; i < tabs.getTabCount(); i++) {
                Rectangle r = tabs.getBoundsAt(i);
                top = Math.min(top, r.y);
                sum += r.height;
            }
            return 2 * top + sum;
        } finally {
            tabs.setSize(size);
        }
    }

    /**
     * Leva o usuário até a configuração, mostrando as opções avançadas se ela for uma delas: um
     * valor recusado nunca fica escondido (RF-164).
     */
    private void reveal(Setting<?> s) {
        if (s.advanced && !showAdvanced.isSelected()) {
            showAdvanced.setSelected(true);
        }
        JComponent c = editors.get(s).component();
        for (Tab tab : groups.values()) {
            if (tab.settings().contains(s) && tabs.indexOfComponent(tab.pane()) >= 0) {
                tabs.setSelectedComponent(tab.pane());
            }
        }
        SwingUtilities.invokeLater(() -> {
            c.scrollRectToVisible(new Rectangle(c.getSize()));
            c.requestFocusInWindow();
        });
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
        c.insets = new Insets(4, 8, 4, 8);
        c.anchor = GridBagConstraints.WEST;
        JButton reset = new JButton(Texts.get("settingsDialog.default"));
        LayoutEditor.compact(reset);
        reset.putClientProperty(
                FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_BORDERLESS);
        reset.putClientProperty(FlatClientProperties.STYLE, "foreground: $" + Appearance.ACCENT);
        reset.setToolTipText(Texts.get("settingsDialog.defaultTip", s.label()));
        reset.addActionListener(e -> editors.get(s).write().accept(s.defaultValue));
        JComponent component = editors.get(s).component();
        if (s.kind == Setting.Kind.SCREENS) {
            // O editor ocupa a linha inteira; a ajuda e o padrão vão com os controles das telas.
            c.gridwidth = GridBagConstraints.REMAINDER;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            layout.controls(helpIcon(s), reset);
            panel.add(component, c);
            rows.put(s, List.of(component));
            return;
        }
        // A faixa ocupa a altura da linha, colada à margem; nos itens comuns, fica vazia.
        GridBagConstraints edge = (GridBagConstraints) c.clone();
        edge.insets = new Insets(2, 0, 2, 0);
        edge.fill = GridBagConstraints.VERTICAL;
        JComponent stripe = stripe(s.advanced);
        panel.add(stripe, edge);
        JLabel label = new JLabel(s.label());
        panel.add(label, c);
        panel.add(component, c);
        JLabel help = helpIcon(s);
        panel.add(help, c);
        // O espaço que sobra fica depois do botão, à direita.
        c.weightx = 1;
        panel.add(reset, c);
        rows.put(s, List.of(stripe, label, component, help, reset));
    }

    /** Largura da faixa dos itens avançados. */
    private static final int STRIPE_WIDTH = 3;

    /**
     * Faixa à esquerda de um item avançado, na cor de destaque do tema em uso (RF-157 e RF-164);
     * vazia nos demais, para manter os itens alinhados.
     */
    private static JComponent stripe(boolean advanced) {
        JComponent stripe =
                new JComponent() {
                    @Override
                    protected void paintComponent(Graphics g) {
                        if (!advanced) {
                            return;
                        }
                        Graphics2D g2 = (Graphics2D) g.create();
                        g2.setRenderingHint(
                                RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        g2.setColor(Appearance.palette().accent());
                        g2.fillRoundRect(0, 0, getWidth(), getHeight(), getWidth(), getWidth());
                        g2.dispose();
                    }
                };
        Dimension size = new Dimension(STRIPE_WIDTH, 1);
        stripe.setPreferredSize(size);
        stripe.setMinimumSize(size);
        return stripe;
    }

    /**
     * Ajuda sobre a configuração e, se ela tiver, os limites (RF-85). Ligar e desligar e as opções
     * de uma lista já estão à vista no próprio campo. A de um item avançado o informa, além da
     * faixa, que só se vê pela cor (RF-164).
     */
    static String helpText(Setting<?> s) {
        String help =
                s.kind == Setting.Kind.TOGGLE || s.kind == Setting.Kind.CHOICE
                        ? s.help()
                        : s.help() + "\n\n" + Texts.get("settingsDialog.limits", s.limits());
        return s.advanced ? help + "\n\n" + Texts.get("settingsDialog.advancedHelp") : help;
    }

    /** Ícone de interrogação; a ajuda aparece ao passar o mouse sobre ele. */
    private static JLabel helpIcon(Setting<?> s) {
        String text = helpText(s);
        JLabel icon = new JLabel(HELP_ICON);
        icon.setToolTipText(tooltip(text));
        icon.getAccessibleContext().setAccessibleName(Texts.get("settingsDialog.help"));
        icon.getAccessibleContext().setAccessibleDescription(text);
        icon.addMouseListener(
                new MouseAdapter() {
                    private int dismiss;

                    // Tempo para ler a ajuda inteira; o padrão do Swing é de 4 segundos.
                    @Override
                    public void mouseEntered(MouseEvent e) {
                        dismiss = ToolTipManager.sharedInstance().getDismissDelay();
                        ToolTipManager.sharedInstance().setDismissDelay(60_000);
                    }

                    @Override
                    public void mouseExited(MouseEvent e) {
                        ToolTipManager.sharedInstance().setDismissDelay(dismiss);
                    }
                });
        return icon;
    }

    /** Em HTML, com quebra de linha nos textos longos. */
    private static String tooltip(String text) {
        String html =
                text.replace("&", "&amp;")
                        .replace("<", "&lt;")
                        .replace(">", "&gt;")
                        .replace("\n", "<br>");
        return text.length() > 60
                ? "<html><div style='width:320px'>" + html + "</div></html>"
                : "<html>" + html + "</html>";
    }

    /** Círculo com uma interrogação, no tamanho da fonte da janela. */
    private static final Icon HELP_ICON =
            new Icon() {
                private static final int SIZE = 16;

                @Override
                public void paintIcon(Component c, Graphics g, int x, int y) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(
                            RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setRenderingHint(
                            RenderingHints.KEY_TEXT_ANTIALIASING,
                            RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    Palette p = Appearance.palette();
                    g2.setColor(p.accent());
                    g2.fillOval(x, y, SIZE - 1, SIZE - 1);
                    g2.setColor(p.onAccent());
                    g2.setFont(c.getFont().deriveFont(Font.BOLD, 12f));
                    FontMetrics m = g2.getFontMetrics();
                    g2.drawString(
                            "?",
                            x + (SIZE - 1 - m.stringWidth("?")) / 2f,
                            y + (SIZE - 1 + m.getAscent() - m.getDescent()) / 2f);
                    g2.dispose();
                }

                @Override
                public int getIconWidth() {
                    return SIZE;
                }

                @Override
                public int getIconHeight() {
                    return SIZE;
                }
            };

    // ---------------------------------------------------------------- editores

    private Editor editor(Setting<?> s) {
        return switch (s.kind) {
            case TOGGLE -> {
                JCheckBox box = new JCheckBox(Texts.get("setting.on"));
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
                JComboBox<Object> box = new JComboBox<>(SettingDefs.BAUDS.toArray());
                box.setEditable(true);
                yield new Editor(
                        box,
                        () -> s.parse(String.valueOf(box.getEditor().getItem())),
                        box::setSelectedItem);
            }
            case MONITORS -> monitors();
            case ENTRY_SCREENS -> entryScreens();
            case COLOR -> color(s);
            case PATH -> path(s);
            case FOLDER -> {
                FolderField folder = new FolderField();
                yield new Editor(
                        folder, () -> s.parse(folder.text()), v -> folder.text((String) v));
            }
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

    /**
     * Movimento personalizado (RF-167): os passos em texto, editáveis, e o botão que abre o quadro
     * para desenhá-los.
     */
    private Editor path(Setting<?> s) {
        JTextField field = new JTextField(22);
        JButton draw = new JButton(Texts.get("settingsDialog.drawPath"));
        draw.addActionListener(e -> {
            JigglePath current;
            try {
                current = (JigglePath) s.parse(field.getText());
            } catch (IllegalArgumentException ex) {
                current = null; // o texto em edição é inválido: o quadro começa vazio
            }
            JigglePath drawn = JigglePad.ask(dialog, current, padLayout());
            if (drawn != null) {
                field.setText(drawn.format());
            }
        });
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        panel.add(field);
        panel.add(draw);
        return new Editor(
                panel, () -> s.parse(field.getText()), v -> field.setText(s.formatObject(v)));
    }

    /**
     * Monitores do computador remoto para a folha de desenho: os informados pelo programa dele ou,
     * sem ele, os da aba Monitores e portais, mesmo ainda não salvos.
     */
    private ScreenLayout padLayout() {
        RemoteInfo remote = app.controller.remoteInfo();
        if (automatic && remote != null && remote.layout() != null) {
            return remote.layout();
        }
        try {
            return layout.layoutValue();
        } catch (IllegalArgumentException e) {
            return app.settings.get(SettingDefs.SCREENS);
        }
    }

    /** Botão com a cor e o código dela; o clique abre a escolha de cor do Java. */
    private Editor color(Setting<?> s) {
        int[] value = {0};
        JButton button = new JButton();
        button.setToolTipText(Texts.get("settingsDialog.chooseColor"));
        button.setIcon(
                new Icon() {
                    @Override
                    public void paintIcon(Component c, Graphics g, int x, int y) {
                        g.setColor(new Color(value[0]));
                        g.fillRect(x, y, getIconWidth(), getIconHeight());
                        g.setColor(Color.GRAY);
                        g.drawRect(x, y, getIconWidth() - 1, getIconHeight() - 1);
                    }

                    @Override
                    public int getIconWidth() {
                        return 28;
                    }

                    @Override
                    public int getIconHeight() {
                        return 14;
                    }
                });
        Consumer<Object> write =
                v -> {
                    value[0] = (Integer) v;
                    button.setText(s.formatObject(v));
                    button.repaint();
                };
        button.addActionListener(e -> {
            Color chosen = JColorChooser.showDialog(dialog, s.label(), new Color(value[0]));
            if (chosen != null) {
                write.accept(chosen.getRGB() & 0xFFFFFF);
            }
        });
        return new Editor(button, () -> value[0], write);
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
            if (s == SettingDefs.SIDE && box.getSelectedItem() != null) {
                layout.side((Side) box.getSelectedItem());
            }
            // O tema escolhido aparece na hora; só a escolha do usuário, com a janela aberta.
            if (s == SettingDefs.THEME
                    && box.getSelectedItem() instanceof Theme t
                    && dialog.isVisible()) {
                previewed = true;
                SwingUtilities.invokeLater(() -> Appearance.apply(t));
            }
            layout.repaint();
        });
        return new Editor(box, box::getSelectedItem, box::setSelectedItem);
    }

    private Editor hotkey(Setting<?> s) {
        JCheckBox ctrl = new JCheckBox("Ctrl");
        JCheckBox alt = new JCheckBox("Alt");
        JCheckBox shift = new JCheckBox("Shift");
        // Teclas pelo código; o nome aparece no idioma em uso, e 0 é nenhuma.
        JComboBox<Integer> key = new JComboBox<>();
        if (s != SettingDefs.HOTKEY_EMERGENCY) {
            key.addItem(0);
        }
        Hotkey.KEYS.keySet().forEach(key::addItem);
        key.setRenderer(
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
                                value instanceof Integer vk && vk != 0
                                        ? Hotkey.keyLabel(vk)
                                        : Texts.get("hotkey.none"),
                                index,
                                selected,
                                focus);
                    }
                });
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        panel.add(ctrl);
        panel.add(alt);
        panel.add(shift);
        panel.add(key);
        return new Editor(
                panel,
                () -> {
                    Integer vk = (Integer) key.getSelectedItem();
                    String name = vk == null || vk == 0 ? "" : Hotkey.KEYS.get(vk);
                    return s.parse(
                            name.isEmpty()
                                    ? Hotkey.NONE.toString()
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
                    key.setSelectedItem(h.vk());
                });
    }

    /** Lista vazia significa todos, inclusive os que forem conectados depois. */
    private Editor monitors() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        JCheckBox all = new JCheckBox(Texts.get("settingsDialog.all"));
        panel.add(all);
        Map<String, JCheckBox> boxes = new LinkedHashMap<>();
        for (Monitor m : app.controller.monitors()) {
            boxes.put(m.id(), new JCheckBox(m.shortName()));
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
        picks.exitAll = all;
        picks.exitBoxes = boxes;
        picks.exitRefresh = refresh;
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
                                    Texts.get("settingsDialog.noMonitor"));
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

    /**
     * Monitores remotos de chegada (RF-155): uma caixa para cada monitor remoto em uso, refeitas
     * quando eles mudam. Lista vazia significa todos, inclusive os que forem conectados depois.
     */
    private Editor entryScreens() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        JCheckBox all = new JCheckBox(Texts.get("settingsDialog.allScreens"));
        List<JCheckBox> boxes = new ArrayList<>();
        // Escolhidos, inclusive os que não existem agora, que são preservados.
        Set<Integer> chosen = new TreeSet<>();
        Runnable refresh =
                () -> {
                    boxes.forEach(b -> b.setEnabled(!all.isSelected()));
                    layout.repaint();
                };
        Runnable rebuild =
                () -> {
                    int count = layout.current().size();
                    if (count == boxes.size()) {
                        return;
                    }
                    boxes.forEach(panel::remove);
                    boxes.clear();
                    for (int n = 1; n <= count; n++) {
                        int number = n;
                        JCheckBox b = new JCheckBox(Texts.get("layoutEditor.screen", n));
                        b.setSelected(all.isSelected() || chosen.contains(n));
                        b.addActionListener(e -> {
                            if (b.isSelected()) {
                                chosen.add(number);
                            } else {
                                chosen.remove(number);
                            }
                            refresh.run();
                        });
                        boxes.add(b);
                        panel.add(b);
                    }
                    refresh.run();
                    panel.revalidate();
                };
        all.addActionListener(e -> {
            if (!all.isSelected()) {
                // Ao desmarcar Todos, os monitores atuais ficam marcados, como estavam à vista.
                for (int n = 1; n <= boxes.size(); n++) {
                    if (boxes.get(n - 1).isSelected()) {
                        chosen.add(n);
                    }
                }
            }
            refresh.run();
        });
        panel.add(all);
        picks.entryAll = all;
        picks.entryBoxes = boxes;
        picks.entryChosen = chosen;
        picks.entryRefresh = refresh;
        layout.onScreens(rebuild);
        rebuild.run();
        return new Editor(
                panel,
                () -> {
                    if (all.isSelected()) {
                        return List.of();
                    }
                    if (chosen.isEmpty()) {
                        throw new IllegalArgumentException(Texts.get("settingsDialog.noScreen"));
                    }
                    return List.copyOf(chosen);
                },
                v -> {
                    List<?> list = (List<?>) v;
                    all.setSelected(list.isEmpty());
                    chosen.clear();
                    list.forEach(n -> chosen.add((Integer) n));
                    for (int n = 1; n <= boxes.size(); n++) {
                        boxes.get(n - 1).setSelected(list.isEmpty() || chosen.contains(n));
                    }
                    refresh.run();
                });
    }

    /**
     * Estado das caixas dos monitores de saída e de chegada, para o quadro da posição mostrá-lo e
     * trocá-lo pelo clique (RF-24 e RF-155). Antes de as caixas existirem, todos valem.
     */
    private static final class Picks implements LayoutEditor.Choices {
        JCheckBox exitAll;
        Map<String, JCheckBox> exitBoxes;
        Runnable exitRefresh;
        JCheckBox entryAll;
        List<JCheckBox> entryBoxes;
        Set<Integer> entryChosen;
        Runnable entryRefresh;

        @Override
        public boolean exit(String monitorId) {
            if (exitAll == null || exitAll.isSelected()) {
                return true;
            }
            JCheckBox b = exitBoxes.get(monitorId);
            return b != null && b.isSelected();
        }

        @Override
        public boolean entry(int number) {
            return entryAll == null || entryAll.isSelected() || entryChosen.contains(number);
        }

        /** Com Todos marcado, passa à escolha dos monitores atuais, menos o clicado. */
        @Override
        public void toggleExit(String monitorId) {
            JCheckBox b = exitBoxes == null ? null : exitBoxes.get(monitorId);
            if (b == null) {
                return;
            }
            if (exitAll.isSelected()) {
                exitAll.setSelected(false);
                exitBoxes.values().forEach(o -> o.setSelected(true));
            }
            b.setSelected(!b.isSelected());
            exitRefresh.run();
        }

        @Override
        public void toggleEntry(int number) {
            if (entryAll == null || number > entryBoxes.size()) {
                return;
            }
            if (entryAll.isSelected()) {
                entryAll.setSelected(false);
                for (int n = 1; n <= entryBoxes.size(); n++) {
                    entryChosen.add(n);
                }
            }
            if (!entryChosen.remove(number)) {
                entryChosen.add(number);
            }
            for (int n = 1; n <= entryBoxes.size(); n++) {
                entryBoxes.get(n - 1).setSelected(entryChosen.contains(n));
            }
            entryRefresh.run();
        }
    }

    private void sideDragged() {
        editors.get(SettingDefs.SIDE).write().accept(layout.side());
    }

    /** Trechos de portal conforme os valores em edição; vazio enquanto houver algo inválido. */
    @SuppressWarnings("unchecked")
    private PortalEdges previewPortals() {
        Side side = layout.side();
        try {
            return PortalEdges.of(
                    app.controller.monitors(),
                    side,
                    (PortalEdges.Scope) editors.get(SettingDefs.PORTAL_SCOPE).read().get(),
                    (List<String>) editors.get(SettingDefs.MONITORS).read().get(),
                    (Integer) editors.get(SettingDefs.CORNER).read().get());
        } catch (IllegalArgumentException e) {
            return new PortalEdges(side, List.of());
        }
    }

    // ---------------------------------------------------------------- gravação

    private void save() {
        Map<Setting<?>, Object> values = new HashMap<>();
        for (Map.Entry<Setting<?>, Editor> e : editors.entrySet()) {
            try {
                values.put(e.getKey(), e.getValue().read().get());
            } catch (IllegalArgumentException ex) {
                reveal(e.getKey());
                warn(ex.getMessage());
                return;
            }
        }
        SettingsConflicts.Conflict conflict =
                SettingsConflicts.conflicting(values, app.controller.monitors());
        if (conflict != null) {
            reveal(conflict.settings().getFirst());
            warn(conflict.message());
            return;
        }
        ScreenLayout before = app.settings.get(SettingDefs.SCREENS);
        ButtonMode modeBefore = app.settings.get(SettingDefs.BUTTON_MODE);
        Role roleBefore = app.settings.get(SettingDefs.ROLE);
        Language languageBefore = app.settings.get(SettingDefs.LANGUAGE);
        try {
            app.settings.update(values);
        } catch (IOException e) {
            warn(Texts.get("settingsDialog.notSaved", e.getMessage()));
        }
        // O tema automático confere de novo o modo do Windows (RF-157).
        Appearance.apply((Theme) values.get(SettingDefs.THEME));
        ScreenLayout now = (ScreenLayout) values.get(SettingDefs.SCREENS);
        boolean several =
                !automatic
                        && !now.single()
                        && values.get(SettingDefs.ABSOLUTE_REACH) == Reach.PRIMARY;
        if (several && !boxes(before).equals(boxes(now))) {
            JOptionPane.showMessageDialog(
                    dialog,
                    Texts.get("settingsDialog.severalScreens"),
                    Texts.get("settingsDialog.severalScreensTitle"),
                    JOptionPane.INFORMATION_MESSAGE);
        }
        if (several
                && values.get(SettingDefs.BUTTON_MODE) == ButtonMode.ABSOLUTE
                && (modeBefore != ButtonMode.ABSOLUTE || before.single())) {
            warn(Texts.get("settingsDialog.absoluteButtons"));
        }
        dialog.dispose();
        // Papel e idioma valem ao reabrir (RF-110 e RF-149).
        String reopen =
                values.get(SettingDefs.ROLE) != roleBefore
                        ? Texts.get(
                                "settingsDialog.reopenRole",
                                ((Role) values.get(SettingDefs.ROLE))
                                        .label()
                                        .toLowerCase(Texts.locale()))
                        : values.get(SettingDefs.LANGUAGE) != languageBefore
                                ? Texts.get("settingsDialog.reopenLanguage")
                                : null;
        if (reopen != null
                && JOptionPane.showConfirmDialog(
                                dialog.getOwner(),
                                reopen,
                                Texts.get("settingsDialog.title"),
                                JOptionPane.YES_NO_OPTION)
                        == JOptionPane.YES_OPTION) {
            Main.restart();
        }
    }

    private static List<?> boxes(ScreenLayout l) {
        return l.screens().stream().map(Screen::box).toList();
    }

    private void warn(String text) {
        JOptionPane.showMessageDialog(
                dialog, text, Texts.get("settingsDialog.title"), JOptionPane.WARNING_MESSAGE);
    }
}
