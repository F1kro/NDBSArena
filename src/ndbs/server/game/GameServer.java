package ndbs.server.game;

import ndbs.database.Database;
import ndbs.server.game.Entities.PlayerState;
import ndbs.shared.Config;
import ndbs.shared.Json;
import ndbs.shared.Log;
import ndbs.shared.Net;
import ndbs.shared.Protocol;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

// server UDP buat satu room game
public final class GameServer {
    public static final double HANDSHAKE_TIMEOUT = 20.0;

    // pemain yang diam selama ini dianggap sudah keluar
    public static final double PLAYER_TIMEOUT = 15.0;

    public static final int MAX_CATCHUP_TICKS = 5;

    private static final Log log = Log.of("ndbs.game");

    private final String host;
    private final int port;
    private final int tickRate;
    private final double tickInterval;
    private final Database database;
    private final Consumer<GameServer> onClose;

    public final GameSession session;
    private final DatagramSocket sock;

    private volatile boolean stop = false;

    // siapin socket UDP dan sesi game
    public GameServer(String roomId, int matchId, List<Map<String, Object>> players, int port,
                      String host, Database database, Consumer<GameServer> onClose) {
        this.host = host;
        this.port = port;
        this.tickRate = Config.TICK_RATE;
        this.tickInterval = 1.0 / tickRate;
        this.database = database;
        this.onClose = onClose;

        this.session = new GameSession(roomId, matchId, players, this::onSessionFinish);

        try {
            this.sock = new DatagramSocket(null);
            this.sock.setReuseAddress(true);
            Net.configureUdpSocket(this.sock);
            try {
                this.sock.setReceiveBufferSize(1 << 20);
            } catch (IOException ignored) {
            }
            this.sock.bind(new InetSocketAddress(host, port));
            this.sock.setSoTimeout(1);
        } catch (IOException e) {
            throw new IllegalStateException("Gagal bind UDP " + host + ":" + port, e);
        }
    }

    // port UDP yang dipakai
    public int boundPort() {
        return sock.getLocalPort();
    }

    // berhentiin server
    public void stop() {
        stop = true;
    }

    // loop utama: terima paket, update game, kirim state
    public void serveForever() {
        log.info("Game server room " + session.getRoomId() + " listen UDP di "
                + host + ":" + boundPort() + " (" + tickRate + " tick/detik)");

        double started = monotonic();
        double nextTick = started;
        boolean abortedSaved = false;

        try {
            while (!stop) {
                drainSocket();

                if (!sessionStarted() && !session.isReady()) {
                    if (monotonic() - started > HANDSHAKE_TIMEOUT) {
                        log.warn("Room " + session.getRoomId() + ": handshake timeout, hentikan server");
                        break;
                    }
                    sleep(10);
                    continue;
                }

                double now = monotonic();
                int ticksThisIteration = 0;
                while (now >= nextTick && ticksThisIteration < MAX_CATCHUP_TICKS) {
                    session.step(tickInterval);
                    nextTick += tickInterval;
                    ticksThisIteration++;
                }

                if (now - nextTick > 0.25) {
                    nextTick = now - tickInterval;
                }

                broadcastState();

                if (GameSession.STATUS_FINISHED.equals(session.getStatus())) {
                    finishAndShutdown();
                    break;
                }
                if (sessionStarted()) {
                    for (int staleId : session.dropStalePlayers(PLAYER_TIMEOUT)) {
                        log.warn("Room " + session.getRoomId() + ": player " + staleId
                                + " tidak mengirim paket > " + PLAYER_TIMEOUT + " detik, dianggap keluar");
                    }
                }
                // sessionStarted(), bukan isReady(): begitu ada pemain keluar isReady() jadi
                // false selamanya, sehingga room tidak pernah berhenti (port & avatar bocor)
                if (sessionStarted() && session.allPlayersGone()) {
                    log.info("Room " + session.getRoomId() + ": semua pemain terputus, hentikan server");
                    if (database != null && !GameSession.STATUS_FINISHED.equals(session.getStatus())) {
                        GameLogger.saveMatchAborted(database, session);
                        abortedSaved = true;
                    }
                    break;
                }

                double sleepFor = nextTick - monotonic();
                if (sleepFor > 0) {
                    sleep((long) Math.ceil(sleepFor * 1000.0));
                }
            }
        } finally {
            sock.close();
            if (onClose != null) {
                try {
                    onClose.accept(this);
                } catch (RuntimeException e) {
                    log.error("Callback on_close gagal untuk room " + session.getRoomId(), e);
                }
            }
            log.info("Game server room " + session.getRoomId() + " berhenti");
        }
    }

    // cek game udah mulai atau belum
    private boolean sessionStarted() {
        return session.getTick() > 0 || GameSession.STATUS_FINISHED.equals(session.getStatus());
    }

    // baca semua paket yang lagi antre
    private void drainSocket() {
        byte[] buffer = new byte[Config.MAX_DATAGRAM_BYTES];
        while (true) {
            DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
            try {
                sock.receive(packet);
            } catch (java.net.SocketTimeoutException e) {
                return;
            } catch (IOException e) {
                return;
            }

            InetSocketAddress addr = new InetSocketAddress(packet.getAddress(), packet.getPort());
            Integer senderId = findSenderId(addr);

            Map<String, Object> message;
            try {
                message = Net.recvDatagram(packet.getData(), packet.getLength());
            } catch (RuntimeException e) {
                log.debug("Datagram rusak dari " + addr + " diabaikan");
                continue;
            }
            handleDatagram(message, addr, senderId);
        }
    }

    // cari pemain dari alamat pengirim
    private Integer findSenderId(InetSocketAddress addr) {
        for (Map.Entry<Integer, InetSocketAddress> entry : session.getAddresses().entrySet()) {
            if (entry.getValue().equals(addr)) {
                return entry.getKey();
            }
        }
        return null;
    }

    // proses satu paket dari client
    private void handleDatagram(Map<String, Object> message, InetSocketAddress addr, Integer senderId) {
        String type = Json.asString(message.get("type"), "");

        if (Protocol.MSG_HELLO.equals(type)) {
            int playerId = Json.asInt(message.get("player_id"), -1);
            if (playerId < 0 || !session.registerAddress(playerId, addr)) {
                log.warn("Room " + session.getRoomId() + ": hello dengan player_id=" + playerId
                        + " dari " + addr + " ditolak");
                sendDatagramSafe(addr, Protocol.errorMessage(
                        Protocol.ERR_INVALID_MESSAGE, "player_id tidak dikenal di room ini"));
                return;
            }
            log.info("Room " + session.getRoomId() + ": player " + playerId + " terhubung dari "
                    + addr.getAddress().getHostAddress() + ":" + addr.getPort());
            sendDatagramSafe(addr, Protocol.makeMessage(Protocol.MSG_WELCOME,
                    "room_id", session.getRoomId(),
                    "player_id", playerId,
                    "match_id", session.getMatchId(),
                    "tick_rate", tickRate));
            return;
        }

        if (Protocol.MSG_INPUT.equals(type)) {
            int fallback = senderId == null ? -1 : senderId;
            int playerId = Json.asInt(message.get("player_id"), fallback);
            InetSocketAddress known = session.getAddresses().get(playerId);
            if (known == null || !known.equals(addr)) {
                return;
            }
            boolean accepted = session.setInput(playerId, message);
            if (!accepted) {
                log.debug("Room " + session.getRoomId() + ": input usang dari player "
                        + playerId + " dibuang (seq=" + message.get("seq") + ")");
            }
            return;
        }

        if (Protocol.MSG_PING.equals(type)) {
            if (senderId != null) {
                session.touch(senderId);
            }
            sendDatagramSafe(addr, Protocol.makeMessage(Protocol.MSG_PONG,
                    "time", message.get("time"),
                    "seq", message.get("seq"),
                    "server_time", Protocol.now()));
            return;
        }

        if (Protocol.MSG_LEAVE_QUEUE.equals(type) || "leave".equals(type)) {
            if (senderId != null) {
                session.dropPlayer(senderId);
            }
        }
    }

    // kirim state game ke semua pemain
    private void broadcastState() {
        Map<String, Object> snapshot = session.snapshot();
        byte[] payload;
        try {
            payload = Net.encodeDatagram(snapshot);
        } catch (IllegalArgumentException e) {
            log.warn("Snapshot terlalu besar: " + e.getMessage());
            return;
        }
        for (InetSocketAddress addr : new ArrayList<>(session.getAddresses().values())) {
            try {
                sock.send(new DatagramPacket(payload, payload.length, addr));
            } catch (IOException ignored) {
            }
        }
    }

    // kirim satu pesan ke semua pemain
    private void broadcast(Map<String, Object> message) {
        byte[] payload;
        try {
            payload = Net.encodeDatagram(message);
        } catch (IllegalArgumentException e) {
            log.warn("Pesan untuk broadcast terlalu besar: " + message.get("type"));
            return;
        }
        for (InetSocketAddress addr : new ArrayList<>(session.getAddresses().values())) {
            try {
                sock.send(new DatagramPacket(payload, payload.length, addr));
            } catch (IOException ignored) {
            }
        }
    }

    // kirim paket, abaikan kalau gagal
    private void sendDatagramSafe(InetSocketAddress addr, Map<String, Object> message) {
        try {
            Net.sendDatagram(sock, addr, message);
        } catch (IOException | IllegalArgumentException e) {
            log.debug("Gagal kirim datagram ke " + addr + ": " + e.getMessage());
        }
    }

    // dipanggil pas game selesai
    private void onSessionFinish(GameSession finished) {
        if (database != null) {
            GameLogger.saveMatchResult(database, finished);
        }
    }

    // simpan hasil lalu matiin server
    private void finishAndShutdown() {
        List<Map<String, Object>> leaderboard = new ArrayList<>();
        List<Map<String, Object>> teamLeaderboard = new ArrayList<>();
        if (database != null) {
            try {
                leaderboard = database.getTopLeaderboard(5);
                teamLeaderboard = database.getTopTeamLeaderboard(5);
            } catch (RuntimeException e) {
                log.error("Gagal membaca leaderboard untuk match_end", e);
            }
        }

        Map<String, Object> message = new LinkedHashMap<>();
        message.put("type", Protocol.MSG_MATCH_END);
        message.put("result", session.finalResult());
        message.put("leaderboard", leaderboard);
        message.put("team_leaderboard", teamLeaderboard);

        // pastikan muat dalam 1 datagram: pangkas leaderboard dulu, hasil match wajib terkirim
        while (!fitsDatagram(message) && (!leaderboard.isEmpty() || !teamLeaderboard.isEmpty())) {
            if (teamLeaderboard.size() >= leaderboard.size()) {
                teamLeaderboard.remove(teamLeaderboard.size() - 1);
            } else {
                leaderboard.remove(leaderboard.size() - 1);
            }
        }
        if (!fitsDatagram(message)) {
            log.warn("Room " + session.getRoomId() + ": hasil match_end masih terlalu besar");
        }

        for (int i = 0; i < 5; i++) {
            broadcast(message);
            sleep(50);
        }
        log.info("Room " + session.getRoomId() + ": match_end dikirim, server dihentikan");
    }

    private static boolean fitsDatagram(Map<String, Object> message) {
        try {
            Net.encodeDatagram(message);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    // waktu monoton dalam detik
    private static double monotonic() {
        return System.nanoTime() / 1_000_000_000.0;
    }

    // tidur sebentar
    private static void sleep(long millis) {
        try {
            Thread.sleep(Math.max(1, millis));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // daftar username pemain
    public List<String> usernames() {
        List<String> names = new ArrayList<>();
        for (PlayerState p : session.getPlayers().values()) {
            names.add(p.username);
        }
        return names;
    }
}
