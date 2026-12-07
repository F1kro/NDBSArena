package ndbs.shared;


// semua angka pengaturan game dan jaringan
public final class Config {
    private Config() {}

    public static final int PROTOCOL_VERSION = 2;

    public static final String MATCHMAKING_HOST = env("NDBS_MATCHMAKING_HOST", "0.0.0.0");
    public static final int MATCHMAKING_PORT = intEnv("NDBS_MATCHMAKING_PORT", 5000);

    public static final int MAX_MESSAGE_BYTES = 64 * 1024;

    public static final int GAME_PORT_POOL_START = 6000;
    public static final int GAME_PORT_POOL_END = 6100;

    public static final int TICK_RATE = 30;

    public static final int MAX_DATAGRAM_BYTES = 1200;


    public static final double GRAVITY = 1800.0;
    public static final double PLAYER_MOVE_SPEED = 220.0;
    public static final double PLAYER_JUMP_SPEED = 620.0;
    public static final int PLAYER_WIDTH = 32;
    public static final int PLAYER_HEIGHT = 48;

    public static final double BOT_SPEED = 80.0;
    public static final int BOT_WIDTH = 32;
    public static final int BOT_HEIGHT = 32;
    public static final double BOT_STOMP_BOUNCE = 380.0;

    public static final int SCORE_PER_BOT_STOMP = 10;
    public static final int SCORE_PER_STAR = 5;

    public static final int STAR_WIDTH = 24;
    public static final int STAR_HEIGHT = 24;

    // batas teknis mesin game (sesi, snapshot, DB) untuk satu match
    public static final int MIN_PARTY_SIZE = 2;
    public static final int MAX_PARTY_SIZE = 5;

    // aturan lobi: begitu ada >= LOBBY_MIN_PLAYERS di lobi, siapa pun boleh tekan START
    // untuk mulai langsung; kalau tidak, match otomatis mulai saat lobi penuh (MAX_PARTY_SIZE).
    // LOBBY_FILL_SECONDS < 0 = tanpa timer; > 0 = mulai otomatis setelah sekian detik
    public static final int LOBBY_MIN_PLAYERS = Math.max(MIN_PARTY_SIZE,
            Math.min(intEnv("NDBS_LOBBY_MIN", 2), MAX_PARTY_SIZE));
    public static final double LOBBY_FILL_SECONDS = intEnv("NDBS_LOBBY_FILL_SECONDS", -1);

    public static final int STAGE_COUNT = 3;

    public static final double SHARED_DEATH_FREEZE = 0.9;

    public static final double STAGE_INTRO_SECONDS = 1.0;

    public static final double CHECKPOINT_TOUCH_PAD = 6.0;

    public static final int AVATAR_COUNT = 6;
    public static final String AVATAR_DIR = "assets" + java.io.File.separator + "avatars";
    public static final String SPRITE_DIR = "assets" + java.io.File.separator + "sprites";
    public static final String AUDIO_DIR = "assets" + java.io.File.separator + "audio";
    public static final String UI_DIR = "assets" + java.io.File.separator + "ui";

    public static final double PAR_TIME_SECONDS = 150.0;
    public static final int POINTS_PER_SECOND_UNDER_PAR = 3;
    public static final int SCORE_PER_CHECKPOINT = 15;
    public static final int SCORE_STAGE_CLEAR = 25;

    public static final String DB_PATH = env("NDBS_DB_PATH",
            System.getProperty("user.dir") + java.io.File.separator + "data"
                    + java.io.File.separator + "ndbs_arena.db");

    // baca environment variable dengan nilai default
    public static String env(String key, String def) {
        String value = System.getenv(key);
        return (value == null || value.isEmpty()) ? def : value;
    }

    // baca environment variable berupa angka
    public static int intEnv(String key, int def) {
        String value = System.getenv(key);
        if (value == null || value.isEmpty()) {
            return def;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
