package dev.pandascript.pandaduels.config;

import dev.pandascript.pandaduels.logic.Divisions;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** config.yml read into fields once, so game code never parses YAML. */
public final class Settings {

    public final String storageType;
    public final String mysqlHost;
    public final int mysqlPort;
    public final String mysqlDatabase;
    public final String mysqlUser;
    public final String mysqlPassword;
    public final int mysqlPool;
    public final String mysqlParameters;
    public String lobby;

    public final boolean updateChecker;
    public final boolean lobbyItems;
    public final boolean lobbyClear;
    public final List<LobbyItem> lobbyItemList = new ArrayList<>();

    public final int reconnectSeconds;
    public final int combatTagSeconds;
    public final int roundDelaySeconds;
    public final boolean sneakToReady;
    public final Set<String> allowedCommands = new HashSet<>();
    public final List<String> winCommands;
    public final List<String> loseCommands;
    public final boolean allowContainers;
    public final int suddenDeathSeconds;

    public final boolean allowStake;

    public final boolean betting;
    public final double betMin;
    public final double betMax;
    public final double betTax;

    public final int requestExpireSeconds;
    public final int requestCooldownSeconds;

    public final int eloRangeStart;
    public final int eloRangePerSecond;
    public final int eloRangeMax;
    public final int maxPingDifference;
    public final boolean blockSameAddress;

    public final int startElo;
    public final int kFactor;
    public final int placementMatches;
    public final int placementK;
    public final int eloFloor;
    public final int maxSameOpponentPerDay;
    public final double seasonKeep;
    public final Divisions divisions;

    public final int tournamentSignupSeconds;
    public final int tournamentMinEntries;
    public final List<String> tournamentWinnerCommands;

    public final int leaderboardRefreshSeconds;
    public final int leaderboardSize;

    public record LobbyItem(String id, int slot, String material, String name, String action) {
    }

    public Settings(FileConfiguration c) {
        storageType = c.getString("storage.type", "sqlite").toLowerCase(Locale.ROOT);
        mysqlHost = c.getString("storage.mysql.host", "localhost");
        mysqlPort = c.getInt("storage.mysql.port", 3306);
        mysqlDatabase = c.getString("storage.mysql.database", "pandaduels");
        mysqlUser = c.getString("storage.mysql.user", "pandaduels");
        mysqlPassword = c.getString("storage.mysql.password", "");
        mysqlPool = c.getInt("storage.mysql.pool-size", 4);
        mysqlParameters = c.getString("storage.mysql.parameters", "");
        lobby = c.getString("lobby", "");

        updateChecker = c.getBoolean("update-checker", true);
        lobbyItems = c.getBoolean("lobby-items.enabled", false);
        lobbyClear = c.getBoolean("lobby-items.clear-inventory", true);
        ConfigurationSection items = c.getConfigurationSection("lobby-items.items");
        if (items != null) {
            for (String id : items.getKeys(false)) {
                ConfigurationSection s = items.getConfigurationSection(id);
                lobbyItemList.add(new LobbyItem(id, s.getInt("slot"), s.getString("material", "STONE"),
                        s.getString("name", id), s.getString("action", "")));
            }
        }

        reconnectSeconds = Math.max(0, c.getInt("match.reconnect-seconds", 20));
        combatTagSeconds = Math.max(0, c.getInt("match.combat-tag-seconds", 10));
        roundDelaySeconds = Math.max(1, c.getInt("match.round-delay-seconds", 3));
        sneakToReady = c.getBoolean("match.sneak-to-ready", true);
        for (String s : c.getStringList("match.allowed-commands")) {
            allowedCommands.add(s.toLowerCase(Locale.ROOT));
        }
        winCommands = c.getStringList("match.win-commands");
        loseCommands = c.getStringList("match.lose-commands");
        allowContainers = c.getBoolean("match.allow-containers", false);
        suddenDeathSeconds = Math.max(10, c.getInt("match.sudden-death-seconds", 60));

        allowStake = c.getBoolean("own-inventory.allow-stake", true);

        betting = c.getBoolean("betting.enabled", true);
        betMin = c.getDouble("betting.min", 100);
        betMax = c.getDouble("betting.max", 1_000_000);
        betTax = Math.max(0, Math.min(1, c.getDouble("betting.tax", 0)));

        requestExpireSeconds = Math.max(5, c.getInt("requests.expire-seconds", 30));
        requestCooldownSeconds = Math.max(0, c.getInt("requests.cooldown-seconds", 5));

        eloRangeStart = c.getInt("queue.elo-range-start", 75);
        eloRangePerSecond = c.getInt("queue.elo-range-per-second", 10);
        eloRangeMax = c.getInt("queue.elo-range-max", 400);
        maxPingDifference = c.getInt("queue.max-ping-difference", 0);
        blockSameAddress = c.getBoolean("queue.block-same-address", true);

        startElo = c.getInt("ranked.start-elo", 1000);
        kFactor = c.getInt("ranked.k-factor", 32);
        placementMatches = c.getInt("ranked.placement-matches", 5);
        placementK = c.getInt("ranked.placement-k-factor", 64);
        eloFloor = c.getInt("ranked.floor", 0);
        maxSameOpponentPerDay = c.getInt("ranked.max-same-opponent-per-day", 5);
        seasonKeep = c.getDouble("ranked.season-keep", 0.5);
        List<Divisions.Division> divs = new ArrayList<>();
        ConfigurationSection ds = c.getConfigurationSection("ranked.divisions");
        if (ds != null) {
            for (String id : ds.getKeys(false)) {
                ConfigurationSection s = ds.getConfigurationSection(id);
                divs.add(new Divisions.Division(id, s.getString("name", id), s.getInt("min-elo"),
                        s.getStringList("commands")));
            }
        }
        divisions = new Divisions(divs);

        tournamentSignupSeconds = Math.max(10, c.getInt("tournament.signup-seconds", 60));
        tournamentMinEntries = Math.max(2, c.getInt("tournament.min-entries", 4));
        tournamentWinnerCommands = c.getStringList("tournament.winner-commands");

        leaderboardRefreshSeconds = Math.max(10, c.getInt("leaderboards.refresh-seconds", 60));
        leaderboardSize = Math.max(3, Math.min(45, c.getInt("leaderboards.size", 10)));
    }
}
