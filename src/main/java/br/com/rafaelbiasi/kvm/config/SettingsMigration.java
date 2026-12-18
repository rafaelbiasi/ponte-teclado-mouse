package br.com.rafaelbiasi.kvm.config;

import java.util.Properties;

/** Leva o arquivo de configurações de versões anteriores para o formato atual. */
final class SettingsMigration {
    private SettingsMigration() {}

    static void migrate(Properties p) {
        migrateClipboard(p);
        // O atalho de alternar o controle deu lugar ao de travar o ponteiro, com a mesma
        // combinação (RF-166).
        String toggle = p.getProperty("atalho.alternar");
        if (toggle != null && p.getProperty(SettingDefs.HOTKEY_LOCK.key) == null) {
            p.setProperty(SettingDefs.HOTKEY_LOCK.key, toggle);
        }
        // O limite de copiar e colar passa a valer também para os arquivos, com outro padrão
        // (RF-159): só um valor escolhido pelo usuário é mantido.
        String confirm = p.getProperty("area.transferencia.confirmar");
        if (confirm != null
                && !confirm.equals("64")
                && p.getProperty(SettingDefs.TRANSFER_CONFIRM.key) == null) {
            p.setProperty(SettingDefs.TRANSFER_CONFIRM.key, confirm);
        }
    }

    /**
     * Antes, uma só escolha de copiar e colar valia nos dois computadores; ela passa aos dois
     * sentidos (RF-134).
     */
    private static void migrateClipboard(Properties p) {
        String old = p.getProperty("area.transferencia");
        if (old == null
                || p.getProperty(SettingDefs.CLIPBOARD_TO_REMOTE.key) != null
                || p.getProperty(SettingDefs.CLIPBOARD_FROM_REMOTE.key) != null) {
            return;
        }
        p.setProperty(
                SettingDefs.CLIPBOARD_TO_REMOTE.key,
                String.valueOf(old.equals("BOTH") || old.equals("SEND")));
        p.setProperty(
                SettingDefs.CLIPBOARD_FROM_REMOTE.key,
                String.valueOf(old.equals("BOTH") || old.equals("RECEIVE")));
    }
}
