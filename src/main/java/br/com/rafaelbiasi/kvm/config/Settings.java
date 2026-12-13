package br.com.rafaelbiasi.kvm.config;

import br.com.rafaelbiasi.kvm.core.*;
import br.com.rafaelbiasi.kvm.i18n.Labeled;
import br.com.rafaelbiasi.kvm.i18n.Language;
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
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/** Configurações da seção 5, mantidas em arquivo. Pode ser lida de qualquer thread. */
public final class Settings {
    public static final List<Integer> BAUDS =
            List.of(1200, 2400, 4800, 9600, 19200, 38400, 57600, 115200);

    public enum OnMinimize implements Labeled {
        TRAY,
        TASKBAR;
    }

    public enum OnClose implements Labeled {
        EXIT,
        TRAY;
    }

    public enum Notify implements Labeled {
        NONE,
        FAILURES,
        ALL;
    }

    public enum Extra implements Labeled {
        EQUIVALENT,
        IGNORE;
    }

    public enum WheelDirection implements Labeled {
        NORMAL,
        INVERTED;
    }

    public enum MediaTarget implements Labeled {
        REMOTE,
        LOCAL;
    }

    public enum Reach implements Labeled {
        PRIMARY,
        ALL;
    }

    /** Papel deste computador (RF-110). */
    public enum Role implements Labeled {
        LOCAL,
        REMOTE;
    }

    /** Quando acontece o movimento automático (RF-168). */
    public enum JiggleTiming implements Labeled {
        FIXED,
        RANDOM;
    }

    /** Velocidade do ponteiro com a posição real (RF-127). */
    public enum PointerSpeed implements Labeled {
        REMOTE,
        ONE_TO_ONE;
    }

    private static final String CONNECTION = "connection";
    private static final String PORTALS = "portals";
    private static final String INPUT = "input";
    private static final String JIGGLER = "jiggler";
    private static final String APP = "app";
    private static final String ADVANCED = "advanced";
    private static final String CHANNEL = "channel";

    public static final Setting<String> PORT =
            new Setting<>(
                    "porta",
                    CONNECTION,
                    null,
                    "COM3",
                    Setting.Kind.PORT,
                    List.of(),
                    s -> {
                        String p = s.toUpperCase(Locale.ROOT);
                        if (!p.matches("[A-Z0-9_.$#-]{1,40}")) {
                            throw new IllegalArgumentException(Texts.get("setting.porta.invalid"));
                        }
                        return p;
                    },
                    s -> s);
    public static final Setting<Integer> BAUD =
            new Setting<>(
                            "velocidade",
                            CONNECTION,
                            null,
                            115200,
                            Setting.Kind.BAUD,
                            BAUDS,
                            s -> {
                                try {
                                    int v = Integer.parseInt(s);
                                    if (v > 0) {
                                        return v;
                                    }
                                } catch (NumberFormatException e) {
                                    // Explicado abaixo.
                                }
                                throw new IllegalArgumentException(
                                        Texts.get("setting.velocidade.invalid"));
                            },
                            String::valueOf)
                    .advanced();
    public static final Setting<Integer> ADDRESS =
            Setting.integer("endereco", CONNECTION, "", 0, 0, 254).advanced();
    public static final Setting<Boolean> CONNECT_ON_START =
            Setting.toggle("conectar.ao.iniciar", CONNECTION, true);
    public static final Setting<Boolean> AUTO_LOCATE =
            Setting.toggle("localizar.automaticamente", CONNECTION, true);
    public static final Setting<List<String>> EXCLUDED_PORTS =
            new Setting<List<String>>(
                            "portas.excluidas",
                            CONNECTION,
                            null,
                            List.of(),
                            Setting.Kind.PORT_LIST,
                            List.of(),
                            s ->
                                    s.isBlank()
                                            ? List.of()
                                            : Arrays.stream(s.split("[,;\\s]+"))
                                                    .filter(p -> !p.isBlank())
                                                    .map(PORT::parse)
                                                    .distinct()
                                                    .toList(),
                            l -> String.join(", ", l))
                    .advanced();
    public static final Setting<Boolean> AUTO_RECONNECT =
            Setting.toggle("reconectar", CONNECTION, true);
    public static final Setting<Integer> RECONNECT_SECONDS =
            Setting.integer("reconectar.intervalo", CONNECTION, "s", 5, 1, 300).advanced();

    public static final Setting<ScreenLayout> SCREENS =
            new Setting<>(
                    "remoto.telas",
                    PORTALS,
                    null,
                    ScreenLayout.DEFAULT,
                    Setting.Kind.SCREENS,
                    List.of(),
                    ScreenLayout::parse,
                    ScreenLayout::format);
    public static final Setting<Reach> ABSOLUTE_REACH =
            Setting.choice("remoto.alcance", PORTALS, Reach.PRIMARY).advanced();
    public static final Setting<Integer> EXTRA_PUSH =
            Setting.integer("remoto.empurrao", PORTALS, "px", 50, 0, 1000).advanced();
    public static final Setting<Side> SIDE = Setting.choice("remoto.lado", PORTALS, Side.LEFT);
    public static final Setting<PortalEdges.Scope> PORTAL_SCOPE =
            Setting.choice("portal.bordas", PORTALS, PortalEdges.Scope.ALL);

    /** Vazio significa todos, inclusive os que forem conectados depois. */
    public static final Setting<List<String>> MONITORS =
            new Setting<>(
                    "portal.monitores",
                    PORTALS,
                    null,
                    List.of(),
                    Setting.Kind.MONITORS,
                    List.of(),
                    s -> s.isBlank() ? List.of() : List.of(s.split("\\|")),
                    l -> String.join("|", l));

    /**
     * Telas do computador remoto em que o ponteiro chega, pelos números do editor, contados de 1
     * (RF-155). Vazio significa todas.
     */
    public static final Setting<List<Integer>> ENTRY_SCREENS =
            new Setting<>(
                    "remoto.telas.chegada",
                    PORTALS,
                    null,
                    List.of(),
                    Setting.Kind.ENTRY_SCREENS,
                    List.of(),
                    Settings::parseScreenNumbers,
                    l -> String.join(",", l.stream().map(String::valueOf).toList()));

    public static final Setting<Boolean> DISARM_ON_MONITORS =
            Setting.toggle("desarmar.monitores", PORTALS, true).advanced();
    public static final Setting<Boolean> RESTORE_ON_SESSION =
            Setting.toggle("restaurar.sessao", PORTALS, true).advanced();
    public static final Setting<Integer> CORNER =
            Setting.integer("portal.extremidades", PORTALS, "px", 8, 0, 200).advanced();
    public static final Setting<Integer> READY_DISTANCE =
            Setting.integer("portal.afastamento", PORTALS, "px", 32, 2, 500).advanced();
    public static final Setting<Integer> RETURN_INSET =
            Setting.integer("portal.retorno", PORTALS, "px", 12, 1, 499).advanced();

    /** Brilho na borda dos dois computadores ao se aproximar dela (RF-150 a RF-152). */
    public static final Setting<Boolean> GLOW = Setting.toggle("portal.brilho", PORTALS, true);

    /** Cor do brilho no computador local; também no remoto, com a mesma cor nos dois (RF-152). */
    public static final Setting<Integer> GLOW_COLOR =
            Setting.color("portal.brilho.cor", PORTALS, 0x3AA0FF);

    /** A cor do computador local vale também no computador remoto (RF-152). */
    public static final Setting<Boolean> GLOW_SAME_COLOR =
            Setting.toggle("portal.brilho.cor.igual", PORTALS, true);

    /** Cor do brilho no computador remoto, sem a mesma cor nos dois (RF-152). */
    public static final Setting<Integer> GLOW_REMOTE_COLOR =
            Setting.color("portal.brilho.cor.remoto", PORTALS, 0x3AA0FF);

    public static final Setting<Integer> GLOW_CONCENTRATION =
            Setting.integer("portal.brilho.concentracao", PORTALS, "concentration", 75, 0, 100)
                    .advanced();
    public static final Setting<Integer> GLOW_THICKNESS =
            Setting.integer(
                            "portal.brilho.espessura",
                            PORTALS,
                            "px",
                            12,
                            Glow.Look.MIN_THICKNESS,
                            Glow.Look.MAX_THICKNESS)
                    .advanced();
    public static final Setting<Integer> GLOW_DISTANCE =
            Setting.integer("portal.brilho.distancia", PORTALS, "px", 64, 8, Glow.MAX_REACH)
                    .advanced();

    public static final Setting<Double> SENSITIVITY =
            Setting.decimal("mouse.sensibilidade", INPUT, "", 1, 0.1, 10);
    public static final Setting<Integer> WHEEL_STEPS =
            Setting.integer("mouse.roda.passos", INPUT, "", 1, 1, 10).advanced();
    public static final Setting<WheelDirection> WHEEL_DIRECTION =
            Setting.choice("mouse.roda.sentido", INPUT, WheelDirection.NORMAL);
    public static final Setting<Extra> SIDE_BUTTONS =
            Setting.choice("mouse.laterais", INPUT, Extra.EQUIVALENT).advanced();
    public static final Setting<Extra> HORIZONTAL_WHEEL =
            Setting.choice("mouse.roda.horizontal", INPUT, Extra.EQUIVALENT).advanced();
    public static final Setting<MotionMode> MOTION_MODE =
            Setting.choice("mouse.fontes.posicao", INPUT, MotionMode.AUTO).advanced();
    public static final Setting<MediaTarget> MEDIA_TARGET =
            Setting.choice("teclado.multimidia", INPUT, MediaTarget.REMOTE).advanced();
    public static final Setting<Boolean> SYNC_LOCKS = Setting.toggle("teclado.travas", INPUT, true);
    public static final Setting<Hotkey> HOTKEY_EMERGENCY = hotkey("atalho.emergencia", 0x7B, true);

    /** Trava o ponteiro no computador em que ele está (RF-166); substitui o de alternar. */
    public static final Setting<Hotkey> HOTKEY_LOCK = hotkey("atalho.travar", 0x7A, false);

    public static final Setting<Hotkey> HOTKEY_CAD = hotkey("atalho.ctrlaltdel", 0x79, false);
    public static final Setting<Hotkey> HOTKEY_RECENTER =
            hotkey("atalho.reposicionar", 0x78, false);

    /** Movimento automático do ponteiro do computador remoto (RF-167 a RF-169). */
    public static final Setting<Boolean> JIGGLE_ON_START =
            Setting.toggle("movimento.iniciar", JIGGLER, false);

    public static final Setting<JigglePattern> JIGGLE_PATTERN =
            Setting.choice("movimento.padrao", JIGGLER, JigglePattern.SQUARE);

    public static final Setting<JigglePath> JIGGLE_CUSTOM =
            new Setting<>(
                    "movimento.personalizado",
                    JIGGLER,
                    () ->
                            Texts.get(
                                    "setting.movimento.personalizado.limits",
                                    JigglePath.MAX_STEPS,
                                    JigglePath.MAX_STEP),
                    new JigglePath(
                            List.of(
                                    new Point(6, -6),
                                    new Point(6, 6),
                                    new Point(-6, 6),
                                    new Point(-6, -6))),
                    Setting.Kind.PATH,
                    List.of(),
                    JigglePath::parse,
                    JigglePath::format);

    public static final Setting<JiggleTiming> JIGGLE_TIMING =
            Setting.choice("movimento.intervalo.tipo", JIGGLER, JiggleTiming.FIXED);
    public static final Setting<Integer> JIGGLE_INTERVAL =
            Setting.integer("movimento.intervalo", JIGGLER, "s", 60, 5, 3600);
    public static final Setting<Integer> JIGGLE_MIN =
            Setting.integer("movimento.intervalo.minimo", JIGGLER, "s", 30, 5, 3600);
    public static final Setting<Integer> JIGGLE_MAX =
            Setting.integer("movimento.intervalo.maximo", JIGGLER, "s", 120, 5, 3600);

    public static final Setting<Boolean> START_WITH_WINDOWS =
            Setting.toggle("app.iniciar.windows", APP, false);
    public static final Setting<Boolean> START_MINIMIZED =
            Setting.toggle("app.iniciar.bandeja", APP, false);
    public static final Setting<OnMinimize> ON_MINIMIZE =
            Setting.choice("app.ao.minimizar", APP, OnMinimize.TRAY);
    public static final Setting<OnClose> ON_CLOSE =
            Setting.choice("app.ao.fechar", APP, OnClose.EXIT);
    public static final Setting<Notify> NOTIFICATIONS =
            Setting.choice("app.notificacoes", APP, Notify.FAILURES);
    public static final Setting<Integer> REFRESH_RATE =
            Setting.integer("app.atualizacoes", APP, "", 10, 1, 60).advanced();
    public static final Setting<Integer> LOG_SIZE =
            Setting.integer("app.registro", APP, "characters", 24_000, 1_000, 1_000_000).advanced();
    public static final Setting<Boolean> LOG_FILE =
            Setting.toggle("app.registro.arquivo", APP, false).advanced();
    public static final Setting<Integer> LOG_FILE_SIZE =
            Setting.integer("app.registro.arquivo.tamanho", APP, "KB", 1_024, 16, 102_400)
                    .advanced();
    public static final Setting<Integer> LOG_FILE_KEEP =
            Setting.integer("app.registro.arquivo.anteriores", APP, "", 3, 0, 10).advanced();

    /** Idioma da interface (RF-149): o do Windows, até o usuário escolher outro. */
    public static final Setting<Language> LANGUAGE =
            Setting.choice("app.idioma", APP, Language.SYSTEM);

    /** Tema das janelas (RF-157): o claro ou o escuro do Windows, até o usuário escolher outro. */
    public static final Setting<Theme> THEME = Setting.choice("app.tema", APP, Theme.SYSTEM);

    public static final Setting<Role> ROLE = Setting.choice("app.papel", APP, Role.LOCAL);

    public static final Setting<Boolean> CHANNEL_ENABLED =
            Setting.toggle("canal.usar", CHANNEL, true);
    public static final Setting<PointerSpeed> CHANNEL_SPEED =
            Setting.choice("canal.velocidade", CHANNEL, PointerSpeed.REMOTE).advanced();
    public static final Setting<Integer> CHANNEL_ABSENCE =
            Setting.integer("canal.ausencia", CHANNEL, "s", 3, 1, 30).advanced();
    public static final Setting<Integer> CHANNEL_POSITION_WAIT =
            Setting.integer("canal.posicao.espera", CHANNEL, "ms", 300, 100, 3000).advanced();
    public static final Setting<Integer> CHANNEL_BLOCK =
            Setting.integer("canal.bloco", CHANNEL, "bytes", 16, 16, 63).advanced();

    /**
     * Copiar e colar em cada sentido, definido só no computador local, que o informa ao computador
     * remoto (RF-134 e RF-154).
     */
    public static final Setting<Boolean> CLIPBOARD_TO_REMOTE =
            Setting.toggle("area.transferencia.para.remoto", CHANNEL, false);

    public static final Setting<Boolean> CLIPBOARD_FROM_REMOTE =
            Setting.toggle("area.transferencia.do.remoto", CHANNEL, false);

    /**
     * Acima disso, depois da compressão, a aplicação avisa que o envio será lento e pede
     * confirmação: um só limite para copiar e colar e para os arquivos, definido no computador
     * local, que o informa ao computador remoto (RF-136, RF-154 e RF-159).
     */
    public static final Setting<Integer> TRANSFER_CONFIRM =
            Setting.integer("canal.confirmar", CHANNEL, "KB", 256, 1, 4096);

    /**
     * Os dois sentidos do envio de arquivos, como os de copiar e colar: só no computador local, que
     * os informa ao computador remoto (RF-154 e RF-158).
     */
    public static final Setting<Boolean> FILES_TO_REMOTE =
            Setting.toggle("arquivos.para.remoto", CHANNEL, false);

    public static final Setting<Boolean> FILES_FROM_REMOTE =
            Setting.toggle("arquivos.do.remoto", CHANNEL, false);

    /**
     * Pasta única dos arquivos recebidos; vazio significa a pasta Downloads (RF-160). É de cada
     * computador: no computador remoto, fica na janela dele.
     */
    public static final Setting<String> FILES_FOLDER = Setting.folder("arquivos.pasta", CHANNEL);

    public static final Setting<Integer> CONNECT_TIMEOUT =
            Setting.integer("avancado.conexao", ADVANCED, "s", 5, 1, 30).advanced();
    public static final Setting<Integer> REPLY_TIMEOUT =
            Setting.integer("avancado.resposta", ADVANCED, "ms", 500, 100, 2000).advanced();
    public static final Setting<Integer> HEALTH_INTERVAL =
            Setting.integer("avancado.saude", ADVANCED, "ms", 250, 100, 5000).advanced();
    public static final Setting<Integer> MAX_PENDING =
            Setting.integer("avancado.fila", ADVANCED, "", 128, 16, 1024).advanced();
    public static final Setting<Double> CAPTURE_STALL =
            Setting.decimal("avancado.captura.reacao", ADVANCED, "s", 1.5, 0.5, 5).advanced();
    public static final Setting<Integer> CAPTURE_START =
            Setting.integer("avancado.captura.inicio", ADVANCED, "s", 10, 1, 60).advanced();
    public static final Setting<Integer> EXIT_TIMEOUT =
            Setting.integer("avancado.encerrar", ADVANCED, "s", 3, 0, 10).advanced();
    public static final Setting<Integer> MAX_RELATIVE =
            Setting.integer("avancado.deslocamento", ADVANCED, "units", 127, 1, 127).advanced();
    public static final Setting<ButtonMode> BUTTON_MODE =
            Setting.choice("avancado.botoes", ADVANCED, ButtonMode.AUTO).advanced();

    public static final List<Setting<?>> ALL =
            List.of(
                    PORT,
                    BAUD,
                    ADDRESS,
                    CONNECT_ON_START,
                    AUTO_LOCATE,
                    EXCLUDED_PORTS,
                    AUTO_RECONNECT,
                    RECONNECT_SECONDS,
                    SCREENS,
                    ABSOLUTE_REACH,
                    EXTRA_PUSH,
                    SIDE,
                    PORTAL_SCOPE,
                    MONITORS,
                    ENTRY_SCREENS,
                    DISARM_ON_MONITORS,
                    RESTORE_ON_SESSION,
                    CORNER,
                    READY_DISTANCE,
                    RETURN_INSET,
                    GLOW,
                    GLOW_COLOR,
                    GLOW_SAME_COLOR,
                    GLOW_REMOTE_COLOR,
                    GLOW_CONCENTRATION,
                    GLOW_THICKNESS,
                    GLOW_DISTANCE,
                    SENSITIVITY,
                    WHEEL_STEPS,
                    WHEEL_DIRECTION,
                    SIDE_BUTTONS,
                    HORIZONTAL_WHEEL,
                    MOTION_MODE,
                    MEDIA_TARGET,
                    SYNC_LOCKS,
                    HOTKEY_EMERGENCY,
                    HOTKEY_LOCK,
                    HOTKEY_CAD,
                    HOTKEY_RECENTER,
                    JIGGLE_ON_START,
                    JIGGLE_PATTERN,
                    JIGGLE_CUSTOM,
                    JIGGLE_TIMING,
                    JIGGLE_INTERVAL,
                    JIGGLE_MIN,
                    JIGGLE_MAX,
                    START_WITH_WINDOWS,
                    START_MINIMIZED,
                    ON_MINIMIZE,
                    ON_CLOSE,
                    NOTIFICATIONS,
                    REFRESH_RATE,
                    LOG_SIZE,
                    LOG_FILE,
                    LOG_FILE_SIZE,
                    LOG_FILE_KEEP,
                    LANGUAGE,
                    THEME,
                    ROLE,
                    CHANNEL_ENABLED,
                    CHANNEL_SPEED,
                    CHANNEL_ABSENCE,
                    CHANNEL_POSITION_WAIT,
                    CHANNEL_BLOCK,
                    CLIPBOARD_TO_REMOTE,
                    CLIPBOARD_FROM_REMOTE,
                    TRANSFER_CONFIRM,
                    FILES_TO_REMOTE,
                    FILES_FROM_REMOTE,
                    FILES_FOLDER,
                    CONNECT_TIMEOUT,
                    REPLY_TIMEOUT,
                    HEALTH_INTERVAL,
                    MAX_PENDING,
                    CAPTURE_STALL,
                    CAPTURE_START,
                    EXIT_TIMEOUT,
                    MAX_RELATIVE,
                    BUTTON_MODE);

    /**
     * Um adaptador já respondeu neste computador (RF-109). Gravado pela aplicação, não aparece na
     * janela.
     */
    public static final Setting<Boolean> ADAPTER_SEEN =
            Setting.toggle("adaptador.conhecido", CONNECTION, false);

    /**
     * As opções avançadas à vista na janela de configurações (RF-164). Gravado pela própria janela,
     * mesmo ao cancelar, e não aparece como item dela.
     */
    public static final Setting<Boolean> SHOW_ADVANCED =
            Setting.toggle("janela.avancadas", APP, false);

    private static final List<Setting<?>> STORED =
            Stream.concat(ALL.stream(), Stream.of(ADAPTER_SEEN, SHOW_ADVANCED)).toList();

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

    /** Números de tela de 1 a 16, separados por vírgula; vazio significa todas (RF-155). */
    private static List<Integer> parseScreenNumbers(String s) {
        if (s.isBlank()) {
            return List.of();
        }
        try {
            List<Integer> numbers =
                    Arrays.stream(s.split("[,;\\s]+"))
                            .filter(n -> !n.isBlank())
                            .map(Integer::parseInt)
                            .distinct()
                            .sorted()
                            .toList();
            if (numbers.stream().allMatch(n -> n >= 1 && n <= ScreenLayout.MAX_SCREENS)) {
                return numbers;
            }
        } catch (NumberFormatException e) {
            // Explicado abaixo.
        }
        throw new IllegalArgumentException(
                Texts.get("settings.entryScreens.invalid", ScreenLayout.MAX_SCREENS));
    }

    private static Setting<Hotkey> hotkey(String key, int vk, boolean required) {
        Hotkey def = new Hotkey(Hotkey.CTRL | Hotkey.ALT | Hotkey.SHIFT, vk);
        return new Setting<>(
                key,
                INPUT,
                () -> Texts.get(required ? "setting.hotkey.limits" : "setting.hotkey.limits.none"),
                def,
                Setting.Kind.HOTKEY,
                List.of(),
                s -> {
                    Hotkey h = Hotkey.parse(s);
                    if (required && h.none()) {
                        throw new IllegalArgumentException(Texts.get("setting.hotkey.required"));
                    }
                    return h;
                },
                Hotkey::toString);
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
        migrate(p);
        for (Setting<?> s : STORED) {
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
        if (conflict(values, List.of()) != null) {
            Map<Setting<?>, Object> loaded = Map.copyOf(values);
            values.clear();
            warnings.add(() -> Texts.get("settings.conflict", conflict(loaded, List.of())));
        }
    }

    private static void migrate(Properties p) {
        migrateClipboard(p);
        // O atalho de alternar o controle deu lugar ao de travar o ponteiro, com a mesma
        // combinação (RF-166).
        String toggle = p.getProperty("atalho.alternar");
        if (toggle != null && p.getProperty(HOTKEY_LOCK.key) == null) {
            p.setProperty(HOTKEY_LOCK.key, toggle);
        }
        // O limite de copiar e colar passa a valer também para os arquivos, com outro padrão
        // (RF-159): só um valor escolhido pelo usuário é mantido.
        String confirm = p.getProperty("area.transferencia.confirmar");
        if (confirm != null
                && !confirm.equals("64")
                && p.getProperty(TRANSFER_CONFIRM.key) == null) {
            p.setProperty(TRANSFER_CONFIRM.key, confirm);
        }
    }

    /**
     * Antes, uma só escolha de copiar e colar valia nos dois computadores; ela passa aos dois
     * sentidos (RF-134).
     */
    private static void migrateClipboard(Properties p) {
        String old = p.getProperty("area.transferencia");
        if (old == null
                || p.getProperty(CLIPBOARD_TO_REMOTE.key) != null
                || p.getProperty(CLIPBOARD_FROM_REMOTE.key) != null) {
            return;
        }
        p.setProperty(
                CLIPBOARD_TO_REMOTE.key, String.valueOf(old.equals("BOTH") || old.equals("SEND")));
        p.setProperty(
                CLIPBOARD_FROM_REMOTE.key,
                String.valueOf(old.equals("BOTH") || old.equals("RECEIVE")));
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
        ALL.forEach(s -> copy.put(s, get(s)));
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
        STORED.forEach(s -> p.setProperty(s.key, s.formatObject(get(s))));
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

    /**
     * Incompatibilidade entre valores individualmente válidos: a explicação e as configurações que
     * a resolvem, a primeira delas a mostrar ao usuário (RF-164).
     */
    public record Conflict(String message, List<Setting<?>> settings) {}

    /** Explica a incompatibilidade entre valores individualmente válidos, ou {@code null}. */
    public static @Nullable String conflict(
            Map<Setting<?>, Object> candidate, List<Monitor> monitors) {
        Conflict c = conflicting(candidate, monitors);
        return c == null ? null : c.message();
    }

    /** A incompatibilidade entre valores individualmente válidos, ou {@code null}. */
    public static @Nullable Conflict conflicting(
            Map<Setting<?>, Object> candidate, List<Monitor> monitors) {
        int ready = value(candidate, READY_DISTANCE);
        int corner = value(candidate, CORNER);
        Side side = value(candidate, SIDE);
        if (value(candidate, RETURN_INSET) >= ready) {
            return new Conflict(
                    Texts.get("settings.conflict.return"), List.of(RETURN_INSET, READY_DISTANCE));
        }
        List<String> chosen = value(candidate, MONITORS);
        for (Monitor m : monitors) {
            if (!chosen.isEmpty() && !chosen.contains(m.id())) {
                continue;
            }
            int depth = side.horizontal() ? m.box().w() : m.box().h();
            if (ready * 2 >= depth || corner * 2 >= m.box().alongLength(side)) {
                return new Conflict(
                        Texts.get("settings.conflict.monitor", m.name()),
                        ready * 2 >= depth
                                ? List.of(READY_DISTANCE, RETURN_INSET, MONITORS)
                                : List.of(CORNER, MONITORS));
            }
        }
        List<Setting<Hotkey>> shortcuts =
                List.of(HOTKEY_EMERGENCY, HOTKEY_LOCK, HOTKEY_CAD, HOTKEY_RECENTER);
        List<Hotkey> used =
                shortcuts.stream().map(s -> value(candidate, s)).filter(h -> !h.none()).toList();
        if (used.stream().collect(Collectors.toSet()).size() != used.size()) {
            return new Conflict(Texts.get("settings.conflict.hotkeys"), List.copyOf(shortcuts));
        }
        if (value(candidate, JIGGLE_TIMING) == JiggleTiming.RANDOM
                && value(candidate, JIGGLE_MIN) > value(candidate, JIGGLE_MAX)) {
            return new Conflict(
                    Texts.get("settings.conflict.jiggleRange"), List.of(JIGGLE_MIN, JIGGLE_MAX));
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static <T> T value(Map<Setting<?>, Object> map, Setting<T> s) {
        return (T) map.getOrDefault(s, s.defaultValue);
    }
}
