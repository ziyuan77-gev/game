package com.game.go;

import com.game.ScaledScreen;
import com.game.ai.AiSettings;
import com.game.ai.AiSettingsDialog;
import com.game.ai.AiTask;
import com.game.ai.AiThoughtWindow;
import com.game.ai.DeepSeekClient;
import com.game.common.HighScores;
import com.game.common.SoundFx;
import com.game.ui.Theme;

import javax.swing.AbstractAction;
import javax.swing.ActionMap;
import javax.swing.InputMap;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.Shape;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 9x9 Go with captures, suicide/ko rules, pass and area scoring, a lightweight
 * built-in opponent and optional DeepSeek play.
 */
public final class GoScreen extends ScaledScreen {

    private static final int W = 960;
    private static final int H = 800;
    private static final int N = 9;
    private static final int BLACK = 1;
    private static final int WHITE = 2;
    private static final int BOARD_X = 180;
    private static final int BOARD_Y = 100;
    private static final int BOARD_W = 600;
    private static final int BOARD_H = 600;
    private static final int CELL = 62;
    private static final int GRID_X = 232;
    private static final int GRID_Y = 152;
    private static final double KOMI = 6.5;
    private static final String WINS_KEY = "go_wins";
    private static final char[] FILES = {'A', 'B', 'C', 'D', 'E', 'F', 'G', 'H', 'J'};

    private enum State { PLAYER_TURN, AI_TURN, GAME_OVER }

    private static final class Snapshot {
        final int[][] board;
        final int side;
        final int blackCaptures;
        final int whiteCaptures;
        final int consecutivePasses;
        final int lastX;
        final int lastY;
        final List<String> positions;

        Snapshot(int[][] board, int side, int blackCaptures, int whiteCaptures,
                 int consecutivePasses, int lastX, int lastY, List<String> positions) {
            this.board = board;
            this.side = side;
            this.blackCaptures = blackCaptures;
            this.whiteCaptures = whiteCaptures;
            this.consecutivePasses = consecutivePasses;
            this.lastX = lastX;
            this.lastY = lastY;
            this.positions = positions;
        }
    }

    private final Runnable exitToMenu;
    private int[][] board = new int[N][N];
    private final List<String> positions = new ArrayList<>();
    private final List<Snapshot> history = new ArrayList<>();
    private final Random random = new Random();

    private State state = State.PLAYER_TURN;
    private int side = BLACK;
    private int wins;
    private int moves;
    private int blackCaptures;
    private int whiteCaptures;
    private int consecutivePasses;
    private int lastX = -1;
    private int lastY = -1;
    private int hoverX = -1;
    private int hoverY = -1;
    private boolean aiThinking;
    private int aiToken;
    private String aiStatus = "AI: " + AiSettings.statusLabel();
    private int blackScore;
    private int whiteScore;
    private boolean blackWon;

    public GoScreen(Runnable exitToMenu) {
        super(W, H);
        this.exitToMenu = exitToMenu;
        this.wins = HighScores.best(WINS_KEY);
        installKeys();
        installMouse();
        newGame();
    }

    @Override
    public void activate() {
        requestFocusInWindow();
        if (state == State.AI_TURN && !aiThinking) {
            startAiTurn();
        }
        repaint();
    }

    @Override
    public void deactivate() {
        aiToken++;
        aiThinking = false;
    }

    private void installKeys() {
        bind(KeyEvent.VK_P, "pass", this::playerPass);
        bind(KeyEvent.VK_U, "undo", this::undo);
        bind(KeyEvent.VK_R, "restart", this::newGame);
        bind(KeyEvent.VK_A, "ai", this::openAiSettings);
        bind(KeyEvent.VK_T, "thought", () -> AiThoughtWindow.showWindow(this));
        bind(KeyEvent.VK_ESCAPE, "menu", () -> {
            if (exitToMenu != null) {
                exitToMenu.run();
            }
        });
    }

    private void bind(int keyCode, String name, Runnable action) {
        getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(keyCode, 0), name);
        getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                if (isShowing()) {
                    action.run();
                }
            }
        });
    }

    private void installMouse() {
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent event) {
                int[] cell = intersectionAt(toDesign(event.getPoint()));
                int x = cell == null ? -1 : cell[0];
                int y = cell == null ? -1 : cell[1];
                if (x != hoverX || y != hoverY) {
                    hoverX = x;
                    hoverY = y;
                    setCursor(x >= 0 && state == State.PLAYER_TURN && board[y][x] == 0
                            ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                            : Cursor.getDefaultCursor());
                    repaint();
                }
            }

            @Override
            public void mouseExited(MouseEvent event) {
                hoverX = hoverY = -1;
                setCursor(Cursor.getDefaultCursor());
                repaint();
            }

            @Override
            public void mousePressed(MouseEvent event) {
                requestFocusInWindow();
                if (state != State.PLAYER_TURN || aiThinking) {
                    return;
                }
                int[] cell = intersectionAt(toDesign(event.getPoint()));
                if (cell != null) {
                    tryPlayerMove(cell[0], cell[1]);
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private int[] intersectionAt(Point2D point) {
        int x = (int) Math.round((point.getX() - GRID_X) / (double) CELL);
        int y = (int) Math.round((point.getY() - GRID_Y) / (double) CELL);
        if (x < 0 || y < 0 || x >= N || y >= N) {
            return null;
        }
        if (Math.hypot(point.getX() - (GRID_X + x * CELL),
                point.getY() - (GRID_Y + y * CELL)) > CELL * 0.55) {
            return null;
        }
        return new int[]{x, y};
    }

    private void newGame() {
        aiToken++;
        aiThinking = false;
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
                board[y][x] = 0;
            }
        }
        positions.clear();
        positions.add(boardString(board));
        history.clear();
        state = State.PLAYER_TURN;
        side = BLACK;
        moves = 0;
        blackCaptures = 0;
        whiteCaptures = 0;
        consecutivePasses = 0;
        lastX = lastY = -1;
        blackScore = whiteScore = 0;
        blackWon = false;
        aiStatus = "AI: " + AiSettings.statusLabel();
        repaint();
    }

    private void tryPlayerMove(int x, int y) {
        if (board[y][x] != 0 || state != State.PLAYER_TURN) {
            return;
        }
        Result result = playMove(board, x, y, BLACK, positions);
        if (result == null) {
            SoundFx.play("bump");
            return;
        }
        pushSnapshot();
        board = result.board;
        blackCaptures += result.captured;
        moves++;
        consecutivePasses = 0;
        lastX = x;
        lastY = y;
        positions.add(boardString(board));
        SoundFx.play(result.captured > 0 ? "click" : "place");
        side = WHITE;
        state = State.AI_TURN;
        startAiTurn();
    }

    private void playerPass() {
        if (state != State.PLAYER_TURN || aiThinking) return;
        pushSnapshot();
        pass(BLACK);
    }

    private void pass(int who) {
        moves++;
        consecutivePasses++;
        lastX = lastY = -1;
        positions.add(boardString(board));
        SoundFx.play("click");
        if (consecutivePasses >= 2) {
            endAndScore();
            return;
        }
        if (who == BLACK) {
            side = WHITE;
            state = State.AI_TURN;
            startAiTurn();
        } else {
            side = BLACK;
            state = State.PLAYER_TURN;
            aiStatus = "AI: " + AiSettings.statusLabel();
            repaint();
        }
    }

    private void startAiTurn() {
        if (state != State.AI_TURN) return;
        aiThinking = true;
        int token = ++aiToken;
        if (AiSettings.isDeepSeekReady()) {
            aiStatus = "DeepSeek 思考中… · " + AiSettings.statusLabel();
            String boardText = boardString(board);
            List<String> legal = legalMoveStrings(WHITE);
            String notes = "Go on a 9x9 board. Black stones are B, white W, empty '.'."
                    + " Rows are listed from rank 9 at the top to rank 1 at the bottom."
                    + " Files A-J skip I. Komi is 6.5 for White. White is the AI."
                    + " Choose a legal point (e.g. E5) or pass.";
            AiThoughtWindow.begin("围棋 9×9", "白方", boardText, legal.size(),
                    AiSettings.getModel(), AiSettings.thinkingLabel());
            AiTask.run(
                    () -> DeepSeekClient.chooseMoveDetailed("Go (9x9)", boardText,
                            "White", notes, legal),
                    result -> {
                        AiThoughtWindow.finish(result);
                        applyAiMove(token, result.move);
                    },
                    error -> {
                        AiThoughtWindow.fail("围棋", error);
                        if (token != aiToken || state != State.AI_TURN) return;
                        aiStatus = "DeepSeek 失败，改用内置 AI";
                        repaint();
                        runBuiltinAi(token);
                    });
        } else {
            aiStatus = "AI: " + AiSettings.statusLabel();
            repaint();
            SwingUtilities.invokeLater(() -> runBuiltinAi(token));
        }
    }

    private void applyAiMove(int token, String move) {
        if (token != aiToken || state != State.AI_TURN) return;
        aiThinking = false;
        if ("pass".equalsIgnoreCase(move)) {
            pushSnapshot();
            pass(WHITE);
            return;
        }
        int[] cell = parseMove(move);
        if (cell == null) {
            aiStatus = "DeepSeek 返回非法着法，改用内置 AI";
            repaint();
            runBuiltinAi(token);
            return;
        }
        Result result = playMove(board, cell[0], cell[1], WHITE, positions);
        if (result == null) {
            aiStatus = "DeepSeek 返回非法着法，改用内置 AI";
            repaint();
            runBuiltinAi(token);
            return;
        }
        pushSnapshot();
        board = result.board;
        whiteCaptures += result.captured;
        moves++;
        consecutivePasses = 0;
        lastX = cell[0];
        lastY = cell[1];
        positions.add(boardString(board));
        side = BLACK;
        state = State.PLAYER_TURN;
        aiStatus = "AI: " + AiSettings.statusLabel();
        SoundFx.play(result.captured > 0 ? "click" : "place");
        repaint();
    }

    private void runBuiltinAi(int token) {
        if (token != aiToken || state != State.AI_TURN) return;
        aiThinking = true;
        int[] move = chooseBuiltinMove();
        if (token != aiToken || state != State.AI_TURN) return;
        aiThinking = false;
        if (move == null) {
            pushSnapshot();
            pass(WHITE);
            return;
        }
        Result result = playMove(board, move[0], move[1], WHITE, positions);
        if (result == null) {
            pushSnapshot();
            pass(WHITE);
            return;
        }
        pushSnapshot();
        board = result.board;
        whiteCaptures += result.captured;
        moves++;
        consecutivePasses = 0;
        lastX = move[0];
        lastY = move[1];
        positions.add(boardString(board));
        side = BLACK;
        state = State.PLAYER_TURN;
        SoundFx.play(result.captured > 0 ? "click" : "place");
        repaint();
    }

    private int[] chooseBuiltinMove() {
        List<int[]> legal = new ArrayList<>();
        int bestScore = Integer.MIN_VALUE;
        int[] best = null;
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
                if (board[y][x] != 0) continue;
                Result result = playMove(board, x, y, WHITE, positions);
                if (result == null) continue;
                legal.add(new int[]{x, y});
                int groupLiberties = libertiesAt(result.board, x, y, WHITE);
                int score = result.captured * 35 + groupLiberties * 4;
                if (groupLiberties <= 1) score -= 40;
                if (lastX >= 0) {
                    score += Math.max(0, 8 - (Math.abs(x - lastX) + Math.abs(y - lastY)));
                }
                score += 5 - (Math.abs(x - 4) + Math.abs(y - 4));
                score += random.nextInt(9);
                if (score > bestScore) {
                    bestScore = score;
                    best = new int[]{x, y};
                }
            }
        }
        if (best == null || random.nextDouble() < 0.02) {
            return null;
        }
        return best;
    }

    private Result playMove(int[][] source, int x, int y, int who, List<String> historyPositions) {
        if (source[y][x] != 0) return null;
        int opponent = who == BLACK ? WHITE : BLACK;
        int[][] copy = copy(source);
        copy[y][x] = who;
        int captured = 0;
        for (int[] dir : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            int nx = x + dir[0], ny = y + dir[1];
            if (!inBoard(nx, ny) || copy[ny][nx] != opponent) continue;
            if (libertiesAt(copy, nx, ny, opponent) == 0) {
                captured += removeGroup(copy, nx, ny, opponent);
            }
        }
        if (libertiesAt(copy, x, y, who) == 0) return null;
        String next = boardString(copy);
        if (historyPositions.size() >= 2
                && next.equals(historyPositions.get(historyPositions.size() - 2))) {
            return null;
        }
        return new Result(copy, captured);
    }

    private int libertiesAt(int[][] b, int x, int y, int who) {
        boolean[][] seen = new boolean[N][N];
        List<int[]> stack = new ArrayList<>();
        stack.add(new int[]{x, y});
        int liberties = 0;
        while (!stack.isEmpty()) {
            int[] p = stack.remove(stack.size() - 1);
            int px = p[0], py = p[1];
            if (px < 0 || py < 0 || px >= N || py >= N || seen[py][px]) continue;
            seen[py][px] = true;
            if (b[py][px] == 0) {
                liberties++;
                continue;
            }
            if (b[py][px] != who) continue;
            stack.add(new int[]{px + 1, py});
            stack.add(new int[]{px - 1, py});
            stack.add(new int[]{px, py + 1});
            stack.add(new int[]{px, py - 1});
        }
        return liberties;
    }

    private int removeGroup(int[][] b, int x, int y, int who) {
        boolean[][] seen = new boolean[N][N];
        List<int[]> stack = new ArrayList<>();
        stack.add(new int[]{x, y});
        int removed = 0;
        while (!stack.isEmpty()) {
            int[] p = stack.remove(stack.size() - 1);
            int px = p[0], py = p[1];
            if (px < 0 || py < 0 || px >= N || py >= N || seen[py][px]) continue;
            seen[py][px] = true;
            if (b[py][px] != who) continue;
            b[py][px] = 0;
            removed++;
            stack.add(new int[]{px + 1, py});
            stack.add(new int[]{px - 1, py});
            stack.add(new int[]{px, py + 1});
            stack.add(new int[]{px, py - 1});
        }
        return removed;
    }

    private int[][] copy(int[][] source) {
        int[][] out = new int[N][N];
        for (int y = 0; y < N; y++) out[y] = source[y].clone();
        return out;
    }

    private boolean inBoard(int x, int y) {
        return x >= 0 && y >= 0 && x < N && y < N;
    }

    private String boardString(int[][] b) {
        StringBuilder out = new StringBuilder(90);
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
                out.append(b[y][x] == BLACK ? 'B' : b[y][x] == WHITE ? 'W' : '.');
            }
            out.append('\n');
        }
        return out.toString();
    }

    private void pushSnapshot() {
        history.add(new Snapshot(copy(board), side, blackCaptures, whiteCaptures,
                consecutivePasses, lastX, lastY, new ArrayList<>(positions)));
    }

    private void undo() {
        if (state == State.GAME_OVER || history.isEmpty()) return;
        if (state == State.AI_TURN && aiThinking) {
            aiToken++;
            aiThinking = false;
        }
        do {
            Snapshot s = history.remove(history.size() - 1);
            board = s.board;
            side = s.side;
            blackCaptures = s.blackCaptures;
            whiteCaptures = s.whiteCaptures;
            consecutivePasses = s.consecutivePasses;
            lastX = s.lastX;
            lastY = s.lastY;
            positions.clear();
            positions.addAll(s.positions);
        } while (side != BLACK && !history.isEmpty());
        state = State.PLAYER_TURN;
        moves = history.size();
        aiStatus = "AI: " + AiSettings.statusLabel();
        SoundFx.play("click");
        repaint();
    }

    private void openAiSettings() {
        AiSettingsDialog.show(this);
        aiStatus = "AI: " + AiSettings.statusLabel();
        repaint();
    }

    private String formatMove(int x, int y) {
        return "" + FILES[x] + (9 - y);
    }

    private List<String> legalMoveStrings(int who) {
        List<String> out = new ArrayList<>();
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
                if (playMove(board, x, y, who, positions) != null) {
                    out.add(formatMove(x, y));
                }
            }
        }
        out.add("pass");
        return out;
    }

    private int[] parseMove(String move) {
        if (move == null) return null;
        String value = move.trim().toUpperCase();
        if (value.length() < 2) return null;
        char file = value.charAt(0);
        int x = -1;
        for (int i = 0; i < FILES.length; i++) {
            if (FILES[i] == file) x = i;
        }
        try {
            int rank = Integer.parseInt(value.substring(1));
            int y = 9 - rank;
            if (x < 0 || y < 0 || y >= N) return null;
            return new int[]{x, y};
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private void endAndScore() {
        blackScore = 0;
        whiteScore = 0;
        boolean[][] seen = new boolean[N][N];
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
                if (board[y][x] == BLACK) blackScore++;
                else if (board[y][x] == WHITE) whiteScore++;
                else if (!seen[y][x]) {
                    List<int[]> region = new ArrayList<>();
                    int[] border = new int[2];
                    collectRegion(x, y, seen, region, border);
                    if (border[0] > 0 && border[1] == 0) blackScore += region.size();
                    else if (border[1] > 0 && border[0] == 0) whiteScore += region.size();
                }
            }
        }
        blackWon = blackScore > whiteScore + KOMI;
        state = State.GAME_OVER;
        if (blackWon) {
            wins++;
            wins = HighScores.submit(WINS_KEY, wins);
            SoundFx.play("win");
        } else {
            SoundFx.play("lose");
        }
        repaint();
    }

    private void collectRegion(int x, int y, boolean[][] seen, List<int[]> region,
                               int[] border) {
        List<int[]> stack = new ArrayList<>();
        stack.add(new int[]{x, y});
        while (!stack.isEmpty()) {
            int[] p = stack.remove(stack.size() - 1);
            int px = p[0], py = p[1];
            if (px < 0 || py < 0 || px >= N || py >= N || seen[py][px]) continue;
            seen[py][px] = true;
            if (board[py][px] == BLACK) {
                border[0]++;
                continue;
            }
            if (board[py][px] == WHITE) {
                border[1]++;
                continue;
            }
            region.add(p);
            stack.add(new int[]{px + 1, py});
            stack.add(new int[]{px - 1, py});
            stack.add(new int[]{px, py + 1});
            stack.add(new int[]{px, py - 1});
        }
    }

    private static final class Result {
        final int[][] board;
        final int captured;

        Result(int[][] board, int captured) {
            this.board = board;
            this.captured = captured;
        }
    }

    @Override
    protected void paintScreen(Graphics2D g, int width, int height, long now) {
        Theme.background(g, width, height);
        drawHeader(g);
        drawBoard(g, now);
        drawStatus(g);
        drawOverlay(g);
        drawFooter(g);
    }

    private void drawHeader(Graphics2D g) {
        g.setFont(Theme.bold(32));
        g.setColor(Theme.TEXT);
        g.drawString("围棋", 48, 52);
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.GREEN, 220));
        g.drawString("GO  ·  9×9  ·  你执黑  ·  贴目 6.5", 50, 74);
        g.setColor(Theme.alpha(Theme.GREEN, 165));
        g.fill(Theme.round(48, 84, 42, 3, 1.5));
        pill(g, 650, 22, 124, 54, "胜场", String.valueOf(wins), Theme.GREEN);
        pill(g, 784, 22, 128, 54, "步数", String.valueOf(moves), Theme.TEXT);
    }

    private void pill(Graphics2D g, double x, double y, double w, double h,
                      String label, String value, Color color) {
        Shape pill = Theme.round(x, y, w, h, 14);
        g.setColor(Theme.alpha(Theme.PANEL, 205));
        g.fill(pill);
        g.setColor(Theme.alpha(color, 52));
        g.setStroke(new BasicStroke(1f));
        g.draw(pill);
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.MUTED, 220));
        g.drawString(label, (float) (x + 15), (float) (y + 21));
        g.setFont(Theme.bold(20));
        g.setColor(color);
        g.drawString(value, (float) (x + 15), (float) (y + 44));
    }

    private void drawBoard(Graphics2D g, long now) {
        Shape panel = Theme.round(BOARD_X, BOARD_Y, BOARD_W, BOARD_H, 22);
        g.setColor(new Color(0, 0, 0, 100));
        g.fill(Theme.round(BOARD_X, BOARD_Y + 9, BOARD_W, BOARD_H, 22));
        g.setPaint(new GradientPaint(
                (float) BOARD_X, (float) BOARD_Y, new Color(92, 69, 43),
                (float) BOARD_X, (float) (BOARD_Y + BOARD_H), new Color(55, 39, 24)));
        g.fill(panel);
        g.setColor(Theme.alpha(Theme.YELLOW, 50));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(panel);

        Graphics2D b = (Graphics2D) g.create();
        try {
            b.clip(panel);
            b.setColor(new Color(38, 25, 15, 190));
            b.setStroke(new BasicStroke(1.1f));
            for (int i = 0; i < N; i++) {
                int x = GRID_X + i * CELL;
                int y = GRID_Y + i * CELL;
                b.drawLine(x, GRID_Y, x, GRID_Y + (N - 1) * CELL);
                b.drawLine(GRID_X, y, GRID_X + (N - 1) * CELL, y);
            }
            for (int[] star : new int[][]{{2, 2}, {6, 2}, {2, 6}, {6, 6}, {4, 4}}) {
                b.fillOval(GRID_X + star[0] * CELL - 3,
                        GRID_Y + star[1] * CELL - 3, 6, 6);
            }
            for (int y = 0; y < N; y++) {
                for (int x = 0; x < N; x++) {
                    if (board[y][x] != 0) {
                        drawStone(b, x, y, board[y][x]);
                    }
                }
            }
            if (hoverX >= 0 && state == State.PLAYER_TURN && board[hoverY][hoverX] == 0) {
                b.setColor(new Color(20, 20, 20, 70));
                b.fill(new Ellipse2D.Double(GRID_X + hoverX * CELL - 23,
                        GRID_Y + hoverY * CELL - 23, 46, 46));
            }
            if (lastX >= 0) {
                b.setColor(Theme.alpha(Theme.PINK, 200));
                b.setStroke(new BasicStroke(2f));
                b.draw(new Ellipse2D.Double(GRID_X + lastX * CELL - 8,
                        GRID_Y + lastY * CELL - 8, 16, 16));
            }
        } finally {
            b.dispose();
        }
    }

    private void drawStone(Graphics2D g, int x, int y, int color) {
        int px = GRID_X + x * CELL;
        int py = GRID_Y + y * CELL;
        g.setColor(new Color(0, 0, 0, 80));
        g.fill(new Ellipse2D.Double(px - 23, py - 21, 46, 46));
        if (color == BLACK) {
            g.setPaint(new RadialGradientPaint(
                    new Point2D.Double(px - 7, py - 9), 34f,
                    new float[]{0f, 0.65f, 1f},
                    new Color[]{new Color(105, 116, 133),
                            new Color(35, 42, 53), new Color(8, 12, 18)}));
        } else {
            g.setPaint(new RadialGradientPaint(
                    new Point2D.Double(px - 7, py - 9), 34f,
                    new float[]{0f, 0.65f, 1f},
                    new Color[]{Color.WHITE, new Color(232, 236, 240),
                            new Color(163, 174, 188)}));
        }
        g.fill(new Ellipse2D.Double(px - 24, py - 24, 48, 48));
        g.setColor(color == BLACK ? new Color(255, 255, 255, 55)
                : new Color(255, 255, 255, 165));
        g.setStroke(new BasicStroke(1.2f));
        g.draw(new Ellipse2D.Double(px - 24, py - 24, 48, 48));
    }

    private void drawStatus(Graphics2D g) {
        String text = switch (state) {
            case PLAYER_TURN -> "黑方行棋 · 提子 " + blackCaptures + "  ·  " + aiStatus;
            case AI_TURN -> aiThinking ? aiStatus : "白方回合";
            case GAME_OVER -> "黑 " + blackScore + "  ·  白 " + whiteScore + " + 6.5  ·  "
                    + (blackWon ? "黑胜" : "白胜");
        };
        g.setFont(Theme.regular(10));
        g.setColor(Theme.alpha(Theme.MUTED, 220));
        Theme.drawCentered(g, text, W / 2.0, 738);
    }

    private void drawOverlay(Graphics2D g) {
        if (state != State.GAME_OVER) return;
        double cardW = 450, cardH = 220;
        double x = (W - cardW) / 2, y = (H - cardH) / 2 - 20;
        Shape card = Theme.round(x, y, cardW, cardH, 22);
        g.setColor(new Color(0, 0, 0, 120));
        g.fill(Theme.round(x, y + 10, cardW, cardH, 22));
        g.setPaint(new GradientPaint((float) x, (float) y,
                new Color(20, 27, 41, 248), (float) x, (float) (y + cardH),
                new Color(11, 17, 27, 248)));
        g.fill(card);
        Color accent = blackWon ? Theme.GREEN : Theme.RED;
        g.setColor(Theme.alpha(accent, 140));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(card);
        g.setFont(Theme.bold(30));
        g.setColor(accent);
        Theme.drawCentered(g, blackWon ? "你赢了！" : "AI 获胜", W / 2.0, y + 58);
        g.setFont(Theme.regular(13));
        g.setColor(Theme.alpha(Theme.MUTED, 235));
        Theme.drawCentered(g, "黑 " + blackScore + "  ·  白 " + whiteScore + " + 6.5",
                W / 2.0, y + 94);
        g.setFont(Theme.bold(16));
        g.setColor(accent);
        Theme.drawCentered(g, "按 R 再来一局", W / 2.0, y + 144);
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.DIM, 255));
        Theme.drawCentered(g, "Esc 返回菜单", W / 2.0, y + 178);
    }

    private void drawFooter(Graphics2D g) {
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.MUTED, 180));
        Theme.drawCentered(g,
                "点击交叉点落子   ·   P 停一手   ·   U 撤销   ·   R 重开   ·   A AI 设置   ·   T 思考过程/Token   ·   Esc 菜单",
                W / 2.0, 790);
    }
}
