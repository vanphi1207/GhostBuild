package me.ihqqq.core.service;

import me.ihqqq.core.config.Settings;
import me.ihqqq.core.model.Blueprint;
import me.ihqqq.core.port.SchematicLoader;

import java.io.IOException;
import java.nio.file.Path;

public final class ImportService {

    public record Preflight(Path file, SchemHeader header) {
    }

    private final Settings settings;
    private final SchematicFiles files;
    private final SchematicLoader loader;

    public ImportService(Settings settings, Path directory, SchematicLoader loader) {
        this.settings = settings;
        this.files = new SchematicFiles(directory, settings.maxFileKb() * 1024L);
        this.loader = loader;
    }

    public Preflight preflight(String fileName) throws IOException {
        Path file = files.resolve(fileName);
        SchemHeader header = SchemHeader.read(file);
        if (header.volume() > settings.maxVolume()) {
            throw new IOException("Thể tích " + header.volume() + " vượt giới hạn " + settings.maxVolume());
        }
        return new Preflight(file, header);
    }

    public Blueprint load(Preflight preflight) throws IOException {
        Blueprint blueprint = loader.load(preflight.file());
        if (blueprint.blockCount() > settings.maxBlocks()) {
            throw new IOException("Số block " + blueprint.blockCount() + " vượt giới hạn " + settings.maxBlocks());
        }
        if (blueprint.blockCount() == 0) {
            throw new IOException("Schematic không có block nào");
        }
        return blueprint.trimmed();
    }
}
