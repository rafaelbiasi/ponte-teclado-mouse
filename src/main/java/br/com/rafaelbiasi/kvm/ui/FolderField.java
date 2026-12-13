package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.files.FileTransfer;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import com.formdev.flatlaf.FlatClientProperties;
import java.awt.BorderLayout;
import java.io.File;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JPanel;
import javax.swing.JTextField;

/**
 * Pasta dos arquivos recebidos (RF-160): o caminho, que pode ser digitado, e o botão que abre a
 * escolha de pasta. Vazio significa a pasta padrão, mostrada no campo.
 */
final class FolderField extends JPanel {
    private final JTextField field = new JTextField(24);
    private Runnable chosen = () -> {};

    FolderField() {
        super(new BorderLayout(6, 0));
        setOpaque(false);
        field.putClientProperty(
                FlatClientProperties.PLACEHOLDER_TEXT, FileTransfer.defaultFolder().toString());
        JButton choose = new JButton(Texts.get("folderField.choose"));
        choose.addActionListener(e -> choose());
        add(field, BorderLayout.CENTER);
        add(choose, BorderLayout.EAST);
    }

    private void choose() {
        String current = field.getText().strip();
        JFileChooser chooser =
                new JFileChooser(
                        current.isEmpty()
                                ? FileTransfer.defaultFolder().toFile()
                                : new File(current));
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setDialogTitle(Texts.get("folderField.title"));
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            field.setText(chooser.getSelectedFile().getAbsolutePath());
            chosen.run();
        }
    }

    String text() {
        return field.getText().strip();
    }

    void text(String value) {
        field.setText(value);
    }

    /** Chamado depois de uma escolha pela janela de pastas ou de Enter no campo. */
    void onChosen(Runnable r) {
        chosen = r;
        field.addActionListener(e -> r.run());
    }
}
