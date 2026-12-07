package ndbs.client;

import ndbs.shared.Config;
import ndbs.shared.Log;

import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;
import java.io.File;
import java.util.HashMap;
import java.util.Map;

// musik latar dan efek suara
public final class Sfx {
    private static final Log log = Log.of("ndbs.sfx");

    private static final String[][] EFFECTS = {
            {"jump", "smb_jump-small.wav"}, {"coin", "smb_coin.wav"}, {"stomp", "smb_stomp.wav"},
            {"die", "smb_mariodie.wav"}, {"gameover", "smb_gameover.wav"},
            {"clear", "smb_stage_clear.wav"}, {"pause", "smb_pause.wav"}, {"kick", "smb_kick.wav"},
    };
    private static final String MUSIC_FILE = "theme_ground.wav";

    private static final Map<String, Clip> clips = new HashMap<>();
    private static volatile Clip music;
    private static volatile boolean muted = false;
    private static volatile boolean started = false;

    // kelas utilitas, nggak perlu dibikin objeknya
    private Sfx() {}

    // muat semua suara di background lalu mulai musik
    public static synchronized void init() {
        if (started) {
            return;
        }
        started = true;
        Thread loader = new Thread(Sfx::loadAll, "sfx-loader");
        loader.setDaemon(true);
        loader.start();
    }

    // baca semua file suara dari folder audio
    private static void loadAll() {
        File dir = new File(Config.AUDIO_DIR);
        if (!dir.isDirectory()) {
            log.warn("Folder audio tidak ada (" + dir + "), game berjalan tanpa suara");
            return;
        }
        for (String[] effect : EFFECTS) {
            Clip clip = open(new File(dir, effect[1]), -2f);
            if (clip != null) {
                synchronized (clips) {
                    clips.put(effect[0], clip);
                }
            }
        }
        Clip theme = open(new File(dir, MUSIC_FILE), -9f);
        if (theme != null) {
            music = theme;
            if (!muted) {
                theme.loop(Clip.LOOP_CONTINUOUSLY);
            }
        }
    }

    // buka satu file wav jadi Clip dengan volume tertentu
    private static Clip open(File file, float gainDb) {
        if (!file.isFile()) {
            return null;
        }
        try (AudioInputStream in = AudioSystem.getAudioInputStream(file)) {
            Clip clip = AudioSystem.getClip();
            clip.open(in);
            if (clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                ((FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN)).setValue(gainDb);
            }
            return clip;
        } catch (Exception e) {
            log.warn("Gagal memuat " + file.getName() + ": " + e);
            return null;
        }
    }

    // bunyiin satu efek dari awal
    public static void play(String name) {
        if (muted) {
            return;
        }
        Clip clip;
        synchronized (clips) {
            clip = clips.get(name);
        }
        if (clip == null) {
            return;
        }
        try {
            clip.stop();
            clip.setFramePosition(0);
            clip.start();
        } catch (Exception ignored) {
        }
    }

    // bisu atau nyalain suara
    public static boolean toggleMute() {
        muted = !muted;
        Clip m = music;
        try {
            if (m != null) {
                if (muted) {
                    m.stop();
                } else {
                    m.loop(Clip.LOOP_CONTINUOUSLY);
                }
            }
        } catch (Exception ignored) {
        }
        return muted;
    }

    // berhentiin dan tutup semua suara
    public static void shutdown() {
        try {
            Clip m = music;
            if (m != null) {
                m.stop();
                m.close();
            }
            synchronized (clips) {
                for (Clip c : clips.values()) {
                    c.stop();
                    c.close();
                }
            }
        } catch (Exception ignored) {
        }
    }
}
