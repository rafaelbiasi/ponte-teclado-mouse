package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Settings;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Num, Caps e Scroll Lock iguais nos dois computadores (RF-107). Usada pela thread de captura.
 *
 * <p>Na ida, o computador remoto recebe os toques que deixam as travas dele iguais às do computador
 * local. Durante o controle dele, o computador local repete só as <em>mudanças</em> informadas,
 * para não desfazer o que o computador remoto ainda não confirmou.
 */
final class LockSync {
    /** Logo após um envio, o computador remoto pode ainda não ter informado o resultado. */
    private static final long CONFIRM_NANOS = 500_000_000L;

    private final LocalDesktop desktop;
    private final Settings settings;

    private int seen;
    private int sent;
    private long sentTime;

    LockSync(LocalDesktop desktop, Settings settings) {
        this.desktop = desktop;
        this.settings = settings;
    }

    /** Toques que deixam as travas do computador remoto iguais às do computador local. */
    List<Report> match(@Nullable RemoteSink sink) {
        seen = sink == null ? 0 : sink.leds();
        if (sink == null || !settings.get(SettingDefs.SYNC_LOCKS)) {
            return List.of();
        }
        long now = desktop.nanoTime();
        boolean recent = sentTime != 0 && now - sentTime < CONFIRM_NANOS;
        int wanted = desktop.locks();
        int different = wanted ^ (recent ? sent : seen);
        List<Report> out = new ArrayList<>();
        for (int i = 0; i < KeyMap.LOCKS.length; i++) {
            if ((different >> i & 1) != 0) {
                out.add(new Report.Keyboard(0, List.of(KeyMap.LOCKS[i])));
                out.add(Report.Keyboard.NEUTRAL);
            }
        }
        if (different != 0) {
            sent = wanted;
            sentTime = now;
        }
        return out;
    }

    /**
     * Repete no computador local as mudanças ocorridas no computador remoto durante o controle
     * dele. Só as mudanças contam: uma trava que o computador remoto não aceita não altera a do
     * computador local.
     */
    void follow(@Nullable RemoteSink sink) {
        if (sink == null) {
            return;
        }
        int now = sink.leds();
        int changed = now ^ seen;
        seen = now;
        if (changed != 0 && settings.get(SettingDefs.SYNC_LOCKS)) {
            int different = changed & (now ^ desktop.locks());
            if (different != 0) {
                desktop.toggleLocks(different);
                sentTime = 0;
            }
        }
    }
}
