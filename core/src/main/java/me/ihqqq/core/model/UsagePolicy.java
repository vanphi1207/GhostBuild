package me.ihqqq.core.model;

/** Số lượt đặt khi mua. {@code maxPlacements} = -1 nghĩa là không giới hạn. */
public record UsagePolicy(int maxPlacements) {
    public static final UsagePolicy UNLIMITED = new UsagePolicy(-1);
}
