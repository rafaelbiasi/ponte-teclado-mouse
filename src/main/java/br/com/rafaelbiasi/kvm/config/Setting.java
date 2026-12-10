package br.com.rafaelbiasi.kvm.config;

import br.com.rafaelbiasi.kvm.core.Labeled;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/** Definição de uma configuração: padrão, limites e conversão de e para texto. */
public final class Setting<T> {
    public enum Kind {
        TEXT,
        TOGGLE,
        CHOICE,
        HOTKEY,
        SCREENS,
        MONITORS,
        PORT,
        PORT_LIST,
        BAUD
    }

    public final String key;
    public final String group;
    public final String label;
    public final String limits;
    public final T defaultValue;
    public final Kind kind;

    /** Opções, para {@link Kind#CHOICE}. */
    public final List<T> choices;

    private final Function<String, T> parser;
    private final Function<T, String> formatter;

    Setting(
            String key,
            String group,
            String label,
            String limits,
            T defaultValue,
            Kind kind,
            List<T> choices,
            Function<String, T> parser,
            Function<T, String> formatter) {
        this.key = key;
        this.group = group;
        this.label = label;
        this.limits = limits;
        this.defaultValue = defaultValue;
        this.kind = kind;
        this.choices = choices;
        this.parser = parser;
        this.formatter = formatter;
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
            case Boolean b -> b ? "Ligado" : "Desligado";
            case Labeled l -> l.label();
            default -> formatObject(value).replace(';', ' ');
        };
    }

    static Setting<Boolean> toggle(String key, String group, String label, boolean def) {
        return new Setting<>(
                key,
                group,
                label,
                "ligado ou desligado",
                def,
                Kind.TOGGLE,
                List.of(),
                s ->
                        switch (s) {
                            case "true" -> true;
                            case "false" -> false;
                            default ->
                                    throw new IllegalArgumentException(
                                            label + ": use ligado ou desligado.");
                        },
                String::valueOf);
    }

    static Setting<Integer> integer(
            String key, String group, String label, String unit, int def, int min, int max) {
        String limits = min + " a " + max + (unit.isEmpty() ? "" : " " + unit);
        return new Setting<>(
                key,
                group,
                label,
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
                            label + ": informe um número inteiro de " + limits + ".");
                },
                String::valueOf);
    }

    static Setting<Double> decimal(
            String key,
            String group,
            String label,
            String unit,
            double def,
            double min,
            double max) {
        Function<Double, String> format =
                v -> {
                    String s = String.format(Locale.ROOT, "%.3f", v).replaceAll("0+$", "");
                    return (s.endsWith(".") ? s + "0" : s).replace('.', ',');
                };
        String limits =
                format.apply(min) + " a " + format.apply(max) + (unit.isEmpty() ? "" : " " + unit);
        return new Setting<>(
                key,
                group,
                label,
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
                            label + ": informe um número de " + limits + ".");
                },
                format);
    }

    static <E extends Enum<E> & Labeled> Setting<E> choice(
            String key, String group, String label, E def) {
        List<E> all = Arrays.asList(def.getDeclaringClass().getEnumConstants());
        String limits =
                String.join(", ", all.stream().map(Labeled::label).toList())
                        .toLowerCase(Locale.ROOT);
        return new Setting<>(
                key,
                group,
                label,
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
                                                label + ": escolha entre " + limits + ".")),
                Enum::name);
    }
}
