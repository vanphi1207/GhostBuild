package me.ihqqq.core.config;

import me.ihqqq.core.model.UsagePolicy;

import java.util.function.Consumer;
import java.util.function.Function;

public record OwnershipSettings(UsagePolicy usage) {

    public static OwnershipSettings read(Function<String, Object> source, Consumer<String> warn) {
        String mode = String.valueOf(source.apply("ownership.usage.mode"));
        if (mode.equalsIgnoreCase("LIMITED")) {
            if (source.apply("ownership.usage.max-placements") instanceof Integer n && n > 0) {
                return new OwnershipSettings(new UsagePolicy(n));
            }
            warn.accept("ownership.usage.max-placements không hợp lệ, dùng 3");
            return new OwnershipSettings(new UsagePolicy(3));
        }
        if (!mode.equalsIgnoreCase("UNLIMITED")) {
            warn.accept("ownership.usage.mode = " + mode + " không hợp lệ, dùng UNLIMITED");
        }
        return new OwnershipSettings(UsagePolicy.UNLIMITED);
    }
}
