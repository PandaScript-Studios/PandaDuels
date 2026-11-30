package dev.pandascript.pandaduels.api;

import dev.pandascript.pandaduels.match.Match;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** A match has started its first countdown. Fired on the global thread. */
public final class MatchStartEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();
    private final Match match;

    public MatchStartEvent(Match match) {
        this.match = match;
    }

    public Match getMatch() {
        return match;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
