package Model.Database;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@code card-database.md} section 3 ({@code [S4-101]}): a downloaded file replaces the held one in one step, so a reader
 * (the maps are built on the JavaFX thread while the update downloads on another) sees the old file or the new one, never
 * half of one.
 *
 * <p>Partitions. Target: absent; present; in a folder that does not exist yet.</p>
 */
class AtomicFileWriteTest {

    @TempDir
    Path folder;

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private List<Path> filesIn(Path directory) throws Exception {
        try (Stream<Path> listing = Files.list(directory)) {
            return listing.toList();
        }
    }

    @Test
    @DisplayName("A new file is written and nothing else is left in the folder")
    void newFile() throws Exception {
        Path target = folder.resolve("LOB-EN.json");

        FileFetcher.writeFileAtomically(target, bytes("{\"a\":1}"));

        assertEquals("{\"a\":1}", Files.readString(target, StandardCharsets.UTF_8));
        assertEquals(List.of(target), filesIn(folder));
    }

    @Test
    @DisplayName("A held file is replaced completely")
    void heldFile_isReplaced() throws Exception {
        Path target = folder.resolve("LOB-EN.json");
        Files.writeString(target, "{\"old\":\"a much longer previous content\"}", StandardCharsets.UTF_8);

        FileFetcher.writeFileAtomically(target, bytes("{\"b\":2}"));

        assertEquals("{\"b\":2}", Files.readString(target, StandardCharsets.UTF_8));
        assertEquals(List.of(target), filesIn(folder));
    }

    @Test
    @DisplayName("The folder is created when it does not exist")
    void missingFolder_isCreated() throws Exception {
        Path target = folder.resolve("printcode").resolve("LOB-EN.json");

        FileFetcher.writeFileAtomically(target, bytes("{}"));

        assertTrue(Files.exists(target));
    }
}
