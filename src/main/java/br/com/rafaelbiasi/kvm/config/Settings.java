package br.com.rafaelbiasi.kvm.config;

import br.com.rafaelbiasi.kvm.core.*;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Configurações da seção 5, mantidas em arquivo. Pode ser lida de qualquer thread. */
public final class Settings {
    public static final List<Integer> BAUDS =
            List.of(1200, 2400, 4800, 9600, 19200, 38400, 57600, 115200);

    public enum OnMinimize implements Labeled {
        TRAY("Ir para a bandeja"),
        TASKBAR("Barra de tarefas");
        private final String label;

        OnMinimize(String label) {
            this.label = label;
        }

        @Override
        public String label() {
            return label;
        }
    }

    public enum OnClose implements Labeled {
        EXIT("Encerrar"),
        TRAY("Manter na bandeja");
        private final String label;

        OnClose(String label) {
            this.label = label;
        }

        @Override
        public String label() {
            return label;
        }
    }

    public enum Notify implements Labeled {
        NONE("Nenhuma"),
        FAILURES("Somente falhas"),
        ALL("Todas");
        private final String label;

        Notify(String label) {
            this.label = label;
        }

        @Override
        public String label() {
            return label;
        }
    }

    public enum Extra implements Labeled {
        EQUIVALENT("Ação equivalente"),
        IGNORE("Ignorar");
        private final String label;

        Extra(String label) {
            this.label = label;
        }

        @Override
        public String label() {
            return label;
        }
    }

    public enum WheelDirection implements Labeled {
        NORMAL("Normal"),
        INVERTED("Invertido");
        private final String label;

        WheelDirection(String label) {
            this.label = label;
        }

        @Override
        public String label() {
            return label;
        }
    }

    public enum MediaTarget implements Labeled {
        REMOTE("Computador remoto"),
        LOCAL("Computador local");
        private final String label;

        MediaTarget(String label) {
            this.label = label;
        }

        @Override
        public String label() {
            return label;
        }
    }

    public enum Reach implements Labeled {
        PRIMARY("Tela principal"),
        ALL("Conjunto das telas");
        private final String label;

        Reach(String label) {
            this.label = label;
        }

        @Override
        public String label() {
            return label;
        }
    }

    /** Papel deste computador (RF-110). */
    public enum Role implements Labeled {
        LOCAL("Computador local"),
        REMOTE("Computador remoto");
        private final String label;

        Role(String label) {
            this.label = label;
        }

        @Override
        public String label() {
            return label;
        }
    }

    /** Velocidade do ponteiro com a posição real (RF-127). */
    public enum PointerSpeed implements Labeled {
        REMOTE("Do computador remoto"),
        ONE_TO_ONE("1 pixel por unidade");
        private final String label;

        PointerSpeed(String label) {
            this.label = label;
        }

        @Override
        public String label() {
            return label;
        }
    }

    /** Copiar e colar com o outro computador, permitido em cada um deles (RF-134). */
    public enum ClipboardMode implements Labeled {
        OFF("Desligado"),
        BOTH("Enviar e receber"),
        SEND("Só enviar"),
        RECEIVE("Só receber");
        private final String label;

        ClipboardMode(String label) {
            this.label = label;
        }

        @Override
        public String label() {
            return label;
        }

        public boolean sends() {
            return this == BOTH || this == SEND;
        }

        public boolean receives() {
            return this == BOTH || this == RECEIVE;
        }
    }

    private static final String CONNECTION = "Conexão";
    private static final String PORTALS = "Tela e portais";
    private static final String INPUT = "Mouse, teclado e atalhos";
    private static final String APP = "Aplicação";
    private static final String ADVANCED = "Avançadas";
    private static final String CHANNEL = "Programa remoto";

    public static final Setting<String> PORT =
            new Setting<>(
                    "porta",
                    CONNECTION,
                    "Porta",
                    "portas disponíveis",
                    "COM3",
                    Setting.Kind.PORT,
                    List.of(),
                    s -> {
                        String p = s.toUpperCase(Locale.ROOT);
                        if (!p.matches("[A-Z0-9_.$#-]{1,40}")) {
                            throw new IllegalArgumentException(
                                    "Porta: selecione uma das portas disponíveis.");
                        }
                        return p;
                    },
                    s -> s);
    public static final Setting<Integer> BAUD =
            new Setting<>(
                    "velocidade",
                    CONNECTION,
                    "Velocidade",
                    "valor da lista ou outro número positivo",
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
                                "Velocidade: informe um número inteiro positivo.");
                    },
                    String::valueOf);
    public static final Setting<Integer> ADDRESS =
            Setting.integer("endereco", CONNECTION, "Endereço do adaptador", "", 0, 0, 254);
    public static final Setting<Boolean> CONNECT_ON_START =
            Setting.toggle("conectar.ao.iniciar", CONNECTION, "Conectar ao iniciar", true);
    public static final Setting<Boolean> AUTO_LOCATE =
            Setting.toggle(
                    "localizar.automaticamente",
                    CONNECTION,
                    "Localizar o adaptador automaticamente",
                    true);
    public static final Setting<List<String>> EXCLUDED_PORTS =
            new Setting<>(
                    "portas.excluidas",
                    CONNECTION,
                    "Portas excluídas da busca",
                    "portas separadas por vírgula",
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
                    l -> String.join(", ", l));
    public static final Setting<Boolean> AUTO_RECONNECT =
            Setting.toggle("reconectar", CONNECTION, "Reconectar automaticamente", true);
    public static final Setting<Integer> RECONNECT_SECONDS =
            Setting.integer(
                    "reconectar.intervalo",
                    CONNECTION,
                    "Intervalo entre reconexões",
                    "s",
                    5,
                    1,
                    300);

    public static final Setting<ScreenLayout> SCREENS =
            new Setting<>(
                    "remoto.telas",
                    PORTALS,
                    "Telas do computador remoto",
                    "1 a 16 telas, de 320 × 200 a 15360 × 8640",
                    ScreenLayout.DEFAULT,
                    Setting.Kind.SCREENS,
                    List.of(),
                    ScreenLayout::parse,
                    ScreenLayout::format);
    public static final Setting<Reach> ABSOLUTE_REACH =
            Setting.choice(
                    "remoto.alcance", PORTALS, "Alcance do posicionamento exato", Reach.PRIMARY);
    public static final Setting<Integer> EXTRA_PUSH =
            Setting.integer(
                    "remoto.empurrao",
                    PORTALS,
                    "Empurrão adicional para voltar, fora da tela principal",
                    "px",
                    50,
                    0,
                    1000);
    public static final Setting<Side> SIDE =
            Setting.choice("remoto.lado", PORTALS, "Lado do computador remoto", Side.LEFT);
    public static final Setting<PortalEdges.Scope> PORTAL_SCOPE =
            Setting.choice(
                    "portal.bordas",
                    PORTALS,
                    "Bordas que funcionam como portal",
                    PortalEdges.Scope.ALL);

    /** Vazio significa todos, inclusive os que forem conectados depois. */
    public static final Setting<List<String>> MONITORS =
            new Setting<>(
                    "portal.monitores",
                    PORTALS,
                    "Monitores participantes",
                    "todos ou seleção",
                    List.of(),
                    Setting.Kind.MONITORS,
                    List.of(),
                    s -> s.isBlank() ? List.of() : List.of(s.split("\\|")),
                    l -> String.join("|", l));

    public static final Setting<Boolean> CONFIRM_MAPPING =
            Setting.toggle(
                    "mapeamento.ao.conectar", PORTALS, "Confirmar mapeamento ao conectar", true);
    public static final Setting<Boolean> ARM_ON_CONNECT =
            Setting.toggle("armar.ao.conectar", PORTALS, "Armar portais ao conectar", true);
    public static final Setting<Boolean> DISARM_ON_MONITORS =
            Setting.toggle(
                    "desarmar.monitores",
                    PORTALS,
                    "Desarmar portais quando os monitores mudarem",
                    true);
    public static final Setting<Boolean> RESTORE_ON_SESSION =
            Setting.toggle(
                    "restaurar.sessao", PORTALS, "Restaurar portais quando a sessão voltar", true);
    public static final Setting<Integer> CORNER =
            Setting.integer(
                    "portal.extremidades",
                    PORTALS,
                    "Extremidades excluídas do portal",
                    "px",
                    8,
                    0,
                    200);
    public static final Setting<Integer> READY_DISTANCE =
            Setting.integer(
                    "portal.afastamento",
                    PORTALS,
                    "Afastamento para o portal ficar pronto",
                    "px",
                    32,
                    2,
                    500);
    public static final Setting<Integer> RETURN_INSET =
            Setting.integer(
                    "portal.retorno",
                    PORTALS,
                    "Distância do ponteiro à borda no retorno",
                    "px",
                    12,
                    1,
                    499);

    public static final Setting<Double> SENSITIVITY =
            Setting.decimal(
                    "mouse.sensibilidade",
                    INPUT,
                    "Sensibilidade do ponteiro remoto",
                    "",
                    1,
                    0.1,
                    10);
    public static final Setting<Integer> WHEEL_STEPS =
            Setting.integer(
                    "mouse.roda.passos", INPUT, "Passos da roda por passo físico", "", 1, 1, 10);
    public static final Setting<WheelDirection> WHEEL_DIRECTION =
            Setting.choice("mouse.roda.sentido", INPUT, "Sentido da roda", WheelDirection.NORMAL);
    public static final Setting<Extra> SIDE_BUTTONS =
            Setting.choice("mouse.laterais", INPUT, "Botões laterais", Extra.EQUIVALENT);
    public static final Setting<Extra> HORIZONTAL_WHEEL =
            Setting.choice("mouse.roda.horizontal", INPUT, "Roda horizontal", Extra.EQUIVALENT);
    public static final Setting<MotionMode> MOTION_MODE =
            Setting.choice(
                    "mouse.fontes.posicao",
                    INPUT,
                    "Movimento de fontes de posição",
                    MotionMode.AUTO);
    public static final Setting<MediaTarget> MEDIA_TARGET =
            Setting.choice(
                    "teclado.multimidia",
                    INPUT,
                    "Destino das teclas multimídia",
                    MediaTarget.REMOTE);
    public static final Setting<Boolean> SYNC_LOCKS =
            Setting.toggle("teclado.travas", INPUT, "Sincronizar Num, Caps e Scroll Lock", true);
    public static final Setting<Hotkey> HOTKEY_EMERGENCY =
            hotkey("atalho.emergencia", "Atalho de emergência", 0x7B, true);
    public static final Setting<Hotkey> HOTKEY_TOGGLE =
            hotkey("atalho.alternar", "Atalho para alternar controle", 0x7A, false);
    public static final Setting<Hotkey> HOTKEY_CAD =
            hotkey("atalho.ctrlaltdel", "Atalho para enviar Ctrl+Alt+Del", 0x79, false);
    public static final Setting<Hotkey> HOTKEY_RECENTER =
            hotkey("atalho.reposicionar", "Atalho para reposicionar o ponteiro", 0x78, false);

    public static final Setting<Boolean> START_WITH_WINDOWS =
            Setting.toggle("app.iniciar.windows", APP, "Iniciar com o Windows", false);
    public static final Setting<Boolean> START_MINIMIZED =
            Setting.toggle("app.iniciar.bandeja", APP, "Iniciar minimizada na bandeja", false);
    public static final Setting<OnMinimize> ON_MINIMIZE =
            Setting.choice("app.ao.minimizar", APP, "Ao minimizar", OnMinimize.TRAY);
    public static final Setting<OnClose> ON_CLOSE =
            Setting.choice("app.ao.fechar", APP, "Ao fechar a janela", OnClose.EXIT);
    public static final Setting<Notify> NOTIFICATIONS =
            Setting.choice("app.notificacoes", APP, "Notificações do Windows", Notify.FAILURES);
    public static final Setting<Integer> REFRESH_RATE =
            Setting.integer(
                    "app.atualizacoes", APP, "Atualizações da janela por segundo", "", 10, 1, 60);
    public static final Setting<Integer> LOG_SIZE =
            Setting.integer(
                    "app.registro",
                    APP,
                    "Tamanho do registro",
                    "caracteres",
                    24_000,
                    1_000,
                    1_000_000);
    public static final Setting<Boolean> LOG_FILE =
            Setting.toggle("app.registro.arquivo", APP, "Gravar o registro em arquivo", false);
    public static final Setting<Integer> LOG_FILE_SIZE =
            Setting.integer(
                    "app.registro.arquivo.tamanho",
                    APP,
                    "Tamanho de cada arquivo do registro",
                    "KB",
                    1_024,
                    16,
                    102_400);
    public static final Setting<Integer> LOG_FILE_KEEP =
            Setting.integer(
                    "app.registro.arquivo.anteriores",
                    APP,
                    "Arquivos anteriores do registro mantidos",
                    "",
                    3,
                    0,
                    10);

    public static final Setting<Role> ROLE =
            Setting.choice(
                    "app.papel", APP, "Papel deste computador (vale ao reabrir)", Role.LOCAL);

    public static final Setting<Boolean> CHANNEL_ENABLED =
            Setting.toggle(
                    "canal.usar", CHANNEL, "Usar o programa do computador remoto, se houver", true);
    public static final Setting<PointerSpeed> CHANNEL_SPEED =
            Setting.choice(
                    "canal.velocidade",
                    CHANNEL,
                    "Velocidade do ponteiro com a posição real",
                    PointerSpeed.REMOTE);
    public static final Setting<Integer> CHANNEL_ABSENCE =
            Setting.integer(
                    "canal.ausencia",
                    CHANNEL,
                    "Tempo para perceber a ausência do programa",
                    "s",
                    3,
                    1,
                    30);
    public static final Setting<Integer> CHANNEL_POSITION_WAIT =
            Setting.integer(
                    "canal.posicao.espera",
                    CHANNEL,
                    "Tempo sem a posição real até usar a estimada",
                    "ms",
                    300,
                    100,
                    3000);
    public static final Setting<Integer> CHANNEL_BLOCK =
            Setting.integer(
                    "canal.bloco",
                    CHANNEL,
                    "Tamanho máximo dos blocos durante o controle",
                    "bytes",
                    16,
                    16,
                    63);
    public static final Setting<ClipboardMode> CLIPBOARD =
            Setting.choice(
                    "area.transferencia",
                    CHANNEL,
                    "Copiar e colar com o outro computador",
                    ClipboardMode.OFF);
    public static final Setting<Integer> CLIPBOARD_CONFIRM =
            Setting.integer(
                    "area.transferencia.confirmar",
                    CHANNEL,
                    "Enviar sem pedir confirmação até (comprimido)",
                    "KB",
                    64,
                    1,
                    4096);

    public static final Setting<Integer> CONNECT_TIMEOUT =
            Setting.integer(
                    "avancado.conexao",
                    ADVANCED,
                    "Duração máxima da tentativa de conexão",
                    "s",
                    5,
                    1,
                    30);
    public static final Setting<Integer> REPLY_TIMEOUT =
            Setting.integer(
                    "avancado.resposta",
                    ADVANCED,
                    "Espera pela resposta do adaptador",
                    "ms",
                    500,
                    100,
                    2000);
    public static final Setting<Integer> HEALTH_INTERVAL =
            Setting.integer(
                    "avancado.saude",
                    ADVANCED,
                    "Intervalo da verificação de saúde",
                    "ms",
                    250,
                    100,
                    5000);
    public static final Setting<Integer> MAX_PENDING =
            Setting.integer(
                    "avancado.fila", ADVANCED, "Máximo de comandos acumulados", "", 128, 16, 1024);
    public static final Setting<Double> CAPTURE_STALL =
            Setting.decimal(
                    "avancado.captura.reacao",
                    ADVANCED,
                    "Tempo sem reação da captura",
                    "s",
                    1.5,
                    0.5,
                    5);
    public static final Setting<Integer> CAPTURE_START =
            Setting.integer(
                    "avancado.captura.inicio",
                    ADVANCED,
                    "Espera pelo início da captura",
                    "s",
                    10,
                    1,
                    60);
    public static final Setting<Integer> EXIT_TIMEOUT =
            Setting.integer(
                    "avancado.encerrar",
                    ADVANCED,
                    "Espera pelo adaptador ao encerrar",
                    "s",
                    3,
                    0,
                    10);
    public static final Setting<Integer> MAX_RELATIVE =
            Setting.integer(
                    "avancado.deslocamento",
                    ADVANCED,
                    "Deslocamento máximo por mensagem",
                    "unidades",
                    127,
                    1,
                    127);
    public static final Setting<ButtonMode> BUTTON_MODE =
            Setting.choice(
                    "avancado.botoes", ADVANCED, "Envio dos botões do mouse", ButtonMode.AUTO);
    public static final Setting<Integer> TEST_UNITS =
            Setting.integer(
                    "avancado.teste.unidades",
                    ADVANCED,
                    "Deslocamento do teste híbrido",
                    "unidades",
                    64,
                    1,
                    127);
    public static final Setting<Side> TEST_DIRECTION =
            new Setting<>(
                    "avancado.teste.direcao",
                    ADVANCED,
                    "Direção do teste híbrido",
                    "cima, baixo, esquerda, direita",
                    Side.DOWN,
                    Setting.Kind.CHOICE,
                    List.of(Side.values()),
                    Side::valueOf,
                    Enum::name);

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
                    CONFIRM_MAPPING,
                    ARM_ON_CONNECT,
                    DISARM_ON_MONITORS,
                    RESTORE_ON_SESSION,
                    CORNER,
                    READY_DISTANCE,
                    RETURN_INSET,
                    SENSITIVITY,
                    WHEEL_STEPS,
                    WHEEL_DIRECTION,
                    SIDE_BUTTONS,
                    HORIZONTAL_WHEEL,
                    MOTION_MODE,
                    MEDIA_TARGET,
                    SYNC_LOCKS,
                    HOTKEY_EMERGENCY,
                    HOTKEY_TOGGLE,
                    HOTKEY_CAD,
                    HOTKEY_RECENTER,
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
                    ROLE,
                    CHANNEL_ENABLED,
                    CHANNEL_SPEED,
                    CHANNEL_ABSENCE,
                    CHANNEL_POSITION_WAIT,
                    CHANNEL_BLOCK,
                    CLIPBOARD,
                    CLIPBOARD_CONFIRM,
                    CONNECT_TIMEOUT,
                    REPLY_TIMEOUT,
                    HEALTH_INTERVAL,
                    MAX_PENDING,
                    CAPTURE_STALL,
                    CAPTURE_START,
                    EXIT_TIMEOUT,
                    MAX_RELATIVE,
                    BUTTON_MODE,
                    TEST_UNITS,
                    TEST_DIRECTION);

    /**
     * Um adaptador já respondeu neste computador (RF-109). Gravado pela aplicação, não aparece na
     * janela.
     */
    public static final Setting<Boolean> ADAPTER_SEEN =
            Setting.toggle("adaptador.conhecido", CONNECTION, "Adaptador conhecido", false);

    private static final List<Setting<?>> STORED =
            Stream.concat(ALL.stream(), Stream.of(ADAPTER_SEEN)).toList();

    private final Path file;
    private final Map<Setting<?>, Object> values = new ConcurrentHashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final List<String> warnings = new ArrayList<>();

    /** Somente com o lock do objeto. */
    private boolean saving = true;

    /** {@code file} nulo mantém tudo em memória. */
    public Settings(Path file) {
        this.file = file;
        if (file != null && Files.exists(file)) {
            load();
        }
    }

    private static Setting<Hotkey> hotkey(String key, String label, int vk, boolean required) {
        Hotkey def = new Hotkey(Hotkey.CTRL | Hotkey.ALT | Hotkey.SHIFT, vk);
        return new Setting<>(
                key,
                INPUT,
                label,
                required ? "combinação válida" : "combinação válida ou nenhum",
                def,
                Setting.Kind.HOTKEY,
                List.of(),
                s -> {
                    Hotkey h = Hotkey.parse(s);
                    if (required && h.none()) {
                        throw new IllegalArgumentException(
                                "O atalho de emergência pode ser trocado, mas não desativado.");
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
            warnings.add(
                    "As configurações não puderam ser lidas; valem os padrões. ("
                            + e.getMessage()
                            + ")");
            return;
        }
        for (Setting<?> s : STORED) {
            String text = p.getProperty(s.key);
            if (text != null) {
                try {
                    values.put(s, s.parse(text));
                } catch (RuntimeException e) {
                    warnings.add("Configuração inválida; vale o padrão. " + e.getMessage());
                }
            }
        }
        String conflict = conflict(values, List.of());
        if (conflict != null) {
            values.clear();
            warnings.add("Configurações incompatíveis entre si; valem os padrões. " + conflict);
        }
    }

    public List<String> warnings() {
        return warnings;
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

    /** Explica a incompatibilidade entre valores individualmente válidos, ou {@code null}. */
    public static String conflict(Map<Setting<?>, Object> candidate, List<Monitor> monitors) {
        int ready = value(candidate, READY_DISTANCE);
        int corner = value(candidate, CORNER);
        Side side = value(candidate, SIDE);
        if (value(candidate, RETURN_INSET) >= ready) {
            return "A distância do ponteiro à borda no retorno deve ser menor que o afastamento do portal.";
        }
        List<String> chosen = value(candidate, MONITORS);
        for (Monitor m : monitors) {
            if (!chosen.isEmpty() && !chosen.contains(m.id())) {
                continue;
            }
            int depth = side.horizontal() ? m.box().w() : m.box().h();
            if (ready * 2 >= depth || corner * 2 >= m.box().alongLength(side)) {
                return "As distâncias do portal são grandes demais para o monitor "
                        + m.name()
                        + ".";
            }
        }
        List<Hotkey> hotkeys =
                List.of(
                        value(candidate, HOTKEY_EMERGENCY),
                        value(candidate, HOTKEY_TOGGLE),
                        value(candidate, HOTKEY_CAD),
                        value(candidate, HOTKEY_RECENTER));
        List<Hotkey> used = hotkeys.stream().filter(h -> !h.none()).toList();
        return used.stream().collect(Collectors.toSet()).size() == used.size()
                ? null
                : "Dois atalhos usam a mesma combinação.";
    }

    @SuppressWarnings("unchecked")
    private static <T> T value(Map<Setting<?>, Object> map, Setting<T> s) {
        return (T) map.getOrDefault(s, s.defaultValue);
    }
}
