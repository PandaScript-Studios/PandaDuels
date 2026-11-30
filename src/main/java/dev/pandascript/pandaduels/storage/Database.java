package dev.pandascript.pandaduels.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.io.File;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

/** SQLite by default, MySQL or MariaDB through the MariaDB driver. */
public final class Database implements AutoCloseable {

    public enum Kind { SQLITE, MYSQL }

    private final Kind kind;
    private final HikariDataSource pool;

    private Database(Kind kind, HikariDataSource pool) {
        this.kind = kind;
        this.pool = pool;
    }

    public static Database sqlite(File file) {
        HikariConfig c = new HikariConfig();
        c.setPoolName("PandaDuels-SQLite");
        c.setDriverClassName("org.sqlite.JDBC");
        c.setJdbcUrl("jdbc:sqlite:" + file.getAbsolutePath());
        c.setMaximumPoolSize(1);
        c.setConnectionInitSql("PRAGMA journal_mode=WAL; PRAGMA busy_timeout=5000; PRAGMA foreign_keys=ON;");
        return new Database(Kind.SQLITE, new HikariDataSource(c));
    }

    public static Database mysql(String host, int port, String database, String user, String password,
                                 int poolSize, String parameters) {
        HikariConfig c = new HikariConfig();
        c.setPoolName("PandaDuels-MySQL");
        c.setDriverClassName("org.mariadb.jdbc.Driver");
        String params = parameters == null || parameters.isBlank() ? "" : "?" + parameters;
        c.setJdbcUrl("jdbc:mariadb://" + host + ":" + port + "/" + database + params);
        c.setUsername(user);
        c.setPassword(password);
        c.setMaximumPoolSize(Math.max(2, poolSize));
        c.setMinimumIdle(1);
        c.setMaxLifetime(1_500_000);
        return new Database(Kind.MYSQL, new HikariDataSource(c));
    }

    public Kind kind() {
        return kind;
    }

    public Connection connection() throws SQLException {
        return pool.getConnection();
    }

    public void migrate() throws SQLException {
        String text = kind == Kind.MYSQL ? "MEDIUMTEXT" : "TEXT";
        String[] ddl = {
                "CREATE TABLE IF NOT EXISTS pd_players (uuid VARCHAR(36) PRIMARY KEY, name VARCHAR(16) NOT NULL,"
                        + " requests INT NOT NULL DEFAULT 1, updated BIGINT NOT NULL)",
                "CREATE TABLE IF NOT EXISTS pd_stats (uuid VARCHAR(36) NOT NULL, kit VARCHAR(32) NOT NULL,"
                        + " elo INT NOT NULL, wins INT NOT NULL, losses INT NOT NULL, kills INT NOT NULL,"
                        + " deaths INT NOT NULL, streak INT NOT NULL, best_streak INT NOT NULL,"
                        + " ranked_played INT NOT NULL, PRIMARY KEY (uuid, kit))",
                "CREATE TABLE IF NOT EXISTS pd_matches (id VARCHAR(36) PRIMARY KEY, kit VARCHAR(32) NOT NULL,"
                        + " ranked INT NOT NULL, kind VARCHAR(16) NOT NULL, arena VARCHAR(32) NOT NULL,"
                        + " started BIGINT NOT NULL, ended BIGINT NOT NULL, winner_team INT NOT NULL, summary " + text + ")",
                "CREATE TABLE IF NOT EXISTS pd_match_players (match_id VARCHAR(36) NOT NULL, uuid VARCHAR(36) NOT NULL,"
                        + " name VARCHAR(16) NOT NULL, team INT NOT NULL, won INT NOT NULL, elo_before INT NOT NULL,"
                        + " elo_after INT NOT NULL, PRIMARY KEY (match_id, uuid))",
                "CREATE TABLE IF NOT EXISTS pd_snapshots (uuid VARCHAR(36) PRIMARY KEY, state VARCHAR(10) NOT NULL,"
                        + " data " + text + " NOT NULL, created BIGINT NOT NULL)",
                "CREATE TABLE IF NOT EXISTS pd_escrow (id VARCHAR(36) PRIMARY KEY, match_id VARCHAR(36) NOT NULL,"
                        + " uuid VARCHAR(36) NOT NULL, amount DOUBLE NOT NULL, state VARCHAR(10) NOT NULL,"
                        + " note VARCHAR(255), updated BIGINT NOT NULL)",
                "CREATE TABLE IF NOT EXISTS pd_mail (id VARCHAR(36) PRIMARY KEY, uuid VARCHAR(36) NOT NULL,"
                        + " items " + text + " NOT NULL, reason VARCHAR(255) NOT NULL, created BIGINT NOT NULL)",
                "CREATE TABLE IF NOT EXISTS pd_layouts (uuid VARCHAR(36) NOT NULL, kit VARCHAR(32) NOT NULL,"
                        + " contents " + text + " NOT NULL, PRIMARY KEY (uuid, kit))",
                "CREATE TABLE IF NOT EXISTS pd_meta (k VARCHAR(32) PRIMARY KEY, v VARCHAR(255) NOT NULL)"
        };
        try (Connection c = connection(); Statement st = c.createStatement()) {
            for (String sql : ddl) {
                st.execute(sql);
            }
            createIndex(st, "pd_stats_elo", "pd_stats", "kit, elo");
            createIndex(st, "pd_mp_uuid", "pd_match_players", "uuid");
            createIndex(st, "pd_mail_uuid", "pd_mail", "uuid");
            createIndex(st, "pd_escrow_state", "pd_escrow", "state");
        }
    }

    private void createIndex(Statement st, String name, String table, String cols) throws SQLException {
        if (kind == Kind.SQLITE) {
            st.execute("CREATE INDEX IF NOT EXISTS " + name + " ON " + table + " (" + cols + ")");
            return;
        }
        try {
            st.execute("CREATE INDEX " + name + " ON " + table + " (" + cols + ")");
        } catch (SQLException e) {
            if (e.getErrorCode() != 1061) { // duplicate key name: already there
                throw e;
            }
        }
    }

    @Override
    public void close() {
        pool.close();
    }
}
