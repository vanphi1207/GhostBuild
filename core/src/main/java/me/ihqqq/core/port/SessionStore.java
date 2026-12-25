package me.ihqqq.core.port;

import me.ihqqq.core.model.Placement;

import java.util.Optional;
import java.util.UUID;

/** Hình chiếu tạm cất khi chủ nhân thoát. Chặn luồng, không gọi trên luồng chính. */
public interface SessionStore {

    record Saved(Placement placement, long savedAt) {
    }

    void suspend(UUID player, Placement placement, long now);

    Optional<Saved> suspended(UUID player);

    void discard(UUID player);

    /** Xóa vĩnh viễn những bản cất từ trước mốc này. */
    void purge(long before);
}
