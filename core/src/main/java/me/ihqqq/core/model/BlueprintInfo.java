package me.ihqqq.core.model;

/** @param maxPlacements giới hạn riêng, null là theo config, -1 là không giới hạn */
public record BlueprintInfo(String id, String fileName, Vec3i size, int blockCount, Integer maxPlacements) {

    public BlueprintInfo(String id, String fileName, Vec3i size, int blockCount) {
        this(id, fileName, size, blockCount, null);
    }

    public BlueprintInfo withMaxPlacements(Integer value) {
        return new BlueprintInfo(id, fileName, size, blockCount, value);
    }

    public UsagePolicy usage(UsagePolicy fallback) {
        return maxPlacements == null ? fallback : new UsagePolicy(maxPlacements);
    }

    /** Permission cho phép người chơi dùng bản thiết kế này. */
    public String permission() {
        return "ghostbuild.blueprint." + id;
    }
}
