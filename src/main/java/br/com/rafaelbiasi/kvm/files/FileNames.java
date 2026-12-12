package br.com.rafaelbiasi.kvm.files;

import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.regex.Pattern;

/**
 * Nomes dos arquivos recebidos (RF-160). O nome vem do outro computador e é um dado: dele sobra só
 * um nome simples, que não aponta para fora da pasta, e um arquivo existente nunca é substituído.
 */
final class FileNames {
    /** Maior nome gravado, em caracteres, com a extensão. */
    static final int MAX_LENGTH = 200;

    /** Maior extensão mantida ao encurtar um nome longo. */
    private static final int MAX_EXTENSION = 20;

    /**
     * Separadores de pastas, unidade e fluxos alternativos do NTFS ({@code :}), os demais
     * caracteres proibidos no Windows e os de controle e de formatação, como os que invertem a
     * direção do texto e disfarçariam a extensão.
     */
    private static final Pattern FORBIDDEN = Pattern.compile("[\\p{Cntrl}\\p{Cf}<>:\"/\\\\|?*]");

    /** Nomes de dispositivos do Windows, que não podem ser arquivos, mesmo com extensão. */
    private static final Pattern RESERVED =
            Pattern.compile("(?i)(CON|PRN|AUX|NUL|COM[0-9¹²³]|LPT[0-9¹²³]|CONIN\\$|CONOUT\\$)");

    private FileNames() {}

    /**
     * Nome simples a partir do recebido: só o último trecho de um caminho, sem caracteres
     * proibidos, sem pontos e espaços nas pontas (o Windows ignora os do fim, e {@code ..} deixa de
     * ser a pasta de cima) e sem nomes de dispositivos.
     */
    static String safe(String received) {
        String n = received == null ? "" : received;
        n = n.substring(Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\')) + 1);
        n = FORBIDDEN.matcher(n).replaceAll("_");
        n = n.replaceAll("^[. ]+|[. ]+$", "");
        if (n.isEmpty()) {
            n = Texts.get("files.unnamed");
        }
        int dot = n.indexOf('.');
        if (RESERVED.matcher((dot < 0 ? n : n.substring(0, dot)).strip()).matches()) {
            n = "_" + n;
        }
        return shorten(n);
    }

    /** Até {@link #MAX_LENGTH} caracteres, mantendo a extensão e sem partir caracteres. */
    private static String shorten(String n) {
        if (n.length() <= MAX_LENGTH) {
            return n;
        }
        String extension = extension(n);
        if (extension.length() > MAX_EXTENSION) {
            extension = "";
        }
        int keep = MAX_LENGTH - extension.length();
        if (Character.isHighSurrogate(n.charAt(keep - 1))) {
            keep--;
        }
        return n.substring(0, keep) + extension;
    }

    /** A extensão com o ponto, ou vazio. */
    static String extension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(dot) : "";
    }

    /** O nome, ou com {@code (n)} antes da extensão, como {@code foto (1).png}. */
    static String numbered(String name, int n) {
        if (n == 0) {
            return name;
        }
        String extension = extension(name);
        return name.substring(0, name.length() - extension.length()) + " (" + n + ")" + extension;
    }

    /**
     * Dá ao arquivo completo {@code partial}, que está em {@code folder}, o nome {@code name}, já
     * limpo por {@link #safe}, ou o primeiro numerado livre. Nunca substitui um arquivo existente:
     * a mudança de nome sem substituição falha se o nome já existir.
     */
    static Path place(Path folder, String name, Path partial) throws IOException {
        Path dir = folder.toAbsolutePath().normalize();
        for (int n = 0; n < 10_000; n++) {
            Path target;
            try {
                target = dir.resolve(numbered(name, n)).normalize();
            } catch (InvalidPathException e) {
                throw new IOException(e.getMessage(), e);
            }
            // Defesa a mais: o nome limpo nunca sai da pasta.
            if (!dir.equals(target.getParent())) {
                throw new IOException(Texts.get("files.outsideFolder"));
            }
            if (Files.exists(target)) {
                continue;
            }
            try {
                return Files.move(partial, target);
            } catch (FileAlreadyExistsException e) {
                // Criado agora por outro programa: tenta o próximo número.
            }
        }
        throw new IOException(Texts.get("files.noName"));
    }
}
