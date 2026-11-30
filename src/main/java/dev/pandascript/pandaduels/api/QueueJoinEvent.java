package dev.pandascript.pandaduels.api;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** A player is about to join a queue. Cancel to stop them. Fired on the player's thread. */
public final class QueueJoinEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();
    private final Player player;
    private final String kit;
    private final boolean ranked;
    private boolean cancelled;

    public QueueJoinEvent(Player player, String kit, boolean ranked) {
        this.player = player;
        this.kit = kit;
        this.ranked = ranked;
    }

    public Player getPlayer() {
        return player;
    }

    public String getKit() {
        return kit;
    }

    public boolean isRanked() {
        return ranked;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean c) {
        this.cancelled = c;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
