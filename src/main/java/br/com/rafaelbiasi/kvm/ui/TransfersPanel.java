package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.Main;
import br.com.rafaelbiasi.kvm.channel.Throughput;
import br.com.rafaelbiasi.kvm.clipboard.ClipboardSync;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.files.FileTransfer;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.FontMetrics;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutionException;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingWorker;

/**
 * Copiar e colar e arquivos, cada um com a sua situação, barra de progresso e cancelamento
 * (RF-163). Acima do limite, o envio só começa depois de o usuário confirmar o aviso de que será
 * lento (RF-159). No papel de computador remoto, mostra também a pasta dos arquivos recebidos, que
 * é dele (RF-160).
 */
final class TransfersPanel {
    /**
     * Situações que ficam na tela enquanto nada é enviado: cabem inteiras, e a janela se alarga
     * para elas. As outras, como o progresso e os erros, não alargam a janela; o texto completo
     * fica na dica.
     */
    static final List<String> STEADY =
            List.of(
                    "clipboard.offHere",
                    "clipboard.offThere",
                    "clipboard.offOnLocal",
                    "clipboard.noProgram",
                    "clipboard.waitingPeer",
                    "clipboard.both",
                    "clipboard.sendOnly",
                    "clipboard.receiveOnly",
                    "files.offHere",
                    "files.offOnLocal",
                    "files.noProgram",
                    "files.waitingPeer",
                    "files.both",
                    "files.sendOnly",
                    "files.receiveOnly");

    private final Component owner;
    private final ClipboardSync clipboard;
    private final FileTransfer files;
    private final JPanel panel = Appearance.clear(new GridBagLayout());

    private final JLabel copyText = new JLabel();
    private final JProgressBar copyBar = bar();
    private final JButton sendCopy = new JButton(Texts.get("mainWindow.sendCopy"));
    private final JButton cancelCopy = new JButton(Texts.get("mainWindow.cancelCopy"));

    private final JLabel fileText = new JLabel();
    private final JProgressBar fileBar = bar();
    private final JButton sendFile = new JButton(Texts.get("transfers.sendFile"));
    private final JButton cancelFile = new JButton(Texts.get("transfers.cancelFile"));

    /** Nome do arquivo sendo conferido antes do envio, ou nulo. */
    private String preparing;

    private File lastFolder;

    /** {@code own}: as configurações deste computador, para mostrar a pasta dele; ou nulo. */
    TransfersPanel(Component owner, ClipboardSync clipboard, FileTransfer files, Settings own) {
        this.owner = owner;
        this.clipboard = clipboard;
        this.files = files;
        sendCopy.addActionListener(e -> confirmCopy());
        cancelCopy.addActionListener(e -> clipboard.cancel());
        sendFile.addActionListener(e -> chooseFile());
        cancelFile.addActionListener(e -> files.cancel());
        row(0, Texts.get("mainWindow.clipboard"), copyText, copyBar, sendCopy, cancelCopy);
        row(1, Texts.get("transfers.files"), fileText, fileBar, sendFile, cancelFile);
        if (own != null) {
            folder(own);
        }
    }

    JComponent component() {
        return panel;
    }

    private static JProgressBar bar() {
        JProgressBar b = new JProgressBar(0, 100);
        b.setPreferredSize(new Dimension(140, b.getPreferredSize().height));
        return b;
    }

    /** Largura das situações de {@link #STEADY} no idioma em uso; as mais longas não alargam. */
    static Dimension statusSize(JLabel text) {
        FontMetrics m = text.getFontMetrics(text.getFont());
        int width = 0;
        for (String key : STEADY) {
            width = Math.max(width, m.stringWidth(Texts.get(key)));
        }
        Insets in = text.getInsets();
        return new Dimension(width + in.left + in.right + 4, m.getHeight() + 4);
    }

    private void row(int y, String title, JLabel text, JProgressBar bar, JButton... buttons) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = y;
        c.insets = new Insets(2, 0, 2, 10);
        c.anchor = GridBagConstraints.WEST;
        panel.add(Appearance.muted(title), c);
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        text.setPreferredSize(statusSize(text));
        panel.add(text, c);
        c.weightx = 0;
        c.fill = GridBagConstraints.NONE;
        panel.add(bar, c);
        JPanel actions = Appearance.clear(new FlowLayout(FlowLayout.LEFT, 6, 0));
        for (JButton b : buttons) {
            actions.add(b);
        }
        c.insets = new Insets(2, 0, 2, 0);
        panel.add(actions, c);
    }

    /**
     * A pasta dos arquivos recebidos, gravada na hora. Os sentidos são escolhidos no computador
     * local (RF-158); a pasta é de cada computador (RF-160).
     */
    private void folder(Settings own) {
        JPanel p = Appearance.clear(new FlowLayout(FlowLayout.LEFT, 6, 0));
        p.add(Appearance.muted(Texts.get("transfers.folder")));
        FolderField folder = new FolderField();
        folder.text(own.get(SettingDefs.FILES_FOLDER));
        folder.onChosen(() -> {
            try {
                own.set(SettingDefs.FILES_FOLDER, SettingDefs.FILES_FOLDER.parse(folder.text()));
            } catch (IllegalArgumentException | IOException e) {
                JOptionPane.showMessageDialog(
                        owner, e.getMessage(), Main.title(), JOptionPane.WARNING_MESSAGE);
                folder.text(own.get(SettingDefs.FILES_FOLDER));
            }
        });
        p.add(folder);
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 2;
        c.gridx = 0;
        c.gridwidth = 4;
        c.anchor = GridBagConstraints.WEST;
        c.insets = new Insets(4, 0, 0, 0);
        panel.add(p, c);
    }

    // ---------------------------------------------------------------- ações

    /** O texto copiado acima do limite só vai depois de o usuário confirmar o aviso (RF-159). */
    private void confirmCopy() {
        ClipboardSync.Status s = clipboard.status();
        if (s.waiting() != null && confirm(s.waiting())) {
            clipboard.sendWaiting();
        }
    }

    private void chooseFile() {
        JFileChooser chooser = new JFileChooser(lastFolder);
        chooser.setDialogTitle(Texts.get("transfers.chooseFile"));
        chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
        if (chooser.showOpenDialog(owner) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File chosen = chooser.getSelectedFile();
        lastFolder = chosen.getParentFile();
        preparing = chosen.getName();
        // A leitura do arquivo inteiro, para conferir e estimar, fica fora da interface.
        new SwingWorker<FileTransfer.Prepared, Void>() {
            @Override
            protected FileTransfer.Prepared doInBackground() throws IOException {
                return FileTransfer.prepare(chosen.toPath());
            }

            @Override
            protected void done() {
                preparing = null;
                FileTransfer.Prepared p;
                try {
                    p = get();
                } catch (InterruptedException | ExecutionException e) {
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    JOptionPane.showMessageDialog(
                            owner,
                            Texts.get(
                                    "transfers.notPrepared", chosen.getName(), cause.getMessage()),
                            Main.title(),
                            JOptionPane.WARNING_MESSAGE);
                    return;
                }
                String what =
                        Texts.get("transfers.fileDetails", p.name(), Throughput.size(p.size()));
                if (!files.needsConfirmation(p) || confirm(what + "\n" + p.estimate())) {
                    files.send(p);
                }
            }
        }.execute();
    }

    /** Aviso de que o envio será lento, com tamanho e tempo estimado, e a confirmação (RF-159). */
    private boolean confirm(String details) {
        return JOptionPane.showConfirmDialog(
                        owner,
                        Texts.get("transfers.confirm", details, Throughput.slowWarning()),
                        Main.title(),
                        JOptionPane.YES_NO_OPTION,
                        JOptionPane.WARNING_MESSAGE)
                == JOptionPane.YES_OPTION;
    }

    // ---------------------------------------------------------------- situação

    void refresh() {
        ClipboardSync.Status copy = clipboard.status();
        show(copyText, copy.text());
        progress(copyBar, copy.percent());
        sendCopy.setVisible(copy.canSend());
        cancelCopy.setEnabled(copy.canCancel());

        FileTransfer.Status file = files.status();
        show(
                fileText,
                preparing != null ? Texts.get("transfers.preparing", preparing) : file.text());
        progress(fileBar, file.percent());
        sendFile.setEnabled(file.canSend() && preparing == null);
        cancelFile.setEnabled(file.canCancel());
    }

    private static void show(JLabel label, String text) {
        if (!text.equals(label.getText())) {
            label.setText(text);
            label.setToolTipText(text);
        }
    }

    private static void progress(JProgressBar bar, int percent) {
        bar.setValue(Math.max(0, percent));
        bar.setStringPainted(percent >= 0);
        bar.setEnabled(percent >= 0);
    }
}
