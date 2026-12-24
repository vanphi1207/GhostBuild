package me.ihqqq.paper.adapter;

import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormats;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardReader;
import com.sk89q.worldedit.math.BlockVector3;
import me.ihqqq.core.model.BlockState;
import me.ihqqq.core.model.Blueprint;
import me.ihqqq.core.model.Vec3i;
import me.ihqqq.core.port.SchematicLoader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

public final class WorldEditSchematicLoader implements SchematicLoader {

    @Override
    public Blueprint load(Path file) throws IOException {
        ClipboardFormat format = ClipboardFormats.findByFile(file.toFile());
        if (format == null) {
            throw new IOException("WorldEdit không nhận ra định dạng file");
        }
        try (InputStream in = Files.newInputStream(file);
             ClipboardReader reader = format.getReader(in)) {
            Clipboard clipboard = reader.read();
            BlockVector3 min = clipboard.getMinimumPoint();
            BlockVector3 size = clipboard.getDimensions();
            Blueprint.Builder builder = Blueprint.builder(new Vec3i(size.x(), size.y(), size.z()));
            for (int y = 0; y < size.y(); y++) {
                for (int z = 0; z < size.z(); z++) {
                    for (int x = 0; x < size.x(); x++) {
                        String state = clipboard.getBlock(min.add(x, y, z)).getAsString();
                        builder.set(x, y, z, BlockState.parse(state));
                    }
                }
            }
            return builder.build();
        }
    }
}
