package me.ihqqq.core.port;

import me.ihqqq.core.model.Blueprint;

import java.io.IOException;
import java.nio.file.Path;

public interface SchematicLoader {
    Blueprint load(Path file) throws IOException;
}
