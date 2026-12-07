package ndbs.server.game;

import ndbs.shared.Config;
import ndbs.shared.Json;

import java.util.LinkedHashMap;
import java.util.Map;

// kumpulan objek di game: pemain, bot, bintang, duri, bendera
public final class Entities {
    // kelas wadah, nggak perlu dibikin objeknya
    private Entities() {}

    // data satu pemain di dalam game
    public static final class PlayerState {
        public final int playerId;
        public final int slot;
        public final String username;

        public final double spawnX;
        public final double spawnY;

        public final int avatar;

        public double x;
        public double y;
        public double vx = 0.0;
        public double vy = 0.0;
        public boolean onGround = false;
        public int facing = 1;
        public boolean alive = true;
        public boolean atFlag = false;
        public int score = 0;
        public int stars = 0;

        public double respawnX;
        public double respawnY;

        public int deaths = 0;

        public double prevY = 0.0;
        public double prevVy = 0.0;

        public boolean inputLeft = false;
        public boolean inputRight = false;
        public boolean inputJump = false;
        public int inputSeq = 0;

        public final int width = Config.PLAYER_WIDTH;
        public final int height = Config.PLAYER_HEIGHT;

        // bikin pemain di titik spawn
        public PlayerState(int playerId, int slot, String username, int avatar,
                           double spawnX, double spawnY) {
            this.playerId = playerId;
            this.slot = slot;
            this.username = username;
            this.avatar = clampAvatar(avatar);
            this.spawnX = spawnX;
            this.spawnY = spawnY;
            this.x = spawnX;
            this.y = spawnY;
            this.respawnX = spawnX;
            this.respawnY = spawnY;
            this.prevY = spawnY;
            this.prevVy = 0.0;
        }

        // jaga nomor wajah tetap valid
        private static int clampAvatar(int value) {
            if (value < 1) {
                return 1;
            }
            if (value > Config.AVATAR_COUNT) {
                return Config.AVATAR_COUNT;
            }
            return value;
        }

        // atur titik respawn
        public void setRespawnPoint(double x, double y) {
            this.respawnX = x;
            this.respawnY = y;
        }

        // balikin titik respawn ke spawn awal stage
        public void resetRespawnToStageSpawn() {
            this.respawnX = spawnX;
            this.respawnY = spawnY;
        }

        // kotak tabrakan pemain
        public double[] rect() {
            return new double[] {x, y, width, height};
        }

        // hidupin lagi pemain di titik respawn
        public void respawn() {
            this.x = respawnX;
            this.y = respawnY;
            this.vx = 0.0;
            this.vy = 0.0;
            this.onGround = false;
            this.alive = true;
            this.atFlag = false;
        }

        // matiin pemain
        public void kill() {
            this.alive = false;
            this.deaths++;
            this.vx = 0.0;
            this.vy = 0.0;
        }

        // data pemain yang dikirim ke client
        public Map<String, Object> toNetwork() {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("id", playerId);
            out.put("slot", slot);
            out.put("av", avatar);
            out.put("x", Json.round1(x));
            out.put("y", Json.round1(y));
            out.put("face", facing);
            out.put("ground", onGround);
            out.put("alive", alive);
            out.put("flag", atFlag);
            out.put("score", score);
            out.put("stars", stars);
            return out;
        }
    }

    // data satu musuh
    public static final class BotState {
        public final int botId;
        public double x;
        public double y;
        public final double patrolMin;
        public final double patrolMax;
        public int direction;
        public boolean alive = true;

        public final double speed;

        public final int width = Config.BOT_WIDTH;
        public final int height = Config.BOT_HEIGHT;

        // bikin bot dengan jalur patroli
        public BotState(int botId, double x, double y, double patrolMin, double patrolMax,
                        int direction, double speedFactor) {
            this.botId = botId;
            this.x = x;
            this.y = y;
            this.patrolMin = patrolMin;
            this.patrolMax = patrolMax;
            this.direction = direction;
            this.speed = Config.BOT_SPEED * speedFactor;
        }

        // kotak tabrakan bot
        public double[] rect() {
            return new double[] {x, y, width, height};
        }

        // data bot yang dikirim ke client
        public Map<String, Object> toNetwork() {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("id", botId);
            out.put("x", Json.round1(x));
            out.put("y", Json.round1(y));
            out.put("dir", direction);
            out.put("alive", alive);
            return out;
        }
    }

    // data satu bintang
    public static final class StarState {
        public final int starId;
        public final double x;
        public final double y;
        public boolean taken = false;

        public final int width = Config.STAR_WIDTH;
        public final int height = Config.STAR_HEIGHT;

        // bikin bintang di posisi tertentu
        public StarState(int starId, double x, double y) {
            this.starId = starId;
            this.x = x;
            this.y = y;
        }

        // kotak sentuh bintang
        public double[] rect() {
            return new double[] {x, y, width, height};
        }

        // data bintang yang dikirim ke client
        public Map<String, Object> toNetwork() {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("id", starId);
            out.put("x", Json.round1(x));
            out.put("y", Json.round1(y));
            out.put("taken", taken);
            return out;
        }
    }

    // data satu duri
    public static final class Spike {
        public final int spikeId;
        public final double x;
        public final double y;
        public final double width;
        public final double height;

        // bikin duri di posisi tertentu
        public Spike(int spikeId, double x, double y, double width, double height) {
            this.spikeId = spikeId;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }

        // kotak tabrakan duri
        public double[] rect() {
            return new double[] {x, y, width, height};
        }

        // data duri yang dikirim ke client
        public Map<String, Object> toNetwork() {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("id", spikeId);
            out.put("x", Json.round1(x));
            out.put("y", Json.round1(y));
            out.put("w", width);
            out.put("h", height);
            return out;
        }
    }

    // bendera finish
    public static final class Flag {
        public final double x;
        public final double y;
        public final double width;
        public final double height;

        // bikin bendera di posisi tertentu
        public Flag(double x, double y, double width, double height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }

        // kotak sentuh bendera
        public double[] rect() {
            return new double[] {x, y, width, height};
        }
    }
}
