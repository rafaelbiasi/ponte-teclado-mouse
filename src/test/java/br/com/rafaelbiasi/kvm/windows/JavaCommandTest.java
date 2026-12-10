package br.com.rafaelbiasi.kvm.windows;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.Main;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class JavaCommandTest {
    @Test
    void startWithWindowsKeepsTheSettingsFolder() { // RF-79
        assertFalse(JavaCommand.startCommand(Main.class, null).contains("kvm.home"));
        String command = JavaCommand.startCommand(Main.class, "minha pasta");
        assertTrue(
                command.contains("\"-Dkvm.home=" + Path.of("minha pasta").toAbsolutePath() + "\""),
                command);
        assertTrue(command.endsWith(" " + Main.class.getName()), command);
    }
}
