package me.ihqqq.core.config;

import java.util.function.Consumer;
import java.util.function.Function;

/** @param shape true: vẽ đúng hình dạng công trình khi ngắm; false: chỉ khung hộp */
public record AimSettings(boolean shape, int maxBoxes, boolean glow) {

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
                !Boolean.FALSE.equals(source.apply("aim.glow")));
    }
}
