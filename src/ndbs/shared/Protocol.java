package ndbs.shared;

import java.util.LinkedHashMap;
import java.util.Map;

// daftar tipe pesan dan kode error
public final class Protocol {
    private Protocol() {}

    public static final String MSG_WELCOME = "welcome";
    public static final String MSG_JOIN_QUEUE = "join_queue";
    public static final String MSG_LEAVE_QUEUE = "leave_queue";
    public static final String MSG_QUEUE_JOINED = "queue_joined";
    public static final String MSG_QUEUE_LEFT = "queue_left";
    public static final String MSG_QUEUE_STATUS = "queue_status";
    public static final String MSG_START_MATCH = "start_match";
    public static final String MSG_MATCH_FOUND = "match_found";
    public static final String MSG_GET_LEADERBOARD = "get_leaderboard";
    public static final String MSG_LEADERBOARD = "leaderboard";
    public static final String MSG_WATCH_AVATARS = "watch_avatars";
    public static final String MSG_AVATARS = "avatars";
    public static final String MSG_PING = "ping";
    public static final String MSG_PONG = "pong";
    public static final String MSG_ERROR = "error";

    public static final String MSG_HELLO = "hello";
    public static final String MSG_INPUT = "input";
    public static final String MSG_STATE = "state";
    public static final String MSG_MATCH_END = "match_end";

    public static final String ERR_INVALID_MESSAGE = "invalid_message";
    public static final String ERR_INVALID_USERNAME = "invalid_username";
    public static final String ERR_USERNAME_IN_USE = "username_in_use";
    public static final String ERR_AVATAR_TAKEN = "avatar_taken";
    public static final String ERR_ALREADY_IN_QUEUE = "already_in_queue";
    public static final String ERR_NOT_IN_QUEUE = "not_in_queue";
    public static final String ERR_SERVER_FULL = "server_full";
    public static final String ERR_NOT_ENOUGH_PLAYERS = "not_enough_players";
    public static final String ERR_ROOM_UNAVAILABLE = "room_unavailable";
    public static final String ERR_OPPONENT_DISCONNECTED = "opponent_disconnected";
    public static final String ERR_INTERNAL = "internal_error";

    // bikin pesan dengan tipe dan isinya
    public static Map<String, Object> makeMessage(String type, Object... keyValues) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", type);
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            payload.put(String.valueOf(keyValues[i]), keyValues[i + 1]);
        }
        return payload;
    }

    // bikin pesan error
    public static Map<String, Object> errorMessage(String code, String message) {
        return makeMessage(MSG_ERROR, "code", code, "message", message);
    }

    // waktu sekarang dalam detik
    public static double now() {
        return System.currentTimeMillis() / 1000.0;
    }
}
