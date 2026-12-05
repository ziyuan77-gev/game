package com.game.ai;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * Persistent AI preferences. The DeepSeek key is stored locally in the user's
 * home directory and is only sent to the API endpoint by DeepSeekClient.
 */
public final class AiSettings {

    public enum Engine {
        BUILTIN("内置简易 AI"),
        DEEPSEEK("DeepSeek API");

        public final String label;

        Engine(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private static final Path FILE = Paths.get(
            System.getProperty("user.home", "."), ".casual-games", "ai.properties");
    private static final Properties VALUES = new Properties();

    private static Engine engine = Engine.BUILTIN;
    private static String apiKey = "";
    private static String model = "deepseek-chat";
    private static String thinking = "balanced";

    static {
        load();
    }

    private AiSettings() {
    }

    private static void load() {
        try {
            if (Files.isRegularFile(FILE)) {
                try (InputStream in = Files.newInputStream(FILE)) {
                    VALUES.load(in);
                }
                String engineValue = VALUES.getProperty("engine", "builtin");
                engine = "deepseek".equalsIgnoreCase(engineValue)
                        ? Engine.DEEPSEEK : Engine.BUILTIN;
                apiKey = VALUES.getProperty("apiKey", "").trim();
                model = VALUES.getProperty("model", "deepseek-chat").trim();
                thinking = VALUES.getProperty("thinking", "balanced").trim();
                if (!"fast".equals(thinking) && !"balanced".equals(thinking)
                        && !"deep".equals(thinking)) {
                    thinking = "balanced";
                }
            }
        } catch (IOException | SecurityException ignored) {
            // Defaults are fine.
        }
    }

    public static synchronized Engine getEngine() {
        return engine;
    }

    public static synchronized String getApiKey() {
        return apiKey;
    }

    public static synchronized String getModel() {
        return model;
    }

    public static synchronized String getThinking() {
        return thinking;
    }

    public static synchronized void set(Engine newEngine, String newKey,
                                        String newModel, String newThinking) {
        engine = newEngine == null ? Engine.BUILTIN : newEngine;
        apiKey = newKey == null ? "" : newKey.trim();
        model = newModel == null || newModel.isBlank() ? "deepseek-chat" : newModel.trim();
        thinking = switch (newThinking == null ? "" : newThinking) {
            case "fast", "deep" -> newThinking;
            default -> "balanced";
        };
        VALUES.setProperty("engine",
                engine == Engine.DEEPSEEK ? "deepseek" : "builtin");
        VALUES.setProperty("apiKey", apiKey);
        VALUES.setProperty("model", model);
        VALUES.setProperty("thinking", thinking);
        save();
    }

    private static void save() {
        try {
            Files.createDirectories(FILE.getParent());
            try (OutputStream out = Files.newOutputStream(FILE)) {
                VALUES.store(out, "Casual games AI settings (local only)");
            }
        } catch (IOException | SecurityException ignored) {
            // A lost setting is better than breaking the game.
        }
    }

    public static synchronized boolean isDeepSeekSelected() {
        return engine == Engine.DEEPSEEK;
    }

    public static synchronized boolean isDeepSeekReady() {
        return engine == Engine.DEEPSEEK && !apiKey.isBlank();
    }

    public static synchronized String thinkingLabel() {
        return switch (thinking) {
            case "fast" -> "快速";
            case "deep" -> "深度";
            default -> "均衡";
        };
    }

    public static synchronized int maxTokens() {
        return switch (thinking) {
            case "fast" -> 384;
            case "deep" -> 4096;
            default -> 1536;
        };
    }

    public static synchronized int timeoutSeconds() {
        return switch (thinking) {
            case "fast" -> 30;
            case "deep" -> 120;
            default -> 60;
        };
    }

    public static synchronized String modelLabel() {
        return "deepseek-reasoner".equalsIgnoreCase(model)
                ? "DeepSeek R1" : "DeepSeek V3";
    }

    /**
     * Status shown on game screens. When DeepSeek is selected without a key the
     * built-in AI is used automatically.
     */
    public static synchronized String statusLabel() {
        if (engine == Engine.BUILTIN) {
            return "内置 AI";
        }
        if (apiKey.isBlank()) {
            return "DeepSeek 未配置 · 使用内置 AI";
        }
        return "DeepSeek · " + modelLabel() + " · " + thinkingLabel();
    }
}
