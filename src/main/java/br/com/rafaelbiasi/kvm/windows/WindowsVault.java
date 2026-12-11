package br.com.rafaelbiasi.kvm.windows;

import br.com.rafaelbiasi.kvm.channel.Pairing;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import com.sun.jna.platform.win32.Crypt32Util;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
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
            throw new IOException(Texts.get("vault.notUnprotected", file.getFileName()), e);
        }
    }

    @Override
    public void write(byte[] data) throws IOException {
        byte[] protectedData;
        try {
            protectedData = Crypt32Util.cryptProtectData(data);
        } catch (RuntimeException e) {
            throw new IOException(Texts.get("vault.notProtected", file.getFileName()), e);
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

    /**
     * Renomeia o arquivo para {@code canal.chave.invalida}, ou {@code -2}, {@code -3}... se já
     * houver um guardado antes, que também é mantido (RF-143).
     */
    @Override
    public String setAside() throws IOException {
        for (int i = 1; i <= 100; i++) {
            Path kept =
                    file.resolveSibling(file.getFileName() + ".invalida" + (i == 1 ? "" : "-" + i));
            try {
                Files.move(file, kept);
                return kept.getFileName().toString();
            } catch (FileAlreadyExistsException e) {
                // Guardado antes: tenta o próximo nome.
            }
        }
        throw new IOException(Texts.get("vault.tooManyCopies", file.getFileName()));
    }
}
