package me.ihqqq.api.event;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

public final class BlueprintRegisteredEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();
    private final String blueprintId;

    public BlueprintRegisteredEvent(String blueprintId) {
        this.blueprintId = blueprintId;
    }

    public String blueprintId() {
        return blueprintId;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
