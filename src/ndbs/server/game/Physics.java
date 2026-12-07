package ndbs.server.game;

import ndbs.server.game.Entities.PlayerState;
import ndbs.shared.Config;

// fisika sederhana: gerak, tabrakan, lompat
public final class Physics {
    // kelas utilitas, nggak perlu dibikin objeknya
    private Physics() {}

    // cek dua kotak tumpang tindih
    public static boolean aabbOverlap(double[] a, double[] b) {
        return (a[0] < b[0] + b[2]) && (a[0] + a[2] > b[0])
                && (a[1] < b[1] + b[3]) && (a[1] + a[3] > b[1]);
    }

    // gerakin pemain sambil ngecek tabrakan platform
    public static double[] moveAndCollide(PlayerState body, double vx, double vy,
                                          double[][] platforms, double dt) {
        boolean onGround = false;

        body.x += vx * dt;
        for (double[] platform : platforms) {
            if (aabbOverlap(body.rect(), platform)) {
                if (vx > 0) {
                    body.x = platform[0] - body.width;
                } else if (vx < 0) {
                    body.x = platform[0] + platform[2];
                }
                vx = 0.0;
            }
        }

        body.y += vy * dt;
        for (double[] platform : platforms) {
            if (aabbOverlap(body.rect(), platform)) {
                if (vy > 0) {
                    body.y = platform[1] - body.height;
                    onGround = true;
                    vy = 0.0;
                } else if (vy < 0) {
                    body.y = platform[1] + platform[3];
                    vy = 0.0;
                }
            }
        }

        return new double[] {vx, vy, onGround ? 1.0 : 0.0};
    }

    // terapin gravitasi, input, dan lompat ke pemain
    public static void applyPlayerPhysics(PlayerState player, double[][] platforms, double dt) {
        int direction = 0;
        if (player.inputLeft && !player.inputRight) {
            direction = -1;
        } else if (player.inputRight && !player.inputLeft) {
            direction = 1;
        }

        player.vx = direction * Config.PLAYER_MOVE_SPEED;
        if (direction != 0) {
            player.facing = direction;
        }

        player.vy += Config.GRAVITY * dt;

        if (player.inputJump && player.onGround) {
            player.vy = -Config.PLAYER_JUMP_SPEED;
        }

        player.vy = Math.min(player.vy, 1400.0);

        double[] result = moveAndCollide(player, player.vx, player.vy, platforms, dt);
        player.vx = result[0];
        player.vy = result[1];
        player.onGround = result[2] != 0.0;

        player.inputJump = false;
    }

    // cek pemain jatuh ke jurang mana pun
    public static boolean isInAnyPit(PlayerState body, double[][] pits, int worldHeight) {
        if (pits == null || pits.length == 0) {
            return false;
        }
        double centerX = body.x + body.width / 2.0;
        if (body.y + body.height < worldHeight - 1) {
            return false;
        }
        for (double[] pit : pits) {
            if (pit != null && pit.length >= 2 && pit[0] <= centerX && centerX <= pit[1]) {
                return true;
            }
        }
        return false;
    }

    // cek pemain kena duri
    public static boolean touchesSpike(PlayerState body, double[][] spikes) {
        if (spikes == null || spikes.length == 0) {
            return false;
        }
        double[] rect = body.rect();
        for (double[] spike : spikes) {
            if (spike != null && spike.length >= 4 && aabbOverlap(rect, spike)) {
                return true;
            }
        }
        return false;
    }

    // cek pemain masuk area checkpoint
    public static boolean touchesCheckpoint(PlayerState body, double[] checkpoint) {
        if (checkpoint == null || checkpoint.length < 4) {
            return false;
        }
        double pad = Config.CHECKPOINT_TOUCH_PAD;
        double[] padded = {
                checkpoint[0] - pad,
                checkpoint[1] - pad,
                checkpoint[2] + pad * 2.0,
                checkpoint[3] + pad * 2.0,
        };
        return aabbOverlap(body.rect(), padded);
    }
}
