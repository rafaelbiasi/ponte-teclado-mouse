package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.Main;
import java.awt.Component;
import java.nio.file.Path;
import javax.swing.JOptionPane;

/** Confirmação de apagar os dados da aplicação e encerrar, nos dois papéis (RF-148). */
final class EraseConfirmation {
    private EraseConfirmation() {}

    static boolean ask(Component parent, Path directory) {
        String[] options = {"Apagar e encerrar", "Cancelar"};
        return JOptionPane.showOptionDialog(
                        parent,
                        text(directory),
                        Main.TITLE,
                        JOptionPane.YES_NO_OPTION,
                        JOptionPane.WARNING_MESSAGE,
                        null,
                        options,
                        options[1])
                == 0;
    }

    static String text(Path directory) {
        return "Apagar tudo o que a aplicação gravou neste computador e encerrar?\n\n"
                + "Serão apagados as configurações, a identidade do canal, o pareamento com o outro\n"
                + "computador e o registro em arquivo, com a pasta\n"
                + directory
                + "\n(se nela houver outros arquivos, eles e a pasta são mantidos),\n"
                + "além do início com o Windows.\n\n"
                + "Ao abrir de novo, a aplicação começa como na primeira vez, e o pareamento\n"
                + "precisa ser refeito. O arquivo da aplicação (.jar) não é apagado.";
    }
}
