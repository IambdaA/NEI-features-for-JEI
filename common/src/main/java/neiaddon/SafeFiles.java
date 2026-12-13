package neiaddon;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Reading and writing the addon's own data files (bookmarks, favorites) so that a damaged file or a crash during a save
 * can't wipe them. Plain Java, no Minecraft classes.
 */
public final class SafeFiles {

    /** What a byte that is not UTF-8 reads as; a line holding it is damaged. */
    public static final char BAD_CHAR = '�';

    private SafeFiles() {}

    /**
     * The lines of a UTF-8 file. Bytes that are not UTF-8 read as {@link #BAD_CHAR} instead of failing the whole file, so
     * one damaged line can be skipped and the rest still loads.
     */
    public static List<String> readLines(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        String text = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
            .decode(ByteBuffer.wrap(bytes))
            .toString();
        return text.lines().toList();
    }

    public static boolean damaged(String line) {
        return line.indexOf(BAD_CHAR) >= 0;
    }

    /**
     * Writes the lines to a temp file and moves it over the file, so a crash mid-save leaves the old file whole. The old
     * file is kept as {@code <name>.bak} first.
     */
    public static void writeLines(Path file, List<String> lines) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.write(tmp, lines, StandardCharsets.UTF_8);
        if (Files.exists(file)) {
            Files.copy(file, file.resolveSibling(file.getFileName() + ".bak"), StandardCopyOption.REPLACE_EXISTING);
        }
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * Copies a file that did not load cleanly to {@code <name>.broken-<date-time>} before it is saved over. True when the
     * copy exists (or there is no file); false means the caller must not save over the file.
     */
    public static boolean keepAside(Path file) {
        if (!Files.exists(file)) return true;
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path copy = file.resolveSibling(file.getFileName() + ".broken-" + stamp);
        try {
            Files.copy(file, copy, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
