package dev.pandascript.pandaduels.match;

import dev.pandascript.pandaduels.player.PlayerSnapshot;
import org.bukkit.Location;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/** One player in a match. Fields are only touched while holding the match's lock. */
public final class MatchPlayer {

    final UUID uuid;
    final String name;
    final int team;
    boolean alive = true;
    boolean connected = true;
    /** Left for good (forfeit, timed out). Never comes back in later rounds. */
    boolean forfeited;
    /** Already restored and sent to the lobby. */
    boolean finished;
    boolean ready;
    boolean prepared;
    /** A round started while they were disconnected: they get the kit when they come back. */
    boolean needsKit;
    int hits;
    int combo;
    int bestCombo;
    int potions;
    int kills;
    int deaths;
    long lastHitAt;
    UUID lastAttacker;
    long leftAt;
    int eloBefore;
    int eloAfter;
    int playedBefore;
    double healthLeft;
    ItemStack[] finalInventory;
    PlayerSnapshot snapshot;
    String snapshotData;
    Location spawn;

    MatchPlayer(UUID uuid, String name, int team) {
        this.uuid = uuid;
        this.name = name;
        this.team = team;
    }

    public UUID uuid() {
        return uuid;
    }

    public String name() {
        return name;
    }

    public int team() {
        return team;
    }

    public boolean alive() {
        return alive;
    }

    public int hits() {
        return hits;
    }
}
