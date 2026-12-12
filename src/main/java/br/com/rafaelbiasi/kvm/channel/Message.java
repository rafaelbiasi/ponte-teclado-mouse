package br.com.rafaelbiasi.kvm.channel;

import br.com.rafaelbiasi.kvm.core.Glow;
import br.com.rafaelbiasi.kvm.core.Side;
import java.io.ByteArrayOutputStream;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Mensagens trocadas pelo canal. Tudo o que chega é dado, validado ao ser lido, e nada é executado
 * (seção 1.1). Formato: tipo em 1 byte, seguido do conteúdo; inteiros com o byte mais significativo
 * primeiro.
 */
public sealed interface Message {
    int CONTROL = 1;
    int PLACE = 2;
    int SCREENS = 3;
    int STATUS = 4;
    int POSITION = 5;
    int CLIPBOARD_RULES = 6;
    int CLIPBOARD_TEXT = 7;
    int GLOW_STYLE = 8;
    int GLOW_SPOT = 9;
    int RETURN_GLOW = 10;

    /** Maior mensagem aceita, para que dados estranhos não ocupem a memória. */
    int MAX_SIZE = 4096;

    /** Maior texto da área de transferência, em bytes UTF-8: 4096 KB (RF-136). */
    int MAX_CLIPBOARD = 4 << 20;

    /** Maior limite para enviar sem confirmação, em KB: o próprio limite do texto (RF-136). */
    int MAX_CLIPBOARD_KB = MAX_CLIPBOARD >> 10;

    /** Maior mensagem aceita na sequência de menor prioridade. */
    int MAX_BULK_SIZE = MAX_CLIPBOARD + 1;

    int type();

    /**
     * Do computador local: há controle do computador remoto em uso (RF-120), as posições são
     * desejadas (RF-122) e o maior bloco a usar durante o controle (RF-119).
     */
    record Control(boolean active, boolean positions, int block) implements Message {
        @Override
        public int type() {
            return CONTROL;
        }
    }

    /**
     * Do computador local: colocar o ponteiro em um ponto (RF-130). {@code id} volta nas posições
     * seguintes.
     */
    record Place(int id, int x, int y) implements Message {
        @Override
        public int type() {
            return PLACE;
        }
    }

    /** Tela do computador remoto, em pixels reais. {@code scale} em porcentagem. */
    record ScreenInfo(
            int x, int y, int w, int h, int scale, boolean primary, String name, String monitor) {}

    /** Do computador remoto: suas telas (RF-123). */
    record Screens(List<ScreenInfo> screens) implements Message {
        public Screens {
            screens = List.copyOf(screens);
        }

        @Override
        public int type() {
            return SCREENS;
        }
    }

    /**
     * Do computador remoto: velocidade do ponteiro (1 a 20), aceleração, "Facilitar o movimento do
     * cursor entre telas", sessão bloqueada e se o posicionamento exato abrange o conjunto das
     * telas (RF-105).
     */
    record Status(
            String system,
            int speed,
            boolean acceleration,
            boolean ease,
            boolean locked,
            boolean absoluteAll)
            implements Message {
        @Override
        public int type() {
            return STATUS;
        }
    }

    /**
     * Do computador remoto: posição real do ponteiro e o último pedido de posicionamento atendido.
     */
    record Position(int x, int y, int placeId, boolean available) implements Message {
        @Override
        public int type() {
            return POSITION;
        }
    }

    /**
     * Dos dois lados: o que este computador permite na área de transferência (RF-134). Enviada ao
     * conectar e a cada mudança. {@code confirmKb}: do computador local, se os dois lados
     * suportarem, o limite para enviar sem confirmação, que o computador remoto também usa (RF-136
     * e RF-154); 0 sem ele.
     */
    record ClipboardRules(boolean sends, boolean receives, int confirmKb) implements Message {
        public ClipboardRules(boolean sends, boolean receives) {
            this(sends, receives, 0);
        }

        /** Nenhum sentido permitido. */
        public boolean off() {
            return !sends && !receives;
        }

        @Override
        public int type() {
            return CLIPBOARD_RULES;
        }
    }

    /** Dos dois lados: texto copiado (RF-135). Só é usado na área de transferência. */
    record ClipboardText(String text) implements Message {
        @Override
        public int type() {
            return CLIPBOARD_TEXT;
        }

        /** Não inclui o conteúdo, que nunca vai para o registro (RF-138). */
        @Override
        public String toString() {
            return "ClipboardText[" + text.length() + " caracteres]";
        }
    }

    /**
     * Do computador local: a borda do computador remoto voltada para ele, a aparência do brilho
     * (RF-150 e RF-152) e as telas de chegada, com o bit {@code i} para a tela {@code i} das
     * informadas (RF-155); 0 significa todas. Enviada quando muda.
     */
    record GlowStyle(Side facing, Glow.Look look, int entry) implements Message {
        public GlowStyle(Side facing, Glow.Look look) {
            this(facing, look, 0);
        }

        @Override
        public int type() {
            return GLOW_STYLE;
        }
    }

    /**
     * Do computador local: ponto de passagem e intensidade do brilho, de 1 a 255; 0 apaga (RF-150).
     * Vai como bloco avulso, sem reenvio; vale o mais recente.
     */
    record GlowSpot(int x, int y, int level) implements Message {
        @Override
        public int type() {
            return GLOW_SPOT;
        }
    }

    /**
     * Do computador local, durante o controle: o computador remoto acende ele mesmo o brilho da
     * borda de retorno, a partir do próprio ponteiro, até {@code reach} pixels dela; 0 deixa de
     * acender (RF-152). Enviada quando muda.
     */
    record ReturnGlow(int reach) implements Message {
        @Override
        public int type() {
            return RETURN_GLOW;
        }
    }

    static byte[] encode(Message m) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(m.type());
        switch (m) {
            case Control c -> {
                out.write((c.active() ? 1 : 0) | (c.positions() ? 2 : 0));
                out.write(c.block());
            }
            case Place p -> {
                out.write(p.id());
                int32(out, p.x());
                int32(out, p.y());
            }
            case Screens s -> {
                out.write(s.screens().size());
                for (ScreenInfo i : s.screens()) {
                    int32(out, i.x());
                    int32(out, i.y());
                    int16(out, i.w());
                    int16(out, i.h());
                    int16(out, i.scale());
                    out.write(i.primary() ? 1 : 0);
                    text(out, i.name(), 32);
                    text(out, i.monitor(), 64);
                }
            }
            case Status s -> {
                out.write(s.speed());
                out.write(
                        (s.acceleration() ? 1 : 0)
                                | (s.ease() ? 2 : 0)
                                | (s.locked() ? 4 : 0)
                                | (s.absoluteAll() ? 8 : 0));
                text(out, s.system(), 48);
            }
            case Position p -> {
                int32(out, p.x());
                int32(out, p.y());
                out.write(p.placeId());
                out.write(p.available() ? 1 : 0);
            }
            case ClipboardRules r -> {
                out.write((r.sends() ? 1 : 0) | (r.receives() ? 2 : 0));
                if (r.confirmKb() > 0) { // só para quem o suporta (RF-112)
                    int16(out, r.confirmKb());
                }
            }
            case ClipboardText t -> out.writeBytes(t.text().getBytes(StandardCharsets.UTF_8));
            case GlowStyle g -> {
                out.write(g.facing().ordinal());
                out.write(g.look().rgb() >> 16);
                out.write(g.look().rgb() >> 8);
                out.write(g.look().rgb());
                out.write(g.look().concentration());
                out.write(g.look().thickness());
                if (g.entry() != 0) { // só para quem o suporta (RF-112)
                    int16(out, g.entry());
                }
            }
            case GlowSpot g -> {
                int32(out, g.x());
                int32(out, g.y());
                out.write(g.level());
            }
            case ReturnGlow g -> int16(out, g.reach());
        }
        return out.toByteArray();
    }

    static Message decode(byte[] data) {
        return decode(data, MAX_SIZE);
    }

    /**
     * Lança {@link IllegalArgumentException} se os bytes não formarem uma mensagem válida (RF-121).
     */
    static Message decode(byte[] data, int maxSize) {
        if (data.length == 0 || data.length > maxSize) {
            throw new IllegalArgumentException("tamanho inválido");
        }
        ByteBuffer b = ByteBuffer.wrap(data);
        try {
            Message m =
                    switch (b.get() & 0xFF) {
                        case CONTROL -> {
                            int flags = b.get() & 0xFF;
                            yield new Control(
                                    (flags & 1) != 0,
                                    (flags & 2) != 0,
                                    range(b.get() & 0xFF, 8, 63));
                        }
                        case PLACE ->
                                new Place(
                                        b.get() & 0xFF,
                                        coordinate(b.getInt()),
                                        coordinate(b.getInt()));
                        case SCREENS -> {
                            int count = range(b.get() & 0xFF, 1, 16);
                            List<ScreenInfo> list = new ArrayList<>();
                            for (int i = 0; i < count; i++) {
                                list.add(
                                        new ScreenInfo(
                                                coordinate(b.getInt()),
                                                coordinate(b.getInt()),
                                                range(b.getShort() & 0xFFFF, 1, 32767),
                                                range(b.getShort() & 0xFFFF, 1, 32767),
                                                range(b.getShort() & 0xFFFF, 25, 1000),
                                                (b.get() & 1) != 0,
                                                text(b),
                                                text(b)));
                            }
                            yield new Screens(list);
                        }
                        case STATUS -> {
                            int speed = range(b.get() & 0xFF, 1, 20);
                            int flags = b.get() & 0xFF;
                            yield new Status(
                                    text(b),
                                    speed,
                                    (flags & 1) != 0,
                                    (flags & 2) != 0,
                                    (flags & 4) != 0,
                                    (flags & 8) != 0);
                        }
                        case POSITION ->
                                new Position(
                                        coordinate(b.getInt()),
                                        coordinate(b.getInt()),
                                        b.get() & 0xFF,
                                        (b.get() & 1) != 0);
                        case CLIPBOARD_RULES -> {
                            int flags = range(b.get() & 0xFF, 0, 3);
                            int confirmKb =
                                    b.hasRemaining()
                                            ? range(b.getShort() & 0xFFFF, 1, MAX_CLIPBOARD_KB)
                                            : 0;
                            yield new ClipboardRules((flags & 1) != 0, (flags & 2) != 0, confirmKb);
                        }
                        case CLIPBOARD_TEXT -> {
                            byte[] bytes = new byte[range(b.remaining(), 0, MAX_CLIPBOARD)];
                            b.get(bytes);
                            yield new ClipboardText(utf8(bytes));
                        }
                        case GLOW_STYLE -> {
                            Side facing = Side.values()[range(b.get() & 0xFF, 0, 3)];
                            int rgb =
                                    (b.get() & 0xFF) << 16 | (b.get() & 0xFF) << 8 | b.get() & 0xFF;
                            int concentration = range(b.get() & 0xFF, 0, 100);
                            int thickness =
                                    range(
                                            b.get() & 0xFF,
                                            Glow.Look.MIN_THICKNESS,
                                            Glow.Look.MAX_THICKNESS);
                            int entry =
                                    b.hasRemaining() ? range(b.getShort() & 0xFFFF, 1, 0xFFFF) : 0;
                            yield new GlowStyle(
                                    facing, new Glow.Look(rgb, concentration, thickness), entry);
                        }
                        case GLOW_SPOT ->
                                new GlowSpot(
                                        coordinate(b.getInt()),
                                        coordinate(b.getInt()),
                                        b.get() & 0xFF);
                        case RETURN_GLOW ->
                                new ReturnGlow(range(b.getShort() & 0xFFFF, 0, Glow.MAX_REACH));
                        default -> throw new IllegalArgumentException("tipo desconhecido");
                    };
            if (b.hasRemaining()) {
                throw new IllegalArgumentException("sobram bytes");
            }
            return m;
        } catch (BufferUnderflowException e) {
            throw new IllegalArgumentException("mensagem incompleta");
        }
    }

    /** Somente UTF-8 válido: o texto vai para a área de transferência exatamente como veio. */
    private static String utf8(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("texto inválido");
        }
    }

    private static int range(int v, int min, int max) {
        if (v < min || v > max) {
            throw new IllegalArgumentException("valor fora dos limites");
        }
        return v;
    }

    private static int coordinate(int v) {
        return range(v, -1_000_000, 1_000_000);
    }

    private static void int32(ByteArrayOutputStream out, int v) {
        out.write(v >> 24);
        out.write(v >> 16);
        out.write(v >> 8);
        out.write(v);
    }

    private static void int16(ByteArrayOutputStream out, int v) {
        out.write(v >> 8);
        out.write(v);
    }

    /** Texto em UTF-8 com até {@code max} bytes, cortado sem partir caracteres. */
    private static void text(ByteArrayOutputStream out, String s, int max) {
        String t = s == null ? "" : s;
        byte[] bytes = t.getBytes(StandardCharsets.UTF_8);
        while (bytes.length > max) {
            t = t.substring(0, t.offsetByCodePoints(0, t.codePointCount(0, t.length()) - 1));
            bytes = t.getBytes(StandardCharsets.UTF_8);
        }
        out.write(bytes.length);
        out.write(bytes, 0, bytes.length);
    }

    private static String text(ByteBuffer b) {
        byte[] bytes = new byte[range(b.get() & 0xFF, 0, 64)];
        b.get(bytes);
        // Caracteres de controle e de formatação, como os que invertem a direção do texto, não têm
        // uso aqui e poderiam falsificar a interface e o registro. Sem "<", o texto nunca começa
        // com "<html>", que o Swing mostraria como HTML, buscando imagens na rede (RF-139).
        return new String(bytes, StandardCharsets.UTF_8)
                .replaceAll("[\\p{Cntrl}\\p{Cf}<]", "")
                .strip();
    }
}
