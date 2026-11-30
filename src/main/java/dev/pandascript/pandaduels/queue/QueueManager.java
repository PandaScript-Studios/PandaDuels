package dev.pandascript.pandaduels.queue;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import dev.pandascript.pandaduels.api.QueueJoinEvent;
import dev.pandascript.pandaduels.config.Settings;
import dev.pandascript.pandaduels.kit.Kit;
import dev.pandascript.pandaduels.logic.Matchmaker;
import dev.pandascript.pandaduels.match.MatchKind;
import dev.pandascript.pandaduels.match.MatchSpec;
import dev.pandascript.pandaduels.party.Party;
import dev.pandascript.pandaduels.player.Profile;
import dev.pandascript.pandaduels.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Unranked and ranked queues per kit, for solo players and parties of two. Matching runs once a second. */
public final class QueueManager {

    public record Key(String kit, boolean ranked, int size) {
    }

    private record Ticket(Key key, List<UUID> members) {
    }

    private final PandaDuelsPlugin pd;
    private final Map<Key, Matchmaker<UUID>> queues = new ConcurrentHashMap<>();
    /** leader → ticket; every member → their leader. */
    private final Map<UUID, Ticket> tickets = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> leaderOf = new ConcurrentHashMap<>();

    public QueueManager(PandaDuelsPlugin pd) {
        this.pd = pd;
    }

    public void start() {
        pd.sched().globalTimer(20, 20, this::tick);
    }

    /** Settings changed: rebuild the matchmakers but keep who is waiting. */
    public synchronized void rebuild() {
        Map<Key, Matchmaker<UUID>> old = Map.copyOf(queues);
        queues.clear();
        for (Map.Entry<Key, Matchmaker<UUID>> e : old.entrySet()) {
            Matchmaker<UUID> fresh = queue(e.getKey());
            for (Matchmaker.Entry<UUID> entry : e.getValue().entries()) {
                fresh.add(entry);
            }
        }
    }

    private Matchmaker<UUID> queue(Key k) {
        Settings s = pd.settings();
        return queues.computeIfAbsent(k, x -> new Matchmaker<>(x.ranked(), s.eloRangeStart, s.eloRangePerSecond,
                s.eloRangeMax, s.maxPingDifference, s.blockSameAddress));
    }

    public boolean isQueued(UUID u) {
        return leaderOf.containsKey(u);
    }

    public int waiting(String kit, boolean ranked) {
        int n = 0;
        for (Map.Entry<Key, Matchmaker<UUID>> e : queues.entrySet()) {
            if (e.getKey().kit().equals(kit) && e.getKey().ranked() == ranked) {
                n += e.getValue().size() * e.getKey().size();
            }
        }
        return n;
    }

    /** On the player's thread. A party leader queues the whole party (2 players). */
    public synchronized void join(Player p, String kitId, boolean ranked) {
        Kit kit = pd.kits().get(kitId);
        if (kit == null || !kit.enabled()) {
            pd.msg().send(p, "unknown-kit", "kit", kitId);
            return;
        }
        if (ranked && !kit.ranked()) {
            pd.msg().send(p, "queue-not-ranked", "kit", kit.displayName());
            return;
        }
        Party party = pd.parties().of(p.getUniqueId());
        List<UUID> members = new ArrayList<>();
        if (party != null) {
            if (!party.leader().equals(p.getUniqueId())) {
                pd.msg().send(p, "party-not-leader");
                return;
            }
            if (party.size() != 2) {
                pd.msg().send(p, "queue-party-size");
                return;
            }
            members.addAll(party.members());
        } else {
            members.add(p.getUniqueId());
        }
        for (UUID u : members) {
            if (pd.isBusy(u)) {
                Player other = Bukkit.getPlayer(u);
                pd.msg().send(p, u.equals(p.getUniqueId()) ? "busy" : "target-busy", "name",
                        other == null ? "?" : other.getName());
                return;
            }
        }
        QueueJoinEvent event = new QueueJoinEvent(p, kit.id(), ranked);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return;
        }
        Key key = new Key(kit.id(), ranked, members.size());
        int elo = 0;
        for (UUID u : members) {
            Profile pr = pd.profiles().get(u);
            elo += pr == null ? pd.settings().startElo : pr.elo(kit.id());
        }
        elo /= members.size();
        queue(key).add(new Matchmaker.Entry<>(p.getUniqueId(), elo, p.getPing(), address(p), System.currentTimeMillis()));
        tickets.put(p.getUniqueId(), new Ticket(key, members));
        for (UUID u : members) {
            leaderOf.put(u, p.getUniqueId());
            Player m = Bukkit.getPlayer(u);
            if (m != null) {
                pd.msg().send(m, "queue-joined", "kit", kit.displayName(), "mode", ranked ? "ranked" : "unranked");
            }
        }
    }

    /** Leaves the queue (with the whole party ticket). Returns true if they were queued. */
    public synchronized boolean leave(UUID u, boolean tell) {
        UUID leader = leaderOf.get(u);
        if (leader == null) {
            return false;
        }
        Ticket t = tickets.remove(leader);
        if (t != null) {
            queue(t.key()).remove(leader);
            for (UUID m : t.members()) {
                leaderOf.remove(m);
                Player pl = Bukkit.getPlayer(m);
                if (pl != null && tell) {
                    pd.msg().send(pl, "queue-left");
                }
            }
        }
        leaderOf.remove(u);
        return true;
    }

    private static String address(Player p) {
        InetSocketAddress a = p.getAddress();
        return a == null || a.getAddress() == null ? null : a.getAddress().getHostAddress();
    }

    private void tick() {
        List<Runnable> starts = new ArrayList<>();
        long now = System.currentTimeMillis();
        synchronized (this) {
            for (Map.Entry<Key, Matchmaker<UUID>> e : queues.entrySet()) {
                Key key = e.getKey();
                Kit kit = pd.kits().get(key.kit());
                for (Matchmaker.Pair<UUID> pair : e.getValue().poll(now)) {
                    Ticket a = tickets.remove(pair.a().key());
                    Ticket b = tickets.remove(pair.b().key());
                    for (Ticket t : new Ticket[]{a, b}) {
                        if (t != null) {
                            t.members().forEach(leaderOf::remove);
                        }
                    }
                    if (a == null || b == null || kit == null) {
                        continue;
                    }
                    MatchSpec spec = new MatchSpec(kit, MatchKind.QUEUE, key.ranked(), List.of(a.members(), b.members()),
                            0, false, 0, null);
                    starts.add(() -> pd.matches().request(spec));
                }
                actionBars(key, e.getValue(), now);
            }
        }
        starts.forEach(Runnable::run);
    }

    private void actionBars(Key key, Matchmaker<UUID> q, long now) {
        Kit kit = pd.kits().get(key.kit());
        if (kit == null) {
            return;
        }
        for (Matchmaker.Entry<UUID> entry : q.entries()) {
            Ticket t = tickets.get(entry.key());
            if (t == null) {
                continue;
            }
            long waited = now - entry.joinedAt();
            String range = key.ranked() ? " <dark_gray>·</dark_gray> <gray>±" + q.range(waited) + " Elo" : "";
            for (UUID u : t.members()) {
                Player p = Bukkit.getPlayer(u);
                if (p != null) {
                    p.sendActionBar(Text.mm(pd.msg().raw("queue-searching").replace("<range>", range),
                            "kit", kit.displayName(), "mode", key.ranked() ? "ranked" : "unranked",
                            "time", Text.duration(waited / 1000)));
                }
            }
        }
    }
}
