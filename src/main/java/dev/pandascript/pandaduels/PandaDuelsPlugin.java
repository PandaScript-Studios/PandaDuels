package dev.pandascript.pandaduels;

import dev.pandascript.pandaduels.arena.ArenaManager;
import dev.pandascript.pandaduels.command.AdminCommand;
import dev.pandascript.pandaduels.command.DuelCommand;
import dev.pandascript.pandaduels.command.PartyCommand;
import dev.pandascript.pandaduels.command.PlayerCommands;
import dev.pandascript.pandaduels.config.Messages;
import dev.pandascript.pandaduels.config.Settings;
import dev.pandascript.pandaduels.duel.RequestManager;
import dev.pandascript.pandaduels.economy.Escrow;
import dev.pandascript.pandaduels.economy.MailBox;
import dev.pandascript.pandaduels.hook.Placeholders;
import dev.pandascript.pandaduels.kit.KitEditor;
import dev.pandascript.pandaduels.kit.Kit;
import dev.pandascript.pandaduels.kit.KitManager;
import dev.pandascript.pandaduels.kit.Rule;
import dev.pandascript.pandaduels.leaderboard.Leaderboards;
import dev.pandascript.pandaduels.listener.ArenaListener;
import dev.pandascript.pandaduels.listener.ConnectionListener;
import dev.pandascript.pandaduels.listener.GuardListener;
import dev.pandascript.pandaduels.listener.LobbyListener;
import dev.pandascript.pandaduels.listener.MatchListener;
import dev.pandascript.pandaduels.lobby.Lobby;
import dev.pandascript.pandaduels.logic.Elo;
import dev.pandascript.pandaduels.match.MatchManager;
import dev.pandascript.pandaduels.menu.MenuListener;
import dev.pandascript.pandaduels.menu.Menus;
import dev.pandascript.pandaduels.party.PartyManager;
import dev.pandascript.pandaduels.player.ProfileManager;
import dev.pandascript.pandaduels.player.StatsService;
import dev.pandascript.pandaduels.queue.QueueManager;
import dev.pandascript.pandaduels.storage.Database;
import dev.pandascript.pandaduels.storage.Storage;
import dev.pandascript.pandaduels.tournament.TournamentManager;
import dev.pandascript.pandaduels.update.UpdateChecker;
import dev.pandascript.pandaduels.util.Sched;
import dev.pandascript.pandaduels.util.Tags;
import net.milkbowl.vault.economy.Economy;
import org.bstats.bukkit.Metrics;
import org.bstats.charts.AdvancedPie;
import org.bstats.charts.SimplePie;
import org.bstats.charts.SingleLineChart;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

public final class PandaDuelsPlugin extends JavaPlugin {

    private static final int BSTATS_ID = 35803;
    private static PandaDuelsPlugin instance;

    private Sched sched;
    private Settings settings;
    private Messages msg;
    private Storage storage;
    private ArenaManager arenas;
    private KitManager kits;
    private ProfileManager profiles;
    private StatsService stats;
    private Elo elo;
    private Escrow escrow;
    private MailBox mail;
    private Lobby lobby;
    private MatchManager matches;
    private QueueManager queues;
    private RequestManager requests;
    private PartyManager parties;
    private TournamentManager tournaments;
    private Leaderboards leaderboards;
    private KitEditor editor;
    private Menus menus;
    private Metrics metrics;
    private UpdateChecker updates;
    private volatile boolean stopping;

    /** For other plugins: {@code PandaDuelsPlugin.get().matches().of(uuid)} and so on. */
    public static PandaDuelsPlugin get() {
        return instance;
    }

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();
        Tags.init(this);
        sched = new Sched(this);
        settings = new Settings(getConfig());
        msg = new Messages(this);

        try {
            Database db = "mysql".equals(settings.storageType)
                    ? Database.mysql(settings.mysqlHost, settings.mysqlPort, settings.mysqlDatabase, settings.mysqlUser,
                    settings.mysqlPassword, settings.mysqlPool, settings.mysqlParameters)
                    : Database.sqlite(new File(getDataFolder(), "data.db"));
            db.migrate();
            storage = new Storage(db, getLogger(), settings.startElo);
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Storage could not start, PandaDuels is turning itself off", e);
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        elo = new Elo(settings.kFactor, settings.placementK, settings.placementMatches, settings.eloFloor);
        arenas = new ArenaManager(getDataFolder(), sched, getLogger());
        arenas.load();
        kits = new KitManager(getDataFolder(), getLogger());
        kits.load();
        profiles = new ProfileManager(storage, settings.startElo);
        stats = new StatsService(profiles, storage, elo);
        escrow = new Escrow(storage, economy(), getLogger(), settings.betTax);
        mail = new MailBox(storage, sched, msg);
        lobby = new Lobby(this);
        matches = new MatchManager(this);
        queues = new QueueManager(this);
        requests = new RequestManager(this);
        parties = new PartyManager(this);
        tournaments = new TournamentManager(this);
        leaderboards = new Leaderboards(this);
        editor = new KitEditor(this);
        menus = new Menus(this);

        listen(new ConnectionListener(this), new MatchListener(this), new ArenaListener(this), new GuardListener(this),
                new LobbyListener(this), new MenuListener(this), editor);

        command("duel", new DuelCommand(this));
        command("party", new PartyCommand(this));
        PlayerCommands pc = new PlayerCommands(this);
        for (String c : new String[]{"queue", "leave", "spectate", "stats", "leaderboard", "duelhistory", "kiteditor",
                "tournament"}) {
            command(c, pc);
        }
        command("pandaduels", new AdminCommand(this));

        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            new Placeholders(this).register();
            getLogger().info("PlaceholderAPI found: %pandaduels_...% placeholders are on.");
        }

        sched.global(() -> {
            arenas.repairLeftovers();
            if (escrow.available()) {
                escrow.recover().thenAccept(n -> {
                    if (n > 0) {
                        getLogger().info("Gave back " + n + " bet(s) held when the server last stopped.");
                    }
                });
                escrow.unclear().thenAccept(rows -> {
                    if (!rows.isEmpty()) {
                        getLogger().warning(rows.size() + " bet step(s) were interrupted mid-payment; check /pd escrow.");
                    }
                });
            }
        });
        matches.start();
        queues.start();
        requests.start();
        leaderboards.start();
        for (Player p : Bukkit.getOnlinePlayers()) {
            ConnectionListener.joined(this, p);
        }

        startMetrics();
        if (settings.updateChecker) {
            updates = new UpdateChecker(sched, getLogger(), getPluginMeta().getVersion());
            updates.start();
        }
        getLogger().info("PandaDuels " + getPluginMeta().getVersion() + " ready on " + (Sched.isFolia() ? "Folia" : "Paper")
                + ": " + kits.all().size() + " kits, " + arenas.all().size() + " arenas, storage " + settings.storageType
                + (escrow.available() ? ", betting via Vault" : ", no Vault economy (betting off)") + ".");
    }

    private void startMetrics() {
        metrics = new Metrics(this, BSTATS_ID);
        metrics.addCustomChart(new SimplePie("storage_type", () -> settings.storageType));
        metrics.addCustomChart(new SimplePie("betting", () -> escrow.available() ? "Vault economy" : "Off"));
        metrics.addCustomChart(new SimplePie("kits", () -> countBucket(kits.all().size())));
        metrics.addCustomChart(new SimplePie("arenas", () -> countBucket(arenas.all().size())));
        metrics.addCustomChart(new AdvancedPie("kit_rules", () -> {
            Map<String, Integer> uses = new HashMap<>();
            for (Kit kit : kits.all()) {
                for (Rule rule : kit.rules()) {
                    uses.merge(rule.name().toLowerCase(Locale.ROOT), 1, Integer::sum);
                }
            }
            return uses;
        }));
        metrics.addCustomChart(new AdvancedPie("match_types", matches::takeEndedByType));
        metrics.addCustomChart(new SingleLineChart("matches_played", matches::takeEndedCount));
    }

    private static String countBucket(int n) {
        if (n <= 5) {
            return String.valueOf(n);
        }
        return n <= 10 ? "6-10" : n <= 25 ? "11-25" : "26+";
    }

    @Override
    public void onDisable() {
        stopping = true;
        if (metrics != null) {
            metrics.shutdown();
        }
        if (updates != null) {
            updates.stop();
        }
        if (tournaments != null) {
            tournaments.shutdown();
        }
        if (matches != null) {
            matches.shutdown();
        }
        if (editor != null) {
            editor.shutdown();
        }
        if (arenas != null) {
            arenas.save();
        }
        if (escrow != null) {
            escrow.shutdown();
        }
        if (storage != null) {
            storage.shutdown();
        }
    }

    /** Re-reads config.yml and messages.yml. Kits and arenas are saved files and aren't touched. */
    public void reload() {
        reloadConfig();
        settings = new Settings(getConfig());
        msg = new Messages(this);
        lobby.reload();
        queues.rebuild();
    }

    private Economy economy() {
        if (!Bukkit.getPluginManager().isPluginEnabled("Vault")) {
            return null;
        }
        RegisteredServiceProvider<Economy> rsp = Bukkit.getServicesManager().getRegistration(Economy.class);
        return rsp == null ? null : rsp.getProvider();
    }

    private void listen(Listener... listeners) {
        for (Listener l : listeners) {
            Bukkit.getPluginManager().registerEvents(l, this);
        }
    }

    private void command(String name, TabExecutor exec) {
        PluginCommand c = getCommand(name);
        if (c == null) {
            throw new IllegalStateException("command " + name + " is missing from plugin.yml");
        }
        c.setExecutor(exec);
        c.setTabCompleter(exec);
    }

    /** In a match, waiting for one, queued, spectating, editing a kit or being restored. */
    public boolean isBusy(UUID u) {
        return busyOutsideTournament(u) || tournaments.isPlaying(u);
    }

    public boolean busyOutsideTournament(UUID u) {
        return matches.of(u) != null || matches.isPending(u) || matches.spectating(u) != null
                || matches.isRestoring(u) || queues.isQueued(u) || editor.isEditing(u);
    }

    public boolean stopping() {
        return stopping;
    }

    public Sched sched() {
        return sched;
    }

    public Settings settings() {
        return settings;
    }

    public Messages msg() {
        return msg;
    }

    public Storage storage() {
        return storage;
    }

    public ArenaManager arenas() {
        return arenas;
    }

    public KitManager kits() {
        return kits;
    }

    public ProfileManager profiles() {
        return profiles;
    }

    public StatsService stats() {
        return stats;
    }

    public Elo elo() {
        return elo;
    }

    public Escrow escrow() {
        return escrow;
    }

    public MailBox mail() {
        return mail;
    }

    public Lobby lobby() {
        return lobby;
    }

    public MatchManager matches() {
        return matches;
    }

    public QueueManager queues() {
        return queues;
    }

    public RequestManager requests() {
        return requests;
    }

    public PartyManager parties() {
        return parties;
    }

    public TournamentManager tournaments() {
        return tournaments;
    }

    public Leaderboards leaderboards() {
        return leaderboards;
    }

    public KitEditor editor() {
        return editor;
    }

    /** Null when update-checker is off in config.yml. */
    public UpdateChecker updates() {
        return updates;
    }

    public Menus menus() {
        return menus;
    }
}
