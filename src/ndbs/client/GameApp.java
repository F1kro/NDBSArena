package ndbs.client;

import ndbs.shared.Config;
import ndbs.shared.Json;
import ndbs.shared.Log;
import ndbs.shared.Protocol;
import ndbs.shared.Stages;

import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

// jendela utama client multiplayer, dari menu sampai main
public final class GameApp {
    public static final int SCREEN_WIDTH = 1024;
    public static final int SCREEN_HEIGHT = 640;
    public static final int FPS = 60;

    private static final Log log = Log.of("ndbs.client");

    public enum AppState { MENU_TYPING, SELECT_LOADOUT, CONNECTING, QUEUE, IN_GAME, FINISHED }

    private final String host;
    private final int port;

    private final JFrame frame;
    private final GamePanel panel;
    private final Renderer renderer;

    private volatile AppState state = AppState.MENU_TYPING;
    private final StringBuilder username;
    private volatile boolean running = true;
    private final java.util.concurrent.CountDownLatch exitLatch =
            new java.util.concurrent.CountDownLatch(1);
    private javax.swing.Timer timer;

    private NetClient.Matchmaking matchmaking;
    private NetClient.Game game;

    private volatile String roomId;
    private volatile int matchId = 0;
    private volatile Integer myPlayerId;

    private volatile List<Map<String, Object>> leaderboard = new ArrayList<>();
    private volatile List<Map<String, Object>> teamLeaderboard = new ArrayList<>();
    private volatile Integer queuePosition;
    private volatile boolean lobbyCanStart = false;
    private volatile int selectedAvatar = 1;
    private volatile java.util.Set<Integer> takenAvatars = java.util.Set.of();
    private volatile List<Map<String, Object>> matchPlayers = new ArrayList<>();
    private volatile String statusMessage = "";
    private volatile String errorMessage = "";
    private volatile Map<String, Object> finalResult;

    private volatile double gameStartedAt = 0.0;

    // panel buat gambar game dan nangkep keyboard
    private final class GamePanel extends JPanel implements KeyListener {
        // atur ukuran panel dan pasang listener keyboard
        GamePanel() {
            setPreferredSize(new Dimension(SCREEN_WIDTH, SCREEN_HEIGHT));
            setMinimumSize(new Dimension(640, 400));
            setBackground(Color.BLACK);
            setFocusable(true);
            setFocusTraversalKeysEnabled(false);
            addKeyListener(this);
        }

        // gambar game ke layar, diskalakan sesuai ukuran window
        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g;
            if (getWidth() <= 0 || getHeight() <= 0) {
                return;
            }
            double aspect = getWidth() / (double) getHeight();
            int logicalW = (int) Math.max(SCREEN_WIDTH, Math.min(1440, Math.round(SCREEN_HEIGHT * aspect)));
            renderer.setViewWidth(logicalW);
            double scale = Math.min(getWidth() / (double) logicalW,
                    getHeight() / (double) SCREEN_HEIGHT);
            int offX = (int) Math.round((getWidth() - logicalW * scale) / 2.0);
            int offY = (int) Math.round((getHeight() - SCREEN_HEIGHT * scale) / 2.0);
            g2.translate(offX, offY);
            g2.scale(scale, scale);
            g2.setClip(0, 0, logicalW, SCREEN_HEIGHT);
            draw(g2);
        }

        // nangkep huruf yang diketik buat username
        @Override
        public void keyTyped(KeyEvent e) {
            if (state == AppState.MENU_TYPING) {
                char ch = e.getKeyChar();
                if (ch == '\b' || ch == '\n' || ch == '\r' || ch == 27) {
                    return;
                }
                if (username.length() < 16 && (Character.isLetterOrDigit(ch) || ch == '_')) {
                    username.append(ch);
                }
            }
        }

        // tombol ditekan: F11 fullscreen, sisanya diurus handleKeydown
        @Override
        public void keyPressed(KeyEvent e) {
            if (e.getKeyCode() == KeyEvent.VK_F11
                    || (e.getKeyCode() == KeyEvent.VK_ENTER && e.isAltDown())) {
                toggleFullscreen();
                return;
            }
            handleKeydown(e.getKeyCode(), e.getKeyChar());
        }

        // nggak dipakai, status tombol dibaca langsung
        @Override
        public void keyReleased(KeyEvent e) {
        }
    }

    // siapin window, renderer, dan ikon
    public GameApp(String host, int port, String usernameArg) {
        this.host = host;
        this.port = port;
        this.username = new StringBuilder(usernameArg == null ? "" : usernameArg);
        this.frame = new JFrame("NDBS Arena - Co-op Platformer");
        this.panel = new GamePanel();
        this.renderer = new Renderer(SCREEN_WIDTH, SCREEN_HEIGHT);
        try {
            java.io.File iconFile = new java.io.File(Config.UI_DIR, "icon.png");
            if (iconFile.isFile()) {
                frame.setIconImage(javax.imageio.ImageIO.read(iconFile));
            }
        } catch (Exception ignored) {
        }
        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                quit();
            }
        });
        frame.add(panel);
        frame.pack();
        frame.setMinimumSize(new Dimension(640, 440));
        frame.setResizable(true);
        frame.setLocationRelativeTo(null);
    }

    private boolean fullscreen = false;

    // masuk atau keluar fullscreen
    private void toggleFullscreen() {
        java.awt.GraphicsDevice device = java.awt.GraphicsEnvironment
                .getLocalGraphicsEnvironment().getDefaultScreenDevice();
        fullscreen = !fullscreen;
        frame.dispose();
        frame.setUndecorated(fullscreen);
        if (fullscreen && device.isFullScreenSupported()) {
            device.setFullScreenWindow(frame);
        } else {
            device.setFullScreenWindow(null);
            if (fullscreen) {
                frame.setExtendedState(javax.swing.JFrame.MAXIMIZED_BOTH);
            } else {
                frame.setExtendedState(javax.swing.JFrame.NORMAL);
                frame.pack();
                frame.setLocationRelativeTo(null);
            }
        }
        frame.setVisible(true);
        panel.requestFocusInWindow();
    }

    // tampilin window, nyalain musik, jalanin loop 60 fps
    private void start() {
        Sfx.init();
        frame.setVisible(true);
        panel.requestFocusInWindow();

        timer = new javax.swing.Timer(1000 / FPS, e -> {
            if (!running) {
                return;
            }
            try {
                update();
                panel.repaint();
            } catch (RuntimeException ex) {
                log.error("Error di loop utama: " + ex);
                errorMessage = "Error: " + ex.getMessage();
            }
        });
        timer.start();
    }

    // nunggu game ditutup lalu beresin semuanya
    private void awaitExit() {
        try {
            exitLatch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        cleanup();
        SwingUtilities.invokeLater(() -> {
            if (timer != null) {
                timer.stop();
            }
            frame.dispose();
        });
    }

    // tandai game selesai, cuma jalan sekali
    private void quit() {
        if (running) {
            running = false;
            exitLatch.countDown();
        }
    }

    // urus tombol di tiap layar (menu, pilih karakter, antrian, dll)
    private void handleKeydown(int keyCode, char keyChar) {
        if (keyCode == KeyEvent.VK_F9
                || (keyCode == KeyEvent.VK_M && state != AppState.MENU_TYPING)) {
            Sfx.toggleMute();
            return;
        }

        if (state == AppState.MENU_TYPING) {
            if (keyCode == KeyEvent.VK_ENTER && username.length() >= 2) {
                Sfx.play("coin");
                errorMessage = "";
                state = AppState.CONNECTING;
            } else if (keyCode == KeyEvent.VK_BACK_SPACE) {
                if (username.length() > 0) {
                    username.deleteCharAt(username.length() - 1);
                }
            } else if (keyCode == KeyEvent.VK_ESCAPE) {
                quit();
            }
            return;
        }

        if (state == AppState.SELECT_LOADOUT) {
            if (keyCode == KeyEvent.VK_LEFT || keyCode == KeyEvent.VK_A) {
                selectedAvatar = nextFreeAvatar(selectedAvatar, -1);
                Sfx.play("kick");
                errorMessage = "";
            } else if (keyCode == KeyEvent.VK_RIGHT || keyCode == KeyEvent.VK_D) {
                selectedAvatar = nextFreeAvatar(selectedAvatar, 1);
                Sfx.play("kick");
                errorMessage = "";
            } else if (keyCode >= KeyEvent.VK_1 && keyCode <= KeyEvent.VK_9) {
                int wanted = keyCode - KeyEvent.VK_0;
                if (wanted >= 1 && wanted <= Config.AVATAR_COUNT) {
                    if (takenAvatars.contains(wanted)) {
                        errorMessage = "Wajah " + wanted + " sudah dipakai pemain lain";
                    } else {
                        selectedAvatar = wanted;
                        Sfx.play("kick");
                        errorMessage = "";
                    }
                }
            } else if (keyCode == KeyEvent.VK_ENTER) {
                if (takenAvatars.contains(selectedAvatar)) {
                    errorMessage = "Wajah " + selectedAvatar + " sudah dipakai, pilih yang lain";
                } else if (matchmaking != null && matchmaking.joinQueue(selectedAvatar)) {
                    errorMessage = "";
                    Sfx.play("coin");
                    statusMessage = "Wajah " + selectedAvatar + ", masuk lobi...";
                    state = AppState.QUEUE;
                } else {
                    errorMessage = "Koneksi ke server terputus";
                    returnToMenu();
                }
            } else if (keyCode == KeyEvent.VK_ESCAPE) {
                if (matchmaking != null) {
                    matchmaking.close();
                    matchmaking = null;
                }
                takenAvatars = java.util.Set.of();
                state = AppState.MENU_TYPING;
                errorMessage = "";
            }
            return;
        }

        if (keyCode == KeyEvent.VK_ESCAPE) {
            quit();
            return;
        }

        if (keyCode == KeyEvent.VK_TAB && state == AppState.QUEUE && matchmaking != null) {
            matchmaking.requestLeaderboard(5);
        }

        if (keyCode == KeyEvent.VK_ENTER && state == AppState.QUEUE && matchmaking != null) {
            if (lobbyCanStart) {
                errorMessage = "";
                Sfx.play("coin");
                matchmaking.startMatch();
                statusMessage = "Memulai match...";
            } else {
                errorMessage = "Belum cukup pemain, minimal " + Config.LOBBY_MIN_PLAYERS
                        + " di lobi untuk mulai";
            }
        }

        if (keyCode == KeyEvent.VK_R && state == AppState.FINISHED) {
            returnToMenu();
        }
    }

    // baca tombol gerak: kiri, kanan, lompat
    private boolean[] readInput() {
        boolean left = KeyboardState.isDown(KeyEvent.VK_A) || KeyboardState.isDown(KeyEvent.VK_LEFT);
        boolean right = KeyboardState.isDown(KeyEvent.VK_D) || KeyboardState.isDown(KeyEvent.VK_RIGHT);
        boolean jump = KeyboardState.isDown(KeyEvent.VK_SPACE) || KeyboardState.isDown(KeyEvent.VK_W)
                || KeyboardState.isDown(KeyEvent.VK_UP);
        return new boolean[] { left, right, jump };
    }

    // nyimpen tombol apa aja yang lagi ditahan
    private static final class KeyboardState {
        private static final java.util.Set<Integer> down = new java.util.HashSet<>();

        static {
            java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
                if (event instanceof java.awt.event.KeyEvent ke) {
                    synchronized (down) {
                        if (ke.getID() == java.awt.event.KeyEvent.KEY_PRESSED) {
                            down.add(ke.getKeyCode());
                        } else if (ke.getID() == java.awt.event.KeyEvent.KEY_RELEASED) {
                            down.remove(ke.getKeyCode());
                        }
                    }
                }
            }, java.awt.AWTEvent.KEY_EVENT_MASK);
        }

        // cek tombol lagi ditekan atau nggak
        static boolean isDown(int keyCode) {
            synchronized (down) {
                return down.contains(keyCode);
            }
        }
    }

    // dipanggil tiap frame, jalanin logika sesuai layar
    private void update() {
        if (state == AppState.CONNECTING) {
            startConnect();
        }
        if ((state == AppState.QUEUE || state == AppState.SELECT_LOADOUT) && matchmaking != null) {
            processMatchmakingMessages();
        }
        if (state == AppState.IN_GAME && game != null) {
            tickGame();
        }
        if (state == AppState.FINISHED && game != null) {
            game.poll();
        }
    }

    // konek ke server matchmaking lalu pindah ke pilih karakter
    private void startConnect() {
        matchmaking = new NetClient.Matchmaking(host, port, username.toString());
        if (!matchmaking.connect(5.0)) {
            errorMessage = matchmaking.error != null ? matchmaking.error : "tidak bisa terhubung";
            state = AppState.MENU_TYPING;
            matchmaking = null;
            return;
        }
        matchmaking.send(Protocol.makeMessage(Protocol.MSG_WATCH_AVATARS));
        state = AppState.SELECT_LOADOUT;
    }

    // cari wajah berikutnya yang belum dipakai orang
    private int nextFreeAvatar(int from, int dir) {
        int count = Config.AVATAR_COUNT;
        for (int i = 1; i <= count; i++) {
            int candidate = Math.floorMod(from - 1 + dir * i, count) + 1;
            if (!takenAvatars.contains(candidate)) {
                return candidate;
            }
        }
        return from;
    }

    // baca pesan dari server matchmaking dan tanggapi
    private void processMatchmakingMessages() {
        NetClient.Matchmaking mm = matchmaking;
        if (mm == null) {
            return;
        }
        for (Map<String, Object> message : mm.poll()) {
            String mtype = Json.asString(message.get("type"), null);

            if (Protocol.MSG_WELCOME.equals(mtype)) {
                statusMessage = "Tersambung ke server (protocol v"
                        + Json.asInt(message.get("protocol_version"), 0) + ", "
                        + Json.asInt(message.get("tick_rate"), Config.TICK_RATE) + " tick/detik)";
            } else if (Protocol.MSG_AVATARS.equals(mtype)) {
                java.util.Set<Integer> taken = new java.util.HashSet<>();
                for (Object o : Json.asList(message.get("taken"))) {
                    taken.add(Json.asInt(o, -1));
                }
                takenAvatars = taken;
                if (state == AppState.SELECT_LOADOUT && taken.contains(selectedAvatar)) {
                    selectedAvatar = nextFreeAvatar(selectedAvatar, 1);
                }
            } else if (Protocol.MSG_QUEUE_JOINED.equals(mtype)) {
                queuePosition = Json.asInt(message.get("position"), -1);
                statusMessage = "Dalam lobi (posisi " + queuePosition + ")";
            } else if (Protocol.MSG_QUEUE_STATUS.equals(mtype)) {
                int waiting = Json.asInt(message.get("queue_size"), 0);
                int min = Json.asInt(message.get("min_players"), Config.LOBBY_MIN_PLAYERS);
                int max = Json.asInt(message.get("max_players"), Config.MAX_PARTY_SIZE);
                double startsIn = Json.asDouble(message.get("starts_in"), -1.0);
                lobbyCanStart = waiting >= min;
                if (waiting < min) {
                    statusMessage = "Lobi " + waiting + "/" + max + " pemain - butuh minimal "
                            + min + " untuk mulai";
                } else if (startsIn >= 0.0) {
                    statusMessage = "Lobi " + waiting + "/" + max + " pemain - ENTER = mulai sekarang,"
                            + " otomatis dalam " + (int) Math.ceil(startsIn) + " detik";
                } else {
                    statusMessage = "Lobi " + waiting + "/" + max + " pemain - ENTER = mulai sekarang,"
                            + " atau tunggu sampai " + max + " pemain (otomatis mulai)";
                }
            } else if (Protocol.MSG_LEADERBOARD.equals(mtype)) {
                leaderboard = Json.asList(message.get("entries")).stream()
                        .map(Json::asMap).collect(java.util.stream.Collectors.toList());
            } else if (Protocol.MSG_ERROR.equals(mtype)) {
                String code = Json.asString(message.get("code"), "?");
                errorMessage = code + ": " + Json.asString(message.get("message"), "");
                if (Protocol.ERR_AVATAR_TAKEN.equals(code)) {
                    errorMessage = Json.asString(message.get("message"), "Wajah sudah dipakai");
                    selectedAvatar = nextFreeAvatar(selectedAvatar, 1);
                    state = AppState.SELECT_LOADOUT;
                    continue;
                }
                if (Protocol.ERR_INVALID_USERNAME.equals(code)
                        || Protocol.ERR_USERNAME_IN_USE.equals(code)
                        || Protocol.ERR_OPPONENT_DISCONNECTED.equals(code)
                        || Protocol.ERR_SERVER_FULL.equals(code)) {
                    returnToMenu();
                }
            } else if (Protocol.MSG_MATCH_FOUND.equals(mtype)) {
                onMatchFound(message);
            } else if (NetClient.DISCONNECTED.equals(mtype)) {
                errorMessage = mm.error != null ? mm.error : "koneksi terputus";
                returnToMenu();
            }
        }
    }

    // match ketemu, siapin koneksi UDP lalu masuk game
    private void onMatchFound(Map<String, Object> message) {
        Map<String, Object> gs = Json.asMap(message.get("game_server"));
        String gHost = Json.asString(gs.get("host"), host);
        int gPort = Json.asInt(gs.get("port"), 0);
        roomId = Json.asString(message.get("room_id"), "");
        matchId = Json.asInt(message.get("match_id"), 0);
        myPlayerId = Json.asInt(message.get("player_id"), -1);
        matchPlayers = Json.asList(message.get("players")).stream()
                .map(Json::asMap).collect(java.util.stream.Collectors.toList());

        prevStage = -1;
        game = new NetClient.Game(gHost, gPort, myPlayerId, roomId);
        game.sendHello();

        finalResult = null;
        gameStartedAt = System.currentTimeMillis() / 1000.0;
        statusMessage = "Match ditemukan! Room " + roomId + " | "
                + Json.asList(message.get("players")).size() + " pemain";

        if (matchmaking != null) {
            matchmaking.close();
            matchmaking = null;
        }

        state = AppState.IN_GAME;
    }

    // kirim input, baca state server, cek match selesai
    private void tickGame() {
        NetClient.Game g = game;
        if (g == null) {
            return;
        }

        boolean[] intent = readInput();
        g.sendInput(intent[0], intent[1], intent[2]);

        g.poll();
        trackSounds(g.latestState);

        if (g.matchEnd != null) {
            finalResult = Json.asMap(g.matchEnd.get("result"));
            leaderboard = Json.asList(g.matchEnd.get("leaderboard")).stream()
                    .map(Json::asMap).collect(java.util.stream.Collectors.toList());
            teamLeaderboard = Json.asList(g.matchEnd.get("team_leaderboard")).stream()
                    .map(Json::asMap).collect(java.util.stream.Collectors.toList());
            Sfx.play("clear");
            state = AppState.FINISHED;
        }
    }

    private int prevStage = -1;
    private boolean prevDone;
    private boolean prevFreeze;
    private boolean prevGround = true;
    private boolean prevAlive = true;
    private boolean prevFlag;
    private int prevStars;
    private int prevBots;
    private double prevY;

    // bunyiin efek suara dari perubahan state (lompat, koin, mati, dll)
    @SuppressWarnings("unchecked")
    private void trackSounds(Map<String, Object> st) {
        if (st == null) {
            return;
        }
        Map<String, Object> stage = Json.asMap(st.get("stage"));
        int n = Json.asInt(stage.get("n"), 1);
        boolean done = Json.asBool(stage.get("done"), false);
        boolean freeze = Json.asDouble(stage.get("freeze"), 0.0) > 0.05;

        Map<String, Object> me = null;
        for (Object o : Json.asList(st.get("players"))) {
            if (o instanceof Map && myPlayerId != null
                    && Json.asInt(((Map<String, Object>) o).get("id"), -1) == myPlayerId) {
                me = (Map<String, Object>) o;
            }
        }
        int bots = 0;
        for (Object o : Json.asList(st.get("bots"))) {
            if (o instanceof Map && Json.asBool(((Map<String, Object>) o).get("alive"), true)) {
                bots++;
            }
        }

        boolean alive = true;
        boolean ground = prevGround;
        boolean flag = prevFlag;
        int stars = prevStars;
        double y = prevY;
        if (me != null) {
            alive = Json.asBool(me.get("alive"), true);
            ground = Json.asBool(me.get("ground"), true);
            flag = Json.asBool(me.get("flag"), false);
            stars = Json.asInt(me.get("stars"), 0);
            y = Json.asDouble(me.get("y"), 0.0);
        }

        if (prevStage >= 0) {
            if (n > prevStage) {
                Sfx.play("clear");
            } else {
                if (freeze && !prevFreeze) {
                    Sfx.play("gameover");
                } else if (prevAlive && !alive && !freeze) {
                    Sfx.play("die");
                } else if (alive && prevGround && !ground && y < prevY - 0.5) {
                    Sfx.play("jump");
                } else if (stars > prevStars) {
                    Sfx.play("coin");
                } else if ((done && !prevDone) || (flag && !prevFlag)) {
                    Sfx.play("pause");
                } else if (bots < prevBots) {
                    Sfx.play("stomp");
                }
            }
        }
        prevStage = n;
        prevDone = done;
        prevFreeze = freeze;
        prevGround = ground;
        prevAlive = alive;
        prevFlag = flag;
        prevStars = stars;
        prevBots = bots;
        prevY = y;
    }

    // pilih gambar layar sesuai state
    private void draw(Graphics2D g) {
        switch (state) {
            case MENU_TYPING -> drawMenu(g);
            case SELECT_LOADOUT -> drawLoadout(g);
            case CONNECTING -> renderer.drawMenu(g, "MENGHUBUNGKAN...",
                    List.of("Server: " + host + ":" + port, "Username: " + username,
                            "Mengambil daftar wajah..."),
                    "Mohon tunggu...", false);
            case QUEUE -> drawQueue(g);
            case IN_GAME -> drawGame(g);
            case FINISHED -> drawFinished(g);
        }
    }

    // layar ketik username
    private void drawMenu(Graphics2D g) {
        List<String> lines = new ArrayList<>(List.of(
                "Platformer co-op 3-5 pemain, fisika dihitung di server.",
                "",
                "Kontrol:  A / D (atau panah) = gerak,  SPASI / W / UP = lompat",
                "Tujuan :  SEMUA pemain menyentuh flag, lalu lanjut ke stage berikutnya.",
                "Mati   :  Kena bot dari samping / spike / jurang = SELURUH TIM mati",
                "          dan respawn bersama di checkpoint terakhir.",
                "Bot    :  Injak dari ATAS untuk membunuhnya.",
                "Skor   :  Semakin cepat tim sampai finish, semakin besar bonus waktu.",
                "",
                "Username: " + username + "_"));
        if (!errorMessage.isEmpty()) {
            lines.add("");
            lines.add("Error: " + errorMessage);
        }
        renderer.drawMenu(g, "NDBS ARENA", lines,
                "Ketik nama (huruf/angka/underscore, 2-16), lalu ENTER. F11 = fullscreen, F9 = suara, ESC = keluar.",
                !errorMessage.isEmpty());
    }

    // layar pilih wajah
    private void drawLoadout(Graphics2D g) {
        List<String> lines = new ArrayList<>(List.of(
                "Username : " + username + "     Avatar : " + selectedAvatar,
                "Pilih wajah: tombol 1-" + Config.AVATAR_COUNT + " atau panah kiri/kanan.",
                "Di lobi: ENTER = mulai sekarang (minimal " + Config.LOBBY_MIN_PLAYERS
                        + " pemain), atau tunggu sampai " + Config.MAX_PARTY_SIZE
                        + " pemain lalu otomatis mulai."));
        if (!errorMessage.isEmpty()) {
            lines.add("Error: " + errorMessage);
        }
        renderer.drawLoadoutMenu(g, "PILIH KARAKTER", lines,
                "ENTER = cari match   |   F11 = fullscreen   |   ESC = kembali ke menu", false,
                selectedAvatar, takenAvatars);
    }

    // layar nunggu pemain lain
    private void drawQueue(Graphics2D g) {
        List<String> lines = new ArrayList<>(List.of(
                "Username : " + username,
                "Status   : " + (statusMessage.isEmpty() ? "menunggu lawan..." : statusMessage),
                ""));
        if (!leaderboard.isEmpty()) {
            lines.add("LEADERBOARD (top 5):");
            leaderboard.stream().limit(5).forEach(entry -> lines.add(String.format(
                    "  #%d %s  %ss  (win %d)",
                    Json.asInt(entry.get("rank"), 0),
                    Json.asString(entry.get("username"), "?"),
                    Json.asDouble(entry.get("best_time"), 0.0),
                    Json.asInt(entry.get("total_wins"), 0))));
        } else {
            lines.add("LEADERBOARD: (tekan TAB untuk memuat, masih kosong bila belum ada yang menang)");
        }
        lines.add("");
        if (!errorMessage.isEmpty()) {
            lines.add("Error: " + errorMessage);
        }
        renderer.drawMenu(g, "MENUNGGU PEMAIN LAIN", lines,
                "ENTER = mulai sekarang (min " + Config.LOBBY_MIN_PLAYERS + ")  |  tunggu "
                        + Config.MAX_PARTY_SIZE + " pemain = otomatis  |  TAB = leaderboard  |  ESC = keluar",
                !errorMessage.isEmpty());
    }

    // gambar game yang lagi jalan
    @SuppressWarnings("unchecked")
    private void drawGame(Graphics2D g) {
        NetClient.Game gm = game;
        Map<String, Object> stateMap = gm != null ? gm.latestState : null;
        List<Map<String, Object>> players = new ArrayList<>();
        if (stateMap != null) {
            for (Object o : Json.asList(stateMap.get("players"))) {
                if (o instanceof Map) {
                    players.add((Map<String, Object>) o);
                }
            }
        }

        Map<String, Object> stageInfo =
                stateMap != null ? Json.asMap(stateMap.get("stage")) : Map.of();
        int stageNumber = Json.asInt(stageInfo.get("n"), 1);
        List<String> hud = new ArrayList<>();
        if (gm != null && gm.rttMs > 0) {
            hud.add(String.format("PING %.0fMS", gm.rttMs));
        }

        List<String> overlay = null;
        if (stateMap == null) {
            overlay = new ArrayList<>(List.of(
                    "MENUNGGU STATE DARI SERVER...",
                    "Handshake UDP (hello) sedang diproses."));
            if (gm != null) {
                overlay.add("Target: " + gm.serverAddr.getAddress().getHostAddress()
                        + ":" + gm.serverAddr.getPort());
            }
        } else {
            double intro = Json.asDouble(stageInfo.get("intro"), 0.0);
            double freeze = Json.asDouble(stageInfo.get("freeze"), 0.0);
            String reason = Json.asString(stageInfo.get("why"), "");
            if (intro > 0.05) {
                Stages.StageSpec current = Stages.get(stageNumber);
                overlay = new ArrayList<>(List.of(
                        "STAGE " + stageNumber + ": " + current.name,
                        current.tagline,
                        String.format("Mulai dalam %.1f detik...", intro)));
            } else if (freeze > 0.05) {
                overlay = new ArrayList<>(List.of(
                        "SELURUH TIM MATI!",
                        reason.isEmpty() ? "Kena rintangan" : reason,
                        String.format("Respawn di checkpoint dalam %.1f detik...", freeze)));
            }
        }

        renderer.drawFrame(g, stateMap, myPlayerId, hud, "NDBS ARENA", overlay);
    }

    // layar hasil akhir dan leaderboard
    private void drawFinished(Graphics2D g) {
        List<String> lines = new ArrayList<>();
        Map<String, Object> result = finalResult;
        if (result != null) {
            lines.add(String.format("Waktu penyelesaian: %.1f detik  |  Stage tercapai: %d/%d",
                    Json.asDouble(result.get("completion_time"), 0.0),
                    Json.asInt(result.get("stage_reached"), 1),
                    Json.asInt(result.get("stages_total"), Config.STAGE_COUNT)));
            lines.add("Total kematian tim: " + Json.asInt(result.get("deaths"), 0)
                    + "   |   Skor tim: " + Json.asInt(result.get("team_score"), 0));
            lines.add("");
            lines.add("Kontribusi pemain:");
            for (Object o : Json.asList(result.get("players"))) {
                Map<String, Object> player = Json.asMap(o);
                String me = (myPlayerId != null
                        && Json.asInt(player.get("player_id"), -1) == myPlayerId) ? " (kamu)" : "";
                lines.add(String.format("  P%d %s [av%d]: skor %d, bintang %d%s",
                        Json.asInt(player.get("slot"), 0),
                        Json.asString(player.get("username"), "?"),
                        Json.asInt(player.get("avatar"), 1),
                        Json.asInt(player.get("score"), 0),
                        Json.asInt(player.get("stars"), 0),
                        me));
            }
        }

        lines.add("");
        lines.add("LEADERBOARD TIM (tercepat + poin terbanyak):");
        if (!teamLeaderboard.isEmpty()) {
            teamLeaderboard.stream().limit(5).forEach(entry -> lines.add(String.format(
                    "  #%d %s  %.1fs  poin %d  (stage %d, mati %d)",
                    Json.asInt(entry.get("rank"), 0),
                    Json.asString(entry.get("team"), "?"),
                    Json.asDouble(entry.get("completion_time"), 0.0),
                    Json.asInt(entry.get("team_score"), 0),
                    Json.asInt(entry.get("stage_reached"), 1),
                    Json.asInt(entry.get("deaths"), 0))));
        } else {
            lines.add("  (belum ada tim yang menyelesaikan match)");
        }

        lines.add("");
        lines.add("LEADERBOARD PEMAIN (waktu terbaik pribadi):");
        if (!leaderboard.isEmpty()) {
            leaderboard.stream().limit(5).forEach(entry -> lines.add(String.format(
                    "  #%d %s  %ss  (match %d, win %d)",
                    Json.asInt(entry.get("rank"), 0),
                    Json.asString(entry.get("username"), "?"),
                    Json.asDouble(entry.get("best_time"), 0.0),
                    Json.asInt(entry.get("total_matches"), 0),
                    Json.asInt(entry.get("total_wins"), 0))));
        } else {
            lines.add("  (kosong)");
        }

        renderer.drawMenu(g, "SEMUA STAGE SELESAI!", lines, "R = main lagi   |   ESC = keluar", false);
    }

    // putus koneksi dan balik ke menu awal
    private void returnToMenu() {
        if (matchmaking != null) {
            matchmaking.close();
            matchmaking = null;
        }
        if (game != null) {
            game.sendLeave();
            game.close();
            game = null;
        }
        roomId = null;
        matchId = 0;
        myPlayerId = null;
        queuePosition = null;
        statusMessage = "";
        finalResult = null;
        takenAvatars = java.util.Set.of();
        matchPlayers = new ArrayList<>();
        teamLeaderboard = new ArrayList<>();
        state = AppState.MENU_TYPING;
    }

    // tutup koneksi dan suara
    private void cleanup() {
        Sfx.shutdown();
        if (matchmaking != null) {
            matchmaking.close();
        }
        if (game != null) {
            game.sendLeave();
            game.close();
        }
    }

    // titik masuk: bikin window lalu tunggu sampai ditutup
    public static int runGame(String host, int port, String usernameArg) {
        final GameApp[] holder = new GameApp[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                GameApp app = new GameApp(host, port, usernameArg);
                holder[0] = app;
                app.start();
            });
        } catch (Exception e) {
            log.error("GUI gagal dijalankan: " + e);
            return 1;
        }

        GameApp app = holder[0];
        if (app == null) {
            return 1;
        }
        app.awaitExit();
        return 0;
    }
}
