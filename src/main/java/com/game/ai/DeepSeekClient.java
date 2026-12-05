package com.game.ai;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

/**
 * Tiny OpenAI-compatible DeepSeek client. It asks the model to select exactly
 * one move from the supplied legal-move list and returns the canonical string.
 */
public final class DeepSeekClient {

    private static final String DEFAULT_ENDPOINT =
            "https://api.deepseek.com/chat/completions";

    private DeepSeekClient() {
    }

    public static final class Result {
        public final String move;
        public final String content;
        public final String reasoning;
        public final int promptTokens;
        public final int completionTokens;
        public final int totalTokens;
        public final long elapsedMillis;
        public final String game;
        public final String model;

        public Result(String move, String content, String reasoning,
                      int promptTokens, int completionTokens, int totalTokens,
                      long elapsedMillis, String game, String model) {
            this.move = move;
            this.content = content;
            this.reasoning = reasoning;
            this.promptTokens = promptTokens;
            this.completionTokens = completionTokens;
            this.totalTokens = totalTokens;
            this.elapsedMillis = elapsedMillis;
            this.game = game;
            this.model = model;
        }
    }

    public static String chooseMove(String gameName, String boardText,
                                    String sideToMove, String ruleNotes,
                                    List<String> legalMoves) throws Exception {
        return chooseMoveDetailed(gameName, boardText, sideToMove, ruleNotes, legalMoves).move;
    }

    public static Result chooseMoveDetailed(String gameName, String boardText,
                                            String sideToMove, String ruleNotes,
                                            List<String> legalMoves) throws Exception {
        if (!AiSettings.isDeepSeekReady()) {
            throw new IllegalStateException("DeepSeek 未配置 API Key");
        }
        if (legalMoves == null || legalMoves.isEmpty()) {
            throw new IllegalArgumentException("没有可用的合法着法");
        }

        String system = "You are a strong " + gameName + " engine. "
                + "You must choose exactly one move from the provided legal move list. "
                + "Reply with ONLY a JSON object in the form {\"move\":\"<legal move>\"}. "
                + "Do not include markdown, explanations, or any other keys.";

        StringBuilder user = new StringBuilder();
        user.append("GAME: ").append(gameName).append('\n');
        user.append("SIDE TO MOVE: ").append(sideToMove).append('\n');
        user.append("THINKING LEVEL: ").append(AiSettings.thinkingLabel()).append('\n');
        if (ruleNotes != null && !ruleNotes.isBlank()) {
            user.append("RULES/NOTES:\n").append(ruleNotes).append('\n');
        }
        user.append("BOARD:\n").append(boardText).append('\n');
        user.append("LEGAL_MOVES (choose exactly one, case-insensitive):\n");
        for (String move : legalMoves) {
            user.append(move).append('\n');
        }
        user.append("Return only the JSON object.");

        String body = "{"
                + "\"model\":" + jsonString(AiSettings.getModel()) + ","
                + "\"messages\":["
                + "{\"role\":\"system\",\"content\":" + jsonString(system) + "},"
                + "{\"role\":\"user\",\"content\":" + jsonString(user.toString()) + "}"
                + "],"
                + "\"temperature\":0.1,"
                + "\"max_tokens\":" + AiSettings.maxTokens() + ","
                + "\"stream\":false"
                + "}";

        long started = System.nanoTime();
        String endpoint = System.getProperty("deepseek.endpoint", DEFAULT_ENDPOINT);
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .build();
        HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(AiSettings.timeoutSeconds()))
                .header("Authorization", "Bearer " + AiSettings.getApiKey())
                .header("Content-Type", "application/json; charset=utf-8")
                .header("Accept", "application/json")
                .header("User-Agent", "CasualGames/3.2")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = client.send(
                request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        String responseBody = response.body();
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("DeepSeek HTTP " + response.statusCode()
                    + ": " + shortError(responseBody));
        }

        String content = extractStringField(responseBody, "content");
        if (content == null || content.isBlank()) {
            throw new IOException("DeepSeek 返回了空内容");
        }
        String move = extractMove(content, legalMoves);
        if (move == null) {
            throw new IOException("DeepSeek 未返回合法着法: " + shorten(content));
        }
        String reasoning = extractStringField(responseBody, "reasoning_content");
        int promptTokens = extractIntField(responseBody, "prompt_tokens");
        int completionTokens = extractIntField(responseBody, "completion_tokens");
        int totalTokens = extractIntField(responseBody, "total_tokens");
        if (promptTokens <= 0) {
            promptTokens = estimateTokens(system + "\n" + user);
        }
        if (completionTokens <= 0) {
            completionTokens = estimateTokens(content + "\n"
                    + (reasoning == null ? "" : reasoning));
        }
        if (totalTokens <= 0) {
            totalTokens = promptTokens + completionTokens;
        }
        long elapsed = (System.nanoTime() - started) / 1_000_000L;
        return new Result(move, content, reasoning, promptTokens, completionTokens,
                totalTokens, elapsed, gameName, AiSettings.getModel());
    }

    private static int extractIntField(String json, String field) {
        String needle = "\"" + field + "\"";
        int key = json.indexOf(needle);
        if (key < 0) {
            return 0;
        }
        int colon = json.indexOf(':', key + needle.length());
        if (colon < 0) {
            return 0;
        }
        int i = skipWhitespace(json, colon + 1);
        int start = i;
        while (i < json.length() && (Character.isDigit(json.charAt(i))
                || json.charAt(i) == '-')) {
            i++;
        }
        try {
            return Integer.parseInt(json.substring(start, i));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private static int estimateTokens(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int chars = 0;
        int ascii = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < 128) {
                ascii++;
            } else {
                chars++;
            }
        }
        return Math.max(1, ascii / 4 + chars);
    }

    private static String shortError(String body) {
        String message = extractStringField(body, "message");
        if (message != null && !message.isBlank()) {
            return shorten(message);
        }
        return shorten(body);
    }

    private static String shorten(String text) {
        String clean = text == null ? "" : text.replace('\n', ' ').trim();
        return clean.length() > 220 ? clean.substring(0, 220) + "…" : clean;
    }

    private static String extractMove(String content, List<String> legalMoves) {
        int key = content.indexOf("\"move\"");
        if (key >= 0) {
            int colon = content.indexOf(':', key + 6);
            if (colon >= 0) {
                int start = skipWhitespace(content, colon + 1);
                if (start < content.length() && content.charAt(start) == '"') {
                    String raw = parseJsonString(content, start);
                    String matched = matchLegal(raw, legalMoves);
                    if (matched != null) {
                        return matched;
                    }
                }
            }
        }
        // Accept a bare move or a move inside a code fence as a fallback.
        String trimmed = content.replace("```", "").trim();
        String matched = matchLegal(trimmed, legalMoves);
        if (matched != null) {
            return matched;
        }
        for (String legal : legalMoves) {
            if (trimmed.matches("(?is).*\\b" + java.util.regex.Pattern.quote(legal)
                    + "\\b.*")) {
                return legal;
            }
        }
        return null;
    }

    private static String matchLegal(String raw, List<String> legalMoves) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        for (String legal : legalMoves) {
            if (legal.equalsIgnoreCase(value)) {
                return legal;
            }
        }
        return null;
    }

    private static int skipWhitespace(String text, int index) {
        int i = index;
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        return i;
    }

    private static String extractStringField(String json, String field) {
        String needle = "\"" + field + "\"";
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
            int start = skipWhitespace(json, colon + 1);
            if (start < json.length() && json.charAt(start) == '"') {
                return parseJsonString(json, start);
            }
            search = key + needle.length();
        }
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

    private static String jsonString(String value) {
        StringBuilder out = new StringBuilder(value.length() + 16);
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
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
}
