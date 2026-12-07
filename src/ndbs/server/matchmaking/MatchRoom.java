package ndbs.server.matchmaking;

import ndbs.server.game.GameServer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// satu room pertandingan
public final class MatchRoom {
    public final String roomId;
    public final String host;
    public final int port;
    public final int matchId;

    public final List<ClientSession> party;

    public final double createdAt;

    public volatile boolean started = false;
    public volatile GameServer server;
    public volatile Thread serverThread;

    // bikin room dari satu party
    public MatchRoom(String roomId, String host, int port, int matchId,
                     List<ClientSession> party) {
        this.roomId = roomId;
        this.host = host;
        this.port = port;
        this.matchId = matchId;
        this.party = List.copyOf(party);
        this.createdAt = System.currentTimeMillis() / 1000.0;
    }

    // jumlah pemain di room
    public int size() {
        return party.size();
    }

    // nomor slot pemain
    public int slotOf(ClientSession session) {
        return party.indexOf(session) + 1;
    }

    // daftar pemain buat dikirim ke game server dan client
    public List<Map<String, Object>> playerSpecs() {
        List<Map<String, Object>> players = new ArrayList<>(party.size());
        for (int i = 0; i < party.size(); i++) {
            ClientSession session = party.get(i);
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("player_id", session.playerId);
            info.put("username", session.username);
            info.put("slot", i + 1);
            info.put("avatar", session.avatar);
            players.add(info);
        }
        return players;
    }

    // anggota party selain satu orang
    public List<ClientSession> others(ClientSession session) {
        List<ClientSession> rest = new ArrayList<>(party.size());
        for (ClientSession member : party) {
            if (member != session) {
                rest.add(member);
            }
        }
        return rest;
    }
}
