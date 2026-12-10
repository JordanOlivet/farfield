package io.lakio.farfield.core.preview;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PreviewFolderTest {

    @Test
    void deletesEveryTileOfEveryLevelAndCountsThem(@TempDir Path store) throws IOException {
        Path preview = store.resolve("preview");
        Files.createDirectories(preview.resolve("L0"));
        Files.createDirectories(preview.resolve("L3"));
        Files.writeString(preview.resolve("L0").resolve("t.-1.-1.ffp"), "tile");
        Files.writeString(preview.resolve("L0").resolve("t.2.0.ffp"), "tile");
        Files.writeString(preview.resolve("L3").resolve("t.0.0.ffp"), "tile");
        Files.writeString(preview.resolve("feature-costs.bin"), "costs");
        Files.writeString(store.resolve("block_states.txt"), "keys");

        assertEquals(4, PreviewFolder.delete(preview));

        assertFalse(Files.exists(preview));
        assertTrue(Files.exists(store.resolve("block_states.txt")), "only the preview goes");
    }

    @Test
    void aStoreWithoutAPreviewHasNothingToDelete(@TempDir Path store) throws IOException {
        assertEquals(0, PreviewFolder.delete(store.resolve("preview")));
    }
}
