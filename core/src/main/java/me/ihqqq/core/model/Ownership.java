package me.ihqqq.core.model;

import java.util.UUID;

public record Ownership(UUID player, String blueprintId, int remaining) {

    public boolean limited() {
        return remaining >= 0;
    }
}
