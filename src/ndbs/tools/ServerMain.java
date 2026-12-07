package ndbs.tools;

import ndbs.database.Database;
import ndbs.server.matchmaking.MatchRoom;
import ndbs.server.matchmaking.MatchmakingServer;
import ndbs.shared.Config;
import ndbs.shared.Log;

import java.util.function.Consumer;

// titik masuk server matchmaking
public final class ServerMain {
    private static final Log log = Log.of("ndbs.main");

    // kelas utilitas, nggak perlu dibikin objeknya
    private ServerMain() {}

    // baca argumen lalu jalanin server
    public static void main(String[] args) {
        ndbs.shared.Net.enableHighResTimer();
        String host = Config.MATCHMAKING_HOST;
        int port = Config.MATCHMAKING_PORT;
        String advertiseHost = null;
        String dbPath = Config.DB_PATH;
        boolean noGameServer = false;
        boolean verbose = false;

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                case "--host" -> host = next(args, ++i, arg);
                case "--port" -> port = parseInt(next(args, ++i, arg), Config.MATCHMAKING_PORT);
                case "--advertise-host" -> advertiseHost = next(args, ++i, arg);
                case "--db-path" -> dbPath = next(args, ++i, arg);
                case "--no-game-server" -> noGameServer = true;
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

        Database database = new Database(dbPath);
        log.info("Database siap: " + database.getDbPath());

        final MatchmakingServer[] holder = new MatchmakingServer[1];
        Consumer<MatchRoom> gameLauncher = null;
        if (!noGameServer) {
            gameLauncher = MatchmakingServer.defaultLauncher(database,
                    room -> {
                        MatchmakingServer srv = holder[0];
                        if (srv != null) {
                            srv.releaseRoom(room);
                        }
                    });
            log.info("Game server UDP: AKTIF (dijalankan otomatis per room)");
        } else {
            log.info("Game server UDP: NONAKTIF (--no-game-server)");
        }

        MatchmakingServer server = new MatchmakingServer(host, port, database, advertiseHost, gameLauncher);
        holder[0] = server;

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.info("Dihentikan oleh pengguna (Ctrl+C)");
            server.shutdown();
            database.close();
            log.info("Server berhenti");
        }, "shutdown-hook"));

        try {
            server.serveForever();
        } catch (RuntimeException e) {
            log.error("Server berhenti karena error: " + e.getMessage());
            server.shutdown();
            database.close();
            return;
        }

        server.shutdown();
        database.close();
        log.info("Server berhenti");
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
                NDBS Arena - Matchmaking Server (TCP)

                  --host <addr>           alamat bind TCP (default: 0.0.0.0)
                  --port <num>            port TCP matchmaking (default: 5000, 0 = otomatis)
                  --advertise-host <ip>   IP yang dikirim ke client untuk konek UDP
                  --db-path <file>        lokasi file SQLite
                  --no-game-server        jangan jalankan game server UDP otomatis
                  --verbose               log level DEBUG
                """);
    }
}
