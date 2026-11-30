package dev.pandascript.pandaduels.listener;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import dev.pandascript.pandaduels.arena.Arena;
import dev.pandascript.pandaduels.arena.BlockPos;
import dev.pandascript.pandaduels.arena.BlockJournal;
import dev.pandascript.pandaduels.arena.Cuboid;
import dev.pandascript.pandaduels.kit.Kit;
import dev.pandascript.pandaduels.kit.Rule;
import dev.pandascript.pandaduels.match.Match;
import dev.pandascript.pandaduels.util.Tags;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.ThrownPotion;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.projectiles.ProjectileSource;

import java.util.Locale;
import java.util.UUID;

/** The rules inside a match. Runs on whichever region thread fires the event; the match locks itself. */
public final class MatchListener implements Listener {

    private static final int SPECTATOR_LEASH = 24;

    private final PandaDuelsPlugin pd;

    public MatchListener(PandaDuelsPlugin pd) {
        this.pd = pd;
    }

    private Match match(Player p) {
        return pd.matches().of(p.getUniqueId());
    }

    // ---- damage and death ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        Player attacker = attackerOf(e);
        if (!(e.getEntity() instanceof Player v)) {
            if (attacker != null && pd.matches().spectating(attacker.getUniqueId()) != null) {
                e.setCancelled(true);
            }
            return;
        }
        Match m = match(v);
        if (m == null) {
            if (pd.matches().spectating(v.getUniqueId()) != null
                    || (attacker != null && (match(attacker) != null || pd.matches().spectating(attacker.getUniqueId()) != null))) {
                e.setCancelled(true);
            }
            return;
        }
        if (!m.fighting() || !m.isAlive(v.getUniqueId())) {
            e.setCancelled(true);
            return;
        }
        Kit kit = m.kit();
        if (attacker != null && attacker != v) {
            if (match(attacker) != m || !m.isAlive(attacker.getUniqueId())
                    || (kit.has(Rule.NO_FRIENDLY_FIRE) && m.sameTeam(attacker.getUniqueId(), v.getUniqueId()))) {
                e.setCancelled(true);
                return;
            }
        }
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL && kit.has(Rule.NO_FALL_DAMAGE)) {
            e.setCancelled(true);
            return;
        }
        boolean noDamage = kit.has(Rule.NO_DAMAGE) || kit.has(Rule.BOXING) || kit.has(Rule.SUMO)
                || kit.has(Rule.SPLEEF) || kit.has(Rule.TNT_RUN);
        if (noDamage) {
            if (attacker == null) {
                e.setCancelled(true);
                return;
            }
            e.setDamage(0);
        }
        if (attacker != null && attacker != v && e instanceof EntityDamageByEntityEvent) {
            if (m.hit(attacker.getUniqueId(), v.getUniqueId())) {
                e.setCancelled(true);
                m.eliminate(v.getUniqueId(), attacker.getUniqueId(), attacker.getHealth());
                return;
            }
        }
        if (!noDamage && e.getFinalDamage() >= v.getHealth() + v.getAbsorptionAmount() && !holdsTotem(v)) {
            e.setCancelled(true);
            UUID killer = attacker != null && attacker != v ? attacker.getUniqueId() : m.recentAttacker(v.getUniqueId());
            Player kp = killer == null ? null : pd.getServer().getPlayer(killer);
            m.eliminate(v.getUniqueId(), killer, kp == null ? 0 : kp.getHealth());
        }
    }

    private static boolean holdsTotem(Player p) {
        return p.getInventory().getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING
                || p.getInventory().getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING;
    }

    static Player attackerOf(EntityDamageEvent e) {
        if (!(e instanceof EntityDamageByEntityEvent be)) {
            return null;
        }
        Entity d = be.getDamager();
        if (d instanceof Player p) {
            return p;
        }
        if (d instanceof Projectile proj) {
            ProjectileSource src = proj.getShooter();
            if (src instanceof Player p) {
                return p;
            }
        }
        return null;
    }

    /** Backup for deaths the damage check couldn't stop (e.g. /kill): nothing drops, they're out. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        Match m = match(p);
        if (m == null) {
            return;
        }
        e.setKeepInventory(true);
        e.getDrops().clear();
        e.setKeepLevel(true);
        e.setDroppedExp(0);
        e.deathMessage(null);
        UUID killer = m.recentAttacker(p.getUniqueId());
        m.eliminate(p.getUniqueId(), killer, 0);
        pd.sched().entityLater(p, 2, () -> {
            if (p.isDead()) {
                p.spigot().respawn();
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent e) {
        Match m = match(e.getPlayer());
        if (m != null) {
            Location at = m.arena().spectatorSpawn();
            if (at != null) {
                e.setRespawnLocation(at);
            }
        }
    }

    // ---- movement: freezing, falls, sumo, TNT run, arena walls ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        Location from = e.getFrom();
        Location to = e.getTo();
        Match m = match(p);
        if (m == null) {
            Match watching = pd.matches().spectating(p.getUniqueId());
            if (watching != null && !watching.arena().bounds().grow(SPECTATOR_LEASH).contains(to.getWorld().getName(),
                    to.getX(), to.getY(), to.getZ())) {
                e.setTo(from);
            }
            return;
        }
        Cuboid bounds = m.arena().bounds();
        if (m.frozen()) {
            if (from.getX() != to.getX() || from.getZ() != to.getZ()) {
                Location back = from.clone();
                back.setYaw(to.getYaw());
                back.setPitch(to.getPitch());
                e.setTo(back);
            }
            return;
        }
        if (!m.isAlive(p.getUniqueId())) {
            if (!bounds.grow(SPECTATOR_LEASH).contains(to.getWorld().getName(), to.getX(), to.getY(), to.getZ())) {
                e.setTo(from);
            }
            return;
        }
        if (!m.fighting() || (from.getBlockX() == to.getBlockX() && from.getBlockY() == to.getBlockY()
                && from.getBlockZ() == to.getBlockZ())) {
            return;
        }
        Kit kit = m.kit();
        Arena arena = m.arena();
        String world = to.getWorld().getName();
        if (!world.equals(bounds.world()) || to.getY() < bounds.minY()) {
            out(m, p);
            return;
        }
        int floor = arena.floorY();
        if (kit.has(Rule.SUMO)) {
            Material at = to.getBlock().getType();
            if (at == Material.WATER || at == Material.LAVA || to.getBlockY() < floor - 1) {
                out(m, p);
                return;
            }
        }
        if ((kit.has(Rule.SPLEEF) || kit.has(Rule.TNT_RUN) || kit.has(Rule.VOID_OUT)) && to.getBlockY() < floor - 2) {
            out(m, p);
            return;
        }
        if (!bounds.contains(world, to.getX(), to.getY(), to.getZ())) {
            e.setTo(from);
            return;
        }
        if (kit.has(Rule.TNT_RUN)) {
            vanishUnder(arena, to);
        }
    }

    private void out(Match m, Player p) {
        UUID killer = m.recentAttacker(p.getUniqueId());
        Player kp = killer == null ? null : pd.getServer().getPlayer(killer);
        m.eliminate(p.getUniqueId(), killer, kp == null ? 0 : kp.getHealth());
    }

    private void vanishUnder(Arena arena, Location to) {
        Block under = to.getBlock().getRelative(BlockFace.DOWN);
        if (under.getType().isAir()) {
            return;
        }
        Location at = under.getLocation();
        pd.sched().regionLater(at, 8, () -> {
            BlockJournal j = arena.journal();
            if (j == null || under.getType().isAir() || arena.state() != Arena.State.IN_USE) {
                return;
            }
            j.record(new BlockPos(under.getX(), under.getY(), under.getZ()), under.getBlockData().getAsString());
            under.setType(Material.AIR, false);
        });
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Player p = e.getPlayer();
        Location to = e.getTo();
        Match m = match(p);
        if (m != null) {
            if (!m.arena().bounds().grow(SPECTATOR_LEASH).contains(to.getWorld().getName(), to.getX(), to.getY(), to.getZ())) {
                e.setCancelled(true);
            }
            return;
        }
        Match watching = pd.matches().spectating(p.getUniqueId());
        if (watching != null) {
            if (e.getCause() == PlayerTeleportEvent.TeleportCause.SPECTATE && !watching.arena().bounds()
                    .grow(SPECTATOR_LEASH).contains(to.getWorld().getName(), to.getX(), to.getY(), to.getZ())) {
                e.setCancelled(true);
            }
            return;
        }
        if (p.hasPermission("pandaduels.admin")) {
            return;
        }
        Arena into = pd.arenas().at(to.getWorld().getName(), to.getBlockX(), to.getBlockY(), to.getBlockZ());
        if (into != null && into.state() != Arena.State.FREE) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSneak(PlayerToggleSneakEvent e) {
        if (!e.isSneaking() || !pd.settings().sneakToReady) {
            return;
        }
        Match m = match(e.getPlayer());
        if (m != null && m.phase() == Match.Phase.ROUND_OVER) {
            m.ready(e.getPlayer().getUniqueId());
        }
    }

    // ---- hunger, regen, items ----

    @EventHandler(ignoreCancelled = true)
    public void onFood(FoodLevelChangeEvent e) {
        if (!(e.getEntity() instanceof Player p)) {
            return;
        }
        Match m = match(p);
        if (m != null && (m.kit().has(Rule.NO_HUNGER) || !m.fighting()) && e.getFoodLevel() < p.getFoodLevel()) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onRegen(EntityRegainHealthEvent e) {
        if (!(e.getEntity() instanceof Player p)) {
            return;
        }
        Match m = match(p);
        if (m != null && m.kit().has(Rule.NO_NATURAL_REGEN)
                && (e.getRegainReason() == EntityRegainHealthEvent.RegainReason.SATIATED
                || e.getRegainReason() == EntityRegainHealthEvent.RegainReason.REGEN)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent e) {
        if (!(e.getEntity().getShooter() instanceof Player p)) {
            return;
        }
        Match m = match(p);
        if (m == null) {
            if (pd.matches().spectating(p.getUniqueId()) != null) {
                e.setCancelled(true);
            }
            return;
        }
        if (!m.fighting() || !m.isAlive(p.getUniqueId())) {
            e.setCancelled(true);
            return;
        }
        Kit kit = m.kit();
        if (e.getEntity() instanceof EnderPearl) {
            if (kit.has(Rule.NO_ENDER_PEARLS)) {
                e.setCancelled(true);
                return;
            }
            if (kit.has(Rule.PEARL_COOLDOWN)) {
                int ticks = kit.settings().pearlCooldownSeconds * 20;
                pd.sched().entity(p, () -> p.setCooldown(Material.ENDER_PEARL, ticks));
            }
        } else if (e.getEntity() instanceof ThrownPotion) {
            if (kit.has(Rule.NO_POTIONS)) {
                e.setCancelled(true);
                return;
            }
            m.potionUsed(p.getUniqueId());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        if (e.getEntity() instanceof Player p) {
            Match m = match(p);
            if (m != null && m.kit().has(Rule.NO_BOWS)) {
                e.setCancelled(true);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent e) {
        Player p = e.getPlayer();
        Match m = match(p);
        if (m == null) {
            return;
        }
        ItemStack it = e.getItem();
        if (it.getType() == Material.POTION) {
            if (m.kit().has(Rule.NO_POTIONS)) {
                e.setCancelled(true);
                return;
            }
            m.potionUsed(p.getUniqueId());
        }
        if (Tags.has(it, Tags.GOLDEN_HEAD) || (m.kit().has(Rule.GOLDEN_HEADS) && it.getType() == Material.GOLDEN_APPLE
                && it.hasItemMeta() && it.getItemMeta().hasDisplayName())) {
            pd.sched().entityLater(p, 1, () -> {
                p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 180, 1));
                p.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 2400, 0));
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        Match m = match(p);
        if (m == null) {
            return;
        }
        if (!m.isAlive(p.getUniqueId()) || m.frozen()) {
            if (e.getItem() != null && e.getItem().getType() == Material.ENDER_PEARL) {
                e.setCancelled(true);
            }
            if (!m.isAlive(p.getUniqueId())) {
                e.setCancelled(true);
            }
            return;
        }
        if (e.getItem() != null && e.getItem().getType() == Material.END_CRYSTAL && m.kit().has(Rule.NO_END_CRYSTALS)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        Match m = match(e.getPlayer());
        if (m == null) {
            return;
        }
        Kit kit = m.kit();
        if (kit.has(Rule.NO_ITEM_DROPS) || kit.has(Rule.OWN_INVENTORY) || !m.isAlive(e.getPlayer().getUniqueId())
                || m.frozen()) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (!(e.getEntity() instanceof Player p)) {
            return;
        }
        Match m = match(p);
        if ((m != null && !m.isAlive(p.getUniqueId())) || pd.matches().spectating(p.getUniqueId()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        if (match(p) == null || p.hasPermission("pandaduels.bypass.commands")) {
            return;
        }
        String label = e.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        int colon = label.indexOf(':');
        if (colon >= 0) {
            label = label.substring(colon + 1);
        }
        if (!pd.settings().allowedCommands.contains(label)) {
            e.setCancelled(true);
            pd.msg().send(p, "match-blocked-command");
        }
    }
}
