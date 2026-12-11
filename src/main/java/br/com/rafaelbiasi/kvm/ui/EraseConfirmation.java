package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.Main;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.awt.Component;
import java.nio.file.Path;
import javax.swing.JOptionPane;

/** Confirmação de apagar os dados da aplicação e encerrar, nos dois papéis (RF-148). */
final class EraseConfirmation {
    private EraseConfirmation() {}

    static boolean ask(Component parent, Path directory) {
        String[] options = {Texts.get("erase.confirm"), Texts.get("settingsDialog.cancel")};
        return JOptionPane.showOptionDialog(
                        parent,
                        text(directory),
                        Main.title(),
                        JOptionPane.YES_NO_OPTION,
                        JOptionPane.WARNING_MESSAGE,
                        null,
                        options,
                        options[1])
                == 0;
    }

    static String text(Path directory) {
        return Texts.get("erase.text", directory);
    }
}
