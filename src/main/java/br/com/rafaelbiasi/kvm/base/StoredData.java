package br.com.rafaelbiasi.kvm.base;

import java.io.IOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Arquivos que a aplicação grava na pasta de configurações, e sua remoção (RF-148). Arquivos de
 * outros nomes nunca são apagados: a pasta pode ter sido indicada por {@code -Dkvm.home} e conter
 * outras coisas.
 */
public final class StoredData {
    /**
     * Configurações e sua cópia temporária, identidade do canal com as cópias guardadas (RF-143),
     * registro em arquivo (RF-147) e marca de conexão em uso (RF-82).
     */
    static final Pattern OWN =
            Pattern.compile(
                    "configuracoes\\.properties(\\.tmp)?"
                            + "|canal\\.chave(\\.novo|\\.invalida(-\\d+)?)?"
                            + "|registro(\\.\\d+)?\\.txt"
                            + "|conexao\\.ativa");

    private StoredData() {}

    /**
     * Apaga os arquivos da aplicação e, se ficar vazia, a própria pasta. Devolve o que não pôde ser
     * apagado. Uma pasta mantida por conter outros arquivos não conta.
     */
    public static List<Path> erase(Path directory) {
        List<Path> kept = new ArrayList<>();
        if (!Files.isDirectory(directory)) {
            return kept;
        }
        List<Path> own;
        try (Stream<Path> files = Files.list(directory)) {
            own =
                    files.filter(f -> OWN.matcher(f.getFileName().toString()).matches())
                            .filter(Files::isRegularFile)
                            .toList();
        } catch (IOException e) {
            kept.add(directory);
            return kept;
        }
        for (Path f : own) {
            try {
                Files.deleteIfExists(f);
            } catch (IOException e) {
                kept.add(f);
            }
        }
        try {
            Files.deleteIfExists(directory);
        } catch (DirectoryNotEmptyException e) {
            // Há outros arquivos, que não são da aplicação.
        } catch (NoSuchFileException e) {
            // Já apagada.
        } catch (IOException e) {
            kept.add(directory);
        }
        return kept;
    }
}
