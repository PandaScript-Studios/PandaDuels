package dev.pandascript.pandaduels.arena;

import dev.pandascript.pandaduels.util.Sched;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/** Loads, saves, hands out and resets arenas. */
public final class ArenaManager {

    private final File file;
    private final Path journalDir;
    private final Sched sched;
    private final Logger log;
    private final Map<String, Arena> arenas = new ConcurrentHashMap<>();

    public ArenaManager(File dataFolder, Sched sched, Logger log) {
        this.file = new File(dataFolder, "arenas.yml");
        this.journalDir = dataFolder.toPath().resolve("journals");
        this.sched = sched;
        this.log = log;
    }

    public Collection<Arena> all() {
        return Collections.unmodifiableCollection(arenas.values());
    }

    public Arena get(String id) {
        return id == null ? null : arenas.get(id.toLowerCase(Locale.ROOT));
    }

    public Arena create(String id) {
        String key = id.toLowerCase(Locale.ROOT);
        if (arenas.containsKey(key)) {
            throw new IllegalArgumentException("arena '" + id + "' already exists");
        }
        Arena a = new Arena(key);
        arenas.put(key, a);
        return a;
    }

    public boolean delete(String id) {
        Arena a = get(id);
        if (a == null || a.state() != Arena.State.FREE) {
            return false;
        }
        arenas.remove(a.id());
        return true;
    }

    /**
     * A free, enabled, ready arena that allows the kit, already reserved. Bigger matches than the arena has team
     * spawns for (party FFA) share the spawns in turn.
     */
    public Arena reserve(String kitId) {
        List<Arena> candidates = new ArrayList<>(arenas.values());
        Collections.shuffle(candidates);
        for (Arena a : candidates) {
            if (a.enabled() && a.allows(kitId) && a.problems().isEmpty() && a.tryReserve()) {
                a.journal(new BlockJournal(journalDir.resolve(a.id() + ".journal")));
                return a;
            }
        }
        return null;
    }

    /** The arena that contains a block, if it is in a match. Used by the block listeners. */
    public Arena activeAt(String world, int x, int y, int z) {
        for (Arena a : arenas.values()) {
            if (a.state() == Arena.State.IN_USE && a.bounds() != null && a.bounds().contains(world, x, y, z)) {
                return a;
            }
        }
        return null;
    }

    /** The arena that contains a block, whatever its state. */
    public Arena at(String world, int x, int y, int z) {
        for (Arena a : arenas.values()) {
            if (a.bounds() != null && a.bounds().contains(world, x, y, z)) {
                return a;
            }
        }
        return null;
    }

    public Arena containing(Location loc) {
        for (Arena a : arenas.values()) {
            if (a.bounds() != null && a.bounds().contains(loc.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ())) {
                return a;
            }
        }
        return null;
    }

    /**
     * Puts every changed block back, removes dropped items and other non-player entities, then frees the arena.
     * Each chunk is handled on the region that owns it, so this is safe on Folia. {@code done} runs once, on the global thread.
     */
    public void reset(Arena arena, Runnable done) {
        arena.markResetting();
        restore(arena, false, done);
    }

    /** Puts the arena back like {@link #reset} but keeps it reserved, for the next round of the same match. */
    public void restoreForNextRound(Arena arena, Runnable done) {
        restore(arena, true, done);
    }

    private void restore(Arena arena, boolean keepReserved, Runnable done) {
        BlockJournal journal = arena.journal();
        World world = Bukkit.getWorld(arena.bounds().world());
        if (world == null) {
            log.warning("Arena " + arena.id() + ": world " + arena.bounds().world() + " is not loaded, reset postponed to next start");
            if (keepReserved) {
                sched.global(done);
                return;
            }
            if (done != null) {
                sched.global(done);
            }
            return;
        }
        Map<Long, List<Map.Entry<BlockPos, String>>> chunks = journal == null ? Map.of() : journal.byChunk();
        Cuboid sweep = arena.bounds().grow(ITEM_SWEEP);
        List<long[]> allChunks = chunksOf(sweep);
        java.util.Set<java.util.UUID> spawned = java.util.Set.copyOf(arena.spawned());
        AtomicInteger remaining = new AtomicInteger(allChunks.size());
        for (long[] c : allChunks) {
            int cx = (int) c[0];
            int cz = (int) c[1];
            long key = ((long) cx << 32) ^ (cz & 0xffffffffL);
            List<Map.Entry<BlockPos, String>> blocks = chunks.getOrDefault(key, List.of());
            Location at = new Location(world, (cx << 4) + 8, arena.bounds().minY(), (cz << 4) + 8);
            sched.region(at, () -> {
                try {
                    for (Map.Entry<BlockPos, String> e : blocks) {
                        BlockPos p = e.getKey();
                        Block b = world.getBlockAt(p.x(), p.y(), p.z());
                        BlockData data = Bukkit.createBlockData(e.getValue());
                        if (!b.getBlockData().equals(data)) {
                            b.setBlockData(data, false);
                        }
                    }
                    if (world.isChunkLoaded(cx, cz)) {
                        Chunk chunk = world.getChunkAt(cx, cz);
                        for (Entity entity : chunk.getEntities()) {
                            Location l = entity.getLocation();
                            if (entity instanceof Player) {
                                continue;
                            }
                            boolean inside = arena.bounds().contains(world.getName(), l.getX(), l.getY(), l.getZ());
                            boolean near = sweep.contains(world.getName(), l.getX(), l.getY(), l.getZ());
                            if ((inside && spawned.contains(entity.getUniqueId())) || (near && isLitter(entity))) {
                                entity.remove();
                            }
                        }
                    }
                } catch (RuntimeException ex) {
                    log.log(Level.SEVERE, "Arena " + arena.id() + ": reset of chunk " + cx + "," + cz + " failed", ex);
                } finally {
                    if (remaining.decrementAndGet() == 0) {
                        if (keepReserved) {
                            if (journal != null) {
                                journal.clearRecorded();
                            }
                            arena.spawned().clear();
                            sched.global(done);
                        } else {
                            finishReset(arena, done);
                        }
                    }
                }
            });
        }
    }

    /** Blocks out from the arena walls that dropped items, arrows and the like are swept from. */
    private static final int ITEM_SWEEP = 8;

    private static boolean isLitter(Entity e) {
        return e instanceof org.bukkit.entity.Item || e instanceof org.bukkit.entity.ExperienceOrb
                || e instanceof org.bukkit.entity.Projectile || e instanceof org.bukkit.entity.TNTPrimed
                || e instanceof org.bukkit.entity.FallingBlock || e instanceof org.bukkit.entity.EnderCrystal
                || e instanceof org.bukkit.entity.AreaEffectCloud;
    }

    private void finishReset(Arena arena, Runnable done) {
        try {
            if (arena.journal() != null) {
                arena.journal().clear();
            }
        } catch (IOException e) {
            log.log(Level.SEVERE, "Arena " + arena.id() + ": could not delete its journal", e);
        }
        arena.journal(null);
        arena.spawned().clear();
        arena.markFree();
        if (done != null) {
            sched.global(done);
        }
    }

    /** Arenas the server stopped in the middle of: put their blocks back from the journal on disk. */
    public void repairLeftovers() {
        if (!Files.isDirectory(journalDir)) {
            return;
        }
        try (Stream<Path> files = Files.list(journalDir)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".journal")).toList()) {
                String id = f.getFileName().toString().replace(".journal", "");
                Arena arena = get(id);
                if (arena == null || arena.bounds() == null) {
                    log.warning("Journal " + f.getFileName() + " has no matching arena; left in place");
                    continue;
                }
                if (Bukkit.getWorld(arena.bounds().world()) == null) {
                    log.warning("Arena " + id + ": its world " + arena.bounds().world() + " isn't loaded, so its blocks"
                            + " can't be put back yet. The journal is kept; the arena stays out of use until then.");
                    arena.tryReserve();
                    continue;
                }
                Map<BlockPos, String> left = BlockJournal.readLeftover(f);
                BlockJournal journal = new BlockJournal(null);
                left.forEach(journal::record);
                arena.journal(journal);
                arena.tryReserve();
                log.info("Arena " + id + ": the server stopped during a match; putting " + left.size() + " blocks back");
                reset(arena, () -> {
                    try {
                        Files.deleteIfExists(f);
                        log.info("Arena " + id + ": repaired");
                    } catch (IOException e) {
                        log.log(Level.SEVERE, "Arena " + id + ": repaired, but its old journal could not be deleted", e);
                    }
                });
            }
        } catch (IOException e) {
            log.log(Level.SEVERE, "Could not read arena journals", e);
        }
    }

    static List<long[]> chunksOf(Cuboid c) {
        List<long[]> out = new ArrayList<>();
        for (int cx = c.minX() >> 4; cx <= c.maxX() >> 4; cx++) {
            for (int cz = c.minZ() >> 4; cz <= c.maxZ() >> 4; cz++) {
                out.add(new long[]{cx, cz});
            }
        }
        return out;
    }

    public void load() {
        arenas.clear();
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yaml.getConfigurationSection("arenas");
        if (root == null) {
            return;
        }
        for (String id : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(id);
            Arena a = new Arena(id.toLowerCase(Locale.ROOT));
            a.displayName(s.getString("name", id));
            String b = s.getString("bounds");
            if (b != null && !b.isBlank()) {
                a.bounds(Cuboid.decode(b));
            }
            ConfigurationSection sp = s.getConfigurationSection("spawns");
            if (sp != null) {
                for (String team : sp.getKeys(false)) {
                    a.spawns().put(Integer.parseInt(team), new ArrayList<>(sp.getStringList(team)));
                }
            }
            a.spectatorSpawnRaw(s.getString("spectator"));
            a.enabled(s.getBoolean("enabled", false));
            a.kits().addAll(s.getStringList("kits"));
            arenas.put(a.id(), a);
        }
    }

    public synchronized void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Arena a : arenas.values()) {
            String p = "arenas." + a.id() + ".";
            yaml.set(p + "name", a.displayName());
            yaml.set(p + "bounds", a.bounds() == null ? null : a.bounds().encode());
            for (Map.Entry<Integer, List<String>> e : a.spawns().entrySet()) {
                yaml.set(p + "spawns." + e.getKey(), e.getValue());
            }
            yaml.set(p + "spectator", a.spectatorSpawnRaw());
            yaml.set(p + "enabled", a.enabled());
            yaml.set(p + "kits", new ArrayList<>(a.kits()));
        }
        try {
            yaml.save(file);
        } catch (IOException e) {
            throw new IllegalStateException("could not save " + file, e);
        }
    }
}
