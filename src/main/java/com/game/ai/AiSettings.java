package com.game.ai;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.Properties;

/**
 * Persistent AI preferences. The DeepSeek key is saved in a local JSON file;
 * it is never sent anywhere except the configured API endpoint.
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
            System.getProperty("user.home", "."), ".casual-games", "ai.json");
    private static final Path LEGACY_FILE = Paths.get(
            System.getProperty("user.home", "."), ".casual-games", "ai.properties");

    private static Engine engine = Engine.BUILTIN;
    private static String apiKey = "";
    private static String model = "deepseek-chat";
    private static String thinking = "balanced";

    static {
        load();
    }

    private AiSettings() {
    }

    public static Path configPath() {
        return FILE;
    }

    private static void load() {
        try {
            if (Files.isRegularFile(FILE)) {
                String json = Files.readString(FILE, StandardCharsets.UTF_8);
                String engineValue = field(json, "engine");
                engine = "deepseek".equalsIgnoreCase(engineValue)
                        ? Engine.DEEPSEEK : Engine.BUILTIN;
                apiKey = value(field(json, "apiKey"));
                model = value(field(json, "model"));
                thinking = value(field(json, "thinking"));
                if (!"fast".equals(thinking) && !"balanced".equals(thinking)
                        && !"deep".equals(thinking)) {
                    thinking = "balanced";
                }
                return;
            }
            migrateLegacyProperties();
        } catch (IOException | SecurityException ignored) {
            // Defaults are fine.
        }
    }

    /** One-time migration from the old properties file. */
    private static void migrateLegacyProperties() {
        if (!Files.isRegularFile(LEGACY_FILE)) {
            return;
        }
        try (InputStream in = Files.newInputStream(LEGACY_FILE)) {
            Properties old = new Properties();
            old.load(in);
            engine = "deepseek".equalsIgnoreCase(old.getProperty("engine", "builtin"))
                    ? Engine.DEEPSEEK : Engine.BUILTIN;
            apiKey = old.getProperty("apiKey", "").trim();
            model = old.getProperty("model", "deepseek-chat").trim();
            thinking = old.getProperty("thinking", "balanced").trim();
            if (save()) {
                Files.deleteIfExists(LEGACY_FILE);
            }
        } catch (IOException | SecurityException ignored) {
            // Keep the old file if migration is not possible.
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

    /**
     * Stores settings and immediately writes the local JSON file. The return
     * value is false only when the file could not be written.
     */
    public static synchronized boolean set(Engine newEngine, String newKey,
                                           String newModel, String newThinking) {
        engine = newEngine == null ? Engine.BUILTIN : newEngine;
        apiKey = newKey == null ? "" : newKey.trim();
        model = newModel == null || newModel.isBlank() ? "deepseek-chat" : newModel.trim();
        thinking = switch (newThinking == null ? "" : newThinking) {
            case "fast", "deep" -> newThinking;
            default -> "balanced";
        };
        return save();
    }

    private static boolean save() {
        try {
            Files.createDirectories(FILE.getParent());
            String json = "{\n"
                    + "  \"version\": 1,\n"
                    + "  \"engine\": " + quote(engine == Engine.DEEPSEEK ? "deepseek" : "builtin") + ",\n"
                    + "  \"apiKey\": " + quote(apiKey) + ",\n"
                    + "  \"model\": " + quote(model) + ",\n"
                    + "  \"thinking\": " + quote(thinking) + ",\n"
                    + "  \"updatedAt\": " + quote(Instant.now().toString()) + "\n"
                    + "}\n";
            Files.writeString(FILE, json, StandardCharsets.UTF_8);
            restrictPermissions();
            return true;
        } catch (IOException | SecurityException ignored) {
            return false;
        }
    }

    private static void restrictPermissions() {
        try {
            Files.setPosixFilePermissions(FILE, java.util.Set.of(
                    java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                    java.nio.file.attribute.PosixFilePermission.OWNER_WRITE));
        } catch (IOException | UnsupportedOperationException | SecurityException ignored) {
            // Windows ACLs are managed by the user profile; ignore non-POSIX FS.
        }
    }

    private static String quote(String value) {
        String text = value == null ? "" : value;
        StringBuilder out = new StringBuilder(text.length() + 16);
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
        return out.toString();
    }

    /** Reads a string field from the flat JSON config, or null if absent. */
    private static String field(String json, String name) {
        String needle = "\"" + name + "\"";
        int search = 0;
        while (true) {
            int key = json.indexOf(needle, search);
            if (key < 0) {
                return null;
            }
            int colon = json.indexOf(':', key + needle.length());
            if (colon < 0) {
                return null;
            }
            int start = colon + 1;
            while (start < json.length() && Character.isWhitespace(json.charAt(start))) {
                start++;
            }
            if (start < json.length() && json.charAt(start) == '"') {
                return parseJsonString(json, start);
            }
            search = key + needle.length();
        }
    }

    private static String value(String value) {
        return value == null ? "" : value.trim();
    }

    private static String parseJsonString(String text, int quoteIndex) {
        StringBuilder out = new StringBuilder();
        for (int i = quoteIndex + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                return out.toString();
            }
            if (c != '\\') {
                out.append(c);
                continue;
            }
            if (++i >= text.length()) {
                break;
            }
            char escaped = text.charAt(i);
            switch (escaped) {
                case '"' -> out.append('"');
                case '\\' -> out.append('\\');
                case '/' -> out.append('/');
                case 'b' -> out.append('\b');
                case 'f' -> out.append('\f');
                case 'n' -> out.append('\n');
                case 'r' -> out.append('\r');
                case 't' -> out.append('\t');
                case 'u' -> {
                    if (i + 4 < text.length()) {
                        try {
                            out.append((char) Integer.parseInt(
                                    text.substring(i + 1, i + 5), 16));
                            i += 4;
                        } catch (NumberFormatException ignored) {
                            i += 4;
                        }
                    }
                }
                default -> out.append(escaped);
            }
        }
        return out.toString();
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
