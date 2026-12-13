package br.com.rafaelbiasi.kvm.config;

import br.com.rafaelbiasi.kvm.core.Hotkey;
import br.com.rafaelbiasi.kvm.i18n.Labeled;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.text.DecimalFormatSymbols;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * Definição de uma configuração: padrão, limites e conversão de e para texto. Os textos vêm da
 * chave {@code setting.<chave>}, no idioma em uso (RF-149).
 */
public final class Setting<T> {
    public enum Kind {
        TEXT,
        TOGGLE,
        CHOICE,
        HOTKEY,
        SCREENS,
        MONITORS,
        ENTRY_SCREENS,
        PORT,
        PORT_LIST,
        BAUD,
        COLOR,
        FOLDER,
        /** Caminho do movimento automático personalizado (RF-167). */
        PATH
    }

    public final String key;
    public final T defaultValue;
    public final Kind kind;

    /** Opções, para {@link Kind#CHOICE}. */
    public final List<T> choices;

    /**
     * Opção que dificilmente muda: a janela de configurações só a mostra com as opções avançadas à
     * vista (RF-164).
     */
    public final boolean advanced;

    /** Aba: o nome do texto {@code group.<nome>}. */
    private final String group;

    private final Supplier<String> limits;
    private final Function<String, T> parser;
    private final Function<T, String> formatter;

    /** {@code limits} nulo: os limites são o texto {@code setting.<chave>.limits}. */
    Setting(
            String key,
            String group,
            @Nullable Supplier<String> limits,
            T defaultValue,
            Kind kind,
            List<T> choices,
            Function<String, T> parser,
            Function<T, String> formatter) {
        this(key, group, limits, defaultValue, kind, choices, parser, formatter, false);
    }

    private Setting(
            String key,
            String group,
            @Nullable Supplier<String> limits,
            T defaultValue,
            Kind kind,
            List<T> choices,
            Function<String, T> parser,
            Function<T, String> formatter,
            boolean advanced) {
        this.key = key;
        this.advanced = advanced;
        this.group = group;
        this.limits = limits != null ? limits : () -> Texts.get("setting." + key + ".limits");
        this.defaultValue = defaultValue;
        this.kind = kind;
        this.choices = choices;
        this.parser = parser;
        this.formatter = formatter;
    }

    /** A mesma configuração, marcada como avançada (RF-164). */
    Setting<T> advanced() {
        return new Setting<>(
                key, group, limits, defaultValue, kind, choices, parser, formatter, true);
    }

    public String label() {
        return Texts.get("setting." + key);
    }

    /** Nome da aba. */
    public String group() {
        return Texts.get("group." + group);
    }

    public String limits() {
        return limits.get();
    }

    /** Ajuda sobre o item, do texto {@code setting.<chave>.help} (RF-85). */
    public String help() {
        return Texts.get("setting." + key + ".help");
    }

    /** Lança {@link IllegalArgumentException} com a explicação se o valor for inválido. */
    public T parse(String text) {
        return parser.apply(text.trim());
    }

    public String format(T value) {
        return formatter.apply(value);
    }

    @SuppressWarnings("unchecked")
    public String formatObject(Object value) {
        return formatter.apply((T) value);
    }

    /** Texto do valor para a interface. */
    public String display(Object value) {
        return switch (value) {
            case Boolean b -> Texts.get(b ? "setting.on" : "setting.off");
            case Labeled l -> l.label();
            case Hotkey h -> h.label();
            default -> formatObject(value).replace(';', ' ');
        };
    }

    static Setting<Boolean> toggle(String key, String group, boolean def) {
        return new Setting<>(
                key,
                group,
                () -> Texts.get("setting.toggle.limits"),
                def,
                Kind.TOGGLE,
                List.of(),
                s ->
                        switch (s) {
                            case "true" -> true;
                            case "false" -> false;
                            default ->
                                    throw new IllegalArgumentException(
                                            Texts.get("setting.toggle.invalid", label(key)));
                        },
                String::valueOf);
    }

    /** {@code unit}: o nome do texto {@code unit.<nome>}, ou vazio. */
    static Setting<Integer> integer(
            String key, String group, String unit, int def, int min, int max) {
        Supplier<String> limits = () -> range(String.valueOf(min), String.valueOf(max), unit);
        return new Setting<>(
                key,
                group,
                limits,
                def,
                Kind.TEXT,
                List.of(),
                s -> {
                    try {
                        int v = Integer.parseInt(s);
                        if (v >= min && v <= max) {
                            return v;
                        }
                    } catch (NumberFormatException e) {
                        // Explicado abaixo.
                    }
                    throw new IllegalArgumentException(
                            Texts.get("setting.integer.invalid", label(key), limits.get()));
                },
                String::valueOf);
    }

    /** Aceita vírgula ou ponto; mostra o separador decimal do idioma em uso. */
    static Setting<Double> decimal(
            String key, String group, String unit, double def, double min, double max) {
        Function<Double, String> format =
                v -> {
                    String s = String.format(Locale.ROOT, "%.3f", v).replaceAll("0+$", "");
                    char separator =
                            DecimalFormatSymbols.getInstance(Texts.locale()).getDecimalSeparator();
                    return (s.endsWith(".") ? s + "0" : s).replace('.', separator);
                };
        Supplier<String> limits = () -> range(format.apply(min), format.apply(max), unit);
        return new Setting<>(
                key,
                group,
                limits,
                def,
                Kind.TEXT,
                List.of(),
                s -> {
                    try {
                        double v = Double.parseDouble(s.replace(',', '.'));
                        if (v >= min && v <= max) {
                            return v;
                        }
                    } catch (NumberFormatException e) {
                        // Explicado abaixo.
                    }
                    throw new IllegalArgumentException(
                            Texts.get("setting.decimal.invalid", label(key), limits.get()));
                },
                format);
    }

    /** Cor em {@code #RRGGBB}, guardada como inteiro {@code 0xRRGGBB}. */
    static Setting<Integer> color(String key, String group, int def) {
        return new Setting<>(
                key,
                group,
                () -> Texts.get("setting.color.limits"),
                def,
                Kind.COLOR,
                List.of(),
                s -> {
                    if (s.matches("#?[0-9A-Fa-f]{6}")) {
                        return Integer.parseInt(s.startsWith("#") ? s.substring(1) : s, 16);
                    }
                    throw new IllegalArgumentException(
                            Texts.get("setting.color.invalid", label(key)));
                },
                v -> String.format(Locale.ROOT, "#%06X", v));
    }

    /**
     * Pasta, guardada pelo caminho completo; vazio significa a pasta padrão, explicada no texto
     * {@code setting.<chave>.limits}.
     */
    static Setting<String> folder(String key, String group) {
        return new Setting<>(
                key,
                group,
                null,
                "",
                Kind.FOLDER,
                List.of(),
                s -> {
                    if (s.isEmpty()) {
                        return s;
                    }
                    try {
                        Path p = Path.of(s);
                        if (p.isAbsolute()) {
                            return p.normalize().toString();
                        }
                    } catch (InvalidPathException e) {
                        // Explicado abaixo.
                    }
                    throw new IllegalArgumentException(
                            Texts.get("setting.folder.invalid", label(key)));
                },
                v -> v);
    }

    static <E extends Enum<E> & Labeled> Setting<E> choice(String key, String group, E def) {
        List<E> all = Arrays.asList(def.getDeclaringClass().getEnumConstants());
        Supplier<String> limits =
                () ->
                        String.join(", ", all.stream().map(Labeled::label).toList())
                                .toLowerCase(Texts.locale());
        return new Setting<>(
                key,
                group,
                limits,
                def,
                Kind.CHOICE,
                all,
                s ->
                        all.stream()
                                .filter(e -> e.name().equals(s))
                                .findFirst()
                                .orElseThrow(() ->
                                        new IllegalArgumentException(
                                                Texts.get(
                                                        "setting.choice.invalid",
                                                        label(key),
                                                        limits.get()))),
                Enum::name);
    }

    private static String label(String key) {
        return Texts.get("setting." + key);
    }

    private static String range(String min, String max, String unit) {
        String range = Texts.get("setting.range", min, max);
        return unit.isEmpty() ? range : range + " " + Texts.get("unit." + unit);
    }
}
