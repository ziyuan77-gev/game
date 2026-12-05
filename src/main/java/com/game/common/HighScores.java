package com.game.common;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * Tiny persistent score board. Scores are stored in the user's home directory so
 * the packaged jar is fully self-contained and writable even when installed
 * somewhere read-only.
 */
public final class HighScores {

    private static final Path FILE = Paths.get(
            System.getProperty("user.home", "."), ".casual-games", "scores.properties");
    private static final Properties VALUES = new Properties();

    static {
        load();
    }

    private HighScores() {
    }

    private static void load() {
        try {
            if (Files.isRegularFile(FILE)) {
                try (InputStream in = Files.newInputStream(FILE)) {
                    VALUES.load(in);
                }
            }
        } catch (IOException | SecurityException ignored) {
            // A missing score file is perfectly fine.
        }
    }

    public static synchronized int best(String game) {
        try {
            return Integer.parseInt(VALUES.getProperty(game, "0").trim());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    /**
     * Stores the score if it beats the previous best and returns the best score
     * known afterwards.
     */
    public static synchronized int submit(String game, int score) {
        int best = best(game);
        if (score > best) {
            VALUES.setProperty(game, Integer.toString(score));
            save();
            return score;
        }
        return best;
    }

    /** Best time in milliseconds; 0 means no time has been recorded yet. */
    public static synchronized long bestTime(String game) {
        try {
            long value = Long.parseLong(VALUES.getProperty(game + "_time_ms", "0").trim());
            return Math.max(0, value);
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    /** Stores a time if it is faster than the previous best time. */
    public static synchronized long submitTime(String game, long millis) {
        long best = bestTime(game);
        long safe = Math.max(1, millis);
        if (best == 0 || safe < best) {
            VALUES.setProperty(game + "_time_ms", Long.toString(safe));
            save();
            return safe;
        }
        return best;
    }

    private static void save() {
        try {
            Files.createDirectories(FILE.getParent());
            try (OutputStream out = Files.newOutputStream(FILE)) {
                VALUES.store(out, "Casual games high scores");
            }
        } catch (IOException | SecurityException ignored) {
            // Scores are a nice-to-have; never break the game because of IO.
        }
    }
}
