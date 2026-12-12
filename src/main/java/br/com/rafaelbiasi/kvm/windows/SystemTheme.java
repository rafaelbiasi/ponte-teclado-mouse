package br.com.rafaelbiasi.kvm.windows;

import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;
import java.awt.Toolkit;

/** Aparência escolhida no Windows, para o tema automático (RF-157). */
public final class SystemTheme {
    private static final String PERSONALIZE =
            "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize";

    private SystemTheme() {}

    /** Verdadeiro se o Windows usa o modo escuro nos aplicativos. Na dúvida, o claro. */
    public static boolean dark() {
        try {
            return Advapi32Util.registryValueExists(
                            WinReg.HKEY_CURRENT_USER, PERSONALIZE, "AppsUseLightTheme")
                    && Advapi32Util.registryGetIntValue(
                                    WinReg.HKEY_CURRENT_USER, PERSONALIZE, "AppsUseLightTheme")
                            == 0;
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    /** Verdadeiro com o alto contraste do Windows ligado. */
    public static boolean highContrast() {
        return Boolean.TRUE.equals(
                Toolkit.getDefaultToolkit().getDesktopProperty("win.highContrast.on"));
    }
}
