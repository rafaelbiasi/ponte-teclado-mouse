package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.Main;
import br.com.rafaelbiasi.kvm.channel.Endpoint;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.util.function.BiConsumer;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/**
 * Pergunta ao usuário se o código do pareamento é o mesmo nos dois computadores (RF-142). Cada
 * código é perguntado uma vez; fechar a pergunta conta como recusa.
 */
final class PairingPrompt {
    /** Verdadeiro na janela do computador remoto: o outro é o computador local. */
    private final boolean otherIsLocal;

    private String asked;

    PairingPrompt(boolean otherIsLocal) {
        this.otherIsLocal = otherIsLocal;
    }

    /** Chamado pela atualização periódica da janela, na EDT. */
    void check(JFrame frame, Endpoint.PairingRequest r, BiConsumer<String, Boolean> answer) {
        if (r == null || r.confirmedHere() || r.code().equals(asked)) {
            return;
        }
        asked = r.code();
        // Fora da atualização: a pergunta espera o usuário.
        SwingUtilities.invokeLater(() -> {
            String side = otherIsLocal ? "local" : "remote";
            String text =
                    Texts.get("pairingPrompt.question." + side, r.code())
                            + (r.replacing()
                                    ? "\n\n" + Texts.get("pairingPrompt.replacing." + side)
                                    : "");
            Object[] options = {
                Texts.get("pairingPrompt.same"), Texts.get("pairingPrompt.different")
            };
            int choice =
                    JOptionPane.showOptionDialog(
                            frame.isShowing() ? frame : null,
                            text,
                            Texts.get("pairingPrompt.title", Main.title()),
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
