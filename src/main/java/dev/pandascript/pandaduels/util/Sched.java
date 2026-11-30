package dev.pandascript.pandaduels.util;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

import java.util.concurrent.TimeUnit;

/**
 * Runs work on the right thread. On Folia every task goes to the scheduler that owns the thing it touches;
 * on Paper the region and entity schedulers simply run on the main thread, so the same calls work on both.
 */
public final class Sched {
    // While the plugin is disabled (shutdown) nothing can be scheduled: calls do nothing, and anything that
    // mattered is already on disk (snapshots, journals, escrow) and is finished at the next start.

    private static final boolean FOLIA = classExists("io.papermc.paper.threadedregions.RegionizedServer");

    private final Plugin plugin;

    public Sched(Plugin plugin) {
        this.plugin = plugin;
    }

    public static boolean isFolia() {
        return FOLIA;
    }

    /** Work that touches one entity (usually a player). Skipped if the entity is gone (logged out, removed). */
    public void entity(Entity entity, Runnable task) {
        if (!plugin.isEnabled()) {
            return;
        }
        entity.getScheduler().run(plugin, t -> safe(task), null);
    }

    /** Same as {@link #entity} but runs {@code retired} if the entity is gone before the task runs. */
    public void entity(Entity entity, Runnable task, Runnable retired) {
        if (!plugin.isEnabled()) {
            return;
        }
        entity.getScheduler().run(plugin, t -> safe(task), retired == null ? null : () -> safe(retired));
    }

    public void entityLater(Entity entity, long ticks, Runnable task) {
        if (!plugin.isEnabled()) {
            return;
        }
        entity.getScheduler().runDelayed(plugin, t -> safe(task), null, Math.max(1, ticks));
    }

    /** Blocks and entities at a location. */
    public void region(Location location, Runnable task) {
        if (!plugin.isEnabled()) {
            return;
        }
        Bukkit.getRegionScheduler().run(plugin, location, t -> safe(task));
    }

    public void regionLater(Location location, long ticks, Runnable task) {
        if (!plugin.isEnabled()) {
            return;
        }
        Bukkit.getRegionScheduler().runDelayed(plugin, location, t -> safe(task), Math.max(1, ticks));
    }

    public Cancellable regionTimer(Location location, long delayTicks, long periodTicks, Runnable task) {
        if (!plugin.isEnabled()) {
            return () -> { };
        }
        var handle = Bukkit.getRegionScheduler().runAtFixedRate(plugin, location, t -> safe(task),
                Math.max(1, delayTicks), Math.max(1, periodTicks));
        return handle::cancel;
    }

    /** State that belongs to no world or region (queues, parties, tournaments). */
    public void global(Runnable task) {
        if (!plugin.isEnabled()) {
            return;
        }
        Bukkit.getGlobalRegionScheduler().run(plugin, t -> safe(task));
    }

    public Cancellable globalLater(long ticks, Runnable task) {
        if (!plugin.isEnabled()) {
            return () -> { };
        }
        var handle = Bukkit.getGlobalRegionScheduler().runDelayed(plugin, t -> safe(task), Math.max(1, ticks));
        return handle::cancel;
    }

    public Cancellable globalTimer(long delayTicks, long periodTicks, Runnable task) {
        if (!plugin.isEnabled()) {
            return () -> { };
        }
        var handle = Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, t -> safe(task),
                Math.max(1, delayTicks), Math.max(1, periodTicks));
        return handle::cancel;
    }

    /** Database, files, HTTP. Never touch the world from here. */
    public void async(Runnable task) {
        if (!plugin.isEnabled()) {
            return;
        }
        Bukkit.getAsyncScheduler().runNow(plugin, t -> safe(task));
    }

    public Cancellable asyncTimer(long delay, long period, TimeUnit unit, Runnable task) {
        if (!plugin.isEnabled()) {
            return () -> { };
        }
        var handle = Bukkit.getAsyncScheduler().runAtFixedRate(plugin, t -> safe(task), delay, period, unit);
        return handle::cancel;
    }

    public Cancellable asyncTimer(Runnable task, long delay, long period, TimeUnit unit) {
        return asyncTimer(delay, period, unit, task);
    }

    public interface Cancellable {
        void cancel();
    }

    /** Runs a task and logs anything it throws, with the stack trace, instead of losing it. */
    private void safe(Runnable task) {
        try {
            task.run();
        } catch (Throwable t) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "A PandaDuels task failed", t);
        }
    }

    private static boolean classExists(String name) {
        try {
            Class.forName(name);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }
}
