package ndbs.shared;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

// kirim dan terima pesan lewat TCP dan UDP
public final class Net {
    private Net() {}

    public static final int LENGTH_SIZE = 4;

    // kirim satu pesan TCP, panjang dulu baru isinya
    public static void sendMessage(Socket sock, Map<String, Object> message) throws IOException {
        byte[] payload = Json.write(message).getBytes(StandardCharsets.UTF_8);
        if (payload.length > Config.MAX_MESSAGE_BYTES) {
            throw new IllegalArgumentException("payload terlalu besar: " + payload.length + " byte");
        }
        ByteBuffer header = ByteBuffer.allocate(LENGTH_SIZE).order(ByteOrder.BIG_ENDIAN);
        header.putInt(payload.length);

        OutputStream out = sock.getOutputStream();
        out.write(header.array());
        out.write(payload);
        out.flush();
    }

    // baca tepat sekian byte
    private static byte[] readExactly(InputStream in, int numBytes) throws IOException {
        byte[] buffer = new byte[numBytes];
        int offset = 0;
        while (offset < numBytes) {
            int read = in.read(buffer, offset, numBytes - offset);
            if (read < 0) {
                return null;
            }
            offset += read;
        }
        return buffer;
    }

    // terima satu pesan TCP
    @SuppressWarnings("unchecked")
    public static Map<String, Object> recvMessage(Socket sock) throws IOException {
        InputStream in = sock.getInputStream();

        byte[] header = readExactly(in, LENGTH_SIZE);
        if (header == null) {
            return null;
        }
        int payloadLength = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN).getInt();
        if (payloadLength < 0 || payloadLength > Config.MAX_MESSAGE_BYTES) {
            throw new IllegalArgumentException("header panjang tidak wajar: " + payloadLength + " byte");
        }

        byte[] payload = readExactly(in, payloadLength);
        if (payload == null) {
            throw new IOException("koneksi terputus saat membaca payload");
        }
        String text = new String(payload, StandardCharsets.UTF_8);
        Object data = Json.parse(text);
        if (!(data instanceof Map)) {
            throw new IllegalArgumentException("payload JSON harus berupa object");
        }
        return (Map<String, Object>) data;
    }

    // atur opsi server socket
    public static void setSocketOptions(ServerSocket sock) {
        try {
            sock.setReuseAddress(true);
        } catch (SocketException ignored) {
        }
    }

    // atur socket UDP
    private static volatile boolean highResTimer = false;

    // Windows: resolusi timer default ~15,6 ms, jadi sleep(1)/timeout 1 ms/Swing Timer 16 ms
    // molor jadi 15-30 ms (game cuma ~30 FPS, input & state telat). Thread yang tidur
    // "selamanya" bikin JVM menyalakan timer 1 ms (timeBeginPeriod) untuk seluruh proses.
    public static synchronized void enableHighResTimer() {
        if (highResTimer) {
            return;
        }
        highResTimer = true;
        Thread keeper = new Thread(() -> {
            try {
                Thread.sleep(Long.MAX_VALUE);
            } catch (InterruptedException ignored) {
            }
        }, "high-res-timer");
        keeper.setDaemon(true);
        keeper.start();
    }

    public static void configureUdpSocket(DatagramSocket sock) {
        try {
            if (sock.getReceiveBufferSize() < 64 * 1024) {
                sock.setReceiveBufferSize(64 * 1024);
            }
        } catch (SocketException ignored) {
        }
    }

    // kirim satu paket UDP
    public static void sendDatagram(DatagramSocket sock, InetSocketAddress addr, Map<String, Object> message)
            throws IOException {
        byte[] payload = Json.write(message).getBytes(StandardCharsets.UTF_8);
        if (payload.length > Config.MAX_DATAGRAM_BYTES) {
            throw new IllegalArgumentException("datagram terlalu besar: " + payload.length + " byte");
        }
        DatagramPacket packet = new DatagramPacket(payload, payload.length, addr);
        sock.send(packet);
    }

    // bungkus byte jadi paket UDP
    public static DatagramPacket datagram(byte[] payload, InetSocketAddress addr) {
        return new DatagramPacket(payload, payload.length, addr);
    }

    // ubah pesan jadi byte, sambil cek batas ukuran
    public static byte[] encodeDatagram(Map<String, Object> message) {
        byte[] payload = Json.write(message).getBytes(StandardCharsets.UTF_8);
        if (payload.length > Config.MAX_DATAGRAM_BYTES) {
            throw new IllegalArgumentException("datagram terlalu besar: " + payload.length + " byte");
        }
        return payload;
    }

    // ubah byte jadi pesan
    @SuppressWarnings("unchecked")
    public static Map<String, Object> recvDatagram(byte[] data, int length) {
        String text = new String(data, 0, length, StandardCharsets.UTF_8);
        Object parsed = Json.parse(text);
        if (!(parsed instanceof Map)) {
            throw new IllegalArgumentException("payload JSON harus berupa object");
        }
        return (Map<String, Object>) parsed;
    }

    // cek port masih kosong
    public static boolean isPortFree(String host, int port, boolean udp) {
        if (udp) {
            try (DatagramSocket probe = new DatagramSocket(null)) {
                probe.setReuseAddress(true);
                probe.bind(new InetSocketAddress(InetAddress.getByName(host), port));
                return true;
            } catch (IOException e) {
                return false;
            }
        }
        try (ServerSocket probe = new ServerSocket()) {
            probe.setReuseAddress(true);
            probe.bind(new InetSocketAddress(InetAddress.getByName(host), port));
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
