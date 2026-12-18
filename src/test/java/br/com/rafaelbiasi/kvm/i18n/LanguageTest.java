package br.com.rafaelbiasi.kvm.i18n;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.config.SettingDefs;
import java.util.Locale;
import org.junit.jupiter.api.Test;

class LanguageTest {
    @Test
    void theSystemLanguageChoosesTheClosestTranslation() { // RF-149
        assertEquals(Language.PT_BR, Language.of(Locale.of("pt", "BR")));
        assertEquals(Language.PT_BR, Language.of(Locale.of("pt", "PT")));
        assertEquals(Language.ES_MX, Language.of(Locale.of("es", "MX")));
        assertEquals(Language.ES_MX, Language.of(Locale.of("es", "ES")));
        assertEquals(Language.EN_US, Language.of(Locale.of("en", "GB")));
        assertEquals(Language.EN_US, Language.of(Locale.of("fr", "FR")));
    }

    @Test
    void byDefaultTheApplicationFollowsTheSystem() { // RF-149
        assertEquals(Language.SYSTEM, SettingDefs.LANGUAGE.defaultValue);
        assertNotEquals(Language.SYSTEM, Language.SYSTEM.resolve());
        assertEquals(Language.ES_MX, Language.ES_MX.resolve());
    }

    @Test
    void eachLanguageIsNamedInItself() { // RF-149
        assertEquals("English (US)", Language.EN_US.label());
        assertEquals("Español (México)", Language.ES_MX.label());
        assertEquals("Português (Brasil)", Language.PT_BR.label());
        assertEquals(Locale.of("es", "MX"), Language.ES_MX.locale());
    }

    @Test
    void theStoredValueIsTheConstantName() { // RF-149
        assertEquals(Language.EN_US, SettingDefs.LANGUAGE.parse("EN_US"));
        assertEquals("SYSTEM", SettingDefs.LANGUAGE.format(Language.SYSTEM));
    }
}
