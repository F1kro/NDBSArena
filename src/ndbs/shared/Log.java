package ndbs.shared;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

// pencatat log sederhana
public final class Log {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final String name;

    // simpan nama logger
    private Log(String name) {
        this.name = name;
    }

    // bikin logger dengan nama tertentu
    public static Log of(String name) {
        return new Log(name);
    }

    // catat info biasa
    public void info(String message) {
        print("INFO", message, false);
    }

    // catat peringatan
    public void warn(String message) {
        print("WARN", message, true);
    }

    // catat error
    public void error(String message) {
        print("ERROR", message, true);
    }

    // catat error beserta penyebabnya
    public void error(String message, Throwable cause) {
        print("ERROR", message + " -> " + cause, true);
    }

    // catat info buat debugging
    public void debug(String message) {
        if (Boolean.getBoolean("ndbs.debug")) {
            print("DEBUG", message, false);
        }
    }

    // cetak satu baris log
    private void print(String level, String message, boolean toErr) {
        String line = LocalTime.now().format(TIME) + " [" + String.format("%-5s", level) + "] "
                + name + ": " + message;
        if (toErr) {
            System.err.println(line);
        } else {
            System.out.println(line);
        }
    }
}
