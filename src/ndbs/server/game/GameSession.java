package ndbs.server.game;

import ndbs.server.game.Entities.BotState;
import ndbs.server.game.Entities.Flag;
import ndbs.server.game.Entities.PlayerState;
import ndbs.server.game.Entities.Spike;
import ndbs.server.game.Entities.StarState;
import ndbs.shared.Config;
import ndbs.shared.Json;
import ndbs.shared.Stages;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

// logika satu pertandingan: fisika, skor, stage
public final class GameSession {
    public static final String STATUS_ONGOING = "ongoing";
    public static final String STATUS_FINISHED = "finished";

    public static final double STOMP_TOP_TOLERANCE = 16.0;

    private final String roomId;
    private final int matchId;
    private Consumer<GameSession> onFinish;

    private int stageNumber = 1;
    private Stages.StageSpec stage = Stages.get(1);
    private double[][] platforms;
    private double[][] pits;
    private double[][] spikes;
    private double[] checkpointRect;
    private Flag flag;

    private final Map<Integer, PlayerState> players = new LinkedHashMap<>();
    private final Map<Integer, BotState> bots = new LinkedHashMap<>();
    private final Map<Integer, Spike> spikeBodies = new LinkedHashMap<>();
    private final Map<Integer, StarState> stars = new LinkedHashMap<>();

    private Double startedAt = null;
    private double elapsed = 0.0;
    private String status = STATUS_ONGOING;
    private int tick = 0;

    private double deathFreeze = 0.0;
    private String deathReason = "";
    private int deathsTotal = 0;

    private boolean checkpointReached = false;

    private double stageIntro = 0.0;

    private final java.util.Set<Integer> departed = new java.util.HashSet<>();
    private final Map<Integer, InetSocketAddress> addresses = new LinkedHashMap<>();
    private final Map<Integer, Double> lastSeen = new LinkedHashMap<>();
    private final Map<Integer, Map<String, Object>> pendingInputs = new LinkedHashMap<>();

    private final Map<Integer, Integer> lastInputSeq = new LinkedHashMap<>();

    private Double finishedAt = null;

    // siapin pemain, bot, dan stage pertama
    public GameSession(String roomId, int matchId, List<Map<String, Object>> players,
                       Consumer<GameSession> onFinish) {
        this.roomId = roomId;
        this.matchId = matchId;
        this.onFinish = onFinish;

        int index = 0;
        for (Map<String, Object> info : players) {
            index++;
            int slot = index;
            int playerId = Json.asInt(info.get("player_id"), 0);
            int avatar = Json.asInt(info.get("avatar"), 1);
            double[] spawn = Stages.spawnFor(stage, slot);
            Object username = info.get("username");
            PlayerState player = new PlayerState(
                    playerId, slot,
                    username == null ? "player" + slot : String.valueOf(username),
                    avatar, spawn[0], spawn[1]);
            this.players.put(playerId, player);
        }

        loadStage(1);
    }

    // muat stage tertentu
    private void loadStage(int number) {
        this.stageNumber = number;
        this.stage = Stages.get(number);
        this.platforms = stage.platforms;
        this.pits = stage.pits;
        this.spikes = stage.spikes;
        this.checkpointRect = stage.checkpoint;
        double[] f = stage.flag;
        this.flag = new Flag(f[0], f[1], f[2], f[3]);

        this.checkpointReached = false;
        this.deathFreeze = 0.0;
        this.deathReason = "";

        bots.clear();
        for (Stages.BotSpec spec : stage.bots) {
            BotState bot = new BotState(number * 100 + spec.id, spec.x, spec.y,
                    spec.patrolMin, spec.patrolMax, spec.direction, spec.speed);
            bots.put(bot.botId, bot);
        }

        spikeBodies.clear();
        int spikeId = 0;
        for (double[] s : stage.spikes) {
            spikeId++;
            spikeBodies.put(spikeId, new Spike(spikeId, s[0], s[1], s[2], s[3]));
        }

        stars.clear();
        int starId = 0;
        for (double[] position : stage.stars) {
            starId++;
            int id = number * 100 + starId;
            stars.put(id, new StarState(id, position[0], position[1]));
        }

        for (PlayerState player : players.values()) {
            double[] spawn = Stages.spawnFor(stage, player.slot);
            player.x = spawn[0];
            player.y = spawn[1];
            player.vx = 0.0;
            player.vy = 0.0;
            player.onGround = false;
            player.alive = true;
            player.atFlag = false;
            player.prevY = spawn[1];
            player.prevVy = 0.0;
            player.resetRespawnToStageSpawn();
        }

        this.stageIntro = Config.STAGE_INTRO_SECONDS;
    }

    // pindah ke stage berikutnya
    private void advanceStage() {
        if (Stages.isLast(stageNumber)) {
            finish();
            return;
        }
        int next = stageNumber + 1;
        for (PlayerState player : players.values()) {
            player.score += Config.SCORE_STAGE_CLEAR;
        }
        loadStage(next);
    }

    // seluruh tim mati bareng
    private void triggerSharedDeath(String reason) {
        if (deathFreeze > 0.0 || !STATUS_ONGOING.equals(status)) {
            return;
        }
        for (PlayerState player : players.values()) {
            if (player.alive) {
                player.kill();
            }
        }
        deathsTotal++;
        deathReason = reason;
        deathFreeze = Config.SHARED_DEATH_FREEZE;
    }

    // hidupin lagi semua pemain di checkpoint
    private void respawnTeam() {
        for (PlayerState player : players.values()) {
            player.respawn();
            player.prevY = player.y;
            player.prevVy = player.vy;
        }
        deathReason = "";
    }

    // catat alamat UDP pemain
    public boolean registerAddress(int playerId, InetSocketAddress addr) {
        if (!players.containsKey(playerId)) {
            return false;
        }
        departed.remove(playerId);
        addresses.put(playerId, addr);
        lastSeen.put(playerId, monotonic());
        return true;
    }

    // cek semua pemain udah terhubung
    public boolean isReady() {
        return addresses.size() == players.size();
    }

    // simpan input terbaru pemain
    public boolean setInput(int playerId, Map<String, Object> payload) {
        if (!players.containsKey(playerId)) {
            return false;
        }
        int seq = Json.asInt(payload.get("seq"), 0);
        Integer previous = lastInputSeq.get(playerId);
        if (seq > 0 && previous != null && seq <= previous) {
            return false;
        }
        Map<String, Object> stored = new LinkedHashMap<>();
        stored.put("left", Json.asBool(payload.get("left"), false));
        stored.put("right", Json.asBool(payload.get("right"), false));
        stored.put("jump", Json.asBool(payload.get("jump"), false));
        stored.put("seq", seq);
        pendingInputs.put(playerId, stored);
        if (seq > 0) {
            lastInputSeq.put(playerId, seq);
        }
        lastSeen.put(playerId, monotonic());
        return true;
    }

    // keluarin pemain dari game
    public void dropPlayer(int playerId) {
        if (players.containsKey(playerId)) {
            departed.add(playerId);
        }
        addresses.remove(playerId);
        lastSeen.remove(playerId);
        lastInputSeq.remove(playerId);
    }

    // tandai pemain masih hidup (dipanggil tiap ada paket dari alamat dia)
    public void touch(int playerId) {
        if (addresses.containsKey(playerId)) {
            lastSeen.put(playerId, monotonic());
        }
    }

    // buang pemain yang diam lebih dari timeout (client crash / jaringan putus)
    public List<Integer> dropStalePlayers(double timeoutSeconds) {
        double now = monotonic();
        List<Integer> stale = new ArrayList<>();
        for (Map.Entry<Integer, Double> entry : lastSeen.entrySet()) {
            if (now - entry.getValue() > timeoutSeconds) {
                stale.add(entry.getKey());
            }
        }
        for (int playerId : stale) {
            dropPlayer(playerId);
        }
        return stale;
    }

    // cek semua pemain udah pergi
    public boolean allPlayersGone() {
        return addresses.isEmpty();
    }

    // maju satu tick game
    public void step(double dt) {
        if (!STATUS_ONGOING.equals(status)) {
            return;
        }

        double now = monotonic();
        if (startedAt == null) {
            startedAt = now;
        }
        elapsed = now - startedAt;
        tick++;

        for (PlayerState player : players.values()) {
            Map<String, Object> pending = pendingInputs.remove(player.playerId);
            if (pending != null) {
                player.inputLeft = Json.asBool(pending.get("left"), false);
                player.inputRight = Json.asBool(pending.get("right"), false);
                player.inputJump = Json.asBool(pending.get("jump"), false);
                player.inputSeq = Json.asInt(pending.get("seq"), 0);
            } else if (departed.contains(player.playerId)) {
                // pemain yang sudah keluar berhenti bergerak
                player.inputLeft = false;
                player.inputRight = false;
                player.inputJump = false;
            }
            // tidak ada paket baru di tick ini (telat/hilang sedikit): pakai input terakhir,
            // bukan dianggap lepas tombol, supaya gerakan tidak tersendat
        }

        if (deathFreeze > 0.0) {
            deathFreeze -= dt;
            if (deathFreeze <= 0.0) {
                deathFreeze = 0.0;
                respawnTeam();
            }
            return;
        }

        if (stageIntro > 0.0) {
            stageIntro -= dt;
            if (stageIntro < 0.0) {
                stageIntro = 0.0;
            }
            return;
        }

        for (PlayerState player : players.values()) {
            if (!player.alive) {
                continue;
            }
            player.prevY = player.y;
            player.prevVy = player.vy;

            Physics.applyPlayerPhysics(player, platforms, dt);
        }

        boolean deadly = false;
        String reason = "";
        for (PlayerState player : players.values()) {
            if (!player.alive) {
                continue;
            }
            if (Physics.isInAnyPit(player, pits, Stages.WORLD_HEIGHT)) {
                deadly = true;
                reason = "pit";
                break;
            }
            if (Physics.touchesSpike(player, spikes)) {
                deadly = true;
                reason = "spike";
                break;
            }
        }
        if (deadly) {
            triggerSharedDeath(reason);
            return;
        }

        for (BotState bot : bots.values()) {
            if (!bot.alive) {
                continue;
            }
            bot.x += bot.direction * bot.speed * dt;
            if (bot.x <= bot.patrolMin) {
                bot.x = bot.patrolMin;
                bot.direction = 1;
            } else if (bot.x + bot.width >= bot.patrolMax) {
                bot.x = bot.patrolMax - bot.width;
                bot.direction = -1;
            }
        }

        if (resolveBotCollisions()) {
            return;
        }

        resolveStars();

        resolveCheckpoint();

        resolveFlag();

        // pemain yang sudah keluar (departed) tidak ditunggu, supaya sisa tim tetap bisa finish
        boolean allAtFlag = false;
        for (PlayerState p : players.values()) {
            if (departed.contains(p.playerId)) {
                continue;
            }
            allAtFlag = true;
            if (!p.atFlag) {
                allAtFlag = false;
                break;
            }
        }
        if (allAtFlag) {
            advanceStage();
        }
    }

    // cek tabrakan pemain dengan bot, diinjak atau mati
    private boolean resolveBotCollisions() {
        for (PlayerState player : players.values()) {
            if (!player.alive) {
                continue;
            }
            for (BotState bot : bots.values()) {
                if (!bot.alive) {
                    continue;
                }
                if (!Physics.aabbOverlap(player.rect(), bot.rect())) {
                    continue;
                }

                double prevBottom = player.prevY + player.height;
                double currBottom = player.y + player.height;
                double botTopLimit = bot.y + STOMP_TOP_TOLERANCE;

                boolean landingOnTop = (player.prevVy > 0 || player.vy > 0)
                        && currBottom <= botTopLimit;
                boolean landedFromAbove = prevBottom <= botTopLimit && player.vy >= 0;

                if (landingOnTop || landedFromAbove) {
                    bot.alive = false;
                    player.score += Config.SCORE_PER_BOT_STOMP;
                    player.vy = -Config.BOT_STOMP_BOUNCE;
                    player.onGround = false;
                    player.y = bot.y - player.height;
                } else {
                    triggerSharedDeath("bot");
                    return true;
                }
            }
        }
        return false;
    }

    // cek pemain ngambil bintang
    private void resolveStars() {
        for (PlayerState player : players.values()) {
            if (!player.alive) {
                continue;
            }
            for (StarState star : stars.values()) {
                if (star.taken) {
                    continue;
                }
                if (!Physics.aabbOverlap(player.rect(), star.rect())) {
                    continue;
                }
                star.taken = true;
                player.score += Config.SCORE_PER_STAR;
                player.stars += 1;
            }
        }
    }

    // cek checkpoint kesentuh
    private void resolveCheckpoint() {
        if (checkpointReached) {
            return;
        }
        for (PlayerState player : players.values()) {
            if (!player.alive) {
                continue;
            }
            if (!Physics.touchesCheckpoint(player, checkpointRect)) {
                continue;
            }
            checkpointReached = true;
            for (PlayerState member : players.values()) {
                double[] point = Stages.checkpointSpawn(stage, member.slot);
                member.setRespawnPoint(point[0], point[1]);
                member.score += Config.SCORE_PER_CHECKPOINT;
            }
            return;
        }
    }

    // cek pemain nyentuh bendera
    private void resolveFlag() {
        for (PlayerState player : players.values()) {
            if (player.atFlag || !player.alive) {
                continue;
            }
            if (Physics.aabbOverlap(player.rect(), flag.rect())) {
                player.atFlag = true;
            }
        }
    }

    // akhiri game dan hitung hasilnya
    private void finish() {
        status = STATUS_FINISHED;
        finishedAt = monotonic();
        elapsed = finishedAt - (startedAt == null ? finishedAt : startedAt);

        int timeBonus = (int) Math.max(0.0,
                Math.round((Config.PAR_TIME_SECONDS - elapsed) * Config.POINTS_PER_SECOND_UNDER_PAR));
        for (PlayerState player : players.values()) {
            player.score += timeBonus;
        }

        if (onFinish != null) {
            try {
                onFinish.accept(this);
            } catch (RuntimeException e) {
                System.err.println("[ndbs.game] on_finish gagal untuk room " + roomId + ": " + e);
            }
        }
    }

    // data kondisi game yang dikirim ke client
    public Map<String, Object> snapshot() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("type", "state");
        out.put("tick", tick);

        List<Object> playerList = new ArrayList<>();
        int flagsReached = 0;
        for (PlayerState p : players.values()) {
            playerList.add(p.toNetwork());
            if (p.atFlag) {
                flagsReached++;
            }
        }
        out.put("players", playerList);

        List<Object> botList = new ArrayList<>();
        for (BotState b : bots.values()) {
            botList.add(b.toNetwork());
        }
        out.put("bots", botList);

        List<Object> starList = new ArrayList<>();
        int starsTaken = 0;
        for (StarState s : stars.values()) {
            if (s.taken) {
                starsTaken++;
            } else {
                starList.add(List.of(Json.round1(s.x), Json.round1(s.y)));
            }
        }
        out.put("stars", starList);

        Map<String, Object> levelInfo = new LinkedHashMap<>();
        levelInfo.put("flags_reached", flagsReached);
        levelInfo.put("stars_taken", starsTaken);
        out.put("level", levelInfo);

        Map<String, Object> stageInfo = new LinkedHashMap<>();
        stageInfo.put("n", stageNumber);
        stageInfo.put("done", checkpointReached);
        stageInfo.put("deaths", deathsTotal);
        if (stageIntro >= 0.05) {
            stageInfo.put("intro", Json.round1(stageIntro));
        }
        if (deathFreeze >= 0.05) {
            stageInfo.put("freeze", Json.round1(deathFreeze));
            stageInfo.put("why", deathReason);
        }
        out.put("stage", stageInfo);

        return out;
    }

    // hasil akhir match
    public Map<String, Object> finalResult() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("room_id", roomId);
        out.put("match_id", matchId);
        out.put("status", STATUS_FINISHED.equals(status) ? "win" : "fail");
        out.put("completion_time", Json.round1(elapsed));
        out.put("stage_reached", stageNumber);
        out.put("stages_total", Stages.count());
        out.put("deaths", deathsTotal);

        List<Object> list = new ArrayList<>();
        int teamScore = 0;
        for (PlayerState p : players.values()) {
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("player_id", p.playerId);
            info.put("username", p.username);
            info.put("slot", p.slot);
            info.put("avatar", p.avatar);
            info.put("score", p.score);
            info.put("stars", p.stars);
            info.put("deaths", p.deaths);
            list.add(info);
            teamScore += p.score;
        }
        out.put("players", list);
        out.put("team_score", teamScore);
        return out;
    }

    // id room
    public String getRoomId() {
        return roomId;
    }

    // id match
    public int getMatchId() {
        return matchId;
    }

    // status game sekarang
    public String getStatus() {
        return status;
    }

    // nomor tick sekarang
    public int getTick() {
        return tick;
    }

    // waktu yang udah lewat
    public double getElapsed() {
        return elapsed;
    }

    // nomor stage sekarang
    public int getStageNumber() {
        return stageNumber;
    }

    // total kematian tim
    public int getDeathsTotal() {
        return deathsTotal;
    }

    // daftar pemain
    public Map<Integer, PlayerState> getPlayers() {
        return players;
    }

    // alamat UDP tiap pemain
    public Map<Integer, InetSocketAddress> getAddresses() {
        return addresses;
    }

    // daftar username pemain
    public List<String> usernames() {
        List<String> names = new ArrayList<>();
        for (PlayerState p : players.values()) {
            names.add(p.username);
        }
        return names;
    }

    // waktu monoton dalam detik
    private static double monotonic() {
        return System.nanoTime() / 1_000_000_000.0;
    }
}
