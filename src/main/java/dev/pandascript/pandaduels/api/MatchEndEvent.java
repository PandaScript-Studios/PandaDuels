package dev.pandascript.pandaduels.api;

import dev.pandascript.pandaduels.match.MatchResult;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** A match has ended (also cancelled ones). Fired on the global thread. */
public final class MatchEndEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();
    private final MatchResult result;

    public MatchEndEvent(MatchResult result) {
        this.result = result;
    }

    public MatchResult getResult() {
        return result;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
