package br.com.rafaelbiasi.kvm.channel;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class MessageTest {
    /** O byte do tipo, para montar mensagens à mão. */
    private static byte id(Message.Kind kind) {
        return (byte) kind.id;
    }

    @Test
    void everyMessageSurvivesEncoding() {
        List<Message> all =
                List.of(
                        new Message.Control(true, false, 16),
                        new Message.Place(255, -1920, 1079),
                        new Message.Screens(
                                List.of(
                                        new Message.ScreenInfo(
                                                -1920,
                                                0,
                                                1920,
                                                1080,
                                                150,
                                                false,
                                                "DISPLAY2",
                                                "Monitor"),
                                        new Message.ScreenInfo(
                                                0, 0, 2560, 1440, 100, true, "DISPLAY1", ""))),
                        new Message.Status("Windows 11", 10, true, false, true, false),
                        new Message.Position(-5, 7, 3, false),
                        new Message.ClipboardRules(true, false),
                        new Message.ClipboardRules(false, true, Message.MAX_CLIPBOARD_KB),
                        new Message.GlowStyle(
                                br.com.rafaelbiasi.kvm.core.Side.UP,
                                new br.com.rafaelbiasi.kvm.core.Glow.Look(0xABCDEF, 100, 200)),
                        new Message.GlowStyle(
                                br.com.rafaelbiasi.kvm.core.Side.LEFT,
                                new br.com.rafaelbiasi.kvm.core.Glow.Look(0x3AA0FF, 75, 12),
                                0xFFFF),
                        new Message.GlowSpot(-5, 1079, 200),
                        new Message.ReturnGlow(1000),
                        new Message.ReturnGlow(0),
                        new Message.ClipboardText("Ação\r\n\tçãõ 😀 \u0000fim"),
                        new Message.FileRules(true, false),
                        new Message.FileRules(false, true, 256),
                        new Message.FileOffer(
                                -5L, Message.MAX_FILE, new byte[32], "relatório 😀.pdf"),
                        new Message.FileAnswer(Long.MAX_VALUE, Message.FileStatus.ACCEPTED, 12345),
                        new Message.FileAnswer(1, Message.FileStatus.CANCELLED),
                        new Message.FileData(3, 16384, new byte[] {1, 2, 3}),
                        new Message.FileCancel(-1),
                        new Message.Arrival(
                                br.com.rafaelbiasi.kvm.core.Side.RIGHT, -1920, 1079, 0xFF8A1E));
        for (Message m : all) {
            assertEquals(m, Message.decode(Message.encode(m), Message.MAX_FILE_MESSAGE));
        }
        // Uma mensagem ou um tipo novo precisa de um exemplo acima.
        Set<Class<?>> covered = new HashSet<>();
        Set<Message.Kind> kinds = EnumSet.noneOf(Message.Kind.class);
        for (Message m : all) {
            covered.add(m.getClass());
            kinds.add(Message.kind(m));
        }
        assertEquals(Set.of(Message.class.getPermittedSubclasses()), covered);
        assertEquals(EnumSet.allOf(Message.Kind.class), kinds);
    }

    @Test
    void eachKindHasItsOwnNumber() { // Anexo B
        Set<Integer> ids = new HashSet<>();
        for (Message.Kind k : Message.Kind.values()) {
            assertTrue(k.id > 0 && k.id < 256, k + " cabe em um byte");
            assertTrue(ids.add(k.id), k + " repete um número");
            assertEquals(k, Message.Kind.of(k.id));
        }
        assertNull(Message.Kind.of(0));
        assertThrows(IllegalArgumentException.class, () -> Message.decode(new byte[] {0}));
    }

    @Test
    void fileMessagesOutsideTheLimitsAreRefused() { // RF-121, RF-158
        byte[] offer = Message.encode(new Message.FileOffer(1, 10, new byte[32], "a.txt"));
        offer[9] = 0x7F; // tamanho acima de 64 MB
        assertThrows(IllegalArgumentException.class, () -> Message.decode(offer));
        byte[] big = Message.encode(new Message.FileData(1, 0, new byte[Message.FILE_CHUNK + 1]));
        assertThrows(
                IllegalArgumentException.class,
                () -> Message.decode(big, Message.MAX_FILE_MESSAGE),
                "parte maior que o limite");
        byte[] one = Message.encode(new Message.FileData(1, 0, new byte[1]));
        assertThrows(
                IllegalArgumentException.class,
                () -> Message.decode(Arrays.copyOf(one, one.length - 1)),
                "parte vazia");
        byte[] answer = Message.encode(new Message.FileAnswer(1, Message.FileStatus.DONE));
        answer[9] = 99;
        assertThrows(IllegalArgumentException.class, () -> Message.decode(answer));
    }

    @Test
    void receivedFileNameIsPlainText() { // RF-139, RF-160
        byte[] bytes =
                Message.encode(
                        new Message.FileOffer(1, 1, new byte[32], "<html>a\u202Eb\u0007.txt"));
        Message.FileOffer o = (Message.FileOffer) Message.decode(bytes);
        assertEquals("html>ab.txt", o.name());
        assertFalse(o.toString().contains("html"), "o registro não mostra o nome cru");
        assertFalse(new Message.FileData(1, 0, "segredo".getBytes()).toString().contains("seg"));
    }

    @Test
    void confirmationLimitGoesOnlyWhenPresentAndWithinBounds() { // RF-136, RF-154, RF-121
        assertArrayEquals(
                new byte[] {id(Message.Kind.CLIPBOARD_RULES), 3},
                Message.encode(new Message.ClipboardRules(true, true)),
                "sem o limite, igual ao formato anterior");
        assertEquals(
                new Message.ClipboardRules(true, false, 0),
                Message.decode(new byte[] {id(Message.Kind.CLIPBOARD_RULES), 1}));
        assertEquals(
                new Message.ClipboardRules(true, true, 300),
                Message.decode(new byte[] {id(Message.Kind.CLIPBOARD_RULES), 3, 1, 44}));
        for (byte[] invalid :
                new byte[][] {
                    {id(Message.Kind.CLIPBOARD_RULES), 3, 0, 0},
                    {id(Message.Kind.CLIPBOARD_RULES), 3, 0x10, 1},
                    {id(Message.Kind.CLIPBOARD_RULES), 3, 1}
                }) {
            assertThrows(IllegalArgumentException.class, () -> Message.decode(invalid));
        }
    }

    @Test
    void entryScreensGoWithTheGlowLookOnlyWhenChosen() { // RF-155, RF-112, RF-121
        br.com.rafaelbiasi.kvm.core.Glow.Look look =
                new br.com.rafaelbiasi.kvm.core.Glow.Look(0x3AA0FF, 75, 12);
        byte[] before =
                Message.encode(new Message.GlowStyle(br.com.rafaelbiasi.kvm.core.Side.LEFT, look));
        assertEquals(7, before.length, "sem as telas, igual ao formato anterior");
        byte[] withEntry = Arrays.copyOf(before, 9);
        withEntry[8] = 0b101;
        assertEquals(
                new Message.GlowStyle(br.com.rafaelbiasi.kvm.core.Side.LEFT, look, 0b101),
                Message.decode(withEntry));
        byte[] zero = Arrays.copyOf(before, 9);
        assertThrows(IllegalArgumentException.class, () -> Message.decode(zero));
    }

    @Test
    void clipboardTextIsExactValidUtf8UpToTheLimit() { // RF-135, RF-136, RF-121
        String big = "é".repeat(Message.MAX_CLIPBOARD / 2);
        byte[] bytes = Message.encode(new Message.ClipboardText(big));
        assertThrows(
                IllegalArgumentException.class, () -> Message.decode(bytes), "só em segundo plano");
        assertEquals(new Message.ClipboardText(big), Message.decode(bytes, Message.MAX_BULK_SIZE));
        byte[] tooBig = Message.encode(new Message.ClipboardText(big + "a"));
        assertThrows(
                IllegalArgumentException.class,
                () -> Message.decode(tooBig, Message.MAX_BULK_SIZE + 1));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        Message.decode(
                                new byte[] {id(Message.Kind.CLIPBOARD_TEXT), (byte) 0xC3, 0x28}));
        assertThrows(
                IllegalArgumentException.class,
                () -> Message.decode(new byte[] {id(Message.Kind.CLIPBOARD_RULES), 4}));
    }

    @Test
    void clipboardTextNeverShowsItsContent() { // RF-138
        assertFalse(new Message.ClipboardText("senha123").toString().contains("senha"));
    }

    @Test
    void invalidDataIsRefused() { // RF-121
        byte[] place = Message.encode(new Message.Place(1, 2, 3));
        assertThrows(
                IllegalArgumentException.class,
                () -> Message.decode(Arrays.copyOf(place, place.length - 1)));
        assertThrows(
                IllegalArgumentException.class,
                () -> Message.decode(Arrays.copyOf(place, place.length + 1)));
        byte[] far = Message.encode(new Message.Place(1, 0, 0));
        far[2] = 0x7F; // x muito além de qualquer tela
        assertThrows(IllegalArgumentException.class, () -> Message.decode(far));
        assertThrows(IllegalArgumentException.class, () -> Message.decode(new byte[] {42}));
        assertThrows(
                IllegalArgumentException.class,
                () -> Message.decode(new byte[] {id(Message.Kind.SCREENS), 17}));
        assertThrows(
                IllegalArgumentException.class,
                () -> Message.decode(new byte[] {id(Message.Kind.RETURN_GLOW), 0x03, (byte) 0xE9}),
                "alcance acima de 1000 px");
    }

    @Test
    void textIsCutWithoutBreakingCharactersAndWithoutControlCharacters() {
        String name = "Tela\n" + "ç".repeat(40);
        Message.Screens s =
                new Message.Screens(
                        List.of(new Message.ScreenInfo(0, 0, 800, 600, 100, true, name, "")));
        String received =
                ((Message.Screens) Message.decode(Message.encode(s))).screens().getFirst().name();
        assertTrue(received.startsWith("Telaç"));
        assertTrue(received.chars().allMatch(c -> c == 'ç' || Character.isLetter(c)));
    }

    @Test
    void receivedTextIsNeverShownAsHtml() { // RF-139
        String html = " <html><img src=file://servidor/a>";
        Message status = new Message.Status(html, 10, false, false, false, false);
        Message screens =
                new Message.Screens(
                        List.of(new Message.ScreenInfo(0, 0, 800, 600, 100, true, html, html)));
        Message.Status st = (Message.Status) Message.decode(Message.encode(status));
        Message.ScreenInfo screen =
                ((Message.Screens) Message.decode(Message.encode(screens))).screens().getFirst();
        for (String text : List.of(st.system(), screen.name(), screen.monitor())) {
            assertFalse(text.contains("<"), text);
            assertTrue(text.startsWith("html>"), text);
        }
    }

    @Test
    void receivedTextLosesDirectionOverrides() { // RF-139
        String spoofed = "Windows\u202Eeboda\u200F";
        Message.Status st =
                (Message.Status)
                        Message.decode(
                                Message.encode(
                                        new Message.Status(
                                                spoofed, 10, false, false, false, false)));
        assertEquals("Windowseboda", st.system());
    }

    @Test
    void changedOrRandomBytesAreRefusedOnlyAsInvalid() { // RF-121
        List<Message> samples =
                List.of(
                        new Message.Control(true, true, 16),
                        new Message.Place(3, 100, -100),
                        new Message.Screens(
                                List.of(
                                        new Message.ScreenInfo(
                                                0, 0, 1920, 1080, 100, true, "DISPLAY1", "Tela"))),
                        new Message.Status("Windows 11", 10, true, false, false, true),
                        new Message.Position(1, 2, 3, true),
                        new Message.ClipboardRules(true, true),
                        new Message.ClipboardText("texto çã 😀"));
        Random random = new Random(31);
        int accepted = 0;
        for (int i = 0; i < 50_000; i++) {
            byte[] data;
            if (i % 5 == 0) {
                data = new byte[random.nextInt(40)];
                random.nextBytes(data);
            } else {
                data = Message.encode(samples.get(random.nextInt(samples.size())));
                switch (random.nextInt(3)) {
                    case 0 -> data[random.nextInt(data.length)] = (byte) random.nextInt(256);
                    case 1 -> data = Arrays.copyOf(data, random.nextInt(data.length + 1));
                    default -> {
                        data = Arrays.copyOf(data, data.length + 1 + random.nextInt(8));
                        data[data.length - 1] = (byte) random.nextInt(256);
                    }
                }
            }
            try {
                Message m =
                        Message.decode(
                                data,
                                random.nextBoolean() ? Message.MAX_SIZE : Message.MAX_BULK_SIZE);
                accepted++;
                assertNotNull(Message.encode(m), "o que é aceito também pode ser enviado");
            } catch (IllegalArgumentException expected) {
                // recusado como inválido: o esperado
            }
        }
        assertTrue(accepted > 0, "alterações em campos livres continuam válidas");
    }
}
