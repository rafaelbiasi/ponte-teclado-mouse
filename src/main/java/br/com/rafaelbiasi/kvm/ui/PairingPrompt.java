package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.Main;
import br.com.rafaelbiasi.kvm.channel.Endpoint;
import java.util.function.BiConsumer;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/**
 * Pergunta ao usuário se o código do pareamento é o mesmo nos dois computadores (RF-142). Cada
 * código é perguntado uma vez; fechar a pergunta conta como recusa.
 */
final class PairingPrompt {
    private final String other;
    private String asked;

    /** {@code other}: o outro computador, como "computador remoto". */
    PairingPrompt(String other) {
        this.other = other;
    }

    /** Chamado pela atualização periódica da janela, na EDT. */
    void check(JFrame frame, Endpoint.PairingRequest r, BiConsumer<String, Boolean> answer) {
        if (r == null || r.confirmedHere() || r.code().equals(asked)) {
            return;
        }
        asked = r.code();
        // Fora da atualização: a pergunta espera o usuário.
        SwingUtilities.invokeLater(() -> {
            String text =
                    "O programa do "
                            + other
                            + " quer se conectar pelo canal cifrado.\n\n"
                            + "Código: "
                            + r.code()
                            + "\n\n"
                            + "O mesmo código aparece no "
                            + other
                            + "? Confirme só se for igual nos dois."
                            + (r.replacing()
                                    ? "\n\nAtenção: este computador já estava pareado com outra "
                                            + "identidade. Confirme só se você reinstalou ou trocou "
                                            + "o programa do "
                                            + other
                                            + " ou apagou a pasta de configurações dele."
                                    : "");
            Object[] options = {"O código é igual", "É diferente"};
            int choice =
                    JOptionPane.showOptionDialog(
                            frame.isShowing() ? frame : null,
                            text,
                            Main.TITLE + ": pareamento",
                            JOptionPane.YES_NO_OPTION,
                            r.replacing()
                                    ? JOptionPane.WARNING_MESSAGE
                                    : JOptionPane.QUESTION_MESSAGE,
                            null,
                            options,
                            options[1]);
            answer.accept(r.code(), choice == 0);
        });
    }
}
