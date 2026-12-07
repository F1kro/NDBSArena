package ndbs.server.game;

import ndbs.database.Database;
import ndbs.shared.Config;
import ndbs.shared.Json;
import ndbs.shared.Log;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// nyimpen hasil match ke database
public final class GameLogger {
    private static final Log log = Log.of("ndbs.gamelog");

    // kelas utilitas, nggak perlu dibikin objeknya
    private GameLogger() {}

    // simpan hasil match yang selesai
    public static void saveMatchResult(Database database, GameSession session) {
        Map<String, Object> result = session.finalResult();
        if (session.getPlayers().size() < Config.MIN_PARTY_SIZE) {
            log.warn("saveMatchResult: room " + session.getRoomId() + " punya kurang dari "
                    + Config.MIN_PARTY_SIZE + " pemain");
            return;
        }
        int matchId = Json.asInt(result.get("match_id"), session.getMatchId());
        if (matchId <= 0) {
            log.warn("saveMatchResult: room " + session.getRoomId()
                    + " tidak punya match id (mode solo?), hasil tidak disimpan");
            return;
        }
        double completion = Json.asDouble(result.get("completion_time"), session.getElapsed());
        List<Map<String, Object>> stats = playerStats(result);
        int teamScore = Json.asInt(result.get("team_score"), 0);
        int stageReached = Json.asInt(result.get("stage_reached"), session.getStageNumber());
        int deaths = Json.asInt(result.get("deaths"), session.getDeathsTotal());

        database.recordMatchResult(matchId, completion, "win", stats, teamScore, stageReached, deaths);

        StringBuilder teams = new StringBuilder();
        for (Map<String, Object> row : stats) {
            if (teams.length() > 0) {
                teams.append(" + ");
            }
            teams.append(row.get("username")).append('=').append(row.get("score"));
        }
        log.info(String.format("Hasil match %s disimpan: waktu=%.2fs, stage=%d/%d, "
                        + "kematian=%d, %s",
                matchId, completion, stageReached, session.getStageNumber(),
                deaths, teams));
    }

    // tandai match batal
    public static void saveMatchAborted(Database database, GameSession session) {
        int matchId = session.getMatchId();
        if (matchId <= 0) {
            return;
        }
        Map<String, Object> result = session.finalResult();
        List<Map<String, Object>> stats = playerStats(result);
        int teamScore = Json.asInt(result.get("team_score"), 0);
        int stageReached = Json.asInt(result.get("stage_reached"), session.getStageNumber());
        int deaths = Json.asInt(result.get("deaths"), session.getDeathsTotal());

        database.recordMatchResult(matchId, null, "fail", stats, teamScore, stageReached, deaths);
        log.info("Match " + matchId + " ditandai 'fail' (room " + session.getRoomId()
                + " berakhir sebelum selesai, stage " + stageReached + ")");
    }

    // ambil statistik tiap pemain dari hasil akhir
    private static List<Map<String, Object>> playerStats(Map<String, Object> result) {
        List<Map<String, Object>> stats = new ArrayList<>();
        Object rawPlayers = result.get("players");
        if (!(rawPlayers instanceof List)) {
            return stats;
        }
        for (Object item : (List<?>) rawPlayers) {
            if (!(item instanceof Map)) {
                continue;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> source = (Map<String, Object>) item;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("player_id", Json.asInt(source.get("player_id"), 0));
            row.put("username", source.get("username"));
            row.put("slot", Json.asInt(source.get("slot"), stats.size() + 1));
            row.put("avatar", Json.asInt(source.get("avatar"), 1));
            row.put("score", Json.asInt(source.get("score"), 0));
            row.put("stars", Json.asInt(source.get("stars"), 0));
            row.put("deaths", Json.asInt(source.get("deaths"), 0));
            stats.add(row);
        }
        return stats;
    }
}
