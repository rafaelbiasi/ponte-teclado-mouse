package br.com.rafaelbiasi.kvm.channel;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class MessageTest {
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
                        new Message.ClipboardText("Ação\r\n\tçãõ 😀 \u0000fim"));
        for (Message m : all) {
            assertEquals(m, Message.decode(Message.encode(m)));
        }
    }

    @Test
    void clipboardTextIsExactValidUtf8UpToTheLimit() { // RF-135, RF-136, EV-12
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
                () -> Message.decode(new byte[] {Message.CLIPBOARD_TEXT, (byte) 0xC3, 0x28}));
        assertThrows(
                IllegalArgumentException.class,
                () -> Message.decode(new byte[] {Message.CLIPBOARD_RULES, 4}));
    }

    @Test
    void clipboardTextNeverShowsItsContent() { // RF-138
        assertFalse(new Message.ClipboardText("senha123").toString().contains("senha"));
    }

    @Test
    void positionFitsTheSmallBlock() { // EV-10
        byte[] segment =
                new Segment(
                                Segment.DATAGRAM,
                                0,
                                Message.encode(
                                        new Message.Position(-1_000_000, 1_000_000, 1, true)))
                        .encode();
        assertTrue(segment.length <= 16, segment.length + " bytes");
    }

    @Test
    void invalidDataIsRefused() { // EV-12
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
                () -> Message.decode(new byte[] {Message.SCREENS, 17}));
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
}
