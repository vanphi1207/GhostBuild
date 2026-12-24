package me.ihqqq.core.service;

import me.ihqqq.core.model.Ownership;
import me.ihqqq.core.model.UsagePolicy;
import me.ihqqq.core.port.OwnershipStore;

import java.util.Optional;
import java.util.UUID;

/** Gộp hai nguồn quyền: lệnh cấp và permission. Gọi ngoài luồng chính. */
public final class AccessService {

    /** {@code remaining} = -1 là không giới hạn. */
    public record Access(int remaining, boolean viaPermission) {
    }

    private final OwnershipStore store;

    public AccessService(OwnershipStore store) {
        this.store = store;
    }

    public Optional<Access> resolve(UUID player, String blueprintId, boolean hasPermission, UsagePolicy policy) {
        Optional<Access> granted = store.find(player, blueprintId)
                .map(Ownership::remaining)
                .map(remaining -> new Access(remaining, false));
        if (!hasPermission || granted.map(a -> a.remaining() != 0).orElse(false)) {
            return granted;
        }
        int remaining = policy.maxPlacements() < 0
                ? -1 : store.permissionUses(player, blueprintId, policy.maxPlacements());
        return Optional.of(new Access(remaining, true));
    }
}
