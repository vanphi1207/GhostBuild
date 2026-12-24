package me.ihqqq.core.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SchematicFilesTest {

    @TempDir
    Path dir;

    @Test
    void acceptsOnlySafeSmallSchemFiles() throws IOException {
        Files.write(dir.resolve("nhà gỗ.schem"), new byte[10]);
        Files.write(dir.resolve("big.schem"), new byte[200]);
        SchematicFiles files = new SchematicFiles(dir, 100);
        assertEquals(dir.resolve("nhà gỗ.schem"), files.resolve("nhà gỗ.schem"));
        for (String bad : new String[]{"../x.schem", "a/b.schem", "x.txt", "big.schem", "missing.schem"}) {
            assertThrows(IOException.class, () -> files.resolve(bad), bad);
        }
    }
}
