package dev.pandascript.pandaduels.player;

import dev.pandascript.pandaduels.storage.StatsRow;
import org.bukkit.inventory.ItemStack;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** An online player's duel data. Stats rows are never edited here, only replaced by {@link #setStats}. */
public final class Profile {

    private final UUID uuid;
    private volatile String name;
    private final int startElo;
    private final Map<String, StatsRow> stats = new ConcurrentHashMap<>();
    private final Map<String, ItemStack[]> layouts = new ConcurrentHashMap<>();
    private volatile boolean requests = true;
    private volatile boolean partyChat;
    private volatile boolean loaded;

    public Profile(UUID uuid, String name, int startElo) {
        this.uuid = uuid;
        this.name = name;
        this.startElo = startElo;
    }

    public UUID uuid() {
        return uuid;
    }

    public String name() {
        return name;
    }

    public void name(String n) {
        this.name = n;
    }

    public StatsRow statsOrNull(String kit) {
        return stats.get(kit);
    }

    public Map<String, StatsRow> allStats() {
        return stats;
    }

    /** Only for {@link ProfileManager}, with rows nothing will edit again; see its cache method. */
    void setStats(Map<String, StatsRow> rows) {
        stats.keySet().retainAll(rows.keySet());
        stats.putAll(rows);
    }

    public Map<String, ItemStack[]> layouts() {
        return layouts;
    }

    public boolean requests() {
        return requests;
    }

    public void requests(boolean on) {
        this.requests = on;
    }

    public boolean partyChat() {
        return partyChat;
    }

    public void partyChat(boolean on) {
        this.partyChat = on;
    }

    public boolean loaded() {
        return loaded;
    }

    public void loaded(boolean l) {
        this.loaded = l;
    }

    public int elo(String kit) {
        StatsRow r = stats.get(kit);
        return r == null ? startElo : r.elo;
    }
}
