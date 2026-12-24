package me.ihqqq.core.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.regex.Pattern;

public final class SchematicFiles {

    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}_ .-]{1,100}\\.schem");

    private final Path directory;
    private final long maxBytes;

    public SchematicFiles(Path directory, long maxBytes) {
        this.directory = directory;
        this.maxBytes = maxBytes;
    }

    public Path resolve(String name) throws IOException {
        if (!NAME.matcher(name).matches() || name.contains("..")) {
            throw new IOException("Tên file không hợp lệ: " + name);
        }
        Path file;
        try {
            file = directory.resolve(name);
        } catch (InvalidPathException e) {
            throw new IOException("Tên file không hợp lệ: " + name, e);
        }
        if (!Files.isRegularFile(file)) {
            throw new IOException("Không tìm thấy file: " + name);
        }
        if (!file.toRealPath().startsWith(directory.toRealPath())) {
            throw new IOException("File nằm ngoài thư mục schematic: " + name);
        }
        if (Files.size(file) > maxBytes) {
            throw new IOException("File vượt giới hạn " + maxBytes + " byte: " + name);
        }
        return file;
    }
}
