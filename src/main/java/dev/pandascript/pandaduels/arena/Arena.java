package dev.pandascript.pandaduels.arena;

import dev.pandascript.pandaduels.util.LocCodec;
import org.bukkit.Location;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;

/** One fighting area. Spawns are stored per team number (1, 2, ...); FFA uses every spawn. */
public final class Arena {

    public enum State { FREE, IN_USE, RESETTING }

    private final String id;
    private String displayName;
    private Cuboid bounds;
    private final Map<Integer, List<String>> spawns = new TreeMap<>();
    private String spectatorSpawn;
    private boolean enabled;
    private final Set<String> kits = new LinkedHashSet<>();
    private final AtomicReference<State> state = new AtomicReference<>(State.FREE);
    private volatile BlockJournal journal;
    private final Set<java.util.UUID> spawned = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private volatile int floorY = Integer.MIN_VALUE;

    public Arena(String id) {
        this.id = id;
        this.displayName = id;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public void displayName(String name) {
        this.displayName = name;
    }

    public Cuboid bounds() {
        return bounds;
    }

    public void bounds(Cuboid bounds) {
        this.bounds = bounds;
    }

    public Map<Integer, List<String>> spawns() {
        return spawns;
    }

    public void addSpawn(int team, Location loc) {
        floorY = Integer.MIN_VALUE;
        spawns.computeIfAbsent(team, t -> new ArrayList<>()).add(LocCodec.encode(loc));
    }

    public void clearSpawns(int team) {
        spawns.remove(team);
    }

    public int teamCount() {
        return spawns.size();
    }

    /** Spawns for a team; falls back to team 1's when the team has none, so solo arenas still work. */
    public List<Location> spawnsFor(int team) {
        List<String> raw = spawns.getOrDefault(team, List.of());
        List<Location> out = new ArrayList<>();
        for (String s : raw) {
            Location l = LocCodec.decode(s);
            if (l != null) {
                out.add(l);
            }
        }
        return out;
    }

    public List<Location> allSpawns() {
        List<Location> out = new ArrayList<>();
        for (int team : spawns.keySet()) {
            out.addAll(spawnsFor(team));
        }
        return out;
    }

    public String spectatorSpawnRaw() {
        return spectatorSpawn;
    }

    public Location spectatorSpawn() {
        Location l = LocCodec.decode(spectatorSpawn);
        if (l != null) {
            return l;
        }
        List<Location> all = allSpawns();
        return all.isEmpty() ? null : all.get(0).clone().add(0, 3, 0);
    }

    public void spectatorSpawn(Location loc) {
        this.spectatorSpawn = loc == null ? null : LocCodec.encode(loc);
    }

    public void spectatorSpawnRaw(String raw) {
        this.spectatorSpawn = raw;
    }

    public boolean enabled() {
        return enabled;
    }

    public void enabled(boolean enabled) {
        this.enabled = enabled;
    }

    /** Kit ids this arena may host. Empty = any kit. */
    public Set<String> kits() {
        return kits;
    }

    public boolean allows(String kitId) {
        return kits.isEmpty() || kits.contains(kitId);
    }

    public State state() {
        return state.get();
    }

    /** Takes the arena for a match. False if someone else got it first or it is still resetting. */
    public boolean tryReserve() {
        return state.compareAndSet(State.FREE, State.IN_USE);
    }

    public void markResetting() {
        state.set(State.RESETTING);
    }

    public void markFree() {
        state.set(State.FREE);
    }

    /** Entities that appeared in the arena during the match; removed at reset. */
    public Set<java.util.UUID> spawned() {
        return spawned;
    }

    /** The lowest spawn's Y. Build height and sumo falls are measured from it. */
    public int floorY() {
        if (floorY == Integer.MIN_VALUE) {
            int min = Integer.MAX_VALUE;
            for (Location l : allSpawns()) {
                min = Math.min(min, l.getBlockY());
            }
            floorY = min == Integer.MAX_VALUE ? (bounds == null ? 0 : bounds.minY()) : min;
        }
        return floorY;
    }

    public BlockJournal journal() {
        return journal;
    }

    public void journal(BlockJournal journal) {
        this.journal = journal;
    }

    /** What is missing before the arena can be used, in plain words. Empty when ready. */
    public List<String> problems() {
        List<String> out = new ArrayList<>();
        if (bounds == null) {
            out.add("no area set (/pd arena pos1 and pos2)");
        }
        if (spawns.size() < 2 && allSpawns().size() < 2) {
            out.add("needs spawns for at least 2 teams (/pd arena spawn " + id + " 1 and 2)");
        }
        for (int team : spawns.keySet()) {
            List<String> raw = spawns.get(team);
            for (String s : raw) {
                String w = LocCodec.worldOf(s);
                if (LocCodec.decode(s) == null) {
                    out.add("team " + team + " spawn is in world '" + w + "', which isn't loaded");
                } else if (bounds != null) {
                    Location l = LocCodec.decode(s);
                    if (!bounds.contains(l.getWorld().getName(), l.getX(), l.getY(), l.getZ())) {
                        out.add("team " + team + " spawn is outside the arena area");
                    }
                }
            }
        }
        return out;
    }
}
