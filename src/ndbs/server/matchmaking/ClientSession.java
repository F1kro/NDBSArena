package ndbs.server.matchmaking;

import ndbs.shared.Net;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Map;

// satu koneksi client di server matchmaking
public final class ClientSession {
    public final Socket sock;
    public final String host;
    public final int port;

    private final Object sendLock = new Object();

    public volatile Integer playerId;
    public volatile String username;
    public volatile int avatar = 1;
    public volatile boolean inQueue = false;
    public volatile boolean watchAvatars = false;
    public volatile MatchRoom room;
    public volatile boolean closed = false;

    // simpan socket dan alamat client
    public ClientSession(Socket sock, InetSocketAddress addr) {
        this.sock = sock;
        this.host = addr.getAddress().getHostAddress();
        this.port = addr.getPort();
    }

    // alamat client dalam bentuk teks
    public String peer() {
        return host + ":" + port;
    }

    // kirim pesan ke client
    public void send(Map<String, Object> message) throws IOException {
        synchronized (sendLock) {
            if (closed) {
                throw new IOException("session sudah ditutup");
            }
            Net.sendMessage(sock, message);
        }
    }

    // kirim pesan, abaikan kalau gagal
    public boolean sendSafe(Map<String, Object> message) {
        try {
            send(message);
            return true;
        } catch (IOException exc) {
            closed = true;
            return false;
        }
    }

    // tutup koneksi
    public void close() {
        closed = true;
        try {
            sock.shutdownInput();
            sock.shutdownOutput();
        } catch (IOException ignored) {
        }
        try {
            sock.close();
        } catch (IOException ignored) {
        }
    }
}
