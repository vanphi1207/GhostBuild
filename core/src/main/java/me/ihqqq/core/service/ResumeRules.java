package me.ihqqq.core.service;

import me.ihqqq.core.model.Placement;

import java.util.Optional;

/** Quyết định hình chiếu đã cất được hiện lại thế nào theo quyền <em>hiện tại</em>. */
public final class ResumeRules {

    public enum Mode { UNLIMITED, PAID, PREVIEW }

    private ResumeRules() {
    }

    public static boolean expired(long savedAt, long now, int keepMinutes) {
        return now - savedAt >= keepMinutes * 60_000L;
    }

    /**
     * @param access null nếu người chơi không còn quyền nào
     * @param paid   vị trí đã trừ lượt trong database
     * @return rỗng nếu không được hiện lại
     */
    public static Optional<Mode> decide(Placement saved, AccessService.Access access,
                                        Optional<Placement> paid, boolean admin) {
        if (access != null && access.remaining() < 0) {
            return Optional.of(Mode.UNLIMITED);
        }
        if (access != null && paid.filter(site -> sameSpot(site, saved)).isPresent()) {
            return Optional.of(Mode.PAID);
        }
        if (access != null && access.remaining() > 0) {
            return Optional.of(Mode.PREVIEW);
        }
        return admin ? Optional.of(Mode.UNLIMITED) : Optional.empty();
    }

    private static boolean sameSpot(Placement a, Placement b) {
        return a.world().equals(b.world()) && a.origin().equals(b.origin())
                && a.mirror() == b.mirror() && a.rotation() == b.rotation();
    }
}
