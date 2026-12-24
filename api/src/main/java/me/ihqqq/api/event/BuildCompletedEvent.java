package me.ihqqq.api.event;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

public final class BuildCompletedEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();
    private final UUID player;
    private final String blueprintId;

    public BuildCompletedEvent(UUID player, String blueprintId) {
        this.player = player;
        this.blueprintId = blueprintId;
    }

    public UUID player() {
        return player;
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
