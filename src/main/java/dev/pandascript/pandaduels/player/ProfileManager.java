package dev.pandascript.pandaduels.player;

import dev.pandascript.pandaduels.storage.StatsRow;
import dev.pandascript.pandaduels.storage.Storage;
import dev.pandascript.pandaduels.util.ItemCodec;
import dev.pandascript.pandaduels.kit.Kit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

public final class ProfileManager {

    private final Storage storage;
    private final int startElo;
    private final Map<UUID, Profile> online = new ConcurrentHashMap<>();

    public ProfileManager(Storage storage, int startElo) {
        this.storage = storage;
        this.startElo = startElo;
    }

    /** The profile of an online player. Never null while they're online; stats may still be loading. */
    public Profile get(Player p) {
        return online.computeIfAbsent(p.getUniqueId(), u -> new Profile(u, p.getName(), startElo));
    }

    public Profile get(UUID uuid) {
        return online.get(uuid);
    }

    public CompletableFuture<Profile> load(Player p) {
        Profile profile = get(p);
        profile.name(p.getName());
        UUID u = p.getUniqueId();
        return storage.loadPlayer(u, p.getName())
                .thenCompose(requests -> {
                    profile.requests(requests);
                    return storage.loadStats(u, rows -> cache(u, rows));
                })
                .thenCompose(done -> storage.layouts(u))
                .thenApply(layouts -> {
                    for (Map.Entry<String, String> e : layouts.entrySet()) {
                        profile.layouts().put(e.getKey(), ItemCodec.decode(e.getValue(), Kit.SIZE));
                    }
                    profile.loaded(true);
                    return profile;
                });
    }

    /**
     * Storage calls this on the database thread, in the same step that left {@code rows} in the database. A profile
     * is in {@link #online} before its own load is queued, so every step either finds it here or runs before that
     * load; either way the profile ends up with what the database holds.
     */
    private void cache(UUID uuid, Map<String, StatsRow> rows) {
        Profile profile = online.get(uuid);
        if (profile != null) {
            profile.setStats(rows);
        }
    }

    public CompletableFuture<Void> changeStats(UUID uuid, Function<Map<String, StatsRow>, List<StatsRow>> change) {
        return storage.changeStats(uuid, change, rows -> cache(uuid, rows));
    }

    public CompletableFuture<Void> resetStats(UUID uuid) {
        return storage.resetStats(uuid, rows -> cache(uuid, rows));
    }

    /** The season formula on everyone's stats. Completes with the number of rows changed. */
    public CompletableFuture<Integer> softenStats(int base, double keep) {
        return storage.softenElo(base, keep, online.keySet(), this::cache);
    }

    public void unload(UUID uuid) {
        online.remove(uuid);
    }

    /** Stats of a player who may be offline. */
    public CompletableFuture<Profile> lookup(UUID uuid, String name) {
        Profile p = online.get(uuid);
        if (p != null) {
            return CompletableFuture.completedFuture(p);
        }
        Profile offline = new Profile(uuid, name, startElo);
        return storage.loadStats(uuid, offline::setStats).thenApply(done -> {
            offline.loaded(true);
            return offline;
        });
    }

    public void saveLayout(UUID uuid, String kit, ItemStack[] layout) {
        Profile p = online.get(uuid);
        if (p != null) {
            if (layout == null) {
                p.layouts().remove(kit);
            } else {
                p.layouts().put(kit, layout);
            }
        }
        storage.saveLayout(uuid, kit, layout == null ? null : ItemCodec.encode(layout));
    }
}
