package dev.pandascript.pandaduels.duel;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import dev.pandascript.pandaduels.kit.Kit;
import dev.pandascript.pandaduels.match.MatchKind;
import dev.pandascript.pandaduels.match.MatchManager;
import dev.pandascript.pandaduels.match.MatchSpec;
import dev.pandascript.pandaduels.player.Profile;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** /duel requests: one per sender per target, with an expiry and a short cooldown. */
public final class RequestManager {

    public record Request(UUID from, UUID to, String kit, int rounds, double bet, boolean stake, long until) {
    }

    private final PandaDuelsPlugin pd;
    /** target → sender → request. */
    private final Map<UUID, Map<UUID, Request>> incoming = new ConcurrentHashMap<>();
    private final Map<String, Long> cooldowns = new ConcurrentHashMap<>();

    public RequestManager(PandaDuelsPlugin pd) {
        this.pd = pd;
    }

    public void start() {
        pd.sched().globalTimer(20, 20, this::expire);
    }

    /** Checks everything, then sends. On the sender's thread. */
    public void send(Player from, Player to, Kit kit, int rounds, double bet, boolean stake) {
        if (from.equals(to)) {
            pd.msg().send(from, "request-self");
            return;
        }
        if (pd.isBusy(from.getUniqueId())) {
            pd.msg().send(from, "busy");
            return;
        }
        if (pd.isBusy(to.getUniqueId())) {
            pd.msg().send(from, "target-busy", "name", to.getName());
            return;
        }
        Profile tp = pd.profiles().get(to.getUniqueId());
        if (tp != null && !tp.requests() && !from.hasPermission("pandaduels.bypass.requests")) {
            pd.msg().send(from, "request-off", "name", to.getName());
            return;
        }
        String cdKey = from.getUniqueId() + ">" + to.getUniqueId();
        Long last = cooldowns.get(cdKey);
        if (last != null && System.currentTimeMillis() - last < pd.settings().requestCooldownSeconds * 1000L) {
            pd.msg().send(from, "request-cooldown");
            return;
        }
        if (bet > 0 && !checkBet(from, to, bet)) {
            return;
        }
        cooldowns.put(cdKey, System.currentTimeMillis());
        Request r = new Request(from.getUniqueId(), to.getUniqueId(), kit.id(), rounds, bet, stake,
                System.currentTimeMillis() + pd.settings().requestExpireSeconds * 1000L);
        incoming.computeIfAbsent(to.getUniqueId(), k -> new ConcurrentHashMap<>()).put(from.getUniqueId(), r);
        String extra = extra(rounds, bet, stake);
        pd.msg().send(from, "request-sent", "name", to.getName(), "kit", kit.displayName(), "extra", extra, "seconds", String.valueOf(pd.settings().requestExpireSeconds));
        pd.msg().send(to, "request-received", "name", from.getName(), "kit", kit.displayName(), "extra", extra);
    }

    private String extra(int rounds, double bet, boolean stake) {
        StringBuilder sb = new StringBuilder();
        if (rounds > 1) {
            sb.append(", first to ").append(rounds);
        }
        if (bet > 0) {
            sb.append(", for $").append(String.format("%,.0f", bet));
        }
        if (stake) {
            sb.append(", loser's items go to the winner");
        }
        return sb.toString();
    }

    private boolean checkBet(Player from, Player to, double bet) {
        if (!pd.settings().betting || !pd.escrow().available()) {
            pd.msg().send(from, "bet-disabled");
            return false;
        }
        if (bet < pd.settings().betMin || bet > pd.settings().betMax) {
            pd.msg().send(from, "bet-range", "min", String.format("%,.0f", pd.settings().betMin),
                    "max", String.format("%,.0f", pd.settings().betMax));
            return false;
        }
        for (Player p : new Player[]{from, to}) {
            if (!pd.escrow().has(p.getUniqueId(), bet)) {
                pd.msg().send(from, "bet-poor", "name", p.getName(), "amount", String.format("%,.0f", bet));
                return false;
            }
        }
        return true;
    }

    public void accept(Player to, Player from) {
        Map<UUID, Request> mine = incoming.get(to.getUniqueId());
        Request r = mine == null || from == null ? null : mine.remove(from.getUniqueId());
        if (r == null || r.until() < System.currentTimeMillis()) {
            pd.msg().send(to, "request-none", "name", from == null ? "?" : from.getName());
            return;
        }
        Kit kit = pd.kits().get(r.kit());
        if (kit == null || !kit.enabled()) {
            pd.msg().send(to, "unknown-kit", "kit", r.kit());
            return;
        }
        if (pd.isBusy(from.getUniqueId())) {
            pd.msg().send(to, "target-busy", "name", from.getName());
            return;
        }
        if (pd.isBusy(to.getUniqueId())) {
            pd.msg().send(to, "busy");
            return;
        }
        if (r.bet() > 0 && !checkBet(to, from, r.bet())) {
            return;
        }
        pd.matches().request(new MatchSpec(kit, MatchKind.DUEL, false, List.of(List.of(r.from()), List.of(r.to())),
                r.bet(), r.stake(), r.rounds(), null));
    }

    public void deny(Player to, Player from) {
        Map<UUID, Request> mine = incoming.get(to.getUniqueId());
        Request r = mine == null || from == null ? null : mine.remove(from.getUniqueId());
        if (r == null) {
            pd.msg().send(to, "request-none", "name", from == null ? "?" : from.getName());
            return;
        }
        pd.msg().send(from, "request-denied", "name", to.getName());
    }

    /** Same opponent, same settings as the last 1v1. */
    public void rematch(Player p) {
        MatchManager.Recent recent = pd.matches().recent(p.getUniqueId());
        if (recent == null || recent.result().spec().teams().size() != 2
                || recent.result().spec().everyone().size() != 2) {
            pd.msg().send(p, "request-none", "name", "your last opponent");
            return;
        }
        UUID other = null;
        for (UUID u : recent.result().spec().everyone()) {
            if (!u.equals(p.getUniqueId())) {
                other = u;
            }
        }
        Player op = other == null ? null : Bukkit.getPlayer(other);
        if (op == null) {
            pd.msg().send(p, "unknown-player", "name", "your last opponent");
            return;
        }
        MatchSpec s = recent.result().spec();
        Map<UUID, Request> theirs = incoming.get(p.getUniqueId());
        if (theirs != null && theirs.containsKey(op.getUniqueId())) {
            accept(p, op);
            return;
        }
        send(p, op, s.kit(), s.rounds(), s.bet(), s.stake());
    }

    public void forget(UUID u) {
        incoming.remove(u);
        for (Map<UUID, Request> m : incoming.values()) {
            m.remove(u);
        }
    }

    private void expire() {
        long now = System.currentTimeMillis();
        for (Map<UUID, Request> m : incoming.values()) {
            m.values().removeIf(r -> {
                if (r.until() >= now) {
                    return false;
                }
                Player from = Bukkit.getPlayer(r.from());
                Player to = Bukkit.getPlayer(r.to());
                if (from != null) {
                    pd.msg().send(from, "request-expired", "name", to == null ? "?" : to.getName());
                }
                return true;
            });
        }
        cooldowns.values().removeIf(t -> now - t > 60_000);
    }
}
