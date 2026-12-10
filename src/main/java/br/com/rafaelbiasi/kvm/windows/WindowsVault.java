package br.com.rafaelbiasi.kvm.windows;

import br.com.rafaelbiasi.kvm.channel.Pairing;
import com.sun.jna.platform.win32.Crypt32Util;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Identidade do canal em um arquivo protegido pelo Windows (RF-143): só o mesmo usuário, neste
 * computador, consegue lê-lo, e uma alteração no arquivo é percebida.
 */
public final class WindowsVault implements Pairing.Vault {
    private final Path file;

    public WindowsVault(Path file) {
        this.file = file;
    }

    @Override
    public byte[] read() throws IOException {
        if (!Files.exists(file)) {
            return null;
        }
        byte[] protectedData = Files.readAllBytes(file);
        try {
            return Crypt32Util.cryptUnprotectData(protectedData);
        } catch (RuntimeException e) {
            throw new IOException("o Windows não liberou o arquivo " + file.getFileName(), e);
        }
    }

    @Override
    public void write(byte[] data) throws IOException {
        byte[] protectedData;
        try {
            protectedData = Crypt32Util.cryptProtectData(data);
        } catch (RuntimeException e) {
            throw new IOException("o Windows não protegeu o arquivo " + file.getFileName(), e);
        }
        Files.createDirectories(file.getParent());
        Path temporary = file.resolveSibling(file.getFileName() + ".novo");
        Files.write(temporary, protectedData);
        Files.move(
                temporary,
                file,
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE);
    }
}
