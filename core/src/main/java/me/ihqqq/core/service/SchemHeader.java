package me.ihqqq.core.service;

import me.ihqqq.core.model.Vec3i;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;

public record SchemHeader(Vec3i size, Set<String> palette) {

    private static final long MAX_UNPACKED = 64L * 1024 * 1024;
    private static final int MAX_DEPTH = 64;

    public long volume() {
        return (long) size.x() * size.y() * size.z();
    }

    public static SchemHeader read(Path file) throws IOException {
        try (InputStream raw = new BufferedInputStream(Files.newInputStream(file));
             DataInputStream in = new DataInputStream(new Limited(new GZIPInputStream(raw)))) {
            if (in.readByte() != 10) {
                throw new IOException("Không phải file schematic NBT");
            }
            in.readUTF();
            Map<?, ?> root = compound(in, 0);
            if (root.get("Schematic") instanceof Map<?, ?> nested) {
                root = nested; // định dạng v3
            }
            Vec3i size = new Vec3i(dimension(root, "Width"), dimension(root, "Height"), dimension(root, "Length"));
            Object palette = root.get("Palette");
            if (root.get("Blocks") instanceof Map<?, ?> blocks) {
                palette = blocks.get("Palette");
            }
            if (!(palette instanceof Map<?, ?> entries)) {
                throw new IOException("Schematic không có palette");
            }
            Set<String> names = new LinkedHashSet<>();
            entries.keySet().forEach(key -> names.add((String) key));
            return new SchemHeader(size, names);
        }
    }

    private static int dimension(Map<?, ?> root, String key) throws IOException {
        if (root.get(key) instanceof Short value && value != 0) {
            return Short.toUnsignedInt(value);
        }
        throw new IOException("Thiếu kích thước " + key);
    }

    private static Map<String, Object> compound(DataInputStream in, int depth) throws IOException {
        Map<String, Object> result = new HashMap<>();
        for (byte type = in.readByte(); type != 0; type = in.readByte()) {
            String name = in.readUTF();
            result.put(name, payload(in, type, depth + 1));
        }
        return result;
    }

    private static Object payload(DataInputStream in, byte type, int depth) throws IOException {
        if (depth > MAX_DEPTH) {
            throw new IOException("NBT lồng quá sâu");
        }
        switch (type) {
            case 1 -> in.skipNBytes(1);
            case 2 -> {
                return in.readShort();
            }
            case 3, 5 -> in.skipNBytes(4);
            case 4, 6 -> in.skipNBytes(8);
            case 7 -> skipArray(in, 1);
            case 8 -> in.skipNBytes(in.readUnsignedShort());
            case 9 -> {
                byte element = in.readByte();
                int length = in.readInt();
                if (element != 0) {
                    for (int i = 0; i < length; i++) {
                        payload(in, element, depth + 1);
                    }
                }
            }
            case 10 -> {
                return compound(in, depth);
            }
            case 11 -> skipArray(in, 4);
            case 12 -> skipArray(in, 8);
            default -> throw new IOException("Kiểu NBT không hợp lệ: " + type);
        }
        return null;
    }

    private static void skipArray(DataInputStream in, int width) throws IOException {
        int length = in.readInt();
        if (length < 0) {
            throw new IOException("Độ dài mảng âm");
        }
        in.skipNBytes((long) length * width);
    }

    private static final class Limited extends FilterInputStream {
        private long count;

        private Limited(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            add(value < 0 ? 0 : 1);
            return value;
        }

        @Override
        public int read(byte[] buffer, int off, int len) throws IOException {
            int read = super.read(buffer, off, len);
            add(Math.max(read, 0));
            return read;
        }

        @Override
        public long skip(long n) throws IOException {
            long skipped = super.skip(n);
            add(skipped);
            return skipped;
        }

        private void add(long n) throws IOException {
            count += n;
            if (count > MAX_UNPACKED) {
                throw new IOException("Dữ liệu giải nén vượt giới hạn");
            }
        }
    }
}
