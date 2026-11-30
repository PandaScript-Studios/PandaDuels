package dev.pandascript.pandaduels.listener;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import dev.pandascript.pandaduels.arena.Arena;
import dev.pandascript.pandaduels.arena.BlockJournal;
import dev.pandascript.pandaduels.arena.BlockPos;
import dev.pandascript.pandaduels.kit.Kit;
import dev.pandascript.pandaduels.kit.Rule;
import dev.pandascript.pandaduels.match.Match;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.world.StructureGrowEvent;

import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * Keeps arenas exactly as built. During a match every block change is written to the arena's journal first
 * (so the reset can undo it); outside a match nobody but staff can change an arena, and nothing in the world can
 * reach into one (fluids, pistons, explosions, fire).
 */
public final class ArenaListener implements Listener {

    private static final Set<Material> SPLEEF_BLOCKS = Set.of(Material.SNOW_BLOCK, Material.SNOW, Material.POWDER_SNOW,
            Material.SAND, Material.RED_SAND, Material.GRAVEL);

    private final PandaDuelsPlugin pd;

    public ArenaListener(PandaDuelsPlugin pd) {
        this.pd = pd;
    }

    private Arena at(Block b) {
        return pd.arenas().at(b.getWorld().getName(), b.getX(), b.getY(), b.getZ());
    }

    private static BlockPos pos(Block b) {
        return new BlockPos(b.getX(), b.getY(), b.getZ());
    }

    /** Records the block's current state before a change. False if the change must be stopped. */
    private boolean record(Block b) {
        Arena a = at(b);
        if (a == null) {
            return true;
        }
        BlockJournal j = a.journal();
        if (a.state() != Arena.State.IN_USE || j == null) {
            return false;
        }
        j.record(pos(b), b.getBlockData().getAsString());
        return true;
    }

    private boolean staffEditing(Player p, Arena a) {
        return a.state() == Arena.State.FREE && p.hasPermission("pandaduels.admin") && pd.matches().of(p.getUniqueId()) == null;
    }

    // ---- players ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        Player p = e.getPlayer();
        Block b = e.getBlockPlaced();
        Arena a = at(b);
        Match m = pd.matches().of(p.getUniqueId());
        if (m == null) {
            if (a != null && !staffEditing(p, a)) {
                e.setCancelled(true);
            }
            return;
        }
        Kit kit = m.kit();
        if (a != m.arena() || !m.fighting() || !m.isAlive(p.getUniqueId()) || !kit.allowsBuilding()
                || (kit.has(Rule.SPLEEF) && !kit.has(Rule.BUILD))
                || (kit.has(Rule.BUILD_HEIGHT_LIMIT) && b.getY() > a.floorY() + kit.settings().buildHeight)) {
            e.setCancelled(true);
            return;
        }
        if (e instanceof org.bukkit.event.block.BlockMultiPlaceEvent multi) {
            // Beds, doors and the like: every block they take up.
            for (BlockState st : multi.getReplacedBlockStates()) {
                if (at(st.getBlock()) != a) {
                    e.setCancelled(true);
                    return;
                }
            }
            for (BlockState st : multi.getReplacedBlockStates()) {
                BlockPos bp = new BlockPos(st.getX(), st.getY(), st.getZ());
                a.journal().record(bp, st.getBlockData().getAsString());
                a.journal().markPlaced(bp);
            }
            return;
        }
        BlockState replaced = e.getBlockReplacedState();
        a.journal().record(pos(b), replaced.getBlockData().getAsString());
        a.journal().markPlaced(pos(b));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        Block b = e.getBlock();
        Arena a = at(b);
        Match m = pd.matches().of(p.getUniqueId());
        if (m == null) {
            if (a != null && !staffEditing(p, a)) {
                e.setCancelled(true);
            }
            return;
        }
        Kit kit = m.kit();
        if (a != m.arena() || !m.fighting() || !m.isAlive(p.getUniqueId())) {
            e.setCancelled(true);
            return;
        }
        boolean placed = a.journal().wasPlaced(pos(b));
        boolean allowed;
        if (kit.has(Rule.SPLEEF)) {
            allowed = SPLEEF_BLOCKS.contains(b.getType()) || placed;
            e.setDropItems(false);
        } else if (kit.has(Rule.BREAK_ANY)) {
            allowed = true;
        } else {
            allowed = (kit.has(Rule.BUILD) || kit.has(Rule.BREAK_PLACED_ONLY)) && placed;
        }
        if (!allowed) {
            e.setCancelled(true);
            return;
        }
        a.journal().record(pos(b), b.getBlockData().getAsString());
        a.journal().unmarkPlaced(pos(b));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        Block b = e.getBlock();
        Arena a = at(b);
        Match m = pd.matches().of(e.getPlayer().getUniqueId());
        if (m == null) {
            if (a != null && !staffEditing(e.getPlayer(), a)) {
                e.setCancelled(true);
            }
            return;
        }
        if (a != m.arena() || !m.fighting() || !m.kit().allowsBuilding()) {
            e.setCancelled(true);
            return;
        }
        a.journal().record(pos(b), b.getBlockData().getAsString());
        a.journal().markPlaced(pos(b));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent e) {
        Block b = e.getBlock();
        Arena a = at(b);
        Match m = pd.matches().of(e.getPlayer().getUniqueId());
        if (m == null) {
            if (a != null && !staffEditing(e.getPlayer(), a)) {
                e.setCancelled(true);
            }
            return;
        }
        if (a != m.arena() || !m.fighting()) {
            e.setCancelled(true);
            return;
        }
        a.journal().record(pos(b), b.getBlockData().getAsString());
    }

    // ---- the world ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        filterExplosion(e.blockList(), e.getLocation());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        filterExplosion(e.blockList(), e.getBlock().getLocation());
    }

    /** Explosions only break what the arena's kit lets players break, and never anything outside a match's arena. */
    private void filterExplosion(List<Block> blocks, Location origin) {
        Arena source = pd.arenas().at(origin.getWorld().getName(), origin.getBlockX(), origin.getBlockY(), origin.getBlockZ());
        Match m = source == null ? null : matchIn(source);
        for (Iterator<Block> it = blocks.iterator(); it.hasNext(); ) {
            Block b = it.next();
            Arena a = at(b);
            if (a == null) {
                if (source != null) {
                    it.remove();
                }
                continue;
            }
            if (a != source || m == null || a.journal() == null) {
                it.remove();
                continue;
            }
            Kit kit = m.kit();
            boolean placed = a.journal().wasPlaced(pos(b));
            if (!(kit.has(Rule.BREAK_ANY) || (kit.allowsBuilding() && placed))) {
                it.remove();
                continue;
            }
            a.journal().record(pos(b), b.getBlockData().getAsString());
        }
    }

    private Match matchIn(Arena a) {
        for (Match m : pd.matches().active()) {
            if (m.arena() == a) {
                return m;
            }
        }
        return null;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent e) {
        Arena from = at(e.getBlock());
        Arena to = at(e.getToBlock());
        if (from != to) {
            e.setCancelled(true);
            return;
        }
        if (to != null && !record(e.getToBlock())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) {
        if (!pistonOk(e.getBlock(), e.getBlocks(), e.getDirection())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) {
        if (!pistonOk(e.getBlock(), e.getBlocks(), e.getDirection())) {
            e.setCancelled(true);
        }
    }

    private boolean pistonOk(Block piston, List<Block> moved, org.bukkit.block.BlockFace dir) {
        Arena home = at(piston);
        for (Block b : moved) {
            Block dest = b.getRelative(dir);
            if (at(b) != home || at(dest) != home) {
                return false;
            }
        }
        if (home == null) {
            return true;
        }
        if (!record(piston) || !record(piston.getRelative(dir))) {
            return false;
        }
        for (Block b : moved) {
            record(b);
            record(b.getRelative(dir));
        }
        return true;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        if (!record(e.getBlock())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        if (e.getPlayer() != null && pd.matches().of(e.getPlayer().getUniqueId()) != null) {
            if (!record(e.getBlock())) {
                e.setCancelled(true);
            }
            return;
        }
        if (at(e.getBlock()) != null && !record(e.getBlock())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFade(BlockFadeEvent e) {
        if (!record(e.getBlock())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onForm(BlockFormEvent e) {
        if (!record(e.getBlock())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent e) {
        if (!record(e.getBlock())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onGrow(BlockGrowEvent e) {
        if (!record(e.getBlock())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDecay(LeavesDecayEvent e) {
        if (!record(e.getBlock())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStructure(StructureGrowEvent e) {
        for (BlockState s : e.getBlocks()) {
            if (!record(s.getBlock())) {
                e.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityChange(EntityChangeBlockEvent e) {
        Arena a = at(e.getBlock());
        if (a == null) {
            return;
        }
        if (e.getEntity() instanceof Player p && staffEditing(p, a)) {
            return;
        }
        if (!record(e.getBlock())) {
            e.setCancelled(true);
        }
    }

    /** Anything that appears in an arena during a match is removed at the reset. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawn(EntitySpawnEvent e) {
        Entity ent = e.getEntity();
        if (ent instanceof Player) {
            return;
        }
        Location l = e.getLocation();
        Arena a = pd.arenas().activeAt(l.getWorld().getName(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
        if (a != null) {
            a.spawned().add(ent.getUniqueId());
        }
    }
}
