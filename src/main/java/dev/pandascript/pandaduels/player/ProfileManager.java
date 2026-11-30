package dev.pandascript.pandaduels.player;

import dev.pandascript.pandaduels.storage.StatsRow;
import dev.pandascript.pandaduels.storage.Storage;
import dev.pandascript.pandaduels.util.ItemCodec;
import dev.pandascript.pandaduels.kit.Kit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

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
                    return storage.loadStats(u);
                })
                .thenCompose(stats -> {
                    profile.putStats(stats);
                    return storage.layouts(u);
                })
                .thenApply(layouts -> {
                    for (Map.Entry<String, String> e : layouts.entrySet()) {
                        profile.layouts().put(e.getKey(), ItemCodec.decode(e.getValue(), Kit.SIZE));
                    }
                    profile.loaded(true);
                    return profile;
                });
    }

    /**
     * Deletes a player's stats. For an online player memory is cleared and the delete queued under the same lock
     * StatsService saves under, so storage (one FIFO thread) sees the reset and any later result in that order.
     */
    public CompletableFuture<Void> resetStats(UUID uuid) {
        Profile profile = online.get(uuid);
        if (profile == null) {
            return storage.resetStats(uuid);
        }
        synchronized (profile) {
            profile.allStats().clear();
            return storage.resetStats(uuid);
        }
    }

    /** The season formula for an online player's cached stats, saved in the same lock; storage did the rest. */
    public CompletableFuture<Void> softenStats(UUID uuid, int base, double keep) {
        Profile profile = online.get(uuid);
        if (profile == null) {
            return CompletableFuture.completedFuture(null);
        }
        synchronized (profile) {
            for (StatsRow r : profile.allStats().values()) {
                r.elo = (int) Math.round(base + (r.elo - base) * keep);
                r.streak = 0;
            }
            return storage.saveStats(uuid, new ArrayList<>(profile.allStats().values()));
        }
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
        return storage.loadStats(uuid).thenApply(s -> {
            offline.putStats(s);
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
