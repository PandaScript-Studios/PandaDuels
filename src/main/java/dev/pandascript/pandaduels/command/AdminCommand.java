package dev.pandascript.pandaduels.command;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import dev.pandascript.pandaduels.arena.Arena;
import dev.pandascript.pandaduels.arena.Cuboid;
import dev.pandascript.pandaduels.kit.Kit;
import dev.pandascript.pandaduels.kit.KitSettings;
import dev.pandascript.pandaduels.kit.Rule;
import dev.pandascript.pandaduels.match.Match;
import dev.pandascript.pandaduels.storage.Storage;
import dev.pandascript.pandaduels.util.Tags;
import dev.pandascript.pandaduels.util.Text;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffect;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/** /pd: setup and staff tools. Every sub command needs pandaduels.admin. */
public final class AdminCommand implements TabExecutor {

    private static final List<String> SUBS = List.of("arena", "kit", "setlobby", "doctor", "reload", "tournament",
            "season", "escrow", "goldenhead", "viewinv", "end", "resetstats", "matches");
    private static final List<String> ARENA = List.of("create", "delete", "list", "info", "pos1", "pos2", "bounds", "spawn",
            "clearspawns", "spectator", "kits", "enable", "disable", "name", "tp");
    private static final List<String> KIT = List.of("create", "save", "load", "delete", "list", "info", "icon", "rule",
            "setting", "ranked", "enable", "disable", "name", "effects");
    private static final List<String> SETTINGS = List.of("rounds-to-win", "time-limit-seconds", "boxing-hits",
            "pearl-cooldown-seconds", "build-height", "max-health", "countdown-seconds");

    private final PandaDuelsPlugin pd;
    private final Map<UUID, Location[]> corners = new ConcurrentHashMap<>();

    public AdminCommand(PandaDuelsPlugin pd) {
        this.pd = pd;
    }

    /** world x y z [yaw pitch] starting at args[from], or null if not given / not valid (then the sender's spot is used). */
    private Location locFrom(CommandSender s, String[] a, int from) {
        if (a.length < from + 4) {
            return s instanceof Player p ? p.getLocation() : null;
        }
        org.bukkit.World w = pd.getServer().getWorld(a[from]);
        if (w == null) {
            say(s, "World " + a[from] + " isn't loaded.");
            return null;
        }
        try {
            float yaw = a.length > from + 4 ? Float.parseFloat(a[from + 4]) : 0;
            float pitch = a.length > from + 5 ? Float.parseFloat(a[from + 5]) : 0;
            return new Location(w, Double.parseDouble(a[from + 1]), Double.parseDouble(a[from + 2]),
                    Double.parseDouble(a[from + 3]), yaw, pitch);
        } catch (NumberFormatException e) {
            say(s, "Coordinates must be numbers.");
            return null;
        }
    }

    private void say(CommandSender s, String text) {
        s.sendMessage(Text.mm(pd.msg().raw("prefix") + "<gray>" + text));
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] args) {
        if (args.length == 0 && s.hasPermission("pandaduels.admin")) {
            say(s, "PandaDuels " + pd.getPluginMeta().getVersion() + " by PandaScript. Sub commands: " + String.join(", ", SUBS));
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("viewinv")) {
            Player p = Cmd.player(pd, s);
            if (p != null && args.length >= 3) {
                ItemStack[] items = pd.matches().inventoryOf(args[1], args[2]);
                if (items != null) {
                    pd.menus().inventory(p, args[2], items);
                }
            }
            return true;
        }
        if (!s.hasPermission("pandaduels.admin")) {
            pd.msg().send(s, "no-permission");
            return true;
        }
        String[] rest = Arrays.copyOfRange(args, 1, args.length);
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "arena" -> arena(s, rest);
            case "kit" -> kit(s, rest);
            case "setlobby" -> {
                Location at = locFrom(s, rest, 0);
                if (at != null) {
                    pd.lobby().set(at);
                    say(s, "Lobby set.");
                }
            }
            case "doctor" -> doctor(s);
            case "reload" -> {
                pd.reload();
                pd.msg().send(s, "reloaded");
            }
            case "tournament" -> tournament(s, rest);
            case "season" -> season(s, rest);
            case "escrow" -> escrow(s, rest);
            case "goldenhead" -> goldenHead(s, rest);
            case "end" -> end(s, rest);
            case "resetstats" -> resetStats(s, rest);
            case "matches" -> {
                if (pd.matches().active().isEmpty()) {
                    say(s, "No matches running.");
                }
                for (Match m : pd.matches().active()) {
                    List<String> names = new ArrayList<>();
                    for (var mp : m.playersView()) {
                        names.add(mp.name() + (mp.alive() ? "" : " (out)"));
                    }
                    say(s, m.id().substring(0, 8) + " " + m.kit().id() + " in " + m.arena().id() + ", "
                            + m.phase().name().toLowerCase() + ", round " + m.round() + ": " + String.join(", ", names));
                }
            }
            default -> say(s, "Unknown sub command. Try: " + String.join(", ", SUBS));
        }
        return true;
    }

    // ---- arenas ----

    private void arena(CommandSender s, String[] a) {
        if (a.length == 0) {
            say(s, "/pd arena " + String.join("|", ARENA) + " <name> ...");
            return;
        }
        String sub = a[0].toLowerCase(Locale.ROOT);
        if (sub.equals("list")) {
            List<String> lines = new ArrayList<>();
            for (Arena ar : pd.arenas().all()) {
                lines.add(ar.id() + (ar.enabled() ? "" : " (off)") + " [" + ar.state().name().toLowerCase() + "]");
            }
            say(s, lines.isEmpty() ? "No arenas yet. /pd arena create <name>" : String.join(", ", lines));
            return;
        }
        if (a.length < 2) {
            say(s, "Which arena?");
            return;
        }
        String id = a[1].toLowerCase(Locale.ROOT);
        if (sub.equals("create")) {
            try {
                pd.arenas().create(id);
                pd.arenas().save();
                say(s, "Arena " + id + " created. Next: stand in one corner and /pd arena pos1 " + id
                        + ", then the opposite corner /pd arena pos2 " + id + ".");
            } catch (IllegalArgumentException e) {
                say(s, e.getMessage());
            }
            return;
        }
        Arena arena = pd.arenas().get(id);
        if (arena == null) {
            say(s, "No arena called " + id + ".");
            return;
        }
        if (!sub.equals("info") && !sub.equals("tp") && arena.state() != Arena.State.FREE) {
            say(s, "That arena is in use right now. Try again when its match is over.");
            return;
        }
        Player p = s instanceof Player pl ? pl : null;
        switch (sub) {
            case "delete" -> {
                say(s, pd.arenas().delete(id) ? "Deleted " + id + "." : "Couldn't delete it.");
                pd.arenas().save();
            }
            case "info" -> {
                say(s, arena.id() + ": " + (arena.enabled() ? "on" : "off") + ", " + arena.state().name().toLowerCase()
                        + ", bounds " + (arena.bounds() == null ? "not set" : arena.bounds().encode())
                        + ", spawns " + arena.spawns().keySet() + ", kits " + (arena.kits().isEmpty() ? "any" : arena.kits()));
                for (String problem : arena.problems()) {
                    say(s, "<red>• " + problem);
                }
            }
            case "pos1", "pos2" -> {
                if (p == null) {
                    return;
                }
                Location[] c = corners.computeIfAbsent(p.getUniqueId(), k -> new Location[2]);
                c[sub.equals("pos1") ? 0 : 1] = p.getLocation().toBlockLocation();
                if (c[0] != null && c[1] != null) {
                    if (!c[0].getWorld().equals(c[1].getWorld())) {
                        say(s, "Both corners must be in the same world.");
                        return;
                    }
                    arena.bounds(Cuboid.of(c[0].getWorld().getName(), c[0].getBlockX(), c[0].getBlockY() - 1,
                            c[0].getBlockZ(), c[1].getBlockX(), c[1].getBlockY(), c[1].getBlockZ()));
                    corners.remove(p.getUniqueId());
                    pd.arenas().save();
                    say(s, "Bounds set (" + arena.bounds().volume() + " blocks). Next: /pd arena spawn " + id
                            + " 1, and 2, where each team starts.");
                } else {
                    say(s, "Corner saved. Now the other one.");
                }
            }
            case "bounds" -> {
                if (a.length < 9) {
                    say(s, "/pd arena bounds <arena> <world> <x1> <y1> <z1> <x2> <y2> <z2>");
                    return;
                }
                if (pd.getServer().getWorld(a[2]) == null) {
                    say(s, "World " + a[2] + " isn't loaded.");
                    return;
                }
                try {
                    arena.bounds(Cuboid.of(a[2], Integer.parseInt(a[3]), Integer.parseInt(a[4]), Integer.parseInt(a[5]),
                            Integer.parseInt(a[6]), Integer.parseInt(a[7]), Integer.parseInt(a[8])));
                } catch (NumberFormatException e) {
                    say(s, "Coordinates must be whole numbers.");
                    return;
                }
                pd.arenas().save();
                say(s, "Bounds set (" + arena.bounds().volume() + " blocks).");
            }
            case "spawn" -> {
                if (a.length < 3) {
                    say(s, "/pd arena spawn <arena> <team number> [world x y z [yaw pitch]]");
                    return;
                }
                Location at = locFrom(s, a, 3);
                if (at == null) {
                    return;
                }
                arena.addSpawn(Integer.parseInt(a[2]), at);
                pd.arenas().save();
                say(s, "Spawn for team " + a[2] + " added. Add more for bigger teams or FFA.");
            }
            case "clearspawns" -> {
                if (a.length > 2) {
                    arena.clearSpawns(Integer.parseInt(a[2]));
                } else {
                    arena.spawns().clear();
                }
                pd.arenas().save();
                say(s, "Spawns cleared.");
            }
            case "spectator" -> {
                Location at = locFrom(s, a, 2);
                if (at != null) {
                    arena.spectatorSpawn(at);
                    pd.arenas().save();
                    say(s, "Spectator spawn set.");
                }
            }
            case "kits" -> {
                arena.kits().clear();
                for (int i = 2; i < a.length; i++) {
                    if (!a[i].equalsIgnoreCase("any")) {
                        arena.kits().add(a[i].toLowerCase(Locale.ROOT));
                    }
                }
                pd.arenas().save();
                say(s, arena.kits().isEmpty() ? "Any kit can use " + id + "." : id + " is for: " + arena.kits());
            }
            case "enable", "disable" -> {
                if (sub.equals("enable") && !arena.problems().isEmpty()) {
                    say(s, "Not ready yet:");
                    arena.problems().forEach(pr -> say(s, "<red>• " + pr));
                    return;
                }
                arena.enabled(sub.equals("enable"));
                pd.arenas().save();
                say(s, id + " is " + (arena.enabled() ? "on" : "off") + ".");
            }
            case "name" -> {
                arena.displayName(String.join(" ", Arrays.copyOfRange(a, 2, a.length)));
                pd.arenas().save();
                say(s, "Renamed.");
            }
            case "tp" -> {
                if (p != null && !arena.allSpawns().isEmpty()) {
                    p.teleportAsync(arena.allSpawns().get(0));
                }
            }
            default -> say(s, "/pd arena " + String.join("|", ARENA));
        }
    }

    // ---- kits ----

    private void kit(CommandSender s, String[] a) {
        if (a.length == 0) {
            say(s, "/pd kit " + String.join("|", KIT) + " <name> ...");
            return;
        }
        String sub = a[0].toLowerCase(Locale.ROOT);
        if (sub.equals("list")) {
            List<String> ids = new ArrayList<>();
            for (Kit k : pd.kits().all()) {
                ids.add(k.id() + (k.enabled() ? "" : " (off)") + (k.ranked() ? " ★" : ""));
            }
            say(s, ids.isEmpty() ? "No kits yet. Put the items on and /pd kit create <name>" : String.join(", ", ids));
            return;
        }
        if (a.length < 2) {
            say(s, "Which kit?");
            return;
        }
        String id = a[1].toLowerCase(Locale.ROOT);
        Player p = s instanceof Player pl ? pl : null;
        if (sub.equals("create")) {
            if (p == null) {
                return;
            }
            try {
                Kit k = pd.kits().create(id);
                k.contents(p.getInventory().getContents());
                ItemStack hand = p.getInventory().getItemInMainHand();
                if (!hand.getType().isAir()) {
                    k.icon(new ItemStack(hand.getType()));
                }
                pd.kits().save();
                say(s, "Kit " + id + " saved from your inventory. Rules: /pd kit rule " + id
                        + " <rule>; ranked: /pd kit ranked " + id + " on.");
            } catch (IllegalArgumentException e) {
                say(s, e.getMessage());
            }
            return;
        }
        Kit kit = pd.kits().get(id);
        if (kit == null) {
            pd.msg().send(s, "unknown-kit", "kit", id);
            return;
        }
        switch (sub) {
            case "save" -> {
                if (p != null) {
                    kit.contents(p.getInventory().getContents());
                    pd.kits().save();
                    say(s, "Kit " + id + " updated from your inventory. Players' saved layouts that no longer match are ignored.");
                }
            }
            case "load" -> {
                if (p != null) {
                    if (pd.matches().of(p.getUniqueId()) != null) {
                        return;
                    }
                    p.getInventory().setContents(kit.contents());
                    say(s, "Kit loaded into your inventory (to edit it, then /pd kit save " + id + ").");
                }
            }
            case "delete" -> {
                say(s, pd.kits().delete(id) ? "Deleted." : "Couldn't delete.");
                pd.kits().save();
            }
            case "info" -> {
                say(s, kit.id() + " (" + kit.displayName() + "), " + (kit.enabled() ? "on" : "off") + ", "
                        + (kit.ranked() ? "ranked" : "unranked") + ", rules " + kit.rules());
                KitSettings st = kit.settings();
                say(s, "rounds " + st.roundsToWin + ", time limit " + st.timeLimitSeconds + " s, boxing hits " + st.boxingHits
                        + ", pearl cooldown " + st.pearlCooldownSeconds + " s, build height " + st.buildHeight
                        + ", max health " + st.maxHealth + ", countdown " + st.countdownSeconds + " s");
            }
            case "icon" -> {
                if (p != null && !p.getInventory().getItemInMainHand().getType().isAir()) {
                    kit.icon(p.getInventory().getItemInMainHand());
                    pd.kits().save();
                    say(s, "Icon set.");
                }
            }
            case "rule" -> {
                if (a.length < 3) {
                    List<String> all = new ArrayList<>();
                    for (Rule r : Rule.values()) {
                        all.add(r.name().toLowerCase(Locale.ROOT));
                    }
                    say(s, "Rules: " + String.join(", ", all));
                    return;
                }
                Rule rule;
                try {
                    rule = Rule.valueOf(a[2].toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    say(s, "No rule called " + a[2] + ".");
                    return;
                }
                boolean on = a.length < 4 ? !kit.has(rule) : a[3].equalsIgnoreCase("on") || a[3].equalsIgnoreCase("true");
                if (on) {
                    kit.rules().add(rule);
                } else {
                    kit.rules().remove(rule);
                }
                pd.kits().save();
                say(s, rule.name().toLowerCase(Locale.ROOT) + " " + (on ? "on" : "off") + ": " + rule.description());
            }
            case "setting" -> {
                if (a.length < 4) {
                    say(s, "/pd kit setting <kit> <" + String.join("|", SETTINGS) + "> <value>");
                    return;
                }
                if (!setting(kit.settings(), a[2], a[3])) {
                    say(s, "Unknown setting or bad number.");
                    return;
                }
                pd.kits().save();
                say(s, a[2] + " = " + a[3]);
            }
            case "ranked" -> {
                kit.ranked(a.length < 3 || a[2].equalsIgnoreCase("on"));
                pd.kits().save();
                say(s, id + " ranked: " + kit.ranked());
            }
            case "enable", "disable" -> {
                kit.enabled(sub.equals("enable"));
                pd.kits().save();
                say(s, id + " is " + (kit.enabled() ? "on" : "off") + ".");
            }
            case "name" -> {
                kit.displayName(String.join(" ", Arrays.copyOfRange(a, 2, a.length)));
                pd.kits().save();
                say(s, "Renamed.");
            }
            case "effects" -> {
                if (p != null) {
                    kit.effects().clear();
                    for (PotionEffect e : p.getActivePotionEffects()) {
                        kit.effects().add(e);
                    }
                    pd.kits().save();
                    say(s, "Kit effects set to your current effects (" + kit.effects().size() + ").");
                }
            }
            default -> say(s, "/pd kit " + String.join("|", KIT));
        }
    }

    private static boolean setting(KitSettings st, String key, String value) {
        try {
            switch (key.toLowerCase(Locale.ROOT)) {
                case "rounds-to-win" -> st.roundsToWin = Math.max(1, Integer.parseInt(value));
                case "time-limit-seconds" -> st.timeLimitSeconds = Math.max(0, Integer.parseInt(value));
                case "boxing-hits" -> st.boxingHits = Math.max(1, Integer.parseInt(value));
                case "pearl-cooldown-seconds" -> st.pearlCooldownSeconds = Math.max(0, Integer.parseInt(value));
                case "build-height" -> st.buildHeight = Math.max(1, Integer.parseInt(value));
                case "max-health" -> st.maxHealth = Math.max(1, Double.parseDouble(value));
                case "countdown-seconds" -> st.countdownSeconds = Math.max(0, Integer.parseInt(value));
                default -> {
                    return false;
                }
            }
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    // ---- doctor ----

    private void doctor(CommandSender s) {
        List<String> bad = new ArrayList<>();
        List<String> good = new ArrayList<>();
        if (pd.lobby().location() == null) {
            bad.add("No lobby set: players go back to where they were. /pd setlobby");
        } else {
            good.add("lobby set");
        }
        int usable = 0;
        List<Arena> arenas = new ArrayList<>(pd.arenas().all());
        for (Arena a : arenas) {
            List<String> problems = a.problems();
            if (a.bounds() != null) {
                for (Location l : a.allSpawns()) {
                    if (!a.bounds().contains(l.getWorld().getName(), l.getX(), l.getY(), l.getZ())) {
                        problems.add("a spawn is outside its bounds, players there are out at once");
                    }
                }
                Location spec = a.spectatorSpawn();
                if (spec != null && !a.bounds().grow(24).contains(spec.getWorld().getName(), spec.getX(), spec.getY(), spec.getZ())) {
                    problems.add("the spectator spawn is more than 24 blocks from the arena");
                }
                for (Arena b : arenas) {
                    if (b != a && b.bounds() != null && a.id().compareTo(b.id()) < 0 && a.bounds().overlaps(b.bounds())) {
                        problems.add("overlaps arena " + b.id() + " (their resets would undo each other)");
                    }
                }
            }
            for (String k : a.kits()) {
                if (pd.kits().get(k) == null) {
                    problems.add("lists kit '" + k + "', which doesn't exist");
                }
            }
            if (!a.enabled()) {
                problems.add("is turned off");
            }
            if (problems.isEmpty()) {
                usable++;
            } else {
                problems.forEach(pr -> bad.add("Arena " + a.id() + ": " + pr));
            }
        }
        good.add(usable + " of " + arenas.size() + " arenas ready");
        for (Kit k : pd.kits().all()) {
            boolean anyArena = false;
            for (Arena a : arenas) {
                anyArena |= a.enabled() && a.allows(k.id()) && a.problems().isEmpty();
            }
            if (k.enabled() && !anyArena) {
                bad.add("Kit " + k.id() + " has no ready arena, so nobody can play it");
            }
            boolean empty = true;
            for (ItemStack it : k.contents()) {
                empty &= it == null || it.getType().isAir();
            }
            if (empty && !k.has(Rule.OWN_INVENTORY) && !k.has(Rule.SUMO) && !k.has(Rule.BOXING)) {
                bad.add("Kit " + k.id() + " has no items");
            }
            if (k.has(Rule.BOXING) && k.has(Rule.SUMO)) {
                bad.add("Kit " + k.id() + " has both boxing and sumo on");
            }
        }
        good.add(pd.kits().all().size() + " kits");
        good.add("storage " + pd.storage().database().kind().name().toLowerCase());
        good.add(pd.escrow().available() ? "Vault economy found" : "no Vault economy (bets off)");
        if (!pd.escrow().available() && pd.settings().betting) {
            bad.add("betting is on in config.yml but no Vault economy plugin is installed");
        }
        good.add(pd.getServer().getPluginManager().isPluginEnabled("PlaceholderAPI") ? "PlaceholderAPI on" : "no PlaceholderAPI");
        say(s, "<green>OK: <white>" + String.join(", ", good));
        if (bad.isEmpty()) {
            say(s, "<green>Nothing wrong found.");
        } else {
            bad.forEach(b -> say(s, "<red>• <white>" + b));
        }
        pd.escrow().unclear().thenAccept(rows -> {
            if (!rows.isEmpty()) {
                say(s, "<red>• <white>" + rows.size() + " bet step(s) were cut off mid-payment. /pd escrow");
            }
        });
    }

    // ---- the rest ----

    private void tournament(CommandSender s, String[] a) {
        if (a.length == 0 || a[0].equalsIgnoreCase("status")) {
            say(s, "Tournament: " + pd.tournaments().describe());
            return;
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "start" -> {
                Kit kit = a.length > 1 ? pd.kits().get(a[1]) : null;
                if (kit == null) {
                    say(s, "/pd tournament start <kit> [team size] [signup seconds]");
                    return;
                }
                int size = a.length > 2 ? Integer.parseInt(a[2]) : 1;
                int secs = a.length > 3 ? Integer.parseInt(a[3]) : pd.settings().tournamentSignupSeconds;
                say(s, pd.tournaments().start(kit, size, secs) ? "Started." : "One is already running.");
            }
            case "cancel" -> pd.tournaments().cancel("");
            default -> say(s, "/pd tournament start|cancel|status");
        }
    }

    private void season(CommandSender s, String[] a) {
        if (a.length == 0 || !a[0].equalsIgnoreCase("reset")) {
            say(s, "/pd season reset confirm: moves everyone's Elo back toward " + pd.settings().startElo
                    + " (keeps " + (int) (pd.settings().seasonKeep * 100) + "% of the gap) and clears streaks.");
            return;
        }
        if (a.length < 2 || !a[1].equalsIgnoreCase("confirm")) {
            say(s, "Add 'confirm' to do it: /pd season reset confirm");
            return;
        }
        pd.storage().softenElo(pd.settings().startElo, pd.settings().seasonKeep).thenCompose(n -> {
            pd.storage().meta("season", String.valueOf(System.currentTimeMillis()));
            CompletableFuture<?>[] reloads = pd.getServer().getOnlinePlayers().stream()
                    .map(p -> pd.profiles().softenStats(p.getUniqueId(), pd.settings().startElo, pd.settings().seasonKeep)).toArray(CompletableFuture[]::new);
            return CompletableFuture.allOf(reloads).thenRun(() -> say(s, "Season reset: " + n + " stat rows changed."));
        });
    }

    private void escrow(CommandSender s, String[] a) {
        pd.escrow().unclear().thenAccept(rows -> {
            if (a.length >= 3 && a[0].equalsIgnoreCase("resolve")) {
                for (Storage.Escrow r : rows) {
                    if (r.id().startsWith(a[1])) {
                        pd.escrow().resolve(r, String.join(" ", Arrays.copyOfRange(a, 2, a.length)));
                        say(s, "Marked resolved.");
                        return;
                    }
                }
                say(s, "No unclear bet step with that id.");
                return;
            }
            if (rows.isEmpty()) {
                say(s, "No unclear bet steps.");
                return;
            }
            for (Storage.Escrow r : rows) {
                say(s, r.id().substring(0, 8) + " " + r.state() + " $" + r.amount() + " player " + r.uuid() + " match "
                        + r.matchId().substring(0, 8) + (r.note() == null ? "" : " (" + r.note() + ")"));
            }
            say(s, "TAKING = the server stopped while taking this money; PAYING = while paying it out or refunding."
                    + " Check the player's balance history, fix it by hand, then /pd escrow resolve <id> <what you did>.");
        });
    }

    private void goldenHead(CommandSender s, String[] a) {
        Player p = Cmd.player(pd, s);
        if (p == null) {
            return;
        }
        int amount = a.length > 0 ? Integer.parseInt(a[0]) : 1;
        ItemStack head = new ItemStack(Material.GOLDEN_APPLE, Math.max(1, Math.min(64, amount)));
        ItemMeta meta = head.getItemMeta();
        meta.displayName(Text.mm("<!italic><gold>Golden Head"));
        head.setItemMeta(meta);
        Tags.set(head, Tags.GOLDEN_HEAD, "1");
        p.getInventory().addItem(head);
        say(s, "Given. Put them in a kit with /pd kit save.");
    }

    private void end(CommandSender s, String[] a) {
        Player t = a.length > 0 ? Cmd.online(pd, s, a[0]) : null;
        if (t == null) {
            return;
        }
        Match m = pd.matches().of(t.getUniqueId());
        if (m == null) {
            pd.msg().send(s, "spectate-none", "name", t.getName());
            return;
        }
        m.cancel("ended by " + s.getName());
        say(s, "Match ended with no result, bets refunded.");
    }

    private void resetStats(CommandSender s, String[] a) {
        if (a.length == 0) {
            return;
        }
        pd.storage().uuidOf(a[0]).thenAccept(u -> {
            if (u == null) {
                pd.msg().send(s, "unknown-player", "name", a[0]);
                return;
            }
            pd.profiles().resetStats(u)
                    .thenRun(() -> say(s, "Stats of " + a[0] + " deleted."));
        });
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String alias, String[] a) {
        if (!s.hasPermission("pandaduels.admin")) {
            return List.of();
        }
        if (a.length == 1) {
            return Cmd.filter(SUBS, a[0]);
        }
        String sub = a[0].toLowerCase(Locale.ROOT);
        if (sub.equals("arena")) {
            if (a.length == 2) {
                return Cmd.filter(ARENA, a[1]);
            }
            if (a.length == 3) {
                List<String> ids = new ArrayList<>();
                pd.arenas().all().forEach(ar -> ids.add(ar.id()));
                return Cmd.filter(ids, a[2]);
            }
            if (a[1].equalsIgnoreCase("kits")) {
                return Cmd.filter(Cmd.kits(pd), a[a.length - 1]);
            }
            return List.of();
        }
        if (sub.equals("kit")) {
            if (a.length == 2) {
                return Cmd.filter(KIT, a[1]);
            }
            if (a.length == 3) {
                List<String> ids = new ArrayList<>();
                pd.kits().all().forEach(k -> ids.add(k.id()));
                return Cmd.filter(ids, a[2]);
            }
            if (a.length == 4 && a[1].equalsIgnoreCase("rule")) {
                List<String> rules = new ArrayList<>();
                for (Rule r : Rule.values()) {
                    rules.add(r.name().toLowerCase(Locale.ROOT));
                }
                return Cmd.filter(rules, a[3]);
            }
            if (a.length == 4 && a[1].equalsIgnoreCase("setting")) {
                return Cmd.filter(SETTINGS, a[3]);
            }
            if (a.length == 5 && a[1].equalsIgnoreCase("rule")) {
                return Cmd.filter(List.of("on", "off"), a[4]);
            }
            return List.of();
        }
        if (sub.equals("tournament")) {
            if (a.length == 2) {
                return Cmd.filter(List.of("start", "cancel", "status"), a[1]);
            }
            if (a.length == 3) {
                return Cmd.filter(Cmd.kits(pd), a[2]);
            }
        }
        if (sub.equals("end")) {
            return Cmd.filter(Cmd.players(), a[1]);
        }
        return List.of();
    }
}
