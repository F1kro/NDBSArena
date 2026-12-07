package ndbs.database;

import ndbs.shared.Config;
import ndbs.shared.Json;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

// akses database SQLite: pemain, match, leaderboard
public class Database {
    private static final String CORE_SCHEMA_SQL =
            "CREATE TABLE IF NOT EXISTS players ("
                    + "  id          INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "  username    TEXT    NOT NULL UNIQUE,"
                    + "  created_at  TEXT    NOT NULL DEFAULT (datetime('now'))"
                    + ");"
                    + "CREATE TABLE IF NOT EXISTS leaderboard ("
                    + "  player_id     INTEGER PRIMARY KEY REFERENCES players(id),"
                    + "  best_time     REAL    NOT NULL,"
                    + "  total_matches INTEGER NOT NULL DEFAULT 0,"
                    + "  total_wins    INTEGER NOT NULL DEFAULT 0,"
                    + "  updated_at    TEXT    NOT NULL DEFAULT (datetime('now'))"
                    + ");"
                    + "CREATE INDEX IF NOT EXISTS idx_leaderboard_best_time"
                    + "  ON leaderboard(best_time ASC);";

    private static final String MATCH_SCHEMA_SQL =
            "CREATE TABLE IF NOT EXISTS matches ("
                    + "  id              INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "  team_score      INTEGER NOT NULL DEFAULT 0,"
                    + "  stage_reached   INTEGER NOT NULL DEFAULT 1,"
                    + "  deaths          INTEGER NOT NULL DEFAULT 0,"
                    + "  completion_time REAL,"
                    + "  completed_at    TEXT,"
                    + "  created_at      TEXT    NOT NULL DEFAULT (datetime('now')),"
                    + "  status          TEXT    NOT NULL DEFAULT 'ongoing'"
                    + "                  CHECK (status IN ('ongoing', 'win', 'fail'))"
                    + ");"
                    + "CREATE TABLE IF NOT EXISTS match_players ("
                    + "  match_id  INTEGER NOT NULL REFERENCES matches(id) ON DELETE CASCADE,"
                    + "  player_id INTEGER NOT NULL REFERENCES players(id),"
                    + "  slot      INTEGER NOT NULL DEFAULT 1,"
                    + "  avatar    INTEGER NOT NULL DEFAULT 1,"
                    + "  score     INTEGER NOT NULL DEFAULT 0,"
                    + "  stars     INTEGER NOT NULL DEFAULT 0,"
                    + "  deaths    INTEGER NOT NULL DEFAULT 0,"
                    + "  PRIMARY KEY (match_id, player_id)"
                    + ");"
                    + "CREATE INDEX IF NOT EXISTS idx_match_players_player"
                    + "  ON match_players(player_id);"
                    + "CREATE INDEX IF NOT EXISTS idx_matches_status_time"
                    + "  ON matches(status, completion_time ASC);";

    private static final DateTimeFormatter UTC_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final String dbPath;
    private final Connection conn;

    // buka database di lokasi default
    public Database() {
        this(null);
    }

    // buka database di path tertentu dan bikin tabelnya
    public Database(String dbPath) {
        this.dbPath = (dbPath == null || dbPath.isEmpty()) ? Config.DB_PATH : dbPath;
        try {
            if (!":memory:".equals(this.dbPath)) {
                File parent = new File(this.dbPath).getAbsoluteFile().getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) {
                    throw new SQLException("gagal membuat folder database: " + parent);
                }
            }
            Class.forName("org.sqlite.JDBC");
            this.conn = DriverManager.getConnection("jdbc:sqlite:" + this.dbPath);
            try (Statement st = conn.createStatement()) {
                st.execute("PRAGMA journal_mode = WAL");
                st.execute("PRAGMA foreign_keys = ON");
            }
            conn.setAutoCommit(false);
            try (Statement st = conn.createStatement()) {
                st.executeUpdate(CORE_SCHEMA_SQL);
            }
            migrateLegacyTwoPlayerMatches();
            try (Statement st = conn.createStatement()) {
                st.executeUpdate(MATCH_SCHEMA_SQL);
            }
            conn.commit();
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(
                    "Driver SQLite tidak ditemukan. Pastikan lib/sqlite-jdbc-*.jar ada di classpath.", e);
        } catch (SQLException e) {
            throw new IllegalStateException("Gagal membuka database " + this.dbPath, e);
        }
    }

    // pindahin data match lama 2 pemain ke format baru
    private void migrateLegacyTwoPlayerMatches() throws SQLException {
        if (!tableHasColumn("matches", "player1_id")) {
            return;
        }
        try (Statement st = conn.createStatement()) {
            st.executeUpdate("DROP TABLE IF EXISTS matches_legacy_2p");
            st.executeUpdate("ALTER TABLE matches RENAME TO matches_legacy_2p");
            st.executeUpdate(MATCH_SCHEMA_SQL);
            st.executeUpdate(
                    "INSERT INTO matches (id, team_score, stage_reached, deaths,"
                            + " completion_time, completed_at, status)"
                            + " SELECT id, player1_score + player2_score, 1, 0,"
                            + " completion_time, completed_at, status"
                            + " FROM matches_legacy_2p");
            st.executeUpdate(
                    "INSERT INTO match_players (match_id, player_id, slot, avatar, score, stars, deaths)"
                            + " SELECT id, player1_id, 1, 1, player1_score, 0, 0"
                            + " FROM matches_legacy_2p");
            st.executeUpdate(
                    "INSERT INTO match_players (match_id, player_id, slot, avatar, score, stars, deaths)"
                            + " SELECT id, player2_id, 2, 2, player2_score, 0, 0"
                            + " FROM matches_legacy_2p");
            st.executeUpdate("DROP TABLE matches_legacy_2p");
        }
        conn.commit();
    }

    // cek tabel punya kolom tertentu atau nggak
    private boolean tableHasColumn(String table, String column) throws SQLException {
        String sql = "PRAGMA table_info(" + table + ")";
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                if (column.equalsIgnoreCase(rs.getString("name"))) {
                    return true;
                }
            }
        }
        return false;
    }

    // tutup koneksi database
    public synchronized void close() {
        try {
            conn.close();
        } catch (SQLException ignored) {
        }
    }

    // lokasi file database
    public String getDbPath() {
        return dbPath;
    }

    // ambil pemain, bikin baru kalau belum ada
    public synchronized Map<String, Object> getOrCreatePlayer(String username) {
        String selectSql = "SELECT id, username, created_at FROM players WHERE username = ?";
        try (PreparedStatement ps = conn.prepareStatement(selectSql)) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return playerRow(rs);
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("getOrCreatePlayer gagal (select)", e);
        }

        String now = utcNow();
        String insertSql = "INSERT INTO players (username, created_at) VALUES (?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(insertSql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, username);
            ps.setString(2, now);
            ps.executeUpdate();
            conn.commit();
            int newId = 0;
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    newId = keys.getInt(1);
                }
            }
            Map<String, Object> player = new LinkedHashMap<>();
            player.put("id", newId);
            player.put("username", username);
            player.put("created_at", now);
            return player;
        } catch (SQLException e) {
            try (PreparedStatement ps = conn.prepareStatement(selectSql)) {
                ps.setString(1, username);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return playerRow(rs);
                    }
                }
            } catch (SQLException ignored) {
            }
            throw new IllegalStateException("getOrCreatePlayer gagal (insert)", e);
        }
    }

    // ambil pemain dari id
    public synchronized Map<String, Object> getPlayer(int playerId) {
        String sql = "SELECT id, username, created_at FROM players WHERE id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, playerId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? playerRow(rs) : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("getPlayer gagal", e);
        }
    }

    // bikin match baru buat daftar pemain
    public synchronized int createMatch(List<Integer> playerIds) {
        if (playerIds == null || playerIds.isEmpty()) {
            return 0;
        }
        List<Integer> unique = new ArrayList<>(new LinkedHashSet<>(playerIds));
        String insertMatchSql = "INSERT INTO matches (status, created_at) VALUES ('ongoing', ?)";
        try {
            int matchId;
            try (PreparedStatement ps = conn.prepareStatement(
                    insertMatchSql, Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, utcNow());
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    matchId = keys.next() ? keys.getInt(1) : 0;
                }
            }
            if (matchId <= 0) {
                conn.rollback();
                return 0;
            }
            String insertPlayerSql =
                    "INSERT INTO match_players (match_id, player_id, slot) VALUES (?, ?, ?)";
            try (PreparedStatement ps = conn.prepareStatement(insertPlayerSql)) {
                for (int i = 0; i < unique.size(); i++) {
                    ps.setInt(1, matchId);
                    ps.setInt(2, unique.get(i));
                    ps.setInt(3, i + 1);
                    ps.executeUpdate();
                }
            }
            conn.commit();
            return matchId;
        } catch (SQLException e) {
            rollbackQuietly();
            throw new IllegalStateException("createMatch gagal", e);
        }
    }

    // tandai match selesai dan simpan statistik party
    public synchronized void finishMatch(int matchId, Double completionTime, String status,
                                         List<Map<String, Object>> playerStats,
                                         int teamScore, int stageReached, int deaths) {
        if (!"win".equals(status) && !"fail".equals(status)) {
            throw new IllegalArgumentException("status harus 'win' atau 'fail'");
        }
        String sql = "UPDATE matches SET completion_time = ?, completed_at = ?, status = ?,"
                + " team_score = ?, stage_reached = ?, deaths = ? WHERE id = ?";
        try {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                if (completionTime == null) {
                    ps.setNull(1, Types.REAL);
                } else {
                    ps.setDouble(1, completionTime);
                }
                ps.setString(2, utcNow());
                ps.setString(3, status);
                ps.setInt(4, teamScore);
                ps.setInt(5, stageReached);
                ps.setInt(6, deaths);
                ps.setInt(7, matchId);
                ps.executeUpdate();
            }
            if (playerStats != null && !playerStats.isEmpty()) {
                String upsert = "INSERT INTO match_players"
                        + " (match_id, player_id, slot, avatar, score, stars, deaths)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?)"
                        + " ON CONFLICT(match_id, player_id) DO UPDATE SET"
                        + "   slot   = excluded.slot,"
                        + "   avatar = excluded.avatar,"
                        + "   score  = excluded.score,"
                        + "   stars  = excluded.stars,"
                        + "   deaths = excluded.deaths";
                try (PreparedStatement ps = conn.prepareStatement(upsert)) {
                    for (int i = 0; i < playerStats.size(); i++) {
                        Map<String, Object> row = playerStats.get(i);
                        int playerId = Json.asInt(row.get("player_id"), 0);
                        if (playerId <= 0) {
                            continue;
                        }
                        ps.setInt(1, matchId);
                        ps.setInt(2, playerId);
                        ps.setInt(3, Json.asInt(row.get("slot"), i + 1));
                        ps.setInt(4, Json.asInt(row.get("avatar"), 1));
                        ps.setInt(5, Json.asInt(row.get("score"), 0));
                        ps.setInt(6, Json.asInt(row.get("stars"), 0));
                        ps.setInt(7, Json.asInt(row.get("deaths"), 0));
                        ps.executeUpdate();
                    }
                }
            }
            conn.commit();
        } catch (SQLException e) {
            rollbackQuietly();
            throw new IllegalStateException("finishMatch gagal", e);
        }
    }

    // ambil data satu match
    public synchronized Map<String, Object> getMatch(int matchId) {
        Map<String, Object> match = getMatchRow(matchId);
        if (match == null) {
            return null;
        }
        match.put("players", getMatchPlayers(matchId));
        return match;
    }

    // ambil baris match mentah
    private Map<String, Object> getMatchRow(int matchId) {
        String sql = "SELECT * FROM matches WHERE id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, matchId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rowToMap(rs) : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("getMatch gagal", e);
        }
    }

    // ambil anggota party sebuah match
    public synchronized List<Map<String, Object>> getMatchPlayers(int matchId) {
        String sql = "SELECT mp.player_id, p.username, mp.slot, mp.avatar,"
                + " mp.score, mp.stars, mp.deaths"
                + " FROM match_players mp JOIN players p ON p.id = mp.player_id"
                + " WHERE mp.match_id = ? ORDER BY mp.slot ASC";
        List<Map<String, Object>> out = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, matchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("player_id", rs.getInt("player_id"));
                    row.put("username", rs.getString("username"));
                    row.put("slot", rs.getInt("slot"));
                    row.put("avatar", rs.getInt("avatar"));
                    row.put("score", rs.getInt("score"));
                    row.put("stars", rs.getInt("stars"));
                    row.put("deaths", rs.getInt("deaths"));
                    out.add(row);
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("getMatchPlayers gagal", e);
        }
        return out;
    }

    // ambil match terbaru
    public synchronized List<Map<String, Object>> getRecentMatches(int limit) {
        String sql = "SELECT m.*,"
                + " (SELECT COUNT(*) FROM match_players mp WHERE mp.match_id = m.id)"
                + "   AS player_count,"
                + " (SELECT group_concat(p.username, ', ')"
                + "    FROM match_players mp JOIN players p ON p.id = mp.player_id"
                + "    WHERE mp.match_id = m.id) AS usernames"
                + " FROM matches m ORDER BY m.id DESC LIMIT ?";
        List<Map<String, Object>> out = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(rowToMap(rs));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("getRecentMatches gagal", e);
        }
        return out;
    }

    // hitung ulang leaderboard satu pemain
    public synchronized void refreshLeaderboardEntry(int playerId) {
        String aggregateSql = "SELECT COUNT(*) AS total_matches,"
                + " SUM(CASE WHEN m.status = 'win' THEN 1 ELSE 0 END) AS total_wins,"
                + " MIN(CASE WHEN m.status = 'win' THEN m.completion_time END) AS best_time"
                + " FROM match_players mp JOIN matches m ON m.id = mp.match_id"
                + " WHERE mp.player_id = ? AND m.status IN ('win', 'fail')";

        int totalMatches;
        int totalWins;
        Double bestTime;
        try (PreparedStatement ps = conn.prepareStatement(aggregateSql)) {
            ps.setInt(1, playerId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return;
                }
                totalMatches = rs.getInt("total_matches");
                totalWins = rs.getInt("total_wins");
                double raw = rs.getDouble("best_time");
                bestTime = rs.wasNull() ? null : raw;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("refreshLeaderboardEntry gagal (aggregate)", e);
        }

        if (bestTime == null) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "DELETE FROM leaderboard WHERE player_id = ?")) {
                ps.setInt(1, playerId);
                ps.executeUpdate();
                conn.commit();
            } catch (SQLException e) {
                throw new IllegalStateException("refreshLeaderboardEntry gagal (delete)", e);
            }
            return;
        }

        String upsertSql = "INSERT INTO leaderboard (player_id, best_time, total_matches,"
                + " total_wins, updated_at) VALUES (?, ?, ?, ?, ?)"
                + " ON CONFLICT(player_id) DO UPDATE SET"
                + "   best_time     = excluded.best_time,"
                + "   total_matches = excluded.total_matches,"
                + "   total_wins    = excluded.total_wins,"
                + "   updated_at    = excluded.updated_at";
        try (PreparedStatement ps = conn.prepareStatement(upsertSql)) {
            ps.setInt(1, playerId);
            ps.setDouble(2, bestTime);
            ps.setInt(3, totalMatches);
            ps.setInt(4, totalWins);
            ps.setString(5, utcNow());
            ps.executeUpdate();
            conn.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("refreshLeaderboardEntry gagal (upsert)", e);
        }
    }

    // ambil leaderboard perorangan teratas
    public synchronized List<Map<String, Object>> getTopLeaderboard(int limit) {
        String sql = "SELECT p.username, l.best_time, l.total_matches, l.total_wins"
                + " FROM leaderboard l JOIN players p ON p.id = l.player_id"
                + " WHERE l.best_time IS NOT NULL"
                + " ORDER BY l.best_time ASC, l.total_wins DESC LIMIT ?";
        List<Map<String, Object>> out = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                int rank = 0;
                while (rs.next()) {
                    rank++;
                    Map<String, Object> entry = new LinkedHashMap<>();
                    entry.put("rank", rank);
                    entry.put("username", rs.getString("username"));
                    entry.put("best_time", round(rs.getDouble("best_time"), 3));
                    entry.put("total_matches", rs.getInt("total_matches"));
                    entry.put("total_wins", rs.getInt("total_wins"));
                    out.add(entry);
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("getTopLeaderboard gagal", e);
        }
        return out;
    }

    // ambil leaderboard tim teratas
    public synchronized List<Map<String, Object>> getTopTeamLeaderboard(int limit) {
        String sql = "SELECT m.id AS match_id, m.completion_time, m.team_score,"
                + " m.stage_reached, m.deaths,"
                + " (SELECT group_concat(p.username, ' + ')"
                + "    FROM match_players mp JOIN players p ON p.id = mp.player_id"
                + "    WHERE mp.match_id = m.id) AS team,"
                + " (SELECT COUNT(*) FROM match_players mp WHERE mp.match_id = m.id)"
                + "   AS player_count"
                + " FROM matches m"
                + " WHERE m.status = 'win' AND m.completion_time IS NOT NULL"
                + " ORDER BY m.completion_time ASC, m.team_score DESC, m.id ASC LIMIT ?";
        List<Map<String, Object>> out = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                int rank = 0;
                while (rs.next()) {
                    rank++;
                    Map<String, Object> entry = new LinkedHashMap<>();
                    entry.put("rank", rank);
                    entry.put("match_id", rs.getInt("match_id"));
                    entry.put("team", rs.getString("team"));
                    entry.put("completion_time", round(rs.getDouble("completion_time"), 3));
                    entry.put("team_score", rs.getInt("team_score"));
                    entry.put("stage_reached", rs.getInt("stage_reached"));
                    entry.put("deaths", rs.getInt("deaths"));
                    entry.put("player_count", rs.getInt("player_count"));
                    out.add(entry);
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("getTopTeamLeaderboard gagal", e);
        }
        return out;
    }

    // simpan hasil match party lengkap dengan statistik
    public synchronized void recordMatchResult(int matchId, Double completionTime, String status,
                                               List<Map<String, Object>> playerStats,
                                               int teamScore, int stageReached, int deaths) {
        finishMatch(matchId, completionTime, status, playerStats, teamScore, stageReached, deaths);
        Set<Integer> ids = new LinkedHashSet<>();
        for (Map<String, Object> row : playerStats) {
            int playerId = Json.asInt(row.get("player_id"), 0);
            if (playerId > 0) {
                ids.add(playerId);
            }
        }
        for (int playerId : ids) {
            refreshLeaderboardEntry(playerId);
        }
    }

    // batalin transaksi tanpa bikin error baru
    private void rollbackQuietly() {
        try {
            conn.rollback();
        } catch (SQLException ignored) {
        }
    }

    // waktu sekarang format UTC
    public static String utcNow() {
        return ZonedDateTime.now(ZoneOffset.UTC).format(UTC_FORMAT);
    }

    // bulatin angka ke jumlah desimal tertentu
    private static double round(double value, int digits) {
        double factor = Math.pow(10, digits);
        return Math.round(value * factor) / factor;
    }

    // ubah baris hasil query jadi data pemain
    private static Map<String, Object> playerRow(ResultSet rs) throws SQLException {
        Map<String, Object> player = new LinkedHashMap<>();
        player.put("id", rs.getInt("id"));
        player.put("username", rs.getString("username"));
        player.put("created_at", rs.getString("created_at"));
        return player;
    }

    // ubah satu baris hasil query jadi Map
    private static Map<String, Object> rowToMap(ResultSet rs) throws SQLException {
        Map<String, Object> row = new LinkedHashMap<>();
        java.sql.ResultSetMetaData meta = rs.getMetaData();
        int columns = meta.getColumnCount();
        for (int i = 1; i <= columns; i++) {
            String name = meta.getColumnLabel(i).toLowerCase();
            Object value;
            switch (meta.getColumnType(i)) {
                case java.sql.Types.INTEGER:
                case java.sql.Types.BIGINT:
                case java.sql.Types.SMALLINT:
                case java.sql.Types.TINYINT:
                    value = rs.getLong(i);
                    if (rs.wasNull()) {
                        value = null;
                    }
                    break;
                case java.sql.Types.REAL:
                case java.sql.Types.DOUBLE:
                case java.sql.Types.FLOAT:
                case java.sql.Types.NUMERIC:
                case java.sql.Types.DECIMAL:
                    double d = rs.getDouble(i);
                    value = rs.wasNull() ? null : d;
                    break;
                default:
                    value = rs.getString(i);
                    break;
            }
            row.put(name, value);
        }
        return row;
    }
}
