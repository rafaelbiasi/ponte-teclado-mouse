package br.com.rafaelbiasi.kvm.config;

import br.com.rafaelbiasi.kvm.core.*;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/** Configurações da seção 5, mantidas em arquivo. Pode ser lida de qualquer thread. */
public final class Settings {
    private final Path file;
    private final Map<Setting<?>, Object> values = new ConcurrentHashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final List<Supplier<String>> warnings = new ArrayList<>();

    /** Somente com o lock do objeto. */
    private boolean saving = true;

    /** {@code file} nulo mantém tudo em memória. */
    public Settings(Path file) {
        this.file = file;
        if (file != null && Files.exists(file)) {
            load();
        }
    }

    private void load() {
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(file)) {
            p.load(r);
        } catch (IOException | RuntimeException e) {
            String reason = e.getMessage();
            warnings.add(() -> Texts.get("settings.unreadable", reason));
            return;
        }
        SettingsMigration.migrate(p);
        for (Setting<?> s : SettingDefs.STORED) {
            String text = p.getProperty(s.key);
            if (text != null) {
                try {
                    values.put(s, s.parse(text));
                } catch (RuntimeException e) {
                    // Explicado de novo ao ser mostrado, no idioma em uso.
                    warnings.add(() -> {
                        try {
                            s.parse(text);
                            return Texts.get("settings.invalid", "");
                        } catch (RuntimeException again) {
                            return Texts.get("settings.invalid", again.getMessage());
                        }
                    });
                }
            }
        }
        if (SettingsConflicts.conflict(values, List.of()) != null) {
            Map<Setting<?>, Object> loaded = Map.copyOf(values);
            values.clear();
            warnings.add(() ->
                    Texts.get("settings.conflict", SettingsConflicts.conflict(loaded, List.of())));
        }
    }

    /** Avisos da leitura do arquivo, no idioma em uso. */
    public List<String> warnings() {
        return warnings.stream().map(Supplier::get).toList();
    }

    @SuppressWarnings("unchecked")
    public <T> T get(Setting<T> s) {
        return (T) values.getOrDefault(s, s.defaultValue);
    }

    public Map<Setting<?>, Object> snapshot() {
        Map<Setting<?>, Object> copy = new HashMap<>();
        SettingDefs.ALL.forEach(s -> copy.put(s, get(s)));
        return copy;
    }

    public <T> void set(Setting<T> s, T value) throws IOException {
        update(Map.of(s, value));
    }

    /**
     * As alterações seguintes valem, mas não são mais gravadas: os dados da aplicação serão
     * apagados no encerramento (RF-148). Depois do retorno, nenhuma gravação está em andamento.
     */
    public synchronized void stopSaving() {
        saving = false;
    }

    /** Aplica e grava. Os valores já devem ter sido validados. */
    public synchronized void update(Map<Setting<?>, ?> changes) throws IOException {
        values.putAll(changes);
        listeners.forEach(Runnable::run);
        if (file == null || !saving) {
            return;
        }
        Properties p = new Properties();
        SettingDefs.STORED.forEach(s -> p.setProperty(s.key, s.formatObject(get(s))));
        Files.createDirectories(file.getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try (Writer w = Files.newBufferedWriter(temp)) {
            p.store(w, "Ponte de Teclado e Mouse");
        }
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
    }

    public void onChange(Runnable listener) {
        listeners.add(listener);
    }
}
