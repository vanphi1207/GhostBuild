package me.ihqqq.core.config;

import java.util.function.Consumer;
import java.util.function.Function;

/** @param shape true: vẽ đúng hình dạng công trình khi ngắm; false: chỉ khung hộp */
public record AimSettings(boolean shape, int maxBoxes, boolean glow, Camera camera) {

    /** PACKET: chỉ client bay lên; TELEPORT: dịch chuyển thật; OFF: ngắm tại chỗ. */
    public enum Camera { PACKET, TELEPORT, OFF }

    private static Camera camera(Object value, Consumer<String> warn) {
        String text = String.valueOf(value).toLowerCase(java.util.Locale.ROOT);
        return switch (text) {
            case "packet", "true" -> Camera.PACKET;
            case "teleport" -> Camera.TELEPORT;
            case "off", "false" -> Camera.OFF;
            default -> {
                warn.accept("aim.overview = " + value + " không hợp lệ, dùng packet");
                yield Camera.PACKET;
            }
        };
    }

    public static AimSettings read(Function<String, Object> source, Consumer<String> warn) {
        String preview = String.valueOf(source.apply("aim.preview"));
        if (!preview.equalsIgnoreCase("shape") && !preview.equalsIgnoreCase("outline")) {
            warn.accept("aim.preview = " + preview + " không hợp lệ, dùng shape");
            preview = "shape";
        }
        int maxBoxes = 300;
        if (source.apply("aim.max-boxes") instanceof Integer n && n > 0) {
            maxBoxes = n;
        } else {
            warn.accept("aim.max-boxes không hợp lệ, dùng 300");
        }
        return new AimSettings(preview.equalsIgnoreCase("shape"), maxBoxes,
                !Boolean.FALSE.equals(source.apply("aim.glow")),
                camera(source.apply("aim.overview"), warn));
    }
}
