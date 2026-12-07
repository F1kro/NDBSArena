package ndbs.client;

import ndbs.shared.Config;
import ndbs.shared.Json;
import ndbs.shared.Log;
import ndbs.shared.Net;
import ndbs.shared.Protocol;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;

// koneksi client ke server, TCP buat matchmaking dan UDP buat game
public final class NetClient {
    private NetClient() {}

    private static final Log log = Log.of("ndbs.client.net");

    public static final String DISCONNECTED = "__disconnected__";

    // koneksi TCP ke server matchmaking
    public static final class Matchmaking {
        public final String host;
        public final int port;
        public final String username;

        public volatile Socket sock;
        public volatile boolean connected = false;
        public volatile String error;

        private final ConcurrentLinkedQueue<Map<String, Object>> messages = new ConcurrentLinkedQueue<>();
        private Thread reader;
        private final AtomicBoolean stop = new AtomicBoolean(false);
        private final Object sendLock = new Object();

        // simpan alamat server dan username
        public Matchmaking(String host, int port, String username) {
            this.host = host;
            this.port = port;
            this.username = username;
        }

        // buka koneksi TCP dan mulai thread pembaca pesan
        public boolean connect(double timeoutSeconds) {
            try {
                Socket s = new Socket();
                s.connect(new InetSocketAddress(host, port), (int) (timeoutSeconds * 1000));
                s.setTcpNoDelay(true);
                s.setSoTimeout(0);
                this.sock = s;
            } catch (IOException e) {
                this.error = "Gagal terhubung ke " + host + ":" + port + " (" + e.getMessage() + ")";
                return false;
            }

            connected = true;
            reader = new Thread(this::readLoop, "mm-reader");
            reader.setDaemon(true);
            reader.start();
            return true;
        }

        // baca pesan dari server terus, simpan ke antrean
        private void readLoop() {
            try {
                while (!stop.get()) {
                    Map<String, Object> message = Net.recvMessage(sock);
                    if (message == null) {
                        break;
                    }
                    messages.add(message);
                }
            } catch (IOException | IllegalArgumentException e) {
                if (!stop.get()) {
                    error = "Koneksi matchmaking terputus (" + e.getMessage() + ")";
                }
            } finally {
                connected = false;
                Map<String, Object> sentinel = new LinkedHashMap<>();
                sentinel.put("type", DISCONNECTED);
                messages.add(sentinel);
            }
        }

        // kirim satu pesan ke server
        public boolean send(Map<String, Object> message) {
            synchronized (sendLock) {
                Socket s = sock;
                if (s == null || !connected) {
                    return false;
                }
                try {
                    Net.sendMessage(s, message);
                    return true;
                } catch (IOException e) {
                    connected = false;
                    return false;
                }
            }
        }

        // masuk antrian lobi dengan wajah pilihan; server yang menentukan kapan match mulai
        public boolean joinQueue(int avatar) {
            int safeAvatar = Math.max(1, Math.min(avatar, Config.AVATAR_COUNT));
            return send(Protocol.makeMessage(Protocol.MSG_JOIN_QUEUE,
                    "username", username,
                    "avatar", safeAvatar));
        }

        // minta server mulai match sekarang dengan pemain yang ada di lobi
        public boolean startMatch() {
            return send(Protocol.makeMessage(Protocol.MSG_START_MATCH));
        }

        // minta data leaderboard ke server
        public boolean requestLeaderboard(int limit) {
            return send(Protocol.makeMessage(Protocol.MSG_GET_LEADERBOARD, "limit", limit));
        }

        // ambil semua pesan yang udah masuk tanpa nunggu
        public List<Map<String, Object>> poll() {
            List<Map<String, Object>> drained = new ArrayList<>();
            Map<String, Object> item;
            while ((item = messages.poll()) != null) {
                drained.add(item);
            }
            return drained;
        }

        // tutup koneksi
        public void close() {
            stop.set(true);
            Socket s = sock;
            if (s != null) {
                try {
                    s.shutdownInput();
                    s.shutdownOutput();
                } catch (IOException ignored) {
                }
                try {
                    s.close();
                } catch (IOException ignored) {
                }
            }
            connected = false;
        }
    }

    // koneksi UDP ke server game buat satu room
    public static final class Game {
        public static final double HELLO_RETRY_SECONDS = 2.0;

        public final InetSocketAddress serverAddr;
        public final int playerId;
        public final String roomId;

        public volatile Map<String, Object> latestState;
        public volatile Map<String, Object> matchEnd;
        public volatile double lastStateTime = 0.0;

        public volatile boolean welcomeReceived = false;
        public volatile double rttMs = -1.0;

        private final DatagramSocket sock;
        private int seq = 0;
        private double helloDeadline = 0.0;
        private int lastTick = -1;
        private int pingSeq = 0;
        private double lastPingAt = 0.0;
        private double lastPollAt = 0.0;

        // bikin socket UDP dan simpan alamat server
        public Game(String host, int port, int playerId, String roomId) {
            this.serverAddr = new InetSocketAddress(host, port);
            this.playerId = playerId;
            this.roomId = roomId;
            try {
                this.sock = new DatagramSocket();
                Net.configureUdpSocket(this.sock);
                this.sock.setSoTimeout(0);
            } catch (SocketException e) {
                throw new IllegalStateException("Gagal membuat socket UDP client", e);
            }
            // terima paket di thread sendiri: thread UI tidak pernah menunggu jaringan
            Thread receiver = new Thread(this::receiveLoop, "udp-receiver");
            receiver.setDaemon(true);
            receiver.start();
        }

        // kirim salam pertama ke server game
        public void sendHello() {
            try {
                Net.sendDatagram(sock, serverAddr, Protocol.makeMessage(
                        Protocol.MSG_HELLO, "room_id", roomId, "player_id", playerId));
                helloDeadline = monotonic() + HELLO_RETRY_SECONDS;
            } catch (IOException e) {
                log.warn("Gagal kirim hello: " + e.getMessage());
            }
        }

        // kirim ping buat ngukur RTT
        public void sendPing() {
            pingSeq++;
            try {
                Net.sendDatagram(sock, serverAddr, Protocol.makeMessage(
                        Protocol.MSG_PING, "time", Protocol.now(), "seq", pingSeq));
                lastPingAt = monotonic();
            } catch (IOException e) {
                log.debug("Gagal kirim ping: " + e.getMessage());
            }
        }

        // kirim tombol yang lagi ditekan
        public void sendInput(boolean left, boolean right, boolean jump) {
            seq++;
            try {
                Net.sendDatagram(sock, serverAddr, Protocol.makeMessage(
                        Protocol.MSG_INPUT, "player_id", playerId, "seq", seq,
                        "left", left, "right", right, "jump", jump));
            } catch (IOException | IllegalArgumentException e) {
                log.warn("Gagal kirim input: " + e.getMessage());
            }
        }

        // kasih tau server kalau kita keluar
        public void sendLeave() {
            try {
                Net.sendDatagram(sock, serverAddr,
                        Protocol.makeMessage("leave", "player_id", playerId));
            } catch (Exception ignored) {
            }
        }

        // dipanggil tiap frame: kirim ulang hello / ping kalau perlu (paket masuk diurus receiveLoop)
        public void poll() {
            if (!welcomeReceived && helloDeadline > 0.0 && monotonic() >= helloDeadline) {
                sendHello();
            }
            double now = monotonic();
            if (now - lastPingAt >= 1.0) {
                sendPing();
            }
            lastPollAt = now;
        }

        // thread penerima: blok di receive() sampai ada paket, lalu proses (state, welcome, hasil)
        private void receiveLoop() {
            byte[] buffer = new byte[Config.MAX_DATAGRAM_BYTES];
            while (!sock.isClosed()) {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                try {
                    sock.receive(packet);
                } catch (IOException e) {
                    if (sock.isClosed()) {
                        return;
                    }
                    continue;
                }

                Map<String, Object> message;
                try {
                    message = Net.recvDatagram(packet.getData(), packet.getLength());
                } catch (RuntimeException e) {
                    continue;
                }

                String mtype = Json.asString(message.get("type"), null);
                if (Protocol.MSG_WELCOME.equals(mtype)) {
                    welcomeReceived = true;
                } else if (Protocol.MSG_PONG.equals(mtype)) {
                    double sentAt = Json.asDouble(message.get("time"), 0.0);
                    if (sentAt > 0.0) {
                        rttMs = (Protocol.now() - sentAt) * 1000.0;
                    }
                } else if (Protocol.MSG_STATE.equals(mtype)) {
                    int tick = Json.asInt(message.get("tick"), -1);
                    if (tick >= 0 && lastTick >= 0 && tick <= lastTick) {
                        continue;
                    }
                    if (tick >= 0) {
                        lastTick = tick;
                    }
                    latestState = message;
                    lastStateTime = monotonic();
                } else if (Protocol.MSG_MATCH_END.equals(mtype)) {
                    matchEnd = message;
                }
            }
        }

        // tutup socket UDP
        public void close() {
            sock.close();
        }
    }

    // waktu monoton dalam detik, buat ngukur selang
    private static double monotonic() {
        return System.nanoTime() / 1_000_000_000.0;
    }
}
