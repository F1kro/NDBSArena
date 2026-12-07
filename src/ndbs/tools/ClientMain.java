package ndbs.tools;

import ndbs.client.GameApp;
import ndbs.shared.Config;
import ndbs.shared.Log;

// titik masuk client multiplayer
public final class ClientMain {
    private static final Log log = Log.of("ndbs.main");

    // kelas utilitas, nggak perlu dibikin objeknya
    private ClientMain() {}

    // baca argumen lalu jalanin game
    public static void main(String[] args) {
        ndbs.shared.Net.enableHighResTimer();
        String username = null;
        String host = "127.0.0.1";
        int port = Config.MATCHMAKING_PORT;
        boolean verbose = false;

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                case "--username" -> username = next(args, ++i, arg);
                case "--host" -> host = next(args, ++i, arg);
                case "--port" -> port = parseInt(next(args, ++i, arg), Config.MATCHMAKING_PORT);
                case "--verbose" -> verbose = true;
                case "-h", "--help" -> {
                    printUsage();
                    return;
                }
                default -> {
                    System.err.println("Argumen tidak dikenal: " + arg);
                    printUsage();
                    return;
                }
            }
        }

        if (verbose) {
            System.setProperty("ndbs.debug", "true");
        }

        if (java.awt.GraphicsEnvironment.isHeadless()) {
            System.out.println("Lingkungan headless terdeteksi: GUI tidak bisa ditampilkan.");
            System.out.println("Jalankan client di desktop, atau pakai test headless di ndbs.tools.");
            return;
        }

        try {
            GameApp.runGame(host, port, username);
        } catch (RuntimeException e) {
            log.error("Client berhenti karena error: " + e.getMessage());
        }
    }

    // ambil nilai argumen setelah flag
    private static String next(String[] args, int index, String flag) {
        if (index >= args.length) {
            throw new IllegalArgumentException("Opsi " + flag + " butuh nilai");
        }
        return args[index];
    }

    // ubah teks jadi angka, kalau gagal pakai default
    private static int parseInt(String value, int def) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    // tampilin cara pakai
    private static void printUsage() {
        System.out.println("""
                NDBS Arena - Client Swing (co-op platformer)

                  --username <nama>   username 2-16 karakter (kosong = ketik di dalam game)
                  --host <addr>       alamat matchmaking server (default: 127.0.0.1)
                  --port <num>        port TCP matchmaking (default: 5000)
                  --verbose           log level DEBUG (network)
                """);
    }
}
