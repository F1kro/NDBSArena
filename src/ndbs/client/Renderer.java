package ndbs.client;

import ndbs.shared.Config;
import ndbs.shared.Json;
import ndbs.shared.Stages;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// semua urusan menggambar: dunia, karakter, HUD, menu
public final class Renderer {
    public static final Color COL_SKY_TOP = new Color(26, 35, 64);
    public static final Color COL_SKY_BOTTOM = new Color(58, 44, 86);
    public static final Color COL_FAR_HILL = new Color(34, 44, 74);
    public static final Color COL_MID_HILL = new Color(44, 56, 92);
    public static final Color COL_GROUND_TOP = new Color(92, 148, 88);
    public static final Color COL_DIRT = new Color(74, 56, 40);
    public static final Color COL_PLATFORM = new Color(126, 96, 62);
    public static final Color COL_PLATFORM_TOP = new Color(168, 132, 88);
    public static final Color COL_PIT = new Color(12, 8, 18);
    public static final Color COL_FLAG_POLE = new Color(222, 222, 230);
    public static final Color COL_FLAG_CLOTH = new Color(232, 88, 88);
    public static final Color COL_STAR = new Color(255, 214, 74);
    public static final Color COL_STAR_EDGE = new Color(255, 246, 196);
    public static final Color COL_STAR_GLOW = new Color(255, 196, 60);
    public static final Color[] COL_SLOTS = {
            new Color(86, 176, 255),
            new Color(255, 168, 76),
            new Color(126, 224, 142),
            new Color(226, 130, 232),
            new Color(255, 214, 92),
    };
    public static final Color COL_SPIKE = new Color(206, 210, 226);
    public static final Color COL_SPIKE_BASE = new Color(116, 84, 112);
    public static final Color COL_BOT_BODY = new Color(150, 96, 210);
    public static final Color COL_BOT_DARK = new Color(96, 52, 148);
    public static final Color COL_TEXT = new Color(238, 240, 248);
    public static final Color COL_TEXT_DIM = new Color(150, 158, 178);
    public static final Color COL_PANEL = new Color(18, 22, 34);
    public static final Color COL_OK = new Color(110, 214, 130);
    public static final Color COL_WARN = new Color(240, 196, 92);

    public static final double INTERP_FACTOR = 0.35;
    public static final double SELF_INTERP_FACTOR = 0.7;

    private volatile int width;
    private final int height;
    public final Camera camera;

    public Font fontSmall;
    public Font fontBody;
    public Font fontBig;

    private final Map<String, double[]> renderPos = new HashMap<>();

    private final Map<Integer, BufferedImage> avatarCache = new HashMap<>();

    private final Map<String, BufferedImage> spriteCache = new HashMap<>();
    private final Map<Integer, double[]> walkState = new HashMap<>();

    private BufferedImage sky;
    private BufferedImage hills;

    // ubah lebar area pandang biar pas sama rasio layar
    public void setViewWidth(int newWidth) {
        if (newWidth == this.width) {
            return;
        }
        this.width = newWidth;
        this.camera.screenWidth = newWidth;
        this.sky = buildSky();
    }

    // siapin kamera, font, langit, dan bukit
    public Renderer(int width, int height) {
        this.width = width;
        this.height = height;
        this.camera = new Camera(width, height);
        this.fontSmall = new Font(Font.MONOSPACED, Font.PLAIN, 16);
        this.fontBody = new Font(Font.MONOSPACED, Font.PLAIN, 20);
        this.fontBig = new Font(Font.MONOSPACED, Font.BOLD, 34);
        this.sky = buildSky();
        this.hills = buildHills();
    }

    // geser nilai pelan-pelan ke target
    private static double lerp(double current, double target, double factor) {
        return current + (target - current) * factor;
    }

    // kamera yang ngikutin posisi para pemain
    public static final class Camera {
        public volatile int screenWidth;
        public final int screenHeight;
        public double x = 0.0;
        public double y = 0.0;

        // simpan ukuran layar kamera
        public Camera(int screenWidth, int screenHeight) {
            this.screenWidth = screenWidth;
            this.screenHeight = screenHeight;
        }

        // arahin kamera ke tengah pemain dengan gerakan halus
        public void update(List<Map<String, Object>> players) {
            if (players == null || players.isEmpty()) {
                return;
            }

            double minX = Double.MAX_VALUE;
            double maxX = -Double.MAX_VALUE;
            double minY = Double.MAX_VALUE;
            double maxY = -Double.MAX_VALUE;
            for (Map<String, Object> p : players) {
                double cx = Json.asDouble(p.get("x"), 0) + Config.PLAYER_WIDTH / 2.0;
                double cy = Json.asDouble(p.get("y"), 0) + Config.PLAYER_HEIGHT / 2.0;
                minX = Math.min(minX, cx);
                maxX = Math.max(maxX, cx);
                minY = Math.min(minY, cy);
                maxY = Math.max(maxY, cy);
            }
            double targetX = (minX + maxX) / 2.0 - screenWidth / 2.0;
            double targetY = (minY + maxY) / 2.0 - screenHeight / 2.0;

            double maxCamX = Math.max(0.0, Stages.WORLD_WIDTH - screenWidth);
            double maxCamY = Math.max(0.0, Stages.WORLD_HEIGHT - screenHeight);
            targetX = Math.min(Math.max(targetX, 0.0), maxCamX);
            targetY = Math.min(Math.max(targetY, 0.0), maxCamY);

            this.x = lerp(this.x, targetX, 0.12);
            this.y = lerp(this.y, targetY, 0.12);
        }

        // ubah posisi dunia jadi posisi layar
        public int[] toScreen(double worldX, double worldY) {
            return new int[] {(int) (worldX - x), (int) (worldY - y)};
        }
    }

    // bikin gambar langit
    private BufferedImage buildSky() {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        if (sprite("hill_big") != null) {
            g.setColor(new Color(92, 148, 252));
            g.fillRect(0, 0, width, height);
            g.dispose();
            return image;
        }
        for (int y = 0; y < height; y++) {
            double t = y / (double) Math.max(1, height - 1);
            Color colour = new Color(
                    (int) lerp(COL_SKY_TOP.getRed(), COL_SKY_BOTTOM.getRed(), t),
                    (int) lerp(COL_SKY_TOP.getGreen(), COL_SKY_BOTTOM.getGreen(), t),
                    (int) lerp(COL_SKY_TOP.getBlue(), COL_SKY_BOTTOM.getBlue(), t));
            g.setColor(colour);
            g.drawLine(0, y, width, y);
        }
        g.dispose();
        return image;
    }

    // bikin lapisan bukit, awan, dan semak
    private BufferedImage buildHills() {
        BufferedImage image = new BufferedImage(Stages.WORLD_WIDTH, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        if (sprite("hill_big") != null) {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            int baseY = height - 24;
            String[] clouds = {"cloud_small", "cloud_big", "cloud_small"};
            for (int i = 0, x = 60; x < Stages.WORLD_WIDTH; i++, x += 300) {
                BufferedImage c = sprite(clouds[i % clouds.length]);
                int cy = 110 + (i * 53) % 140;
                g.drawImage(c, x, cy, c.getWidth() * 3, c.getHeight() * 3, null);
            }
            for (int i = 0, x = 0; x < Stages.WORLD_WIDTH; i++, x += 520) {
                BufferedImage hill = sprite(i % 2 == 0 ? "hill_big" : "hill_small");
                int sc = i % 2 == 0 ? 5 : 5;
                g.drawImage(hill, x + (i % 2) * 260, baseY - hill.getHeight() * sc,
                        hill.getWidth() * sc, hill.getHeight() * sc, null);
            }
            BufferedImage bush = sprite("bush");
            if (bush != null) {
                for (int x = 330; x < Stages.WORLD_WIDTH; x += 610) {
                    g.drawImage(bush, x, baseY - bush.getHeight() * 4, bush.getWidth() * 4, bush.getHeight() * 4, null);
                }
            }
            g.dispose();
            return image;
        }
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(COL_FAR_HILL);
        for (int i = 0; i < Stages.WORLD_WIDTH; i += 260) {
            g.fillOval(i, height - 260, 420, 380);
        }
        g.setColor(COL_MID_HILL);
        for (int i = 130; i < Stages.WORLD_WIDTH; i += 300) {
            g.fillOval(i, height - 190, 340, 280);
        }
        g.dispose();
        return image;
    }

    // ambil foto wajah, disimpan biar nggak baca disk terus
    private BufferedImage avatarImage(int avatar) {
        int safe = Math.max(1, Math.min(avatar, Config.AVATAR_COUNT));
        if (avatarCache.containsKey(safe)) {
            return avatarCache.get(safe);
        }
        BufferedImage image = null;
        try {
            java.io.File file = new java.io.File(Config.AVATAR_DIR, "avatar" + safe + ".png");
            if (file.isFile()) {
                image = javax.imageio.ImageIO.read(file);
            }
        } catch (Exception e) {
            image = null;
        }
        avatarCache.put(safe, image);
        return image;
    }

    // ambil gambar sprite dari folder assets
    private BufferedImage sprite(String name) {
        if (spriteCache.containsKey(name)) {
            return spriteCache.get(name);
        }
        BufferedImage image = null;
        try {
            java.io.File file = new java.io.File(Config.SPRITE_DIR, name + ".png");
            if (file.isFile()) {
                image = javax.imageio.ImageIO.read(file);
            }
        } catch (Exception e) {
            image = null;
        }
        spriteCache.put(name, image);
        return image;
    }

    public static final Color[] BODY_COLS = {
            new Color(40, 112, 248),
            new Color(244, 124, 0),
            new Color(32, 176, 64),
            new Color(176, 72, 216),
            new Color(232, 188, 0),
    };

    // warna baju sesuai nomor slot
    public static Color bodyColour(int slot) {
        return BODY_COLS[Math.floorMod(slot - 1, BODY_COLS.length)];
    }

    // sprite Mario dengan warna merah diganti warna slot
    private BufferedImage bodySprite(String name, int slot) {
        BufferedImage base = sprite(name);
        if (base == null) {
            return null;
        }
        String key = name + "#" + Math.floorMod(slot - 1, BODY_COLS.length);
        if (spriteCache.containsKey(key)) {
            return spriteCache.get(key);
        }
        int target = bodyColour(slot).getRGB() & 0xFFFFFF;
        BufferedImage out = new BufferedImage(base.getWidth(), base.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < base.getHeight(); y++) {
            for (int x = 0; x < base.getWidth(); x++) {
                int argb = base.getRGB(x, y);
                int rgb = argb & 0xFFFFFF;
                out.setRGB(x, y, rgb == 0xF83800 ? ((argb & 0xFF000000) | target) : argb);
            }
        }
        spriteCache.put(key, out);
        return out;
    }

    // ambil gambar UI (logo)
    private BufferedImage uiImage(String name) {
        String key = "ui:" + name;
        if (spriteCache.containsKey(key)) {
            return spriteCache.get(key);
        }
        BufferedImage image = null;
        try {
            java.io.File file = new java.io.File(Config.UI_DIR, name + ".png");
            if (file.isFile()) {
                image = javax.imageio.ImageIO.read(file);
            }
        } catch (Exception e) {
            image = null;
        }
        spriteCache.put(key, image);
        return image;
    }

    // gambar logo di dalam panel gelap
    private int drawLogoBadge(Graphics2D g, int x, int y, int logoH) {
        BufferedImage logo = uiImage("logo");
        if (logo == null) {
            return 0;
        }
        int pad = Math.max(8, logoH / 6);
        int logoW = (int) Math.round(logo.getWidth() * logoH / (double) logo.getHeight());
        int w = logoW + pad * 2;
        int h = logoH + pad * 2;
        Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        drawPixelPanel(g, x, y, w, h);
        Object old = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(logo, x + pad, y + pad, logoW, logoH, null);
        if (old != null) {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, old);
        }
        if (aa != null) {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
        }
        return w;
    }

    // gambar sprite pixel dengan kaki di posisi tertentu, bisa dibalik
    private void drawSprite(Graphics2D g, BufferedImage img, int centreX, int bottomY,
                            double scale, boolean flip, float alpha, int srcTop) {
        int sw = img.getWidth();
        int sh = img.getHeight() - srcTop;
        int dw = (int) Math.round(sw * scale);
        int dh = (int) Math.round(sh * scale);
        int dx = centreX - dw / 2;
        int dy = bottomY - dh;
        Object oldHint = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        java.awt.Composite oldComposite = g.getComposite();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        if (alpha < 1f) {
            g.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, alpha));
        }
        if (flip) {
            g.drawImage(img, dx + dw, dy, dx, dy + dh, 0, srcTop, sw, srcTop + sh, null);
        } else {
            g.drawImage(img, dx, dy, dx + dw, dy + dh, 0, srcTop, sw, srcTop + sh, null);
        }
        g.setComposite(oldComposite);
        if (oldHint != null) {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, oldHint);
        }
    }

    // gambar badan Mario dengan kepala foto wajah
    private boolean drawMarioPlayer(Graphics2D g, int playerId, boolean onGround, int facing,
                                    double worldX, int sx, int sy, int w, int h, int alpha,
                                    BufferedImage photo, int slot) {
        BufferedImage stand = bodySprite("mario_stand", slot);
        if (stand == null) {
            return false;
        }

        long nowMs = System.currentTimeMillis();
        double[] ws = walkState.computeIfAbsent(playerId, k -> new double[] {worldX, 0});
        if (Math.abs(worldX - ws[0]) > 0.4) {
            ws[1] = nowMs;
        }
        ws[0] = worldX;
        boolean moving = nowMs - ws[1] < 150;

        BufferedImage body = stand;
        if (!onGround) {
            BufferedImage jump = bodySprite("mario_jump", slot);
            body = jump != null ? jump : stand;
        } else if (moving) {
            String[] cycle = {"mario_walk1", "mario_walk2", "mario_walk3", "mario_walk2"};
            BufferedImage frame = bodySprite(cycle[(int) ((nowMs / 90) % cycle.length)], slot);
            body = frame != null ? frame : stand;
        }

        boolean flip = facing < 0;
        float a = alpha / 255f;
        double scale = h / 32.0;
        int cx = sx + w / 2;
        int feet = sy + h;
        int headRows = 13;
        drawSprite(g, body, cx, feet, scale, !flip, a, headRows);

        int d = 48;
        drawFaceHead(g, photo, cx, sy - 32, d, flip, alpha, bodyColour(slot));
        return true;
    }

    // gambar kepala bulat dari foto plus topi
    private void drawFaceHead(Graphics2D g, BufferedImage photo, int cx, int topY, int d,
                              boolean flip, int alpha, Color capColour) {
        int headX = cx - d / 2;
        float a = alpha / 255f;
        Color red = new Color(capColour.getRed(), capColour.getGreen(), capColour.getBlue(), alpha);
        Shape oldClip = g.getClip();
        g.setClip(new Ellipse2D.Double(headX, topY, d, d));
        g.setColor(new Color(236, 188, 140, alpha));
        g.fillOval(headX, topY, d, d);
        if (photo != null) {
            java.awt.Composite oc = g.getComposite();
            if (a < 1f) {
                g.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, a));
            }
            g.drawImage(photo, headX, topY, d, d, null);
            g.setComposite(oc);
        }
        int capH = Math.max(6, d * 28 / 100);
        g.setColor(red);
        g.fillRect(headX, topY, d, capH);
        g.setClip(oldClip);
        int brimH = Math.max(4, d / 7);
        g.fillRoundRect(flip ? headX - d / 6 : cx, topY + capH - brimH / 2, d / 2 + d / 6, brimH, brimH, brimH);
        g.setColor(new Color(24, 18, 34, alpha));
        g.setStroke(new BasicStroke(Math.max(2f, d / 16f)));
        g.drawOval(headX, topY, d, d);
    }

    // halusin gerakan posisi dari server
    private double[] smooth(String key, double targetX, double targetY) {
        return smooth(key, targetX, targetY, INTERP_FACTOR);
    }

    // halusin gerakan dengan faktor tertentu (1.0 = langsung ke posisi server)
    private double[] smooth(String key, double targetX, double targetY, double factor) {
        double[] current = renderPos.get(key);
        if (current == null
                || Math.abs(targetX - current[0]) > 260
                || Math.abs(targetY - current[1]) > 380) {
            double[] fresh = new double[] {targetX, targetY};
            renderPos.put(key, fresh);
            return fresh;
        }

        double[] smoothed = new double[] {
                lerp(current[0], targetX, factor),
                lerp(current[1], targetY, factor)};
        renderPos.put(key, smoothed);
        return smoothed;
    }

    // ambil data stage yang lagi dimainkan
    private Stages.StageSpec currentStage(Map<String, Object> state) {
        Map<String, Object> stageInfo = state == null ? null : asMap(state.get("stage"));
        int number = Json.asInt(stageInfo == null ? null : stageInfo.get("n"), 1);
        return Stages.get(number);
    }

    // gambar satu frame game lengkap
    @SuppressWarnings("unchecked")
    public void drawFrame(Graphics2D g, Map<String, Object> state, Integer myPlayerId,
                          List<String> hudLines, String hudTitle, List<String> overlay) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.drawImage(sky, 0, 0, null);

        List<Map<String, Object>> players = listOfMaps(state == null ? null : state.get("players"));
        if (!players.isEmpty()) {
            camera.update(players);
        }

        int hillOffset = -(int) (camera.x * 0.35);
        g.drawImage(hills, hillOffset, 0, null);

        Stages.StageSpec stage = currentStage(state);
        drawPits(g, stage);
        drawPlatforms(g, stage);
        drawCheckpoint(g, stage, state);
        drawFlag(g, stage, state);
        drawSpikes(g, state);
        drawStars(g, state);
        drawBots(g, state);
        drawPlayers(g, state, myPlayerId);
        drawHud(g, state, myPlayerId, hudLines);
        if (uiImage("logo") != null) {
            int bw = (int) Math.round(uiImage("logo").getWidth() * 34 / (double) uiImage("logo").getHeight()) + 16;
            drawLogoBadge(g, width - bw - 10, 10, 34);
        }

        if (overlay != null && !overlay.isEmpty()) {
            drawOverlay(g, overlay);
        }
    }

    // gambar tanah dan platform
    private void drawPlatforms(Graphics2D g, Stages.StageSpec stage) {
        for (double[] p : stage.platforms) {
            double pw = p[2];
            double ph = p[3];
            int[] screen = camera.toScreen(p[0], p[1]);
            int sx = screen[0];
            int sy = screen[1];

            if (sx + pw < -40 || sx > width + 40) {
                continue;
            }
            int w = (int) pw;
            int h = (int) ph;

            boolean isGround = ph >= 100 || p[1] >= Stages.GROUND_Y - 0.5;
            BufferedImage tile = sprite(isGround ? "tile_ground" : "tile_brick");
            if (tile != null) {
                drawTiled(g, tile, sx, sy, w, h);
                continue;
            }
            g.setColor(isGround ? COL_DIRT : COL_PLATFORM);
            g.fillRect(sx, sy, w, h);
            g.setColor(isGround ? COL_GROUND_TOP : COL_PLATFORM_TOP);
            g.fillRect(sx, sy, w, 10);
        }
    }

    // isi area dengan tile yang diulang
    private void drawTiled(Graphics2D g, BufferedImage tile, int x, int y, int w, int h) {
        final int t = 24;
        Shape oldClip = g.getClip();
        Object oldHint = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.clipRect(x, y, w, h);
        for (int ty = y; ty < y + h; ty += t) {
            for (int tx = x; tx < x + w; tx += t) {
                g.drawImage(tile, tx, ty, t, t, null);
            }
        }
        g.setClip(oldClip);
        if (oldHint != null) {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, oldHint);
        }
    }

    // gambar jurang
    private void drawPits(Graphics2D g, Stages.StageSpec stage) {
        int pitDepth = (int) (Stages.WORLD_HEIGHT - Stages.GROUND_Y);
        for (double[] pit : stage.pits) {
            double pitStart = pit[0];
            double pitEnd = pit[1];
            int sx1 = camera.toScreen(pitStart, Stages.GROUND_Y)[0];
            int sy = camera.toScreen(pitStart, Stages.GROUND_Y)[1];
            int sx2 = camera.toScreen(pitEnd, Stages.GROUND_Y)[0];
            if (sx2 < -40 || sx1 > width + 40) {
                continue;
            }
            if (sprite("tile_ground") != null) {
                continue;
            }
            g.setColor(COL_PIT);
            g.fillRect(sx1, sy, sx2 - sx1, pitDepth);
            g.setColor(new Color(28, 20, 34));
            g.setStroke(new BasicStroke(2));
            for (int i = 0; i < 6; i++) {
                int y = sy + 20 + i * 16;
                g.drawLine(sx1 + 8, y, sx2 - 8, y);
            }
        }
    }

    // gambar kastil checkpoint
    private void drawCheckpoint(Graphics2D g, Stages.StageSpec stage, Map<String, Object> state) {
        if (stage.checkpoint == null || stage.checkpoint.length < 4) {
            return;
        }
        Map<String, Object> stageInfo = state == null ? null : asMap(state.get("stage"));
        boolean reached = Json.asBool(stageInfo == null ? null : stageInfo.get("done"), false);
        int[] screen = camera.toScreen(stage.checkpoint[0], stage.checkpoint[1]);
        int sx = screen[0];
        int sy = screen[1];
        int w = (int) stage.checkpoint[2];
        int h = (int) stage.checkpoint[3];

        BufferedImage castle = sprite("castle");
        if (castle != null) {
            drawSprite(g, castle, sx + w / 2, sy + h, 1.0, false, 1f, 0);
        } else {
        g.setColor(new Color(reached ? 110 : 90, reached ? 214 : 120, reached ? 130 : 200,
                reached ? 90 : 55));
        g.fillRoundRect(sx, sy, w, h, 10, 10);
        g.setColor(reached ? COL_OK : new Color(140, 160, 210));
        g.setStroke(new BasicStroke(2));
        g.drawRoundRect(sx, sy, w, h, 10, 10);
        }

        g.setFont(fontSmall);
        String cpText = reached ? "CHECKPOINT OK" : "CHECKPOINT";
        g.setColor(new Color(20, 24, 36, 160));
        drawCentred(g, cpText, sx + w / 2 + 1, sy - (castle != null ? 34 : 18) + 1);
        g.setColor(reached ? new Color(150, 255, 160) : Color.WHITE);
        drawCentred(g, reached ? "CHECKPOINT OK" : "CHECKPOINT", sx + w / 2,
                sy - (castle != null ? 34 : 18));
    }

    // gambar duri
    private void drawSpikes(Graphics2D g, Map<String, Object> state) {
        Stages.StageSpec stage = currentStage(state);
        for (double[] spike : stage.spikes) {
            if (spike.length < 4) {
                continue;
            }
            int[] screen = camera.toScreen(spike[0], spike[1]);
            int sx = screen[0];
            int sy = screen[1];
            int w = (int) spike[2];
            int h = (int) spike[3];
            if (sx + w < -40 || sx > width + 40) {
                continue;
            }

            BufferedImage spiny = sprite(((System.currentTimeMillis() / 300) % 2 == 0) ? "spiny1" : "spiny2");
            if (spiny != null) {
                int units = Math.max(1, Math.round(w / 32f));
                double unitW = w / (double) units;
                for (int i = 0; i < units; i++) {
                    drawSprite(g, spiny, sx + (int) Math.round((i + 0.5) * unitW), sy + h,
                            Math.max(1.0, unitW / spiny.getWidth()), false, 1f, 0);
                }
                continue;
            }
            g.setColor(COL_SPIKE_BASE);
            g.fillRect(sx, sy + h - 6, w, 6);

            int teeth = Math.max(1, w / 16);
            double toothW = w / (double) teeth;
            Path2D.Double shape = new Path2D.Double();
            shape.moveTo(sx, sy + h);
            for (int i = 0; i < teeth; i++) {
                double left = sx + i * toothW;
                shape.lineTo(left + toothW / 2.0, sy);
                shape.lineTo(left + toothW, sy + h);
            }
            shape.closePath();
            g.setColor(COL_SPIKE);
            g.fill(shape);
            g.setColor(new Color(238, 240, 250));
            g.setStroke(new BasicStroke(1.5f));
            g.draw(shape);
        }
    }

    // gambar bendera finish
    @SuppressWarnings("unchecked")
    private void drawFlag(Graphics2D g, Stages.StageSpec stage, Map<String, Object> state) {
        double fx = stage.flag[0];
        double fy = stage.flag[1];
        double fw = stage.flag[2];
        double fh = stage.flag[3];
        int[] screen = camera.toScreen(fx, fy);
        int sx = screen[0];
        int sy = screen[1];

        BufferedImage pole = sprite("flag_pole");
        boolean useSprites = pole != null && sprite("flag_cloth") != null;
        if (useSprites) {
            Object oldHint = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(pole, sx + 1, sy, 6, (int) fh, null);
            if (oldHint != null) {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, oldHint);
            }
            BufferedImage ball = sprite("flag_ball");
            if (ball != null) {
                drawSprite(g, ball, sx + 4, sy + 6, 2.0, false, 1f, 0);
            }
            BufferedImage base = sprite("block_base");
            if (base != null) {
                drawSprite(g, base, sx + 4, sy + (int) fh + 12, 1.5, false, 1f, 0);
            }
        } else {
        g.setColor(COL_FLAG_POLE);
        g.fillRect(sx, sy, 5, (int) fh);
        g.setColor(new Color(255, 226, 130));
        g.fillOval(sx - 4, sy - 6, 12, 12);
        }

        Map<String, Object> levelInfo = state == null ? null : asMap(state.get("level"));
        int reached = Json.asInt(levelInfo == null ? null : levelInfo.get("flags_reached"), 0);
        int total = state == null ? 2 : Json.asList(state.get("players")).size();
        boolean allReached = reached >= total && total > 0;
        g.setColor(allReached ? COL_OK : COL_FLAG_CLOTH);

        int wave = (int) (Math.sin(System.currentTimeMillis() / 220.0) * 4);
        Path2D.Double cloth = new Path2D.Double();
        cloth.moveTo(sx + 5, sy + 8);
        cloth.lineTo(sx + 5 + (int) fw, sy + 16 + wave);
        cloth.lineTo(sx + 5, sy + 52);
        cloth.closePath();
        if (useSprites) {
            BufferedImage cloth2 = sprite(allReached && sprite("flag_cloth_ok") != null
                    ? "flag_cloth_ok" : "flag_cloth");
            Object oldHint = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(cloth2, sx + 7 + 32, sy + 4 + wave / 2, sx + 7, sy + 36 + wave / 2,
                    0, 0, cloth2.getWidth(), cloth2.getHeight(), null);
            if (oldHint != null) {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, oldHint);
            }
        } else {
            g.fill(cloth);
        }
    }

    // gambar bintang
    private void drawStars(Graphics2D g, Map<String, Object> state) {
        List<Object> stars = state == null ? List.of() : Json.asList(state.get("stars"));
        if (stars.isEmpty()) {
            return;
        }

        double pulse = 0.5 + 0.5 * Math.sin(System.currentTimeMillis() / 260.0);
        int radius = 10 + (int) Math.round(pulse * 3);
        int glowR = radius + 6;

        for (Object item : stars) {
            List<Object> star = Json.asList(item);
            if (star.size() < 2) {
                continue;
            }
            double wx = Json.asDouble(star.get(0), 0) + Config.STAR_WIDTH / 2.0;
            double wy = Json.asDouble(star.get(1), 0) + Config.STAR_HEIGHT / 2.0;
            int[] screen = camera.toScreen(wx, wy);
            int sx = screen[0];
            int sy = screen[1];
            if (sx < -60 || sx > width + 60) {
                continue;
            }

            g.setColor(new Color(COL_STAR_GLOW.getRed(), COL_STAR_GLOW.getGreen(),
                    COL_STAR_GLOW.getBlue(), 70));
            g.fillOval(sx - glowR, sy - glowR, glowR * 2, glowR * 2);

            BufferedImage starSprite = sprite("star");
            if (starSprite != null) {
                double sc = (radius * 2.0 + 4) / starSprite.getHeight();
                drawSprite(g, starSprite, sx, sy + (int) Math.round(starSprite.getHeight() * sc / 2),
                        sc, false, 1f, 0);
                continue;
            }

            double spin = System.currentTimeMillis() / 900.0;
            Path2D.Double points = new Path2D.Double();
            for (int i = 0; i < 10; i++) {
                double angle = spin - Math.PI / 2 + i * Math.PI / 5.0;
                double r = (i % 2 == 0) ? radius : radius * 0.45;
                double px = sx + Math.cos(angle) * r;
                double py = sy + Math.sin(angle) * r;
                if (i == 0) {
                    points.moveTo(px, py);
                } else {
                    points.lineTo(px, py);
                }
            }
            points.closePath();
            g.setColor(COL_STAR);
            g.fill(points);
            g.setColor(COL_STAR_EDGE);
            g.setStroke(new BasicStroke(2));
            g.draw(points);
        }
    }

    // gambar musuh Goomba
    @SuppressWarnings("unchecked")
    private void drawBots(Graphics2D g, Map<String, Object> state) {
        for (Map<String, Object> bot : listOfMaps(state == null ? null : state.get("bots"))) {
            if (!Json.asBool(bot.get("alive"), true)) {
                continue;
            }
            int botId = Json.asInt(bot.get("id"), 0);
            double[] rp = smooth("b" + botId,
                    Json.asDouble(bot.get("x"), 0), Json.asDouble(bot.get("y"), 0));
            int[] screen = camera.toScreen(rp[0], rp[1]);
            int sx = screen[0];
            int sy = screen[1];
            if (sx + Config.BOT_WIDTH < -40 || sx > width + 40) {
                continue;
            }

            int w = Config.BOT_WIDTH;
            int h = Config.BOT_HEIGHT;
            BufferedImage goomba = sprite(((System.currentTimeMillis() / 220) % 2 == 0)
                    ? "goomba1" : "goomba2");
            if (goomba != null) {
                drawSprite(g, goomba, sx + w / 2, sy + h, h / (double) goomba.getHeight(),
                        false, 1f, 0);
                continue;
            }
            g.setColor(COL_BOT_BODY);
            g.fillOval(sx, sy + 4, w, h - 4);
            g.setColor(COL_BOT_DARK);
            g.setStroke(new BasicStroke(3));
            g.drawOval(sx + 3, sy + 6, w - 6, h - 10);

            int eyeY = sy + 14;
            g.setColor(new Color(252, 252, 255));
            g.fillOval(sx + 5, eyeY - 5, 10, 10);
            g.fillOval(sx + 17, eyeY - 5, 10, 10);
            int look = Json.asInt(bot.get("dir"), 1) > 0 ? 2 : -2;
            g.setColor(new Color(24, 18, 34));
            g.fillOval(sx + 10 + look - 2, eyeY - 2, 4, 4);
            g.fillOval(sx + 22 + look - 2, eyeY - 2, 4, 4);

            g.setColor(COL_BOT_DARK);
            g.fillRect(sx + 3, sy + h - 8, 10, 8);
            g.fillRect(sx + w - 13, sy + h - 8, 10, 8);
        }
    }

    // gambar semua pemain
    @SuppressWarnings("unchecked")
    private void drawPlayers(Graphics2D g, Map<String, Object> state, Integer myPlayerId) {
        for (Map<String, Object> player : listOfMaps(state == null ? null : state.get("players"))) {
            int playerId = Json.asInt(player.get("id"), 0);
            int slot = Json.asInt(player.get("slot"), 1);
            int avatar = Json.asInt(player.get("av"), slot);
            Color base = COL_SLOTS[Math.floorMod(slot - 1, COL_SLOTS.length)];

            // karakter sendiri dihaluskan lebih tipis supaya respons tombol terasa cepat
            double factor = (myPlayerId != null && myPlayerId == playerId)
                    ? SELF_INTERP_FACTOR : INTERP_FACTOR;
            double[] rp = smooth("p" + playerId,
                    Json.asDouble(player.get("x"), 0), Json.asDouble(player.get("y"), 0), factor);
            int[] screen = camera.toScreen(rp[0], rp[1]);
            int sx = screen[0];
            int sy = screen[1];
            if (sx + Config.PLAYER_WIDTH < -60 || sx > width + 60) {
                continue;
            }

            int w = Config.PLAYER_WIDTH;
            int h = Config.PLAYER_HEIGHT;
            int alpha = Json.asBool(player.get("alive"), true) ? 255 : 120;
            Color bodyColour = new Color(base.getRed(), base.getGreen(), base.getBlue(), alpha);

            BufferedImage photo = avatarImage(avatar);
            int faceDir = Json.asInt(player.get("face"), 1);
            boolean marioDrawn = drawMarioPlayer(g, playerId,
                    Json.asBool(player.get("ground"), true), faceDir, rp[0],
                    sx, sy, w, h, alpha, photo, slot);

            if (!marioDrawn) {
            g.setColor(bodyColour);
            g.fillRoundRect(sx, sy + 12, w, h - 12, 12, 12);

            int headSize = 24;
            int headX = sx + w / 2 - headSize / 2;
            int headY = sy - 2;
            if (photo != null) {
                Shape oldClip = g.getClip();
                g.setClip(new Ellipse2D.Double(headX, headY, headSize, headSize));
                g.setColor(new Color(20, 24, 36, alpha));
                g.fillOval(headX, headY, headSize, headSize);
                g.drawImage(photo, headX, headY, headSize, headSize, null);
                g.setClip(oldClip);
                g.setColor(new Color(base.getRed(), base.getGreen(), base.getBlue(), alpha));
                g.setStroke(new BasicStroke(2.5f));
                g.drawOval(headX, headY, headSize, headSize);
            } else {
                g.setColor(bodyColour);
                g.fillOval(headX, headY, headSize, headSize);
                int facing = Json.asInt(player.get("face"), 1);
                if (facing == 0) {
                    facing = 1;
                }
                int eyeX = sx + w / 2 + (3 * facing);
                g.setColor(new Color(18, 22, 34, alpha));
                g.fillOval(eyeX - 3, headY + 8, 6, 6);
            }

            g.setColor(new Color(24, 28, 42, alpha));
            g.fillRoundRect(sx + 4, sy + h - 8, 9, 8, 6, 6);
            g.fillRoundRect(sx + w - 13, sy + h - 8, 9, 8, 6, 6);
            }

            if (myPlayerId != null && playerId == myPlayerId) {
                g.setFont(fontSmall);
                g.setColor(new Color(255, 236, 150));
                drawCentred(g, "KAMU", sx + w / 2, sy - 52);
            }

            g.setFont(fontSmall);
            g.setColor(base);
            drawCentred(g, "P" + slot, sx + w / 2, sy + h + 2);
        }
    }

    private static final Map<Character, int[]> PIXEL_FONT = buildPixelFont();

    // bikin tabel huruf pixel 5x7
    private static Map<Character, int[]> buildPixelFont() {
        String[] defs = {
            "0 01110 10001 10011 10101 11001 10001 01110", "1 00100 01100 00100 00100 00100 00100 01110",
            "2 01110 10001 00001 00010 00100 01000 11111", "3 11110 00001 00001 01110 00001 00001 11110",
            "4 00010 00110 01010 10010 11111 00010 00010", "5 11111 10000 11110 00001 00001 10001 01110",
            "6 00110 01000 10000 11110 10001 10001 01110", "7 11111 00001 00010 00100 01000 01000 01000",
            "8 01110 10001 10001 01110 10001 10001 01110", "9 01110 10001 10001 01111 00001 00010 01100",
            "A 01110 10001 10001 11111 10001 10001 10001", "B 11110 10001 10001 11110 10001 10001 11110",
            "C 01110 10001 10000 10000 10000 10001 01110", "D 11100 10010 10001 10001 10001 10010 11100",
            "E 11111 10000 10000 11110 10000 10000 11111", "F 11111 10000 10000 11110 10000 10000 10000",
            "G 01110 10001 10000 10111 10001 10001 01111", "H 10001 10001 10001 11111 10001 10001 10001",
            "I 01110 00100 00100 00100 00100 00100 01110", "J 00111 00010 00010 00010 00010 10010 01100",
            "K 10001 10010 10100 11000 10100 10010 10001", "L 10000 10000 10000 10000 10000 10000 11111",
            "M 10001 11011 10101 10101 10001 10001 10001", "N 10001 10001 11001 10101 10011 10001 10001",
            "O 01110 10001 10001 10001 10001 10001 01110", "P 11110 10001 10001 11110 10000 10000 10000",
            "Q 01110 10001 10001 10001 10101 10010 01101", "R 11110 10001 10001 11110 10100 10010 10001",
            "S 01111 10000 10000 01110 00001 00001 11110", "T 11111 00100 00100 00100 00100 00100 00100",
            "U 10001 10001 10001 10001 10001 10001 01110", "V 10001 10001 10001 10001 10001 01010 00100",
            "W 10001 10001 10001 10101 10101 10101 01010", "X 10001 10001 01010 00100 01010 10001 10001",
            "Y 10001 10001 01010 00100 00100 00100 00100", "Z 11111 00001 00010 00100 01000 10000 11111",
            ". 00000 00000 00000 00000 00000 01100 01100", ": 00000 01100 01100 00000 01100 01100 00000",
            "- 00000 00000 00000 11111 00000 00000 00000", "/ 00001 00010 00010 00100 01000 01000 10000",
            "% 11001 11010 00010 00100 01000 01011 10011", "! 00100 00100 00100 00100 00100 00000 00100",
            "* 00000 00100 10101 01110 10101 00100 00000", "+ 00000 00100 00100 11111 00100 00100 00000",
        };
        Map<Character, int[]> font = new HashMap<>();
        for (String def : defs) {
            String[] parts = def.split(" ");
            int[] rows = new int[7];
            for (int i = 0; i < 7; i++) {
                rows[i] = Integer.parseInt(parts[i + 1], 2);
            }
            font.put(parts[0].charAt(0), rows);
        }
        return font;
    }

    // hitung lebar teks pixel
    private static int pixelTextWidth(String text, int scale) {
        return text.isEmpty() ? 0 : text.length() * 6 * scale - scale;
    }

    // tulis teks pakai font pixel
    private void drawPixelText(Graphics2D g, String text, int x, int y, int scale, Color colour) {
        String upper = text.toUpperCase();
        for (int pass = 0; pass < 2; pass++) {
            g.setColor(pass == 0 ? new Color(0, 0, 0, 200) : colour);
            int off = pass == 0 ? scale : 0;
            int cx = x;
            for (int i = 0; i < upper.length(); i++) {
                int[] rows = PIXEL_FONT.get(upper.charAt(i));
                if (rows != null) {
                    for (int r = 0; r < 7; r++) {
                        for (int c = 0; c < 5; c++) {
                            if ((rows[r] & (1 << (4 - c))) != 0) {
                                g.fillRect(cx + c * scale + off, y + r * scale + off, scale, scale);
                            }
                        }
                    }
                }
                cx += 6 * scale;
            }
        }
    }

    // gambar kotak panel gaya pixel
    private void drawPixelPanel(Graphics2D g, int x, int y, int w, int h) {
        g.setColor(new Color(16, 16, 32, 215));
        g.fillRect(x + 4, y + 4, w - 8, h - 8);
        g.fillRect(x + 2, y + 6, 2, h - 12);
        g.fillRect(x + w - 4, y + 6, 2, h - 12);
        Color border = new Color(248, 248, 248);
        g.setColor(border);
        g.fillRect(x + 4, y, w - 8, 2);
        g.fillRect(x + 4, y + h - 2, w - 8, 2);
        g.fillRect(x, y + 4, 2, h - 8);
        g.fillRect(x + w - 2, y + 4, 2, h - 8);
        g.fillRect(x + 2, y + 2, 2, 2);
        g.fillRect(x + w - 4, y + 2, 2, 2);
        g.fillRect(x + 2, y + h - 4, 2, 2);
        g.fillRect(x + w - 4, y + h - 4, 2, 2);
        g.setColor(new Color(232, 56, 32));
        g.fillRect(x + 6, y + h, w - 12, 2);
    }

    // gambar panel info: stage, skor, bintang, ping
    private void drawHud(Graphics2D g, Map<String, Object> state, Integer myPlayerId, List<String> extra) {
        Object oldAa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        Object oldHint = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);

        final int sc = 2;
        final int rowH = 22;
        final int pad = 12;
        List<Map<String, Object>> players = listOfMaps(state == null ? null : state.get("players"));
        Map<String, Object> stageInfo = state == null ? null : asMap(state.get("stage"));
        Map<String, Object> levelInfo = state == null ? null : asMap(state.get("level"));
        int stageNo = Json.asInt(stageInfo == null ? null : stageInfo.get("n"), 1);
        Stages.StageSpec spec = Stages.get(stageNo);
        boolean cpDone = Json.asBool(stageInfo == null ? null : stageInfo.get("done"), false);
        int deaths = Json.asInt(stageInfo == null ? null : stageInfo.get("deaths"), 0);
        int flags = Json.asInt(levelInfo == null ? null : levelInfo.get("flags_reached"), 0);
        int starsTaken = Json.asInt(levelInfo == null ? null : levelInfo.get("stars_taken"), 0);
        String net = (extra == null || extra.isEmpty()) ? "" : extra.get(0);

        int rows = 1 + players.size() + 1 + 1 + (net.isEmpty() ? 0 : 1);
        int w = 272;
        int h = pad * 2 + rows * rowH - 4;
        int x0 = 10;
        int y0 = 10;
        drawPixelPanel(g, x0, y0, w, h);

        int x = x0 + pad;
        int y = y0 + pad;
        BufferedImage starIcon = sprite("star");
        BufferedImage flagIcon = sprite("flag_cloth");
        Color yellow = new Color(252, 216, 68);
        Color white = new Color(248, 248, 248);
        Color dim = new Color(170, 178, 205);

        drawPixelText(g, "STAGE " + stageNo + "/" + Stages.count(), x, y, sc, yellow);
        String nm = spec.name == null ? "" : spec.name;
        int dash = nm.indexOf(" - ");
        if (dash >= 0) {
            nm = nm.substring(dash + 3);
        }
        if (nm.length() > 10) {
            nm = nm.substring(0, 10);
        }
        drawPixelText(g, nm, x0 + w - pad - pixelTextWidth(nm, sc), y, sc, dim);
        y += rowH;

        for (Map<String, Object> p : players) {
            int slot = Json.asInt(p.get("slot"), 1);
            boolean me = myPlayerId != null && Json.asInt(p.get("id"), -1) == myPlayerId;
            boolean alive = Json.asBool(p.get("alive"), true);
            Color base = COL_SLOTS[Math.floorMod(slot - 1, COL_SLOTS.length)];
            BufferedImage face = avatarImage(Json.asInt(p.get("av"), slot));
            int fs = 18;
            Shape oldClip = g.getClip();
            g.setColor(alive ? base : new Color(90, 90, 100));
            g.fillRect(x - 2, y - 3, fs + 4, fs + 4);
            if (face != null) {
                g.drawImage(face, x, y - 1, fs, fs, null);
            }
            if (!alive) {
                g.setColor(new Color(0, 0, 0, 150));
                g.fillRect(x, y - 1, fs, fs);
            }
            g.setClip(oldClip);
            int tx = x + fs + 8;
            drawPixelText(g, "P" + slot + (me ? "*" : ""), tx, y, sc, alive ? white : dim);
            String score = String.valueOf(Json.asInt(p.get("score"), 0));
            drawPixelText(g, score, tx + 52, y, sc, alive ? yellow : dim);
            int ix = tx + 52 + 5 * 12 + 4;
            if (starIcon != null) {
                g.drawImage(starIcon, ix, y - 2, 14, 16, null);
            }
            drawPixelText(g, "X" + Json.asInt(p.get("stars"), 0), ix + 18, y, sc, alive ? white : dim);
            if (Json.asBool(p.get("flag"), false) && flagIcon != null) {
                g.drawImage(flagIcon, x0 + w - pad - 16, y - 2, 16, 16, null);
            } else if (!alive) {
                drawPixelText(g, "X", x0 + w - pad - 10, y, sc, new Color(232, 56, 32));
            }
            y += rowH;
        }

        if (starIcon != null) {
            g.drawImage(starIcon, x, y - 2, 14, 16, null);
        }
        drawPixelText(g, starsTaken + "/" + spec.stars.length, x + 20, y, sc, white);
        int fx = x + 20 + 5 * 12 + 14;
        if (flagIcon != null) {
            g.drawImage(flagIcon, fx, y - 2, 16, 16, null);
        }
        drawPixelText(g, flags + "/" + players.size(), fx + 22, y, sc, white);
        y += rowH;

        drawPixelText(g, cpDone ? "CHECKPOINT OK" : "CHECKPOINT", x, y, sc,
                cpDone ? new Color(120, 232, 130) : dim);
        String death = "X" + deaths;
        drawPixelText(g, death, x0 + w - pad - pixelTextWidth(death, sc), y, sc,
                deaths > 0 ? new Color(255, 120, 100) : dim);
        y += rowH;

        if (!net.isEmpty()) {
            drawPixelText(g, net, x, y, sc, dim);
        }

        if (oldAa != null) {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, oldAa);
        }
        if (oldHint != null) {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, oldHint);
        }
    }

    // gambar kotak pesan di tengah layar
    private void drawOverlay(Graphics2D g, List<String> lines) {
        int boxW = 620;
        int boxH = 60 + 30 * lines.size();
        int boxX = width / 2 - boxW / 2;
        int boxY = height / 2 - boxH / 2;

        g.setColor(new Color(COL_PANEL.getRed(), COL_PANEL.getGreen(), COL_PANEL.getBlue(), 235));
        g.fillRoundRect(boxX, boxY, boxW, boxH, 16, 16);
        g.setColor(new Color(90, 110, 160));
        g.setStroke(new BasicStroke(2));
        g.drawRoundRect(boxX, boxY, boxW, boxH, 16, 16);

        int y = boxY + 26;
        for (int index = 0; index < lines.size(); index++) {
            String line = lines.get(index);
            g.setFont(index == 0 ? fontBig : fontBody);
            g.setColor(index == 0 ? COL_OK : COL_TEXT);
            int textWidth = g.getFontMetrics().stringWidth(line);
            g.drawString(line, width / 2 - textWidth / 2, y + g.getFontMetrics().getAscent());
            y += index == 0 ? 34 : 28;
        }
    }

    // gambar layar menu biasa
    public void drawMenu(Graphics2D g, String title, List<String> lines, String footer, boolean error) {
        drawMenu(g, title, lines, footer, error, 150, 240);
    }

    // gambar layar pilih karakter
    public void drawLoadoutMenu(Graphics2D g, String title, List<String> lines, String footer,
                                boolean error, int selectedAvatar, java.util.Set<Integer> taken) {
        drawMenu(g, title, lines, footer, error, 36, 384);

        int count = Config.AVATAR_COUNT;
        int card = 112;
        int gap = 16;
        int totalW = count * card + (count - 1) * gap;
        int x0 = width / 2 - totalW / 2;
        int y0 = 112;
        for (int i = 1; i <= count; i++) {
            int cx = x0 + (i - 1) * (card + gap);
            boolean sel = i == selectedAvatar;
            boolean used = taken != null && taken.contains(i);
            g.setColor(sel ? new Color(255, 214, 74) : new Color(70, 78, 104));
            g.fillRoundRect(cx - 5, y0 - 5, card + 10, card + 10, 18, 18);
            g.setColor(COL_PANEL);
            g.fillRoundRect(cx, y0, card, card, 14, 14);
            BufferedImage photo = avatarImage(i);
            if (photo != null) {
                Shape oldClip = g.getClip();
                g.setClip(new java.awt.geom.RoundRectangle2D.Double(cx, y0, card, card, 14, 14));
                g.drawImage(photo, cx, y0, card, card, null);
                g.setClip(oldClip);
            }
            if (used) {
                g.setColor(new Color(10, 12, 24, 190));
                g.fillRoundRect(cx, y0, card, card, 14, 14);
                g.setColor(new Color(232, 56, 32));
                g.setStroke(new BasicStroke(4f));
                g.drawLine(cx + 20, y0 + 20, cx + card - 20, y0 + card - 20);
                g.drawLine(cx + card - 20, y0 + 20, cx + 20, y0 + card - 20);
                String label = "DIPAKAI";
                int lw = pixelTextWidth(label, 2);
                Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
                g.setColor(new Color(10, 12, 24, 220));
                g.fillRect(cx + card / 2 - lw / 2 - 4, y0 + card - 26, lw + 8, 20);
                drawPixelText(g, label, cx + card / 2 - lw / 2, y0 + card - 22, 2, new Color(255, 120, 100));
                if (aa != null) {
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
                }
            }
            g.setFont(fontSmall);
            g.setColor(used ? new Color(110, 116, 138) : sel ? new Color(255, 236, 150) : COL_TEXT_DIM);
            drawCentred(g, String.valueOf(i), cx + card / 2, y0 + card + 10);
        }

        int px = width / 2;
        boolean walk = (System.currentTimeMillis() / 250) % 2 == 0;
        BufferedImage body = sprite(walk ? "mario_walk2" : "mario_stand");
        if (body != null) {
            double scale = 2.3;
            int feet = 352;
            drawSprite(g, body, px, feet, scale, true, 1f, 13);
            int d = 64;
            int bodyTop = feet - (int) Math.round((body.getHeight() - 13) * scale);
            drawFaceHead(g, avatarImage(selectedAvatar), px, bodyTop - d + 16, d, false, 255, new Color(228, 52, 24));
        }
    }

    // tulis teks dengan bayangan biar kebaca
    private void shadowString(Graphics2D g, String text, int x, int y) {
        Color c = g.getColor();
        g.setColor(new Color(10, 14, 30, 200));
        g.drawString(text, x + 2, y + 2);
        g.setColor(c);
        g.drawString(text, x, y);
    }

    // drawMenu versi lengkap dengan posisi judul dan teks
    private void drawMenu(Graphics2D g, String title, List<String> lines, String footer,
                          boolean error, int titleY, int linesY) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.drawImage(sky, 0, 0, null);
        int hillOffset = -((int) (System.currentTimeMillis() / 120) % Math.max(1, Stages.WORLD_WIDTH));
        g.drawImage(hills, hillOffset, 0, null);

        BufferedImage logo = uiImage("logo");
        boolean logoTitle = logo != null && "NDBS ARENA".equals(title);

        // jarak antar baris: rapatkan kalau isinya kebanyakan biar nggak keluar layar
        int areaTop = 50;
        int areaBottom = height - 75;
        int lineH = 32;
        int titleBlock = logoTitle ? 0 : 60;
        int maxLineH = (areaBottom - areaTop - titleBlock - 16) / Math.max(1, lines.size());
        lineH = Math.max(22, Math.min(lineH, maxLineH));
        // kalau konten nggak muat di posisi bawaan, taruh judul + panel di tengah vertikal
        if (!logoTitle && linesY + lines.size() * lineH + 16 > areaBottom) {
            int block = titleBlock + lines.size() * lineH + 16;
            titleY = areaTop + Math.max(0, (areaBottom - areaTop - block) / 2);
            linesY = titleY + titleBlock + 10;
        }
        if (logoTitle) {
            int lh = 84;
            int lw = (int) Math.round(logo.getWidth() * lh / (double) logo.getHeight()) + 2 * Math.max(8, lh / 6);
            drawLogoBadge(g, width / 2 - lw / 2, 62, lh);
        } else {
            if (logo != null) {
                drawLogoBadge(g, 10, 10, 30);
            }
            g.setFont(fontBig);
            g.setColor(error ? COL_WARN : COL_TEXT);
            int titleWidth = g.getFontMetrics().stringWidth(title);
            shadowString(g, title, width / 2 - titleWidth / 2, titleY + g.getFontMetrics().getAscent());
        }

        int y = linesY;
        g.setFont(fontBody);
        if (!lines.isEmpty()) {
            int maxW = 0;
            for (String line : lines) {
                maxW = Math.max(maxW, g.getFontMetrics().stringWidth(line));
            }
            int pw = Math.min(width - 20, maxW + 56);
            int ph = lines.size() * lineH + 16;
            Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
            drawPixelPanel(g, width / 2 - pw / 2, y - 10, pw, ph);
            if (aa != null) {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
            }
        }
        for (String line : lines) {
            g.setColor(line.startsWith("  ") ? COL_OK : COL_TEXT);
            int lineWidth = g.getFontMetrics().stringWidth(line);
            shadowString(g, line, width / 2 - lineWidth / 2, y + g.getFontMetrics().getAscent());
            y += lineH;
        }

        if (footer != null && !footer.isEmpty()) {
            g.setFont(fontSmall);
            g.setColor(new Color(225, 230, 245));
            int footerWidth = g.getFontMetrics().stringWidth(footer);
            shadowString(g, footer, width / 2 - footerWidth / 2, height - 60 + g.getFontMetrics().getAscent());
        }
    }

    // tulis teks rata tengah
    private void drawCentred(Graphics2D g, String text, int centreX, int topY) {
        int textWidth = g.getFontMetrics().stringWidth(text);
        g.drawString(text, centreX - textWidth / 2, topY + g.getFontMetrics().getAscent());
    }

    // ubah object jadi Map kalau memang Map
    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return (value instanceof Map) ? (Map<String, Object>) value : null;
    }

    // ubah object jadi list berisi Map
    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> listOfMaps(Object value) {
        List<Map<String, Object>> result = new ArrayList<>();
        if (value instanceof List) {
            for (Object item : (List<Object>) value) {
                if (item instanceof Map) {
                    result.add((Map<String, Object>) item);
                }
            }
        }
        return result;
    }
}
