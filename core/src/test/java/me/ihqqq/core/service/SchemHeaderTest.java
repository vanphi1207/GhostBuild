package me.ihqqq.core.service;

import me.ihqqq.core.model.Vec3i;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SchemHeaderTest {

    @TempDir
    Path dir;

    private static void tag(DataOutputStream out, int type, String name) throws IOException {
        out.writeByte(type);
        out.writeUTF(name);
    }

    @Test
    void readsVersion3() throws IOException {
        Path file = dir.resolve("a.schem");
        try (var out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(file)))) {
            tag(out, 10, "");
            tag(out, 10, "Schematic");
            for (String key : new String[]{"Width", "Height", "Length"}) {
                tag(out, 2, key);
                out.writeShort(2);
            }
            tag(out, 10, "Blocks");
            tag(out, 10, "Palette");
            tag(out, 3, "minecraft:stone");
            out.writeInt(0);
            out.writeByte(0); // Palette
            tag(out, 7, "Data");
            out.writeInt(8);
            out.write(new byte[8]);
            out.write(new byte[]{0, 0, 0}); // Blocks, Schematic, root
        }
        SchemHeader header = SchemHeader.read(file);
        assertEquals(new Vec3i(2, 2, 2), header.size());
        assertEquals(Set.of("minecraft:stone"), header.palette());
    }

    @Test
    void rejectsGarbage() throws IOException {
        Path file = Files.writeString(dir.resolve("b.schem"), "không phải schematic");
        assertThrows(IOException.class, () -> SchemHeader.read(file));
    }
}
