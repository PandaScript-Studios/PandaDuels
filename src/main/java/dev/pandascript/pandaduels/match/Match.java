package dev.pandascript.pandaduels.match;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import dev.pandascript.pandaduels.api.MatchEndEvent;
import dev.pandascript.pandaduels.api.MatchStartEvent;
import dev.pandascript.pandaduels.arena.Arena;
import dev.pandascript.pandaduels.kit.Kit;
import dev.pandascript.pandaduels.kit.Rule;
import dev.pandascript.pandaduels.logic.Divisions;
import dev.pandascript.pandaduels.player.PlayerSnapshot;
import dev.pandascript.pandaduels.player.Profile;
import dev.pandascript.pandaduels.player.StatsService;
import dev.pandascript.pandaduels.storage.Storage;
import dev.pandascript.pandaduels.util.Compat;
import dev.pandascript.pandaduels.util.ItemCodec;
import dev.pandascript.pandaduels.util.Sched;
import dev.pandascript.pandaduels.util.Tags;
import dev.pandascript.pandaduels.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * One match. All state changes go through {@code synchronized} methods, so events from any region thread are safe.
 * Anything that touches a player hops to that player's own thread; the clock runs on the global thread.
 */
public final class Match {

    public enum Phase { PREPARING, COUNTDOWN, FIGHTING, ROUND_OVER, ENDED }

    private final PandaDuelsPlugin pd;
    private final String id;
    private final MatchSpec spec;
    private final Arena arena;
    private final Kit kit;
    private final Map<UUID, MatchPlayer> players = new LinkedHashMap<>();
    private final List<List<MatchPlayer>> teams = new ArrayList<>();
    private final Set<UUID> spectators = ConcurrentHashMap.newKeySet();
    private final int[] roundWins;
    private final int roundsToWin;
    private final long createdAt = System.currentTimeMillis();
    private Phase phase = Phase.PREPARING;
    private int round = 1;
    private int countdownLeft;
    private long fightStartedAt;
    private boolean suddenDeath;
    private int roundToken;
    private Sched.Cancellable clock;

    Match(PandaDuelsPlugin pd, String id, MatchSpec spec, Arena arena) {
        this.pd = pd;
        this.id = id;
        this.spec = spec;
        this.arena = arena;
        this.kit = spec.kit();
        int team = 0;
        for (List<UUID> t : spec.teams()) {
            List<MatchPlayer> members = new ArrayList<>();
            for (UUID u : t) {
                Player p = Bukkit.getPlayer(u);
                MatchPlayer mp = new MatchPlayer(u, p == null ? "?" : p.getName(), team);
                Profile profile = pd.profiles().get(u);
                mp.eloBefore = profile == null ? pd.settings().startElo : profile.elo(kit.id());
                mp.playedBefore = profile == null || profile.statsOrNull(kit.id()) == null ? 0
                        : profile.statsOrNull(kit.id()).rankedPlayed;
                players.put(u, mp);
                members.add(mp);
            }
            teams.add(members);
            team++;
        }
        roundWins = new int[teams.size()];
        int rounds = spec.rounds() > 0 ? spec.rounds() : kit.settings().roundsToWin;
        roundsToWin = spec.kind().freeForAll() || kit.has(Rule.OWN_INVENTORY) ? 1 : Math.max(1, rounds);
    }

    // ---- read-only views (used by commands, placeholders, the API) ----

    public String id() {
        return id;
    }

    public Kit kit() {
        return kit;
    }

    public Arena arena() {
        return arena;
    }

    public MatchSpec spec() {
        return spec;
    }

    public synchronized Phase phase() {
        return phase;
    }

    public synchronized MatchPlayer player(UUID u) {
        return players.get(u);
    }

    public synchronized List<MatchPlayer> playersView() {
        return List.copyOf(players.values());
    }

    public Set<UUID> spectators() {
        return Collections.unmodifiableSet(spectators);
    }

    public synchronized int round() {
        return round;
    }

    public synchronized int[] roundWins() {
        return roundWins.clone();
    }

    public synchronized boolean fighting() {
        return phase == Phase.FIGHTING;
    }

    public synchronized boolean frozen() {
        return phase == Phase.PREPARING || phase == Phase.COUNTDOWN;
    }

    public synchronized boolean sameTeam(UUID a, UUID b) {
        MatchPlayer x = players.get(a);
        MatchPlayer y = players.get(b);
        return x != null && y != null && x.team == y.team;
    }

    public synchronized boolean isAlive(UUID u) {
        MatchPlayer mp = players.get(u);
        return mp != null && mp.alive && !mp.forfeited && phase != Phase.ENDED;
    }

    public String opponentsOf(UUID u) {
        List<String> names = new ArrayList<>();
        synchronized (this) {
            MatchPlayer me = players.get(u);
            for (MatchPlayer mp : players.values()) {
                if (me == null || mp.team != me.team) {
                    names.add(mp.name);
                }
            }
        }
        return String.join(", ", names);
    }

    // ---- start ----

    void begin() {
        List<MatchPlayer> list;
        synchronized (this) {
            assignSpawns();
            list = List.copyOf(players.values());
        }
        for (MatchPlayer mp : list) {
            if (Bukkit.getPlayer(mp.uuid) == null) {
                cancel(mp.name + " left before it started");
                return;
            }
        }
        for (MatchPlayer mp : list) {
            Player p = Bukkit.getPlayer(mp.uuid);
            pd.msg().send(p, "match-starting", "kit", kit.displayName(), "opponents", opponentsOf(mp.uuid),
                    "map", " on " + arena.displayName());
            pd.sched().entity(p, () -> snapshotAndEnter(p, mp), () -> goneBeforeStart(mp));
        }
    }

    private void assignSpawns() {
        if (spec.kind().freeForAll() || teams.size() > Math.max(2, arena.teamCount())) {
            List<Location> all = arena.allSpawns();
            int i = 0;
            for (MatchPlayer mp : players.values()) {
                mp.spawn = all.get(i++ % all.size());
            }
            return;
        }
        for (List<MatchPlayer> team : teams) {
            if (team.isEmpty()) {
                continue;
            }
            List<Location> spawns = arena.spawnsFor(team.get(0).team + 1);
            if (spawns.isEmpty()) {
                spawns = arena.allSpawns();
            }
            int i = 0;
            for (MatchPlayer mp : team) {
                mp.spawn = spawns.get(i++ % spawns.size());
            }
        }
    }

    /**
     * On the player's thread: close any open menu (cursor and crafting-grid items go back into the inventory), save
     * everything, and for kit matches empty the inventory in the same tick, so nothing can be moved out (into a chest,
     * to another player) after the save and come back again with the restore.
     */
    private void snapshotAndEnter(Player p, MatchPlayer mp) {
        String data;
        synchronized (this) {
            if (phase == Phase.ENDED || mp.finished) {
                return;
            }
            p.closeInventory();
            PlayerSnapshot snap = PlayerSnapshot.capture(p);
            data = snap.encode();
            mp.snapshot = snap;
            mp.snapshotData = data;
            if (!kit.has(Rule.OWN_INVENTORY)) {
                p.getInventory().clear();
            }
        }
        pd.storage().saveSnapshot(mp.uuid, "MATCH", data).whenComplete((ok, err) -> {
            if (err != null) {
                pd.getLogger().log(Level.SEVERE, "Match " + id + ": could not save " + mp.name
                        + "'s items, cancelling the match", err);
                pd.sched().global(() -> cancel("couldn't save a player's items"));
                return;
            }
            pd.sched().entity(p, () -> enter(p, mp), () -> goneBeforeStart(mp));
        });
    }

    private void goneBeforeStart(MatchPlayer mp) {
        synchronized (this) {
            mp.connected = false;
            mp.prepared = true;
            if (phase == Phase.ENDED) {
                return;
            }
            mp.forfeited = true;
            mp.alive = false;
            checkRoundOver();
            maybeStartCountdown();
        }
    }

    /** Teleport to the spawn, then hand out the kit. Used at the start and before each round. */
    private void enter(Player p, MatchPlayer mp) {
        synchronized (this) {
            if (phase == Phase.ENDED) {
                finishPlayer(mp);
                return;
            }
        }
        p.teleportAsync(mp.spawn).whenComplete((ok, err) -> pd.sched().entity(p, () -> {
            synchronized (this) {
                if (phase == Phase.ENDED) {
                    finishPlayer(mp);
                    return;
                }
                if (!Boolean.TRUE.equals(ok)) {
                    pd.getLogger().warning("Match " + id + ": teleporting " + mp.name + " into " + arena.id() + " failed");
                    pd.sched().global(() -> cancel("couldn't move " + mp.name + " into the arena"));
                    return;
                }
                equip(p, mp);
                mp.needsKit = false;
                mp.prepared = true;
                maybeStartCountdown();
            }
        }));
    }

    private void equip(Player p, MatchPlayer mp) {
        boolean own = kit.has(Rule.OWN_INVENTORY);
        p.closeInventory();
        p.setItemOnCursor(null);
        if (!own) {
            ItemStack[] items = pd.kits().layoutFor(pd.profiles().get(mp.uuid), kit);
            for (ItemStack it : items) {
                Tags.set(it, Tags.KIT, id);
            }
            p.getInventory().setContents(items);
        }
        for (PotionEffect e : p.getActivePotionEffects()) {
            p.removePotionEffect(e.getType());
        }
        p.addPotionEffects(kit.effects());
        p.setGameMode(GameMode.SURVIVAL);
        p.setAllowFlight(false);
        p.setFlying(false);
        AttributeInstance max = Compat.maxHealth(p);
        double maxHealth = kit.has(Rule.HEALTH_SCALE) ? kit.settings().maxHealth : 20.0;
        if (max != null) {
            max.setBaseValue(maxHealth);
        }
        p.setHealth(maxHealth);
        p.setFoodLevel(20);
        p.setSaturation(20);
        p.setFireTicks(0);
        p.setFallDistance(0);
        p.setLevel(0);
        p.setExp(0);
        p.setMaximumNoDamageTicks(kit.has(Rule.COMBO) ? 1 : 20);
        p.setNoDamageTicks(0);
    }

    private void maybeStartCountdown() {
        if (phase != Phase.PREPARING) {
            return;
        }
        for (MatchPlayer mp : players.values()) {
            if (!mp.prepared) {
                return;
            }
        }
        phase = Phase.COUNTDOWN;
        countdownLeft = round > 1 && kit.has(Rule.INSTANT_RESPAWN_ROUNDS) ? 0 : kit.settings().countdownSeconds;
        if (clock == null) {
            clock = pd.sched().globalTimer(1, 20, this::tick);
            pd.sched().global(() -> Bukkit.getPluginManager().callEvent(new MatchStartEvent(this)));
        }
    }

    // ---- the clock ----

    private void tick() {
        List<Runnable> after = new ArrayList<>();
        synchronized (this) {
            if (phase == Phase.ENDED) {
                return;
            }
            long now = System.currentTimeMillis();
            for (MatchPlayer mp : players.values()) {
                if (!mp.connected && !mp.forfeited && mp.leftAt > 0
                        && now - mp.leftAt >= pd.settings().reconnectSeconds * 1000L) {
                    after.add(() -> forfeit(mp.uuid, false));
                }
            }
            if (phase == Phase.COUNTDOWN) {
                if (countdownLeft > 0) {
                    title(Text.mm(pd.msg().raw("match-countdown"), "seconds", String.valueOf(countdownLeft)),
                            Component.empty(), Sound.BLOCK_NOTE_BLOCK_HAT);
                    countdownLeft--;
                } else {
                    phase = Phase.FIGHTING;
                    fightStartedAt = now;
                    suddenDeath = false;
                    title(Text.mm(pd.msg().raw("match-go")), Component.empty(), Sound.ENTITY_PLAYER_LEVELUP);
                }
            } else if (phase == Phase.FIGHTING) {
                int limit = kit.settings().timeLimitSeconds;
                long elapsed = (now - fightStartedAt) / 1000;
                if (limit > 0 && elapsed >= limit && !suddenDeath) {
                    suddenDeath = true;
                    broadcast(pd.msg().get("match-sudden-death"));
                    for (MatchPlayer mp : players.values()) {
                        Player p = online(mp);
                        if (p != null && mp.alive) {
                            pd.sched().entity(p, () -> p.addPotionEffect(
                                    new PotionEffect(PotionEffectType.WITHER, PotionEffect.INFINITE_DURATION, 1)));
                        }
                    }
                }
                if (limit > 0 && elapsed >= limit + pd.settings().suddenDeathSeconds) {
                    after.add(() -> {
                        synchronized (this) {
                            if (phase == Phase.FIGHTING) {
                                roundOver(-1);
                            }
                        }
                    });
                }
                if (kit.has(Rule.BOXING) && teams.size() == 2) {
                    boxingBar();
                }
            }
        }
        after.forEach(Runnable::run);
    }

    private void boxingBar() {
        int goal = kit.settings().boxingHits;
        for (MatchPlayer mp : players.values()) {
            Player p = online(mp);
            if (p == null) {
                continue;
            }
            int other = 0;
            for (MatchPlayer o : players.values()) {
                if (o.team != mp.team) {
                    other = Math.max(other, o.hits);
                }
            }
            p.sendActionBar(pd.msg().get("match-boxing-hits", "own", String.valueOf(mp.hits),
                    "other", String.valueOf(other), "goal", String.valueOf(goal)));
        }
    }

    // ---- combat ----

    /** A hit landed. Returns true when the hit wins a boxing round. */
    public synchronized boolean hit(UUID attacker, UUID victim) {
        MatchPlayer a = players.get(attacker);
        MatchPlayer v = players.get(victim);
        if (a == null || v == null || phase != Phase.FIGHTING || a.team == v.team) {
            return false;
        }
        a.hits++;
        a.combo++;
        a.bestCombo = Math.max(a.bestCombo, a.combo);
        v.combo = 0;
        v.lastHitAt = System.currentTimeMillis();
        v.lastAttacker = attacker;
        a.lastHitAt = System.currentTimeMillis();
        return kit.has(Rule.BOXING) && a.hits >= kit.settings().boxingHits;
    }

    public synchronized void potionUsed(UUID u) {
        MatchPlayer mp = players.get(u);
        if (mp != null) {
            mp.potions++;
        }
    }

    public synchronized UUID recentAttacker(UUID victim) {
        MatchPlayer v = players.get(victim);
        if (v == null || v.lastAttacker == null) {
            return null;
        }
        long window = pd.settings().combatTagSeconds * 1000L;
        return System.currentTimeMillis() - v.lastHitAt <= Math.max(window, 10_000) ? v.lastAttacker : null;
    }

    /** A player is out for this round (killed, fell, lost a boxing round). */
    public void eliminate(UUID victim, UUID killer, double killerHealth) {
        Player vp = Bukkit.getPlayer(victim);
        synchronized (this) {
            MatchPlayer v = players.get(victim);
            if (v == null || !v.alive || phase == Phase.ENDED) {
                return;
            }
            v.alive = false;
            v.deaths++;
            MatchPlayer k = killer == null ? null : players.get(killer);
            if (k != null && k != v) {
                if (k.team != v.team) {
                    k.kills++;
                }
                broadcast(pd.msg().get("match-killed", "victim", v.name, "killer", k.name,
                        "health", killerHealth > 0 ? " (" + String.format("%.1f", killerHealth / 2) + "❤)" : ""));
            } else {
                broadcast(pd.msg().get("match-died", "victim", v.name));
            }
            if (vp != null) {
                v.healthLeft = 0;
                v.finalInventory = null;
                pd.sched().entity(vp, () -> {
                    vp.closeInventory();
                    synchronized (this) {
                        if (v.finalInventory == null) {
                            v.finalInventory = vp.getInventory().getContents();
                        }
                    }
                    if (!kit.has(Rule.OWN_INVENTORY)) {
                        vp.getInventory().clear();
                    }
                    vp.setFireTicks(0);
                    for (PotionEffect e : vp.getActivePotionEffects()) {
                        vp.removePotionEffect(e.getType());
                    }
                    AttributeInstance max = Compat.maxHealth(vp);
                    vp.setHealth(max == null ? 20 : max.getValue());
                    vp.setGameMode(GameMode.SPECTATOR);
                });
            }
            checkRoundOver();
        }
    }

    /**
     * Leaving for good: /leave, a timed-out disconnect, or combat logging. Counts as a loss.
     * {@code now} = also send them to the lobby straight away (they're online and asked to go).
     */
    public void forfeit(UUID u, boolean now) {
        MatchPlayer mp;
        synchronized (this) {
            mp = players.get(u);
            if (mp == null || phase == Phase.ENDED) {
                return;
            }
            if (mp.forfeited) {
                if (now) {
                    finishPlayer(mp);
                }
                return;
            }
            mp.forfeited = true;
            broadcast(pd.msg().get("match-forfeit", "name", mp.name));
            if (mp.alive) {
                mp.alive = false;
                mp.deaths++;
                MatchPlayer k = mp.lastAttacker == null ? null : players.get(recentAttacker(u));
                if (k != null) {
                    k.kills++;
                }
            }
            checkRoundOver();
            if (now && phase != Phase.ENDED) {
                finishPlayer(mp);
            }
        }
    }

    /** Disconnected. Called on the player's thread before they leave, so their items can still be read. */
    public void disconnected(Player p) {
        boolean forfeitNow;
        synchronized (this) {
            MatchPlayer mp = players.get(p.getUniqueId());
            if (mp == null || phase == Phase.ENDED || mp.finished) {
                return;
            }
            mp.connected = false;
            mp.leftAt = System.currentTimeMillis();
            p.closeInventory();
            mp.finalInventory = p.getInventory().getContents();
            if (kit.has(Rule.OWN_INVENTORY) && mp.snapshot != null) {
                // Own items: what they leave with is what they own now, not what they came in with.
                mp.snapshot = mp.snapshot.withInventory(p.getInventory().getContents());
                mp.snapshotData = mp.snapshot.encode();
                pd.storage().saveSnapshot(mp.uuid, "MATCH", mp.snapshotData);
            }
            if (mp.forfeited || !mp.alive) {
                return;
            }
            long tag = pd.settings().combatTagSeconds * 1000L;
            boolean tagged = mp.lastHitAt > 0 && System.currentTimeMillis() - mp.lastHitAt <= tag;
            forfeitNow = pd.settings().reconnectSeconds == 0 || tagged || phase != Phase.FIGHTING;
            if (!forfeitNow) {
                broadcast(pd.msg().get("match-left", "name", mp.name,
                        "seconds", String.valueOf(pd.settings().reconnectSeconds)));
            }
        }
        if (forfeitNow) {
            forfeit(p.getUniqueId(), false);
        }
    }

    /** Back inside the reconnect window. Called on the player's thread. */
    public void reconnected(Player p) {
        MatchPlayer mp;
        Location to;
        boolean alive;
        boolean kitUp;
        synchronized (this) {
            mp = players.get(p.getUniqueId());
            if (mp == null || phase == Phase.ENDED) {
                return;
            }
            if (mp.forfeited) {
                // Timed out: they're out of this match for good, send them home now.
                mp.connected = true;
                finishPlayer(mp);
                return;
            }
            mp.connected = true;
            mp.leftAt = 0;
            broadcast(pd.msg().get("match-returned", "name", mp.name));
            alive = mp.alive && phase != Phase.ROUND_OVER;
            kitUp = alive && mp.needsKit;
            to = alive ? mp.spawn : arena.spectatorSpawn();
        }
        p.teleportAsync(to).whenComplete((ok, err) -> pd.sched().entity(p, () -> {
            synchronized (this) {
                if (phase == Phase.ENDED || mp.finished) {
                    return;
                }
                if (!alive) {
                    p.setGameMode(GameMode.SPECTATOR);
                } else if (kitUp) {
                    // A new round started while they were away: they get that round's fresh kit.
                    equip(p, mp);
                    mp.needsKit = false;
                } else {
                    p.setGameMode(GameMode.SURVIVAL);
                }
            }
        }));
    }

    public synchronized void ready(UUID u) {
        MatchPlayer mp = players.get(u);
        if (mp == null || phase != Phase.ROUND_OVER || mp.ready) {
            return;
        }
        mp.ready = true;
        broadcast(pd.msg().get("match-ready", "name", mp.name));
        for (MatchPlayer o : players.values()) {
            if (o.connected && !o.forfeited && !o.ready) {
                return;
            }
        }
        int token = roundToken;
        pd.sched().global(() -> nextRound(token));
    }

    // ---- rounds ----

    private List<Integer> aliveTeams() {
        List<Integer> out = new ArrayList<>();
        for (List<MatchPlayer> t : teams) {
            for (MatchPlayer mp : t) {
                if (mp.alive && !mp.forfeited) {
                    out.add(mp.team);
                    break;
                }
            }
        }
        return out;
    }

    private void checkRoundOver() {
        if (phase == Phase.ENDED || phase == Phase.ROUND_OVER) {
            return;
        }
        List<Integer> alive = aliveTeams();
        if (alive.size() <= 1) {
            roundOver(alive.isEmpty() ? -1 : alive.get(0));
        }
    }

    private void roundOver(int winner) {
        if (phase == Phase.ENDED) {
            return;
        }
        phase = Phase.ROUND_OVER;
        if (winner >= 0) {
            roundWins[winner]++;
        }
        boolean teamGone = false;
        for (List<MatchPlayer> t : teams) {
            boolean anyLeft = false;
            for (MatchPlayer mp : t) {
                anyLeft |= !mp.forfeited;
            }
            teamGone |= !anyLeft;
        }
        if (winner < 0 || roundWins[winner] >= roundsToWin || teamGone || teams.size() > 2) {
            end(winner);
            return;
        }
        broadcast(pd.msg().get("match-round", "team", teamName(winner), "round", String.valueOf(round),
                "score", score()));
        for (MatchPlayer mp : players.values()) {
            mp.ready = false;
        }
        int token = ++roundToken;
        pd.sched().globalLater(pd.settings().roundDelaySeconds * 20L, () -> nextRound(token));
    }

    private void nextRound(int token) {
        synchronized (this) {
            if (phase != Phase.ROUND_OVER || token != roundToken) {
                return;
            }
            roundToken++;
            phase = Phase.PREPARING;
            round++;
        }
        pd.arenas().restoreForNextRound(arena, () -> {
            List<MatchPlayer> back = new ArrayList<>();
            synchronized (this) {
                if (phase == Phase.ENDED) {
                    return;
                }
                for (MatchPlayer mp : players.values()) {
                    if (mp.forfeited) {
                        mp.prepared = true;
                        continue;
                    }
                    mp.alive = true;
                    mp.needsKit = !mp.connected;
                    mp.hits = 0;
                    mp.combo = 0;
                    mp.lastHitAt = 0;
                    mp.lastAttacker = null;
                    mp.prepared = !mp.connected;
                    if (mp.connected) {
                        back.add(mp);
                    }
                }
                maybeStartCountdown();
            }
            for (MatchPlayer mp : back) {
                Player p = Bukkit.getPlayer(mp.uuid);
                if (p == null) {
                    synchronized (this) {
                        mp.prepared = true;
                        maybeStartCountdown();
                    }
                    continue;
                }
                pd.sched().entity(p, () -> enter(p, mp), () -> {
                    synchronized (this) {
                        mp.prepared = true;
                        maybeStartCountdown();
                    }
                });
            }
        });
    }

    private String teamName(int team) {
        if (team < 0) {
            return "Nobody";
        }
        List<String> names = new ArrayList<>();
        for (MatchPlayer mp : teams.get(team)) {
            names.add(mp.name);
        }
        return String.join(", ", names);
    }

    private String score() {
        List<String> parts = new ArrayList<>();
        for (int w : roundWins) {
            parts.add(String.valueOf(w));
        }
        return String.join(" - ", parts);
    }

    // ---- the end ----

    /** Ends the match with no result: bets refunded, no stats. For shutdown and broken starts. */
    public void cancel(String why) {
        synchronized (this) {
            if (phase == Phase.ENDED) {
                return;
            }
            phase = Phase.ENDED;
            stopClock();
            broadcast(pd.msg().get("match-draw"));
            pd.getLogger().info("Match " + id + " cancelled: " + why);
            if (spec.bet() > 0 && !pd.stopping()) {
                // While stopping, the bet stays HELD and is refunded at the next start.
                pd.escrow().refund(id, why);
            }
            for (MatchPlayer mp : players.values()) {
                finishPlayer(mp);
            }
            releaseSpectators();
        }
        MatchResult result = new MatchResult(id, spec, -1, List.of(), List.of(), true);
        if (pd.stopping()) {
            wrapUp(result);
        } else {
            pd.sched().global(() -> wrapUp(result));
        }
    }

    private void end(int winner) {
        phase = Phase.ENDED;
        stopClock();
        long ended = System.currentTimeMillis();
        List<UUID> winners = new ArrayList<>();
        List<UUID> losers = new ArrayList<>();
        for (MatchPlayer mp : players.values()) {
            if (winner >= 0 && mp.team == winner) {
                winners.add(mp.uuid);
            } else if (winner >= 0) {
                losers.add(mp.uuid);
            }
            if (mp.alive) {
                Player p = online(mp);
                if (p != null) {
                    mp.healthLeft = p.getHealth();
                }
            }
        }
        boolean rankedHere = spec.ranked() && teams.size() == 2 && winner >= 0;
        boolean frozen = rankedHere && pd.matches().pairLimitReached(players.keySet());
        double[] avg = new double[teams.size()];
        for (List<MatchPlayer> t : teams) {
            double sum = 0;
            for (MatchPlayer mp : t) {
                sum += mp.eloBefore;
            }
            avg[t.isEmpty() ? 0 : t.get(0).team] = t.isEmpty() ? 0 : sum / t.size();
        }
        List<Storage.MatchPlayerRow> history = new ArrayList<>();
        for (MatchPlayer mp : players.values()) {
            Integer change = null;
            mp.eloAfter = mp.eloBefore;
            if (rankedHere && !frozen) {
                double own = avg[mp.team];
                double other = avg[mp.team == 0 ? 1 : 0];
                change = pd.elo().change(own, other, mp.team == winner, mp.playedBefore);
                mp.eloAfter = pd.elo().apply(mp.eloBefore, change);
            }
            Boolean won = winner < 0 ? null : mp.team == winner;
            pd.stats().record(new StatsService.Outcome(mp.uuid, mp.name, kit.id(), won, mp.kills, mp.deaths, change));
            history.add(new Storage.MatchPlayerRow(mp.uuid, mp.name, mp.team, mp.team == winner, mp.eloBefore, mp.eloAfter));
        }
        pd.storage().saveMatch(id, kit.id(), spec.ranked(), spec.kind().name(), arena.id(), createdAt, ended, winner,
                null, history);
        sendSummary(winner, rankedHere, frozen);
        if (spec.bet() > 0) {
            if (winner < 0) {
                pd.escrow().refund(id, "draw").thenRun(() -> tellAll("bet-refunded", spec.bet()));
            } else {
                pd.escrow().payout(id, winners).thenAccept(share -> {
                    for (UUID w : winners) {
                        Player p = Bukkit.getPlayer(w);
                        if (p != null) {
                            pd.msg().send(p, "bet-won", "amount", money(share));
                        }
                    }
                });
            }
        }
        if (winner >= 0) {
            runCommands(winners, losers);
        }
        if (spec.stake() && winner >= 0 && winners.size() == 1 && losers.size() == 1) {
            settleStake(players.get(winners.get(0)), players.get(losers.get(0)));
        } else {
            for (MatchPlayer mp : players.values()) {
                finishPlayer(mp);
            }
        }
        releaseSpectators();
        MatchResult result = new MatchResult(id, spec, winner, winners, losers, false);
        pd.matches().remember(this, result);
        pd.sched().global(() -> wrapUp(result));
    }

    private void wrapUp(MatchResult result) {
        pd.matches().ended(this);
        pd.arenas().reset(arena, () -> pd.matches().arenaFreed());
        Bukkit.getPluginManager().callEvent(new MatchEndEvent(result));
        if (spec.onEnd() != null) {
            try {
                spec.onEnd().accept(result);
            } catch (RuntimeException e) {
                pd.getLogger().log(Level.SEVERE, "Match " + id + ": the end handler failed", e);
            }
        }
    }

    private void stopClock() {
        if (clock != null) {
            clock.cancel();
            clock = null;
        }
    }

    private void runCommands(List<UUID> winners, List<UUID> losers) {
        String winnerNames = names(winners);
        String loserNames = names(losers);
        List<String> cmds = new ArrayList<>();
        for (UUID w : winners) {
            for (String c : pd.settings().winCommands) {
                cmds.add(fill(c, players.get(w).name, loserNames, players.get(w).name, kit.id()));
            }
        }
        for (UUID l : losers) {
            for (String c : pd.settings().loseCommands) {
                cmds.add(fill(c, winnerNames, players.get(l).name, players.get(l).name, kit.id()));
            }
        }
        if (!cmds.isEmpty()) {
            pd.sched().global(() -> cmds.forEach(c -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), c)));
        }
    }

    /** {player} is the player the command runs for: a winner in win-commands, a loser in lose-commands. */
    static String fill(String cmd, String winner, String loser, String player, String kitId) {
        return cmd.replace("{winner}", winner).replace("{loser}", loser).replace("{kit}", kitId)
                .replace("{player}", player);
    }

    private String names(Collection<UUID> ids) {
        List<String> out = new ArrayList<>();
        for (UUID u : ids) {
            out.add(players.get(u).name);
        }
        return String.join(", ", out);
    }

    private void sendSummary(int winner, boolean ranked, boolean frozen) {
        String mode = spec.ranked() ? "ranked" : "unranked";
        List<Component> lines = new ArrayList<>();
        lines.add(pd.msg().get("summary-header"));
        if (winner < 0) {
            lines.add(pd.msg().get("match-draw"));
        } else {
            List<UUID> w = new ArrayList<>();
            List<UUID> l = new ArrayList<>();
            for (MatchPlayer mp : players.values()) {
                (mp.team == winner ? w : l).add(mp.uuid);
            }
            lines.add(pd.msg().get("summary-winner", "names", names(w)));
            lines.add(pd.msg().get("summary-loser", "names", names(l)));
        }
        for (MatchPlayer mp : players.values()) {
            lines.add(pd.msg().get("summary-player", "name", mp.name, "hits", String.valueOf(mp.hits),
                    "combo", String.valueOf(mp.bestCombo), "health", String.format("%.1f", mp.healthLeft / 2),
                    "potions", String.valueOf(mp.potions), "match", id));
        }
        lines.add(pd.msg().get("summary-actions", "kit", kit.id(), "mode", mode));
        lines.add(pd.msg().get("summary-header"));
        for (MatchPlayer mp : players.values()) {
            Player p = online(mp);
            if (p == null) {
                continue;
            }
            lines.forEach(p::sendMessage);
            if (ranked && frozen) {
                pd.msg().send(p, "match-elo-frozen", "name", opponentsOf(mp.uuid));
            } else if (ranked) {
                int change = mp.eloAfter - mp.eloBefore;
                pd.msg().send(p, "match-elo", "before", String.valueOf(mp.eloBefore),
                        "after", String.valueOf(mp.eloAfter),
                        "change", Text.mm(change >= 0 ? "<green>+" + change : "<red>" + change));
                Divisions.Division up = pd.settings().divisions.promotion(mp.eloBefore, mp.eloAfter);
                if (up != null) {
                    pd.msg().send(p, "match-division", "division", Text.mm(up.display()));
                    String name = mp.name;
                    pd.sched().global(() -> up.commands().forEach(c -> Bukkit.dispatchCommand(
                            Bukkit.getConsoleSender(), c.replace("{player}", name))));
                }
            }
        }
        for (UUID s : spectators) {
            Player p = Bukkit.getPlayer(s);
            if (p != null) {
                lines.forEach(p::sendMessage);
            }
        }
    }

    /** Own-inventory stake: the loser's items go to the winner as mail, in one database transaction. */
    private void settleStake(MatchPlayer winner, MatchPlayer loser) {
        finishPlayer(winner);
        Player lp = online(loser);
        String reason = "Won from " + loser.name + " (" + kit.displayName() + ")";
        if (lp == null) {
            loser.finished = true;
            PlayerSnapshot snap = loser.snapshot;
            if (snap == null) {
                return;
            }
            ItemStack[] items = loser.finalInventory != null ? loser.finalInventory : snap.inventory();
            String emptied = snap.withInventory(new ItemStack[PlayerSnapshot.INVENTORY_SIZE]).encode();
            pd.storage().stake(loser.uuid, emptied, winner.uuid, ItemCodec.encode(compact(items)), reason)
                    .thenRun(() -> mailNotice(winner.uuid));
            return;
        }
        loser.finished = true;
        pd.matches().restoring(loser.uuid, true);
        pd.sched().entity(lp, () -> {
            lp.closeInventory();
            ItemStack[] items = lp.getInventory().getContents();
            pd.matches().rememberInventory(id, loser.name, items);
            lp.getInventory().clear();
            PlayerSnapshot emptiedSnap = loser.snapshot.withInventory(new ItemStack[PlayerSnapshot.INVENTORY_SIZE]);
            String emptied = emptiedSnap.encode();
            pd.storage().stake(loser.uuid, emptied, winner.uuid, ItemCodec.encode(compact(items)), reason)
                    .whenComplete((ok, err) -> {
                        if (err != null) {
                            pd.getLogger().log(Level.SEVERE, "Match " + id + ": stake transfer failed; "
                                    + loser.name + " gets their items back", err);
                            pd.sched().entity(lp, () -> restoreAndSend(lp, loser.snapshot, loser.snapshotData, true));
                            return;
                        }
                        mailNotice(winner.uuid);
                        pd.sched().entity(lp, () -> restoreAndSend(lp, emptiedSnap, emptied, true),
                                () -> pd.matches().restoring(loser.uuid, false));
                    });
        }, () -> pd.matches().restoring(loser.uuid, false));
    }

    private void mailNotice(UUID u) {
        Player p = Bukkit.getPlayer(u);
        if (p != null) {
            pd.mail().notifyIfAny(p);
        }
    }

    private static ItemStack[] compact(ItemStack[] items) {
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack it : items) {
            if (it != null && !it.getType().isAir()) {
                out.add(it);
            }
        }
        return out.toArray(new ItemStack[0]);
    }

    /** Puts a player back the way they came in and sends them to the lobby. Safe to call twice. */
    private void finishPlayer(MatchPlayer mp) {
        if (mp.finished) {
            return;
        }
        mp.finished = true;
        pd.matches().leftMatch(mp.uuid, this);
        Player p = Bukkit.getPlayer(mp.uuid);
        if (p == null || mp.snapshot == null) {
            // Offline: the saved snapshot is applied when they next join.
            return;
        }
        boolean restoreItems = !kit.has(Rule.OWN_INVENTORY);
        PlayerSnapshot snap = mp.snapshot;
        String data = mp.snapshotData;
        ItemStack[] dead = mp.finalInventory;
        pd.matches().restoring(mp.uuid, true);
        pd.sched().entity(p, () -> {
            pd.matches().rememberInventory(id, mp.name, dead != null ? dead : p.getInventory().getContents());
            restoreAndSend(p, snap, data, restoreItems);
        }, () -> pd.matches().restoring(mp.uuid, false));
    }

    /** On the player's thread. */
    private void restoreAndSend(Player p, PlayerSnapshot snap, String data, boolean restoreItems) {
        snap.apply(p, restoreItems);
        // Delete the saved copy in the same tick as it is applied, before the teleport: a player who logs out
        // during the teleport must not get it applied again at their next join.
        pd.storage().deleteSnapshot(p.getUniqueId(), data);
        Location to = pd.lobby().location();
        if (to == null) {
            to = snap.location();
        }
        Runnable done = () -> pd.sched().entity(p, () -> {
            pd.lobby().onReturn(p);
            pd.matches().restoring(p.getUniqueId(), false);
        }, () -> pd.matches().restoring(p.getUniqueId(), false));
        if (to == null) {
            done.run();
        } else {
            p.teleportAsync(to).whenComplete((ok, err) -> done.run());
        }
    }

    // ---- spectators ----

    public void addSpectator(Player p) {
        spectators.add(p.getUniqueId());
        broadcast(pd.msg().get("spectate-joined", "name", p.getName()));
    }

    public void removeSpectator(UUID u) {
        spectators.remove(u);
    }

    private void releaseSpectators() {
        for (UUID s : List.copyOf(spectators)) {
            pd.matches().stopSpectating(s);
        }
        spectators.clear();
    }

    // ---- output ----

    public void broadcast(Component c) {
        for (MatchPlayer mp : players.values()) {
            Player p = online(mp);
            if (p != null && !mp.finished) {
                p.sendMessage(c);
            }
        }
        for (UUID s : spectators) {
            Player p = Bukkit.getPlayer(s);
            if (p != null) {
                p.sendMessage(c);
            }
        }
    }

    private void tellAll(String key, double amount) {
        for (MatchPlayer mp : players.values()) {
            Player p = Bukkit.getPlayer(mp.uuid);
            if (p != null) {
                pd.msg().send(p, key, "amount", money(amount));
            }
        }
    }

    private void title(Component main, Component sub, Sound sound) {
        Title t = Title.title(main, sub, Title.Times.times(Duration.ZERO, Duration.ofMillis(900), Duration.ofMillis(200)));
        for (MatchPlayer mp : players.values()) {
            Player p = online(mp);
            if (p != null && !mp.finished) {
                pd.sched().entity(p, () -> {
                    p.showTitle(t);
                    p.playSound(p.getLocation(), sound, 1f, 1f);
                });
            }
        }
    }

    private static Player online(MatchPlayer mp) {
        Player p = Bukkit.getPlayer(mp.uuid);
        return p != null && p.isOnline() && mp.connected ? p : null;
    }

    static String money(double v) {
        return v == Math.floor(v) ? String.format("%,.0f", v) : String.format("%,.2f", v);
    }
}
