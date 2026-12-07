package ndbs.server.matchmaking;

import ndbs.database.Database;
import ndbs.server.game.GameServer;
import ndbs.server.game.GameLogger;
import ndbs.shared.Config;
import ndbs.shared.Json;
import ndbs.shared.Log;
import ndbs.shared.Net;
import ndbs.shared.Protocol;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
import java.util.regex.Pattern;

// server TCP: terima pemain, urus antrian, pasangin jadi match
public final class MatchmakingServer {
    private static final Log log = Log.of("ndbs.matchmaking");

    public static final Pattern USERNAME_RE = Pattern.compile("^[A-Za-z0-9_]{2,16}$");

    public static final int MAX_QUEUE_SIZE = 32;

    private final String host;
    private final int port;
    private final Database db;
    private final String advertiseHost;
    private final RoomAllocator allocator;

    private final Object lock = new Object();
    private final List<ClientSession> queue = new ArrayList<>();
    private final Map<String, ClientSession> activeUsernames = new LinkedHashMap<>();
    private final Map<Integer, ClientSession> avatarClaims = new LinkedHashMap<>();
    private final java.util.Set<ClientSession> connected = ConcurrentHashMap.newKeySet();

    private volatile boolean stop = false;
    private ServerSocket listenSock;
    private volatile boolean ready = false;

    private volatile InetSocketAddress address;
    private final ConcurrentLinkedQueue<Thread> clientThreads = new ConcurrentLinkedQueue<>();

    // aturan lobi: minimal pemain buat mulai, dan lama nunggu pemain tambahan
    private volatile int lobbyMin = Config.LOBBY_MIN_PLAYERS;
    private volatile double lobbyFillSeconds = Config.LOBBY_FILL_SECONDS;
    private long lobbyDeadlineNanos = 0L;

    // ubah aturan lobi. fillSeconds < 0 = tanpa timer (mulai via start_match atau saat penuh),

    // siapin server
    public MatchmakingServer(String host, int port, Database database,
                             String advertiseHost, Consumer<MatchRoom> gameLauncher) {
        this.host = host;
        this.port = port;
        this.db = database;
        this.advertiseHost = advertiseHost;

        this.allocator = new RoomAllocator(
                database,
                new PortPool(),
                advertiseHost,
                gameLauncher);

        this.address = new InetSocketAddress(host, port);
    }

    // terima koneksi client terus
    public void serveForever() {
        ServerSocket sock;
        try {
            sock = new ServerSocket();
            Net.setSocketOptions(sock);
            sock.bind(new InetSocketAddress(host, port));
            sock.setSoTimeout(500);
        } catch (IOException e) {
            throw new IllegalStateException("Gagal bind TCP " + host + ":" + port, e);
        }

        this.listenSock = sock;
        InetAddress boundAddress = sock.getInetAddress();
        this.address = new InetSocketAddress(
                boundAddress == null ? InetAddress.getLoopbackAddress() : boundAddress,
                sock.getLocalPort());
        this.ready = true;
        log.info("Matchmaking TCP listening di " + address.getAddress().getHostAddress()
                + ":" + address.getPort());
        log.info("Advertise host untuk game server: " + advertiseHost);
        log.info("Lobi: " + lobbyMin + "-" + Config.MAX_PARTY_SIZE + " pemain; mulai saat ada yang "
                + "tekan START (min " + lobbyMin + ") atau otomatis saat penuh "
                + Config.MAX_PARTY_SIZE
                + (lobbyFillSeconds >= 0.0 ? " / timer " + lobbyFillSeconds + " detik" : ""));

        Thread lobbyThread = new Thread(this::lobbyLoop, "lobby-ticker");
        lobbyThread.setDaemon(true);
        lobbyThread.start();

        try {
            while (!stop) {
                Socket clientSock;
                try {
                    clientSock = sock.accept();
                } catch (SocketTimeoutException e) {
                    continue;
                } catch (IOException e) {
                    if (stop) {
                        break;
                    }
                    throw new RuntimeException(e);
                }

                try {
                    clientSock.setTcpNoDelay(true);
                } catch (IOException ignored) {
                }

                InetSocketAddress remote = (InetSocketAddress) clientSock.getRemoteSocketAddress();
                ClientSession session = new ClientSession(clientSock, remote);
                Thread thread = new Thread(() -> handleClient(session),
                        "client-" + session.peer());
                thread.setDaemon(true);
                thread.start();
                clientThreads.add(thread);
            }
        } finally {
            try {
                sock.close();
            } catch (IOException ignored) {
            }
            log.info("Listener matchmaking ditutup");
        }
    }

    // cek lobi tiap 250 ms: mulai match kalau waktunya, lalu kabarin status antrian
    private void lobbyLoop() {
        long lastStatus = 0L;
        while (!stop) {
            try {
                pairWaitingPlayers();
                long now = System.nanoTime();
                if (now - lastStatus >= 1_000_000_000L) {
                    lastStatus = now;
                    broadcastQueueStatus();
                }
                Thread.sleep(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                log.error("Error di lobby ticker", e);
            }
        }
    }

    // kirim status lobi (jumlah antri, minimal, maksimal, sisa waktu) ke semua yang antri
    private void broadcastQueueStatus() {
        List<ClientSession> waiting;
        int size;
        double startsIn;
        synchronized (lock) {
            waiting = new ArrayList<>(queue);
            size = queue.size();
            startsIn = -1.0;
            if (size >= lobbyMin && lobbyDeadlineNanos != 0L && size < Config.MAX_PARTY_SIZE) {
                startsIn = Math.max(0.0, (lobbyDeadlineNanos - System.nanoTime()) / 1e9);
            }
        }
        if (waiting.isEmpty()) {
            return;
        }
        Map<String, Object> message = Protocol.makeMessage(
                Protocol.MSG_QUEUE_STATUS,
                "queue_size", size,
                "min_players", lobbyMin,
                "max_players", Config.MAX_PARTY_SIZE,
                "starts_in", startsIn,
                "can_start", size >= lobbyMin);
        for (ClientSession s : waiting) {
            if (!s.closed) {
                s.sendSafe(message);
            }
        }
    }

    // lepas room dan wajah yang dipakai setelah match selesai
    public void releaseRoom(MatchRoom room) {
        releaseRoomClaims(room);
        allocator.releaseRoom(room);
    }

    // lepas klaim wajah milik satu sesi
    private boolean releaseClaimsLocked(ClientSession session) {
        return avatarClaims.values().removeIf(owner -> owner == session);
    }

    // lepas klaim wajah semua anggota room
    private void releaseRoomClaims(MatchRoom room) {
        boolean changed = false;
        synchronized (lock) {
            for (ClientSession member : room.party) {
                changed |= releaseClaimsLocked(member);
            }
        }
        if (changed) {
            broadcastAvatars();
        }
    }

    // pesan daftar wajah yang lagi dipakai
    private Map<String, Object> avatarsMessage() {
        List<Integer> taken;
        synchronized (lock) {
            taken = new ArrayList<>(new TreeSet<>(avatarClaims.keySet()));
        }
        return Protocol.makeMessage(Protocol.MSG_AVATARS, "taken", taken);
    }

    // kirim daftar wajah terpakai ke client yang berlangganan
    private void broadcastAvatars() {
        Map<String, Object> message = avatarsMessage();
        for (ClientSession s : connected) {
            if (s.watchAvatars && !s.closed) {
                s.sendSafe(message);
            }
        }
    }

    // matiin server dan putus semua client
    public void shutdown() {
        stop = true;

        ServerSocket sock = listenSock;
        if (sock != null) {
            try {
                sock.close();
            } catch (IOException ignored) {
            }
        }

        List<ClientSession> sessions;
        synchronized (lock) {
            sessions = new ArrayList<>(queue);
            for (ClientSession s : activeUsernames.values()) {
                if (!sessions.contains(s)) {
                    sessions.add(s);
                }
            }
            queue.clear();
            activeUsernames.clear();
        }

        for (ClientSession session : sessions) {
            session.close();
        }
    }

    // alamat server
    public InetSocketAddress address() {
        return address;
    }

    // urus satu client dari konek sampai putus
    private void handleClient(ClientSession session) {
        log.info("Client terhubung: " + session.peer());
        try {
            session.send(Protocol.makeMessage(
                    Protocol.MSG_WELCOME,
                    "protocol_version", Config.PROTOCOL_VERSION,
                    "tick_rate", Config.TICK_RATE,
                    "game_title", "NDBS Arena",
                    "max_message_bytes", Config.MAX_MESSAGE_BYTES));
            connected.add(session);

            while (!stop) {
                Map<String, Object> message = Net.recvMessage(session.sock);
                if (message == null) {
                    break;
                }
                dispatch(session, message);
            }
        } catch (IOException e) {
            log.info("Koneksi " + session.peer() + " terputus: " + e);
        } catch (IllegalArgumentException e) {
            log.warn("Pesan tidak valid dari " + session.peer() + ": " + e);
            session.sendSafe(Protocol.errorMessage(Protocol.ERR_INVALID_MESSAGE, String.valueOf(e)));
        } catch (RuntimeException e) {
            log.error("Error tak terduga pada client " + session.peer(), e);
        } finally {
            connected.remove(session);
            dropSession(session);
            session.close();
            log.info("Client " + session.peer() + " keluar");
        }
    }

    // arahin pesan ke fungsi yang sesuai
    private void dispatch(ClientSession session, Map<String, Object> message) {
        String messageType = Json.asString(message.get("type"), null);

        if (Protocol.MSG_JOIN_QUEUE.equals(messageType)) {
            handleJoinQueue(session, message);
        } else if (Protocol.MSG_START_MATCH.equals(messageType)) {
            handleStartMatch(session);
        } else if (Protocol.MSG_LEAVE_QUEUE.equals(messageType)) {
            handleLeaveQueue(session);
        } else if (Protocol.MSG_WATCH_AVATARS.equals(messageType)) {
            session.watchAvatars = true;
            session.sendSafe(avatarsMessage());
        } else if (Protocol.MSG_GET_LEADERBOARD.equals(messageType)) {
            handleGetLeaderboard(session, message);
        } else if (Protocol.MSG_PING.equals(messageType)) {
            session.sendSafe(Protocol.makeMessage(
                    Protocol.MSG_PONG,
                    "time", message.get("time"),
                    "server_time", Protocol.now()));
        } else {
            session.sendSafe(Protocol.errorMessage(
                    Protocol.ERR_INVALID_MESSAGE,
                    "tipe pesan tidak dikenal: " + messageType));
        }
    }

    // proses pemain masuk antrian, cek username dan wajah
    private void handleJoinQueue(ClientSession session, Map<String, Object> message) {
        Object rawUsername = message.get("username");
        String username = rawUsername instanceof String ? (String) rawUsername : null;
        if (username == null || !USERNAME_RE.matcher(username).matches()) {
            session.sendSafe(Protocol.errorMessage(
                    Protocol.ERR_INVALID_USERNAME,
                    "username harus 2-16 karakter, hanya huruf/angka/underscore"));
            return;
        }

        int avatar = Json.asInt(message.get("avatar"), 0);
        boolean claimsAvatar = avatar >= 1 && avatar <= Config.AVATAR_COUNT;
        if (!claimsAvatar) {
            avatar = 1;
        }
        Map<String, Object> player;
        synchronized (lock) {
            if (session.inQueue) {
                session.sendSafe(Protocol.errorMessage(
                        Protocol.ERR_ALREADY_IN_QUEUE, "kamu sudah berada di antrian"));
                return;
            }

            ClientSession holder = activeUsernames.get(username);
            if (holder != null && holder != session) {
                session.sendSafe(Protocol.errorMessage(
                        Protocol.ERR_USERNAME_IN_USE,
                        "username '" + username + "' sedang dipakai"));
                return;
            }

            if (session.username != null && !session.username.equals(username)) {
                session.sendSafe(Protocol.errorMessage(
                        Protocol.ERR_INVALID_USERNAME,
                        "sesi ini sudah terdaftar sebagai '" + session.username + "'"));
                return;
            }

            if (claimsAvatar) {
                ClientSession owner = avatarClaims.get(avatar);
                if (owner != null && owner != session) {
                    session.sendSafe(Protocol.errorMessage(
                            Protocol.ERR_AVATAR_TAKEN,
                            "wajah " + avatar + " sudah dipakai pemain lain, pilih yang lain"));
                    return;
                }
            }

            if (queue.size() >= MAX_QUEUE_SIZE) {
                session.sendSafe(Protocol.errorMessage(
                        Protocol.ERR_SERVER_FULL, "antrian penuh, coba lagi nanti"));
                return;
            }

            try {
                player = db.getOrCreatePlayer(username);
            } catch (RuntimeException e) {
                log.error("Gagal get_or_create_player(" + username + ")", e);
                session.sendSafe(Protocol.errorMessage(Protocol.ERR_INTERNAL, "kesalahan database"));
                return;
            }

            session.playerId = Json.asInt(player.get("id"), 0);
            session.username = username;
            session.avatar = avatar;
            session.inQueue = true;
            queue.add(session);
            activeUsernames.put(username, session);
            if (claimsAvatar) {
                releaseClaimsLocked(session);
                avatarClaims.put(avatar, session);
            }
        }
        if (claimsAvatar) {
            broadcastAvatars();
        }

        int position = queueSize();
        int queueSize = queueSize();

        log.info(username + " masuk antrian (posisi " + position + ", ukuran antrian " + queueSize + ")");
        session.sendSafe(Protocol.makeMessage(
                Protocol.MSG_QUEUE_JOINED,
                "player_id", session.playerId,
                "username", username,
                "avatar", session.avatar,
                "position", position,
                "queue_size", queueSize,
                "min_players", lobbyMin,
                "max_players", Config.MAX_PARTY_SIZE));

        pairWaitingPlayers();
        broadcastQueueStatus();
    }

    // proses pemain keluar antrian
    private void handleLeaveQueue(ClientSession session) {
        synchronized (lock) {
            if (!session.inQueue) {
                session.sendSafe(Protocol.errorMessage(
                        Protocol.ERR_NOT_IN_QUEUE, "kamu tidak sedang berada di antrian"));
                return;
            }
            removeFromQueueLocked(session);
            releaseClaimsLocked(session);
        }
        broadcastAvatars();

        log.info(session.username + " keluar dari antrian");
        session.sendSafe(Protocol.makeMessage(Protocol.MSG_QUEUE_LEFT));
    }

    // kirim leaderboard
    private void handleGetLeaderboard(ClientSession session, Map<String, Object> message) {
        int limit;
        Object rawLimit = message.get("limit");
        Integer parsed = (rawLimit instanceof Number) ? ((Number) rawLimit).intValue() : tryInt(rawLimit);
        limit = parsed == null ? 5 : parsed;
        limit = Math.max(1, Math.min(limit, 50));

        List<Map<String, Object>> entries;
        try {
            entries = db.getTopLeaderboard(limit);
        } catch (RuntimeException e) {
            log.error("Gagal membaca leaderboard", e);
            session.sendSafe(Protocol.errorMessage(Protocol.ERR_INTERNAL, "kesalahan database"));
            return;
        }

        session.sendSafe(Protocol.makeMessage(
                Protocol.MSG_LEADERBOARD, "entries", entries, "limit", limit));
    }

    // cari pemain yang bisa dipasangin jadi match
    private void pairWaitingPlayers() {
        while (pairOnce()) {
            // lanjut selama masih ada grup yang siap (antrian panjang -> beberapa room)
        }
    }

    // bikin satu room dari antrian kalau lobi sudah siap; true kalau room berhasil dibuat
    private boolean pairOnce() {
        List<ClientSession> party;
        int stillQueued;
        synchronized (lock) {
            party = takePartyLocked();
            if (party == null) {
                return false;
            }
            stillQueued = queue.size();
        }
        return launchParty(party, stillQueued);
    }

    // pemain di lobi minta match dimulai sekarang (tanpa nunggu lobi penuh)
    private void handleStartMatch(ClientSession session) {
        List<ClientSession> party;
        int stillQueued;
        synchronized (lock) {
            if (!session.inQueue) {
                session.sendSafe(Protocol.errorMessage(
                        Protocol.ERR_NOT_IN_QUEUE, "kamu tidak sedang berada di lobi"));
                return;
            }
            if (queue.size() < lobbyMin) {
                session.sendSafe(Protocol.errorMessage(
                        Protocol.ERR_NOT_ENOUGH_PLAYERS,
                        "butuh minimal " + lobbyMin + " pemain di lobi untuk mulai"));
                return;
            }
            // yang minta mulai + pemain lain urut antrian, maksimal MAX_PARTY_SIZE
            party = new ArrayList<>(Config.MAX_PARTY_SIZE);
            party.add(session);
            for (ClientSession other : queue) {
                if (party.size() >= Config.MAX_PARTY_SIZE) {
                    break;
                }
                if (other != session) {
                    party.add(other);
                }
            }
            queue.removeAll(party);
            for (ClientSession sess : party) {
                sess.inQueue = false;
            }
            lobbyDeadlineNanos = 0L;
            stillQueued = queue.size();
        }
        log.info(session.username + " memulai match sekarang dengan " + party.size() + " pemain");
        launchParty(party, stillQueued);
        broadcastQueueStatus();
    }

    // bikin room buat party lalu kabarin semua anggotanya; true kalau berhasil
    private boolean launchParty(List<ClientSession> party, int stillQueued) {
        MatchRoom room = allocator.createRoom(party);
        if (room == null) {
            synchronized (lock) {
                for (int i = party.size() - 1; i >= 0; i--) {
                    ClientSession sess = party.get(i);
                    queue.add(0, sess);
                    sess.inQueue = true;
                }
            }
            for (ClientSession sess : party) {
                sess.sendSafe(Protocol.errorMessage(
                        Protocol.ERR_ROOM_UNAVAILABLE,
                        "server gagal menyiapkan room, kamu dikembalikan ke antrian"));
            }
            return false;
        }

        for (ClientSession sess : party) {
            sess.room = room;
        }

        if (allocator.hasLauncher()) {
            room.started = true;
        }

        StringBuilder names = new StringBuilder();
        for (ClientSession sess : party) {
            if (names.length() > 0) {
                names.append(" + ");
            }
            names.append(sess.username);
        }
        log.info("Pairing berhasil: " + names + " (party " + party.size()
                + ") -> room " + room.roomId + " (sisa antrian " + stillQueued + ")");

        for (int i = 0; i < party.size(); i++) {
            sendMatchFound(room, party.get(i), i + 1);
        }

        allocator.launchGameServer(room);
        return true;
    }

    // ambil grup dari antrian secara otomatis: langsung kalau lobi penuh (MAX).
    // Kalau belum penuh, match baru mulai saat ada yang minta start_match,
    // kecuali timer lobi diaktifkan (lobbyFillSeconds >= 0)
    private List<ClientSession> takePartyLocked() {
        int waiting = queue.size();
        if (waiting < lobbyMin) {
            lobbyDeadlineNanos = 0L;
            return null;
        }

        if (waiting < Config.MAX_PARTY_SIZE) {
            if (lobbyFillSeconds < 0.0) {
                return null;
            }
            long now = System.nanoTime();
            if (lobbyDeadlineNanos == 0L) {
                lobbyDeadlineNanos = now + (long) (lobbyFillSeconds * 1e9);
                log.info("Lobi terisi " + waiting + "/" + Config.MAX_PARTY_SIZE
                        + ", menunggu pemain tambahan " + lobbyFillSeconds + " detik");
            }
            if (now < lobbyDeadlineNanos) {
                return null;
            }
        }

        int take = Math.min(waiting, Config.MAX_PARTY_SIZE);
        List<ClientSession> picked = new ArrayList<>(queue.subList(0, take));
        queue.subList(0, take).clear();
        for (ClientSession sess : picked) {
            sess.inQueue = false;
        }
        lobbyDeadlineNanos = 0L;
        return picked;
    }

    // kasih tau pemain kalau match udah ketemu
    private void sendMatchFound(MatchRoom room, ClientSession session, int slot) {
        List<Map<String, Object>> players = room.playerSpecs();

        Map<String, Object> gameServer = new LinkedHashMap<>();
        gameServer.put("host", room.host);
        gameServer.put("port", room.port);

        session.sendSafe(Protocol.makeMessage(
                Protocol.MSG_MATCH_FOUND,
                "room_id", room.roomId,
                "match_id", room.matchId,
                "player_id", session.playerId,
                "slot", slot,
                "players", players,
                "party_size", room.size(),
                "stages_total", Config.STAGE_COUNT,
                "game_server", gameServer,
                "tick_rate", Config.TICK_RATE,
                "protocol_version", Config.PROTOCOL_VERSION));
    }

    // keluarin pemain dari antrian
    private void removeFromQueueLocked(ClientSession session) {
        queue.remove(session);
        session.inQueue = false;
    }

    // bersihin sesi yang putus
    private void dropSession(ClientSession session) {
        MatchRoom roomToAbort = null;
        boolean claimsChanged = false;

        synchronized (lock) {
            if (session.inQueue) {
                removeFromQueueLocked(session);
            }

            MatchRoom currentRoom = session.room;
            if (currentRoom == null || !currentRoom.started) {
                claimsChanged = releaseClaimsLocked(session);
            }

            if (session.username != null && activeUsernames.get(session.username) == session) {
                activeUsernames.remove(session.username);
            }

            MatchRoom room = session.room;
            if (room != null && !room.started) {
                session.room = null;
                for (ClientSession other : room.others(session)) {
                    if (other.room == room) {
                        other.room = null;
                    }
                }
                roomToAbort = room;
            }
        }

        if (roomToAbort != null) {
            abortRoom(roomToAbort, session);
        }
        if (claimsChanged) {
            broadcastAvatars();
        }
    }

    // batalin room kalau ada yang keluar sebelum mulai
    private void abortRoom(MatchRoom room, ClientSession leaver) {
        for (ClientSession partner : room.others(leaver)) {
            if (!partner.closed) {
                partner.sendSafe(Protocol.errorMessage(
                        Protocol.ERR_OPPONENT_DISCONNECTED,
                        "anggota tim (" + leaver.username
                                + ") terputus sebelum pertandingan dimulai"));
            }
        }

        try {
            if (room.matchId > 0) {
                List<Map<String, Object>> stats = new ArrayList<>();
                for (ClientSession sess : room.party) {
                    if (sess.playerId == null) {
                        continue;
                    }
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("player_id", sess.playerId);
                    row.put("slot", room.slotOf(sess));
                    row.put("avatar", sess.avatar);
                    row.put("score", 0);
                    row.put("stars", 0);
                    row.put("deaths", 0);
                    stats.add(row);
                }
                db.recordMatchResult(room.matchId, null, "fail", stats, 0, 1, 0);
            }
        } catch (RuntimeException e) {
            log.error("Gagal menandai match " + room.matchId + " sebagai fail", e);
        }

        releaseRoomClaims(room);
        allocator.releaseRoom(room);
    }

    // jumlah yang lagi antri
    public int queueSize() {
        synchronized (lock) {
            return queue.size();
        }
    }

    // ubah ke angka kalau bisa, kalau nggak null
    private static Integer tryInt(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return (int) Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // bikin launcher yang jalanin game server tiap room
    public static Consumer<MatchRoom> defaultLauncher(Database database, RoomReleaser releaser) {
        return room -> {
            GameServer server = new GameServer(
                    room.roomId,
                    room.matchId,
                    room.playerSpecs(),
                    room.port,
                    "0.0.0.0",
                    database,
                    finished -> {
                        GameLogger.saveMatchResult(database, finished.session);
                        releaser.release(room);
                    });
            room.server = server;
            server.serveForever();
        };
    }

    // penanda fungsi buat ngelepas room
    @FunctionalInterface
    public interface RoomReleaser {
        void release(MatchRoom room);
    }
}
