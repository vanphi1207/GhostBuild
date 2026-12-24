package me.ihqqq.core.port;

import me.ihqqq.core.model.Ownership;
import me.ihqqq.core.model.Placement;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Truy vấn chặn luồng, không gọi trên luồng chính. Lỗi database ném unchecked exception. */
public interface OwnershipStore {
    /** Quyền được cấp bằng lệnh. */
    Optional<Ownership> find(UUID player, String blueprintId);

    List<Ownership> list(UUID player);

    /** Cấp quyền, cộng dồn số lượt. false nếu đã có quyền không giới hạn. */
    boolean grant(UUID player, String blueprintId, int uses);

    /** Thu hồi quyền cấp bằng lệnh và vị trí đã lưu. */
    boolean revoke(UUID player, String blueprintId);

    /** Số lượt còn lại của người dùng bằng permission; chỉ cấp {@code uses} ở lần đầu. */
    int permissionUses(UUID player, String blueprintId, int uses);

    /** Trừ một lượt và lưu vị trí. false nếu hết lượt. */
    boolean confirm(UUID player, Placement placement, boolean viaPermission);

    Optional<Placement> site(UUID player, String blueprintId);
}
