package dev.pandascript.pandaduels.match;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import dev.pandascript.pandaduels.arena.Arena;
import dev.pandascript.pandaduels.player.PlayerSnapshot;
import dev.pandascript.pandaduels.util.Sched;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;

/** Starts matches (waiting for a free arena if needed), tracks who is in which, spectators and recent results. */
public final class MatchManager {

    /** A match that has been agreed but has no arena yet. Bets are already held. */
    private record Pending(String id, MatchSpec spec, long since, boolean[] told) {
    }

    /** What a player last played, for /duel rematch and the summary's inventory view. */
    public record Recent(MatchResult result, long at) {
    }

    private final PandaDuelsPlugin pd;
    private final Map<UUID, Match> byPlayer = new ConcurrentHashMap<>();
    private final Map<String, Match> byId = new ConcurrentHashMap<>();
    private final Map<UUID, Match> bySpectator = new ConcurrentHashMap<>();
    private final Map<UUID, PlayerSnapshot> spectatorSnapshots = new ConcurrentHashMap<>();
    private final Set<UUID> restoring = ConcurrentHashMap.newKeySet();
    private final List<Pending> pending = Collections.synchronizedList(new ArrayList<>());
    private final Map<UUID, Pending> pendingByPlayer = new ConcurrentHashMap<>();
    private final Map<String, Integer> pairCounts = new ConcurrentHashMap<>();
    private final Map<UUID, Recent> recent = new ConcurrentHashMap<>();
    private final Map<String, Integer> endedByTypeSinceReport = new ConcurrentHashMap<>();
    private final AtomicInteger endedSinceReport = new AtomicInteger();
    private final Map<String, Map<String, ItemStack[]>> inventories = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, false) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Map<String, ItemStack[]>> e) {
                    return size() > 200;
                }
            });
    private Sched.Cancellable timer;

    public MatchManager(PandaDuelsPlugin pd) {
        this.pd = pd;
    }

    public void start() {
        timer = pd.sched().globalTimer(20, 20, this::tryStartPending);
    }

    // ---- lookups ----

    public Match of(UUID u) {
        return byPlayer.get(u);
    }

    public Match byId(String id) {
        return byId.get(id);
    }

    public Collection<Match> active() {
        return Collections.unmodifiableCollection(byId.values());
    }

    public Match spectating(UUID u) {
        return bySpectator.get(u);
    }

    public boolean isPending(UUID u) {
        return pendingByPlayer.containsKey(u);
    }

    public boolean isRestoring(UUID u) {
        return restoring.contains(u);
    }

    public int playersInMatches() {
        return byPlayer.size();
    }

    public int playersInMatches(String kit) {
        int n = 0;
        for (Match m : byId.values()) {
            if (m.kit().id().equals(kit)) {
                n += m.playersView().size();
            }
        }
        return n;
    }

    // ---- starting ----

    /**
     * Starts a match as soon as an arena is free. With a bet, the money is taken first; if anyone can't pay,
     * nothing starts. Returns the match id.
     */
    public String request(MatchSpec spec) {
        String id = UUID.randomUUID().toString();
        Pending p = new Pending(id, spec, System.currentTimeMillis(), new boolean[1]);
        synchronized (this) {
            // Checked and claimed in one step: a queue pop and a duel accept at the same moment can't both start.
            for (UUID u : spec.everyone()) {
                if (pendingByPlayer.containsKey(u) || byPlayer.containsKey(u)) {
                    Player pl = Bukkit.getPlayer(u);
                    for (UUID o : spec.everyone()) {
                        Player op = Bukkit.getPlayer(o);
                        if (op != null) {
                            pd.msg().send(op, "target-busy", "name", pl == null ? "?" : pl.getName());
                        }
                    }
                    return null;
                }
            }
            for (UUID u : spec.everyone()) {
                pendingByPlayer.put(u, p);
            }
        }
        if (spec.bet() > 0) {
            pd.escrow().hold(id, spec.everyone(), spec.bet()).whenComplete((ok, err) -> pd.sched().global(() -> {
                if (err != null || !Boolean.TRUE.equals(ok)) {
                    dropPending(p);
                    for (UUID u : spec.everyone()) {
                        Player pl = Bukkit.getPlayer(u);
                        if (pl != null) {
                            pd.msg().send(pl, "bet-poor", "name", "Someone", "amount", Match.money(spec.bet()));
                        }
                    }
                    return;
                }
                if (!pendingByPlayer.containsValue(p)) {
                    pd.escrow().refund(id, "cancelled before it started");
                    return;
                }
                pending.add(p);
                tryStartPending();
            }));
        } else {
            pending.add(p);
            pd.sched().global(this::tryStartPending);
        }
        return id;
    }

    private void tryStartPending() {
        List<Pending> snapshot;
        synchronized (pending) {
            snapshot = new ArrayList<>(pending);
        }
        for (Pending p : snapshot) {
            Arena arena = pd.arenas().reserve(p.spec().kit().id());
            if (arena == null) {
                if (!p.told()[0]) {
                    p.told()[0] = true;
                    for (UUID u : p.spec().everyone()) {
                        Player pl = Bukkit.getPlayer(u);
                        if (pl != null) {
                            pd.msg().send(pl, "no-arena", "kit", p.spec().kit().displayName());
                        }
                    }
                }
                continue;
            }
            pending.remove(p);
            for (UUID u : p.spec().everyone()) {
                pendingByPlayer.remove(u, p);
            }
            Match m = new Match(pd, p.id(), p.spec(), arena);
            byId.put(m.id(), m);
            for (UUID u : p.spec().everyone()) {
                byPlayer.put(u, m);
            }
            try {
                m.begin();
            } catch (RuntimeException e) {
                pd.getLogger().log(Level.SEVERE, "Match " + m.id() + " failed to start", e);
                m.cancel("it failed to start");
            }
        }
    }

    /** A player left while waiting for an arena: the whole waiting match is called off and bets refunded. */
    public boolean cancelPending(UUID u) {
        Pending p = pendingByPlayer.get(u);
        if (p == null) {
            return false;
        }
        dropPending(p);
        if (p.spec().bet() > 0) {
            pd.escrow().refund(p.id(), "a player left before it started");
        }
        if (p.spec().onEnd() != null) {
            List<UUID> winners = new ArrayList<>();
            List<UUID> losers = new ArrayList<>();
            int winnerTeam = -1;
            for (int t = 0; t < p.spec().teams().size(); t++) {
                if (p.spec().teams().get(t).contains(u)) {
                    losers.addAll(p.spec().teams().get(t));
                } else if (winnerTeam < 0) {
                    winnerTeam = t;
                    winners.addAll(p.spec().teams().get(t));
                }
            }
            p.spec().onEnd().accept(new MatchResult(p.id(), p.spec(), winnerTeam, winners, losers, false));
        }
        return true;
    }

    private void dropPending(Pending p) {
        pending.remove(p);
        for (UUID u : p.spec().everyone()) {
            pendingByPlayer.remove(u, p);
        }
    }

    // ---- called by matches ----

    void leftMatch(UUID u, Match m) {
        byPlayer.remove(u, m);
    }

    void ended(Match m) {
        byId.remove(m.id());
        String type = m.spec().ranked() ? "Ranked queue" : switch (m.spec().kind()) {
            case DUEL -> "Duel";
            case QUEUE -> "Unranked queue";
            case PARTY_DUEL -> "Party duel";
            case PARTY_FFA -> "Party FFA";
            case PARTY_SPLIT -> "Party split";
            case TOURNAMENT -> "Tournament";
        };
        endedByTypeSinceReport.merge(type, 1, Integer::sum);
        endedSinceReport.incrementAndGet();
        for (MatchPlayer mp : m.playersView()) {
            byPlayer.remove(mp.uuid, m);
        }
    }

    /** Matches ended since the last call, for bStats. */
    public int takeEndedCount() {
        return endedSinceReport.getAndSet(0);
    }

    /** Matches ended per type since the last call, for bStats. */
    public Map<String, Integer> takeEndedByType() {
        Map<String, Integer> out = new HashMap<>();
        for (String type : endedByTypeSinceReport.keySet()) {
            Integer n = endedByTypeSinceReport.remove(type);
            if (n != null) {
                out.put(type, n);
            }
        }
        return out;
    }

    void arenaFreed() {
        pd.sched().global(this::tryStartPending);
    }

    public void restoring(UUID u, boolean on) {
        if (on) {
            restoring.add(u);
        } else {
            restoring.remove(u);
        }
    }

    void remember(Match m, MatchResult result) {
        for (MatchPlayer mp : m.playersView()) {
            recent.put(mp.uuid, new Recent(result, System.currentTimeMillis()));
        }
        if (result.winners().size() == 1 && result.losers().size() == 1 && m.spec().ranked()) {
            pairCounts.merge(pairKey(m.playersView().stream().map(MatchPlayer::uuid).toList()), 1, Integer::sum);
        }
    }

    void rememberInventory(String matchId, String name, ItemStack[] items) {
        ItemStack[] copy = new ItemStack[items.length];
        for (int i = 0; i < items.length; i++) {
            copy[i] = items[i] == null ? null : items[i].clone();
        }
        inventories.computeIfAbsent(matchId, k -> new ConcurrentHashMap<>()).put(name.toLowerCase(), copy);
    }

    public ItemStack[] inventoryOf(String matchId, String name) {
        Map<String, ItemStack[]> m = inventories.get(matchId);
        return m == null ? null : m.get(name.toLowerCase());
    }

    public Recent recent(UUID u) {
        Recent r = recent.get(u);
        return r == null || System.currentTimeMillis() - r.at() > 10 * 60_000L ? null : r;
    }

    /** Ranked 1v1s between the same two players today, against ranked.max-same-opponent-per-day. */
    boolean pairLimitReached(Collection<UUID> two) {
        int max = pd.settings().maxSameOpponentPerDay;
        if (max <= 0 || two.size() != 2) {
            return false;
        }
        return pairCounts.getOrDefault(pairKey(List.copyOf(two)), 0) >= max;
    }

    private static String pairKey(List<UUID> two) {
        List<String> ids = new ArrayList<>();
        for (UUID u : two) {
            ids.add(u.toString());
        }
        Collections.sort(ids);
        return LocalDate.now() + "|" + String.join("|", ids);
    }

    // ---- spectating ----

    /** On the viewer's thread. */
    public void spectate(Player viewer, Match m) {
        UUID id = viewer.getUniqueId();
        Match old = bySpectator.get(id);
        if (old != null) {
            // Already watching: keep the snapshot from before the first match, just move to the new one.
            if (old == m) {
                return;
            }
            old.removeSpectator(id);
            bySpectator.put(id, m);
            m.addSpectator(viewer);
            Location at = m.arena().spectatorSpawn();
            if (at != null) {
                viewer.teleportAsync(at);
            }
            return;
        }
        PlayerSnapshot snap = PlayerSnapshot.capture(viewer);
        String data = snap.encode();
        UUID u = viewer.getUniqueId();
        bySpectator.put(u, m);
        spectatorSnapshots.put(u, snap);
        pd.storage().saveSnapshot(u, "SPECTATE", data).thenRun(() -> pd.sched().entity(viewer, () -> {
            if (bySpectator.get(u) != m) {
                return;
            }
            Location at = m.arena().spectatorSpawn();
            viewer.setGameMode(GameMode.SPECTATOR);
            m.addSpectator(viewer);
            if (at != null) {
                viewer.teleportAsync(at);
            }
        }));
    }

    public void stopSpectating(UUID u) {
        Match m = bySpectator.remove(u);
        PlayerSnapshot snap = spectatorSnapshots.remove(u);
        if (m != null) {
            m.removeSpectator(u);
        }
        Player p = Bukkit.getPlayer(u);
        if (p == null || snap == null) {
            return;
        }
        String data = snap.encode();
        pd.sched().entity(p, () -> {
            snap.apply(p, false);
            pd.storage().deleteSnapshot(u, data);
            Location to = pd.lobby().location() != null ? pd.lobby().location() : snap.location();
            Runnable done = () -> pd.sched().entity(p, () -> {
                pd.lobby().onReturn(p);
                pd.msg().send(p, "spectate-stop");
            });
            if (to != null) {
                p.teleportAsync(to).whenComplete((ok, err) -> done.run());
            } else {
                done.run();
            }
        });
    }

    // ---- shutdown ----

    public void shutdown() {
        if (timer != null) {
            timer.cancel();
        }
        for (Match m : List.copyOf(byId.values())) {
            m.cancel("the server is stopping");
        }
        // Bets of waiting matches stay HELD and are refunded at the next start, like a crash.
        pending.clear();
        pendingByPlayer.clear();
    }
}
