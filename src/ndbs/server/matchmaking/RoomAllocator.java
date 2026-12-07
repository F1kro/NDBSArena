package ndbs.server.matchmaking;

import ndbs.database.Database;
import ndbs.shared.Log;
import ndbs.shared.Protocol;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Consumer;

// pembuat room sekaligus pengatur port-nya
public final class RoomAllocator {
    private static final Log log = Log.of("ndbs.matchmaking");

    private final Database db;
    private final PortPool ports;
    private final String advertiseHost;
    private final Consumer<MatchRoom> gameLauncher;

    private final Map<String, MatchRoom> rooms = new LinkedHashMap<>();
    private final Object lock = new Object();
    private final Random random = new Random();

    // simpan database, port pool, dan alamat server
    public RoomAllocator(Database database, PortPool portPool, String advertiseHost,
                         Consumer<MatchRoom> gameLauncher) {
        this.db = database;
        this.ports = portPool;
        this.advertiseHost = advertiseHost;
        this.gameLauncher = gameLauncher;
    }

    // cek launcher game server udah diatur
    public boolean hasLauncher() {
        return gameLauncher != null;
    }

    // bikin room baru buat satu party
    public MatchRoom createRoom(List<ClientSession> party) {
        if (party == null || party.size() < 2) {
            log.error("Party butuh minimal 2 pemain");
            return null;
        }

        Integer port = ports.acquire();
        if (port == null) {
            log.error("Pool port UDP habis (" + ports.start + "-" + ports.end + ")");
            return null;
        }

        for (ClientSession session : party) {
            if (session.playerId == null) {
                log.error("Sesi tanpa player_id tidak bisa dipasangkan");
                ports.release(port);
                return null;
            }
        }

        List<Integer> playerIds = new ArrayList<>(party.size());
        for (ClientSession session : party) {
            playerIds.add(session.playerId);
        }

        int matchId;
        try {
            matchId = db.createMatch(playerIds);
        } catch (Exception e) {
            log.error("Gagal membuat record match di database", e);
            ports.release(port);
            return null;
        }

        MatchRoom room = new MatchRoom(
                "R-" + String.format("%06X", random.nextInt(0xFFFFFF)),
                advertiseHost,
                port,
                matchId,
                party);

        synchronized (lock) {
            rooms.put(room.roomId, room);
        }

        StringBuilder names = new StringBuilder();
        for (ClientSession session : party) {
            if (names.length() > 0) {
                names.append(" + ");
            }
            names.append(session.username);
        }
        log.info("Room " + room.roomId + " dibuat: match_id=" + room.matchId
                + ", udp=" + room.host + ":" + room.port
                + ", party=" + party.size() + " (" + names + ")");
        return room;
    }

    // jalanin game server buat room
    public void launchGameServer(MatchRoom room) {
        if (gameLauncher == null) {
            log.info("Tahap 1: game server UDP untuk room " + room.roomId
                    + " belum tersedia (port UDP " + room.port + " direservasi)");
            return;
        }

        Thread thread = new Thread(() -> {
            try {
                gameLauncher.accept(room);
            } catch (Exception e) {
                log.error("Game launcher gagal untuk room " + room.roomId, e);
                for (ClientSession sess : room.party) {
                    sess.sendSafe(Protocol.errorMessage(
                            Protocol.ERR_ROOM_UNAVAILABLE,
                            "server gagal menyiapkan room permainan"));
                }
                releaseRoom(room);
            }
        }, "launcher-" + room.roomId);
        thread.setDaemon(true);
        thread.start();
    }

    // lepas room dan balikin port
    public void releaseRoom(MatchRoom room) {
        synchronized (lock) {
            rooms.remove(room.roomId);
        }
        ports.release(room.port);
        log.info("Room " + room.roomId + " ditutup, port UDP " + room.port + " dilepas");
    }
}
