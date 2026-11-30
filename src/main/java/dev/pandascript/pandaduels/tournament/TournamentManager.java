package dev.pandascript.pandaduels.tournament;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import dev.pandascript.pandaduels.kit.Kit;
import dev.pandascript.pandaduels.logic.Bracket;
import dev.pandascript.pandaduels.match.MatchKind;
import dev.pandascript.pandaduels.match.MatchResult;
import dev.pandascript.pandaduels.match.MatchSpec;
import dev.pandascript.pandaduels.party.Party;
import dev.pandascript.pandaduels.util.Sched;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * One single-elimination tournament at a time. Entries are solo players or whole parties of the team size.
 * Rounds run all their matches at once (as many as there are free arenas).
 */
public final class TournamentManager {

    public enum State { NONE, SIGNUP, RUNNING }

    /** An entry: one player or a party, named after its leader. */
    public record Entry(UUID leader, String name, List<UUID> members) {
    }

    private final PandaDuelsPlugin pd;
    private State state = State.NONE;
    private Kit kit;
    private int teamSize;
    private final List<Entry> entries = new ArrayList<>();
    private final java.util.Set<Entry> alive = new java.util.HashSet<>();
    private Bracket<Entry> bracket;
    private Sched.Cancellable signupTimer;
    private long signupEnds;

    public TournamentManager(PandaDuelsPlugin pd) {
        this.pd = pd;
    }

    public synchronized State state() {
        return state;
    }

    /** Still in a running tournament: they can't queue or duel in between their games. */
    public synchronized boolean isPlaying(UUID u) {
        if (state != State.RUNNING) {
            return false;
        }
        for (Entry e : alive) {
            if (e.members().contains(u)) {
                return true;
            }
        }
        return false;
    }

    public synchronized String describe() {
        if (state == State.NONE) {
            return "none";
        }
        return kit.displayName() + " " + teamSize + "v" + teamSize + ", " + state.name().toLowerCase() + ", "
                + entries.size() + " entries" + (bracket != null ? ", round " + bracket.round() : "");
    }

    public synchronized boolean start(Kit kit, int teamSize, int signupSeconds) {
        if (state != State.NONE) {
            return false;
        }
        this.kit = kit;
        this.teamSize = Math.max(1, teamSize);
        entries.clear();
        bracket = null;
        state = State.SIGNUP;
        signupEnds = System.currentTimeMillis() + signupSeconds * 1000L;
        String size = this.teamSize + "v" + this.teamSize;
        for (Player p : Bukkit.getOnlinePlayers()) {
            pd.msg().send(p, "tournament-started", "kit", kit.displayName(), "size", size,
                    "seconds", String.valueOf(signupSeconds));
        }
        signupTimer = pd.sched().globalLater(signupSeconds * 20L, this::closeSignups);
        return true;
    }

    public synchronized void join(Player p) {
        if (state != State.SIGNUP) {
            pd.msg().send(p, "tournament-none");
            return;
        }
        List<UUID> members = new ArrayList<>();
        Party party = pd.parties().of(p.getUniqueId());
        if (teamSize > 1) {
            if (party == null || !party.leader().equals(p.getUniqueId()) || party.size() != teamSize) {
                pd.msg().send(p, "queue-party-size");
                return;
            }
            members.addAll(party.members());
        } else {
            members.add(p.getUniqueId());
        }
        for (Entry e : entries) {
            for (UUID u : members) {
                if (e.members().contains(u)) {
                    return;
                }
            }
        }
        entries.add(new Entry(p.getUniqueId(), p.getName(), members));
        for (UUID u : members) {
            Player m = Bukkit.getPlayer(u);
            if (m != null) {
                pd.msg().send(m, "tournament-joined", "count", String.valueOf(entries.size()));
            }
        }
    }

    public synchronized void leave(Player p) {
        if (state == State.SIGNUP && entries.removeIf(e -> e.members().contains(p.getUniqueId()))) {
            pd.msg().send(p, "tournament-left");
        } else if (state == State.RUNNING) {
            quit(p.getUniqueId());
        }
    }

    /** Left the server or the tournament: their entry is out. */
    public synchronized void quit(UUID u) {
        if (state == State.SIGNUP) {
            entries.removeIf(e -> e.members().contains(u));
            return;
        }
        if (state != State.RUNNING || bracket == null) {
            return;
        }
        for (Entry e : entries) {
            if (e.members().contains(u)) {
                Bracket.Game<Entry> g = bracket.gameOf(e);
                if (g != null && !g.bye() && pd.matches().of(u) == null && !pd.matches().isPending(u)) {
                    Entry other = g.a().equals(e) ? g.b() : g.a();
                    report(g, other);
                }
                return;
            }
        }
    }

    private synchronized void closeSignups() {
        if (state != State.SIGNUP) {
            return;
        }
        if (entries.size() < pd.settings().tournamentMinEntries) {
            cancel(" (only " + entries.size() + " joined)");
            return;
        }
        state = State.RUNNING;
        bracket = new Bracket<>(new ArrayList<>(entries), new Random());
        alive.addAll(entries);
        startRound();
    }

    private void startRound() {
        List<Bracket.Game<Entry>> open = bracket.open();
        announce("tournament-round", "round", String.valueOf(bracket.round()), "games", String.valueOf(open.size()));
        for (Bracket.Game<Entry> g : bracket.games()) {
            if (g.bye()) {
                for (UUID u : g.a().members()) {
                    Player p = Bukkit.getPlayer(u);
                    if (p != null) {
                        pd.msg().send(p, "tournament-bye");
                    }
                }
            }
        }
        for (Bracket.Game<Entry> g : open) {
            play(g);
        }
    }

    private void play(Bracket.Game<Entry> g) {
        boolean aHere = ready(g.a());
        boolean bHere = ready(g.b());
        if (!aHere || !bHere) {
            pd.sched().global(() -> report(g, aHere ? g.a() : g.b()));
            return;
        }
        MatchSpec spec = new MatchSpec(kit, MatchKind.TOURNAMENT, false, List.of(g.a().members(), g.b().members()), 0,
                false, 0, result -> onResult(g, result));
        if (pd.matches().request(spec) == null) {
            pd.sched().global(() -> report(g, ready(g.a()) ? g.a() : g.b()));
        }
    }

    private boolean ready(Entry e) {
        for (UUID u : e.members()) {
            Player p = Bukkit.getPlayer(u);
            if (p == null || pd.busyOutsideTournament(u)) {
                return false;
            }
        }
        return true;
    }

    private void onResult(Bracket.Game<Entry> g, MatchResult r) {
        Entry winner;
        if (r.winnerTeam() == 0) {
            winner = g.a();
        } else if (r.winnerTeam() == 1) {
            winner = g.b();
        } else {
            winner = new Random().nextBoolean() ? g.a() : g.b();
        }
        report(g, winner);
    }

    private synchronized void report(Bracket.Game<Entry> g, Entry winner) {
        if (state != State.RUNNING || bracket == null || !bracket.games().contains(g)) {
            return;
        }
        Entry loser = winner.equals(g.a()) ? g.b() : g.a();
        if (loser != null) {
            alive.remove(loser);
            announce("tournament-eliminated", "name", loser.name());
        }
        boolean roundDone = bracket.report(g, winner);
        if (bracket.finished()) {
            Entry champ = bracket.champion();
            announce("tournament-winner", "name", champ.name(), "kit", kit.displayName());
            List<String> cmds = new ArrayList<>();
            for (UUID u : champ.members()) {
                Player p = Bukkit.getPlayer(u);
                String name = p == null ? champ.name() : p.getName();
                for (String c : pd.settings().tournamentWinnerCommands) {
                    cmds.add(c.replace("{player}", name).replace("{kit}", kit.id()));
                }
            }
            pd.sched().global(() -> cmds.forEach(c -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), c)));
            reset();
        } else if (roundDone) {
            pd.sched().globalLater(60, () -> {
                synchronized (this) {
                    if (state == State.RUNNING) {
                        startRound();
                    }
                }
            });
        }
    }

    public synchronized void cancel(String reason) {
        if (state == State.NONE) {
            return;
        }
        announce("tournament-cancelled", "reason", reason);
        reset();
    }

    private void reset() {
        if (signupTimer != null) {
            signupTimer.cancel();
        }
        state = State.NONE;
        entries.clear();
        alive.clear();
        bracket = null;
        kit = null;
    }

    public synchronized long signupSecondsLeft() {
        return state == State.SIGNUP ? Math.max(0, (signupEnds - System.currentTimeMillis()) / 1000) : 0;
    }

    private void announce(String key, Object... pairs) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            pd.msg().send(p, key, pairs);
        }
    }

    public synchronized void shutdown() {
        reset();
    }
}
