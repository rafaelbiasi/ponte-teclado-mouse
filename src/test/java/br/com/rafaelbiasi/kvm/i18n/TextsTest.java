package br.com.rafaelbiasi.kvm.i18n;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.adapter.LocalChannel;
import br.com.rafaelbiasi.kvm.config.Extra;
import br.com.rafaelbiasi.kvm.config.JiggleTiming;
import br.com.rafaelbiasi.kvm.config.MediaTarget;
import br.com.rafaelbiasi.kvm.config.Notify;
import br.com.rafaelbiasi.kvm.config.OnClose;
import br.com.rafaelbiasi.kvm.config.OnMinimize;
import br.com.rafaelbiasi.kvm.config.PointerSpeed;
import br.com.rafaelbiasi.kvm.config.Reach;
import br.com.rafaelbiasi.kvm.config.Role;
import br.com.rafaelbiasi.kvm.config.Setting;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Theme;
import br.com.rafaelbiasi.kvm.config.WheelDirection;
import br.com.rafaelbiasi.kvm.core.ButtonMode;
import br.com.rafaelbiasi.kvm.core.ControlState;
import br.com.rafaelbiasi.kvm.core.JigglePattern;
import br.com.rafaelbiasi.kvm.core.MotionMode;
import br.com.rafaelbiasi.kvm.core.PortalEdges;
import br.com.rafaelbiasi.kvm.core.Side;
import br.com.rafaelbiasi.kvm.remote.RemoteAgent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class TextsTest {
    private static final List<Language> LANGUAGES =
            List.of(Language.PT_BR, Language.EN_US, Language.ES_MX);

    private static final Pattern FORMAT =
            Pattern.compile("%(\\d+\\$)?[-#+ 0,(]*\\d*(\\.\\d+)?[a-zA-Z%]");
    private static final Pattern LITERAL =
            Pattern.compile("\"([a-z][A-Za-z0-9]*(\\.[A-Za-z0-9]+)+)\"");

    @AfterEach
    void backToPortuguese() {
        Texts.use(Language.PT_BR);
    }

    @Test
    void everyLanguageHasTheSameKeys() { // RF-149
        Set<String> reference = new TreeSet<>(Texts.all(Language.PT_BR).keySet());
        for (Language l : LANGUAGES) {
            Set<String> keys = new TreeSet<>(Texts.all(l).keySet());
            Set<String> missing = new TreeSet<>(reference);
            missing.removeAll(keys);
            Set<String> extra = new TreeSet<>(keys);
            extra.removeAll(reference);
            assertEquals(Set.of(), missing, "faltam em " + l);
            assertEquals(Set.of(), extra, "sobram em " + l);
        }
    }

    @Test
    void translationsKeepTheFormatSpecifiers() { // RF-149
        Map<String, String> reference = Texts.all(Language.PT_BR);
        List<String> problems = new ArrayList<>();
        for (Language l : LANGUAGES) {
            Map<String, String> texts = Texts.all(l);
            reference.forEach((key, text) -> {
                if (!specifiers(text).equals(specifiers(texts.getOrDefault(key, "")))) {
                    problems.add(l + " " + key);
                }
            });
        }
        assertEquals(List.of(), problems);
    }

    @Test
    void everyKeyWrittenInTheCodeExists() throws IOException { // RF-149
        Set<String> prefixes =
                Texts.all(Language.PT_BR).keySet().stream()
                        .map(k -> k.substring(0, k.indexOf('.')))
                        .filter(p -> Character.isLowerCase(p.charAt(0)))
                        .collect(Collectors.toSet());
        Set<String> settingKeys =
                Stream.concat(
                                SettingDefs.ALL.stream(),
                                Stream.of(SettingDefs.ADAPTER_SEEN, SettingDefs.SHOW_ADVANCED))
                        .map(s -> s.key)
                        .collect(Collectors.toSet());
        Set<String> missing = new TreeSet<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                Matcher m = LITERAL.matcher(Files.readString(file));
                while (m.find()) {
                    String key = m.group(1);
                    String prefix = key.substring(0, key.indexOf('.'));
                    if (prefixes.contains(prefix)
                            && !settingKeys.contains(key)
                            && !Texts.has(key)) {
                        missing.add(file.getFileName() + ": " + key);
                    }
                }
            }
        }
        assertEquals(Set.of(), missing);
    }

    @Test
    void everySettingHasLabelAndGroupInEveryLanguage() { // RF-149
        for (Language l : LANGUAGES) {
            Map<String, String> texts = Texts.all(l);
            for (Setting<?> s : SettingDefs.ALL) {
                assertTrue(texts.containsKey("setting." + s.key), l + " " + s.key);
            }
            Texts.use(l);
            for (Setting<?> s : SettingDefs.ALL) {
                assertTrue(texts.containsValue(s.group()), l + " grupo de " + s.key);
            }
        }
    }

    @Test
    void everySettingHasHelpInEveryLanguage() { // RF-85, RF-149
        for (Language l : LANGUAGES) {
            Map<String, String> texts = Texts.all(l);
            for (Setting<?> s : SettingDefs.ALL) {
                String help = texts.get("setting." + s.key + ".help");
                assertTrue(help != null && !help.isBlank(), l + " " + s.key);
            }
        }
    }

    @Test
    void everyOptionHasAText() { // RF-149
        List<Class<? extends Enum<?>>> types =
                List.of(
                        OnMinimize.class,
                        OnClose.class,
                        Notify.class,
                        Extra.class,
                        WheelDirection.class,
                        MediaTarget.class,
                        Reach.class,
                        Role.class,
                        PointerSpeed.class,
                        JiggleTiming.class,
                        JigglePattern.class,
                        Side.class,
                        MotionMode.class,
                        ButtonMode.class,
                        ControlState.class,
                        PortalEdges.Scope.class,
                        LocalChannel.Status.class,
                        RemoteAgent.State.class,
                        Theme.class);
        for (Class<? extends Enum<?>> type : types) {
            assertTrue(Labeled.class.isAssignableFrom(type), type.getName());
            for (Enum<?> e : type.getEnumConstants()) {
                if (e == Language.SYSTEM) {
                    continue;
                }
                for (Language l : LANGUAGES) {
                    assertTrue(Texts.all(l).containsKey(Texts.key(e)), l + " " + Texts.key(e));
                }
            }
        }
        assertTrue(Texts.has(Texts.key(Language.SYSTEM)));
    }

    @Test
    void theChosenLanguageIsUsedAndAMissingKeyComesBackAsItself() { // RF-149
        Texts.use(Language.EN_US);
        assertEquals(Language.EN_US, Texts.language());
        assertEquals("Keyboard and Mouse Bridge", Texts.get("app.title"));
        assertEquals("Left", Side.LEFT.label());
        Texts.use(Language.ES_MX);
        assertEquals("Puente de Teclado y Mouse", Texts.get("app.title"));
        assertEquals("Izquierda", Side.LEFT.label());
        Texts.use(Language.PT_BR);
        assertEquals("Esquerda", Side.LEFT.label());
        assertEquals("sem.chave", Texts.get("sem.chave"));
    }

    @Test
    void settingsMessagesFollowTheLanguage() { // RF-149
        Texts.use(Language.EN_US);
        assertEquals("Language (applies on reopening)", SettingDefs.LANGUAGE.label());
        assertEquals("Application", SettingDefs.LANGUAGE.group());
        assertEquals("Automatic (system language)", SettingDefs.LANGUAGE.display(Language.SYSTEM));
        assertEquals("On", SettingDefs.CONNECT_ON_START.display(true));
    }

    private static List<String> specifiers(String text) {
        List<String> found = new ArrayList<>();
        Matcher m = FORMAT.matcher(text);
        while (m.find()) {
            found.add(m.group());
        }
        return found;
    }
}
