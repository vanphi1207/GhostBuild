package me.ihqqq.api.event;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

public final class PlacementCheckEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();
    private final Player player;
    private final String blueprintId;
    private final Location min;
    private final Location max;
    private boolean cancelled;

    public PlacementCheckEvent(Player player, String blueprintId, Location min, Location max) {
        this.player = player;
        this.blueprintId = blueprintId;
        this.min = min;
        this.max = max;
    }

    public Player player() {
        return player;
    }

    public String blueprintId() {
        return blueprintId;
    }

    public Location min() {
        return min.clone();
    }

    public Location max() {
        return max.clone();
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
