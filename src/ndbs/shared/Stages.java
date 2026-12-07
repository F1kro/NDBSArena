package ndbs.shared;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// data tiga stage permainan
public final class Stages {
    private Stages() {}

    public static final int WORLD_WIDTH = 2400;
    public static final int WORLD_HEIGHT = 720;

    public static final double GROUND_Y = 648.0;

    private static final double[][] WALLS = {
            {-40.0, 0.0, 40.0, WORLD_HEIGHT},
            {WORLD_WIDTH, 0.0, 40.0, WORLD_HEIGHT},
    };

    private static final double GROUND_SLAB = WORLD_HEIGHT - GROUND_Y;

    // bikin balok tanah dari x awal sampai x akhir
    private static double[] ground(double x0, double x1) {
        return new double[] {x0, GROUND_Y, x1 - x0, GROUND_SLAB};
    }

    // isi satu stage
    public static final class StageSpec {
        public final int number;
        public final String name;
        public final String tagline;

        public final double[][] platforms;
        public final double[][] pits;
        public final double[][] spikes;
        public final double[] checkpoint;
        public final double[] flag;
        public final Map<Integer, double[]> spawns;
        public final List<BotSpec> bots;
        public final double[][] stars;
        public final double botSpeed;

        // simpan semua data satu stage
        StageSpec(int number, String name, String tagline,
                  double[][] platforms, double[][] pits, double[][] spikes,
                  double[] checkpoint, double[] flag,
                  Map<Integer, double[]> spawns, List<BotSpec> bots,
                  double[][] stars, double botSpeed) {
            this.number = number;
            this.name = name;
            this.tagline = tagline;
            this.platforms = platforms;
            this.pits = pits;
            this.spikes = spikes;
            this.checkpoint = checkpoint;
            this.flag = flag;
            this.spawns = spawns;
            this.bots = bots;
            this.stars = stars;
            this.botSpeed = botSpeed;
        }
    }

    // pengaturan awal satu bot
    public static final class BotSpec {
        public final int id;
        public final double x;
        public final double y;
        public final double patrolMin;
        public final double patrolMax;
        public final int direction;
        public final double speed;

        // simpan posisi dan jalur patroli bot
        public BotSpec(int id, double x, double y, double patrolMin, double patrolMax,
                       int direction, double speed) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.patrolMin = patrolMin;
            this.patrolMax = patrolMax;
            this.direction = direction;
            this.speed = speed;
        }
    }

    private static final double[][] S1_PLATFORMS = {
            ground(0.0, 780.0),
            ground(860.0, 1500.0),
            ground(1590.0, WORLD_WIDTH),

            {120.0, 560.0, 160.0, 24.0},
            {305.0, 470.0, 140.0, 24.0},
            {470.0, 430.0, 130.0, 24.0},

            {1790.0, 560.0, 140.0, 24.0},
            {1955.0, 470.0, 140.0, 24.0},
            {2120.0, 430.0, 140.0, 24.0},
    };
    private static final double[][] S1_PITS = {
            {780.0, 860.0},
            {1500.0, 1590.0},
    };
    private static final double[][] S1_SPIKES = {};
    private static final double[] S1_CHECKPOINT = {1150.0, GROUND_Y - 64.0, 40.0, 64.0};
    private static final double[] S1_FLAG = {2300.0, 552.0, 36.0, 96.0};
    private static final Map<Integer, double[]> S1_SPAWNS = spawns(100.0);
    private static final List<BotSpec> S1_BOTS = new ArrayList<>();
    static {
        S1_BOTS.add(new BotSpec(1, 380.0, 470.0 - 32.0, 310.0, 440.0, 1, 0.85));
        S1_BOTS.add(new BotSpec(2, 1855.0, 560.0 - 32.0, 1800.0, 1920.0, -1, 0.85));
    }
    private static final double[][] S1_STARS = {
            {200.0, 560.0 - 56.0},
            {430.0, 470.0 - 56.0},
            {505.0, 430.0 - 56.0},
            {820.0, GROUND_Y - 80.0},
            {1535.0, GROUND_Y - 80.0},
            {1860.0, 560.0 - 56.0},
            {1990.0, 470.0 - 56.0},
            {2180.0, 430.0 - 56.0},
            {2100.0, GROUND_Y - 58.0},
    };

    public static final StageSpec STAGE_1 = new StageSpec(
            1, "Stage 1 - The Gap", "Dua jurang, dua bot lambat",
            concat(S1_PLATFORMS, WALLS), S1_PITS, S1_SPIKES,
            S1_CHECKPOINT, S1_FLAG, S1_SPAWNS, S1_BOTS, S1_STARS, 0.85);

    private static final double[][] S2_PLATFORMS = {
            ground(0.0, 700.0),
            ground(800.0, 1480.0),
            ground(1590.0, WORLD_WIDTH),

            {160.0, 560.0, 150.0, 24.0},
            {330.0, 470.0, 120.0, 24.0},
            {470.0, 430.0, 120.0, 24.0},

            {1880.0, 560.0, 80.0, 24.0},
            {1975.0, 470.0, 80.0, 24.0},
    };
    private static final double[][] S2_PITS = {
            {700.0, 800.0},
            {1480.0, 1590.0},
    };
    private static final double[][] S2_SPIKES = {
            {960.0, GROUND_Y - 16.0, 48.0, 16.0},
            {1210.0, GROUND_Y - 16.0, 40.0, 16.0},
            {1690.0, GROUND_Y - 16.0, 44.0, 16.0},
            {2100.0, GROUND_Y - 16.0, 50.0, 16.0},
    };
    private static final double[] S2_CHECKPOINT = {1050.0, GROUND_Y - 64.0, 40.0, 64.0};
    private static final double[] S2_FLAG = {2300.0, 552.0, 36.0, 96.0};
    private static final Map<Integer, double[]> S2_SPAWNS = spawns(100.0);
    private static final List<BotSpec> S2_BOTS = new ArrayList<>();
    static {
        S2_BOTS.add(new BotSpec(1, 2000.0, 470.0 - 32.0, 1980.0, 2020.0, 1, 1.10));
        S2_BOTS.add(new BotSpec(2, 1905.0, 560.0 - 32.0, 1885.0, 1925.0, -1, 1.10));
        S2_BOTS.add(new BotSpec(3, 360.0, 470.0 - 32.0, 330.0, 450.0, 1, 1.10));
        S2_BOTS.add(new BotSpec(4, 860.0, GROUND_Y - 32.0, 797.0, 906.0, -1, 1.10));
    }
    private static final double[][] S2_STARS = {
            {205.0, 560.0 - 56.0},
            {380.0, 470.0 - 56.0},
            {510.0, 430.0 - 56.0},
            {750.0, GROUND_Y - 80.0},
            {1120.0, GROUND_Y - 58.0},
            {1515.0, GROUND_Y - 80.0},
            {1935.0, 560.0 - 56.0},
            {2010.0, 470.0 - 56.0},
            {2150.0, GROUND_Y - 58.0},
    };

    public static final StageSpec STAGE_2 = new StageSpec(
            2, "Stage 2 - Spike Run", "Spike di jalur tanah, bot 1.1x lebih cepat",
            concat(S2_PLATFORMS, WALLS), S2_PITS, S2_SPIKES,
            S2_CHECKPOINT, S2_FLAG, S2_SPAWNS, S2_BOTS, S2_STARS, 1.10);

    private static final double[][] S3_PLATFORMS = {
            ground(0.0, 600.0),
            ground(720.0, 1100.0),
            ground(1200.0, 1640.0),
            ground(1740.0, WORLD_WIDTH),

            {20.0, 560.0, 110.0, 24.0},
            {140.0, 470.0, 95.0, 24.0},

            {1250.0, 560.0, 110.0, 24.0},

            {2190.0, 560.0, 110.0, 24.0},
            {2310.0, 470.0, 80.0, 24.0},
    };
    private static final double[][] S3_PITS = {
            {600.0, 720.0},
            {1100.0, 1200.0},
            {1640.0, 1740.0},
    };
    private static final double[][] S3_SPIKES = {
            {250.0, GROUND_Y - 16.0, 36.0, 16.0},
            {470.0, GROUND_Y - 16.0, 44.0, 16.0},
            {870.0, GROUND_Y - 16.0, 44.0, 16.0},
            {1480.0, GROUND_Y - 16.0, 44.0, 16.0},
            {1900.0, GROUND_Y - 16.0, 44.0, 16.0},
    };
    private static final double[] S3_CHECKPOINT = {1280.0, GROUND_Y - 64.0, 40.0, 64.0};
    private static final double[] S3_FLAG = {2350.0, 552.0, 36.0, 96.0};
    private static final Map<Integer, double[]> S3_SPAWNS = spawns(100.0);
    private static final List<BotSpec> S3_BOTS = new ArrayList<>();
    static {
        S3_BOTS.add(new BotSpec(1, 60.0, 560.0 - 32.0, 25.0, 90.0, 1, 1.20));
        S3_BOTS.add(new BotSpec(2, 2220.0, 560.0 - 32.0, 2200.0, 2250.0, 1, 1.25));
        S3_BOTS.add(new BotSpec(3, 185.0, 470.0 - 32.0, 150.0, 200.0, 1, 1.25));
        S3_BOTS.add(new BotSpec(4, 1320.0, 560.0 - 32.0, 1310.0, 1328.0, -1, 1.30));
        S3_BOTS.add(new BotSpec(5, 2335.0, 470.0 - 32.0, 2320.0, 2350.0, -1, 1.25));
        S3_BOTS.add(new BotSpec(6, 1280.0, 560.0 - 32.0, 1260.0, 1300.0, 1, 1.30));
    }
    private static final double[][] S3_STARS = {
            {60.0, 560.0 - 56.0},
            {180.0, 470.0 - 56.0},
            {680.0, GROUND_Y - 80.0},
            {1290.0, 560.0 - 56.0},
            {1345.0, 560.0 - 56.0},
            {1550.0, GROUND_Y - 58.0},
            {2230.0, 560.0 - 56.0},
            {2330.0, 470.0 - 56.0},
            {2260.0, GROUND_Y - 58.0},
    };

    public static final StageSpec STAGE_3 = new StageSpec(
            3, "Stage 3 - The Gauntlet", "Jurang 120 px, 5 spike, 6 bot 1.25x",
            concat(S3_PLATFORMS, WALLS), S3_PITS, S3_SPIKES,
            S3_CHECKPOINT, S3_FLAG, S3_SPAWNS, S3_BOTS, S3_STARS, 1.25);

    private static final StageSpec[] ALL = {STAGE_1, STAGE_2, STAGE_3};

    // jumlah stage
    public static int count() {
        return ALL.length;
    }

    // ambil stage dari nomornya
    public static StageSpec get(int stageNumber) {
        int idx = stageNumber - 1;
        if (idx < 0) {
            idx = 0;
        }
        if (idx >= ALL.length) {
            idx = ALL.length - 1;
        }
        return ALL[idx];
    }

    // cek ini stage terakhir
    public static boolean isLast(int stageNumber) {
        return stageNumber >= ALL.length;
    }

    // titik muncul pemain di checkpoint
    public static double[] checkpointSpawn(StageSpec stage, int slot) {
        int index = Math.max(1, slot) - 1;
        double x = stage.checkpoint[0] + index * 28.0;
        return new double[] {x, GROUND_Y - Config.PLAYER_HEIGHT};
    }

    // titik muncul awal pemain
    public static double[] spawnFor(StageSpec stage, int slot) {
        double[] spawn = stage.spawns.get(slot);
        if (spawn == null) {
            spawn = stage.spawns.get(1);
        }
        return spawn;
    }

    // bikin daftar titik spawn
    private static Map<Integer, double[]> spawns(double firstX) {
        Map<Integer, double[]> map = new LinkedHashMap<>();
        for (int slot = 1; slot <= Config.MAX_PARTY_SIZE; slot++) {
            map.put(slot, new double[] {firstX + (slot - 1) * 52.0,
                    GROUND_Y - Config.PLAYER_HEIGHT});
        }
        return map;
    }

    // gabung dua array
    private static double[][] concat(double[][] a, double[][] b) {
        double[][] out = new double[a.length + b.length][];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }
}
