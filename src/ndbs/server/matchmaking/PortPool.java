package ndbs.server.matchmaking;

import ndbs.shared.Config;
import ndbs.shared.Net;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// kumpulan port UDP yang tersedia
public final class PortPool {
    public final int start;
    public final int end;

    private final Set<Integer> inUse = new HashSet<>();

    // pakai rentang port default
    public PortPool() {
        this(Config.GAME_PORT_POOL_START, Config.GAME_PORT_POOL_END);
    }

    // pakai rentang port tertentu
    public PortPool(int start, int end) {
        if (end < start) {
            throw new IllegalArgumentException("GAME_PORT_POOL_END harus >= GAME_PORT_POOL_START");
        }
        this.start = start;
        this.end = end;
    }

    // ambil satu port kosong
    public synchronized Integer acquire() {
        List<Integer> candidates = new ArrayList<>();
        for (int p = start; p <= end; p++) {
            if (!inUse.contains(p)) {
                candidates.add(p);
            }
        }
        if (candidates.isEmpty()) {
            return null;
        }
        Collections.shuffle(candidates);
        for (int port : candidates) {
            if (Net.isPortFree("0.0.0.0", port, true)) {
                inUse.add(port);
                return port;
            }
        }
        return null;
    }

    // balikin port ke kumpulan
    public synchronized void release(int port) {
        inUse.remove(port);
    }

    // jumlah port yang masih kosong
    public synchronized int size() {
        return inUse.size();
    }
}
