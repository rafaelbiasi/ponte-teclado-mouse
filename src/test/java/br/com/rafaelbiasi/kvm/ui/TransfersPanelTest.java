package br.com.rafaelbiasi.kvm.ui;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.i18n.Language;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.awt.FontMetrics;
import java.util.List;
import javax.swing.JLabel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Área Transferências: as situações de sempre cabem inteiras, em todos os idiomas (RF-163). */
class TransfersPanelTest {
    @AfterEach
    void restore() {
        Texts.use(Language.PT_BR);
    }

    @Test
    void steadyStatusTextsFitWithoutBeingCutInEveryLanguage() {
        for (Language l : List.of(Language.PT_BR, Language.EN_US, Language.ES_MX)) {
            Texts.use(l);
            JLabel label = new JLabel();
            int width = TransfersPanel.statusSize(label).width;
            FontMetrics m = label.getFontMetrics(label.getFont());
            for (String key : TransfersPanel.STEADY) {
                String text = Texts.get(key);
                assertTrue(m.stringWidth(text) < width, l + ": " + text);
            }
        }
    }

    @Test
    void progressAndLongMessagesDoNotWidenTheWindow() {
        Texts.use(Language.PT_BR);
        JLabel label = new JLabel();
        int width = TransfersPanel.statusSize(label).width;
        String waiting =
                Texts.get(
                        "clipboard.waiting",
                        "1,2 MB",
                        "cerca de 3 min com o mouse em uso, e mais com o mouse parado");
        assertTrue(label.getFontMetrics(label.getFont()).stringWidth(waiting) > width, waiting);
    }
}
