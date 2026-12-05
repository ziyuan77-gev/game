package com.game.gomoku;

import com.game.ScaledScreen;
import com.game.common.HighScores;
import com.game.common.SoundFx;
import com.game.ui.Theme;

import javax.swing.AbstractAction;
import javax.swing.ActionMap;
import javax.swing.InputMap;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Paint;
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
 * Fifteen-by-fifteen Gomoku against a pattern-scoring AI. The player always
 * plays black and moves first.
 */
public final class GomokuScreen extends ScaledScreen {

    private static final int W = 960;
    private static final int H = 800;
    private static final int SIZE = 15;
    private static final int BOARD = 620;
    private static final int BOARD_X = (W - BOARD) / 2;
    private static final int BOARD_Y = 100;
    private static final int PAD = 30;
    private static final int CELL = (BOARD - PAD * 2) / (SIZE - 1);
    private static final int BLACK = 1;
    private static final int WHITE = 2;
    private static final String WINS_KEY = "gomoku_wins";

    private enum State { PLAYER_TURN, AI_THINKING, PLAYER_WON, AI_WON, DRAW }

    private final Runnable exitToMenu;
    private final int[][] board = new int[SIZE][SIZE];
    private final List<int[]> history = new ArrayList<>();
    private final Random random = new Random();
    private final Timer aiTimer;
    private final Timer frameTimer;

    private State state = State.PLAYER_TURN;
    private int wins;
    private int aiLevel = 2;
    private int hintsLeft = 3;
    private int hintCol = -1;
    private int hintRow = -1;
    private long hintUntil;
    private int hoverCol = -1;
    private int hoverRow = -1;
    private int lastCol = -1;
    private int lastRow = -1;

    public GomokuScreen(Runnable exitToMenu) {
        super(W, H);
        this.exitToMenu = exitToMenu;
        this.wins = HighScores.best(WINS_KEY);
        this.aiTimer = new Timer(320, event -> aiMove());
        this.aiTimer.setRepeats(false);
        this.frameTimer = new Timer(33, event -> repaint());
        this.frameTimer.setCoalesce(true);
        installKeys();
        installMouse();
    }

    @Override
    public void activate() {
        frameTimer.start();
        if (state == State.AI_THINKING) {
            aiTimer.restart();
        }
        SwingUtilities.invokeLater(this::requestFocusInWindow);
        repaint();
    }

    @Override
    public void deactivate() {
        aiTimer.stop();
        frameTimer.stop();
    }

    private void installKeys() {
        bind(KeyEvent.VK_R, "restart", this::newGame);
        bind(KeyEvent.VK_U, "undo", this::undo);
        bind(KeyEvent.VK_H, "hint", this::showHint);
        bind(KeyEvent.VK_1, "ai-easy", () -> setAiLevel(1));
        bind(KeyEvent.VK_2, "ai-normal", () -> setAiLevel(2));
        bind(KeyEvent.VK_3, "ai-hard", () -> setAiLevel(3));
        bind(KeyEvent.VK_ESCAPE, "menu", () -> {
            if (exitToMenu != null) {
                exitToMenu.run();
            }
        });
    }

    private void bind(int keyCode, String name, Runnable action) {
        InputMap inputs = getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        ActionMap actions = getActionMap();
        inputs.put(KeyStroke.getKeyStroke(keyCode, 0), name);
        actions.put(name, new AbstractAction() {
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
                updateHover(event);
            }

            @Override
            public void mouseExited(MouseEvent event) {
                hoverCol = -1;
                hoverRow = -1;
                setCursor(Cursor.getDefaultCursor());
                repaint();
            }

            @Override
            public void mousePressed(MouseEvent event) {
                requestFocusInWindow();
                if (!SwingUtilities.isLeftMouseButton(event)) {
                    return;
                }
                Point2D point = toDesign(event.getPoint());
                int[] cell = intersectionAt(point);
                if (cell == null || state != State.PLAYER_TURN) {
                    return;
                }
                play(cell[0], cell[1], BLACK);
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private void updateHover(MouseEvent event) {
        Point2D point = toDesign(event.getPoint());
        int[] cell = intersectionAt(point);
        int col = cell == null ? -1 : cell[0];
        int row = cell == null ? -1 : cell[1];
        if (col != hoverCol || row != hoverRow) {
            hoverCol = col;
            hoverRow = row;
            boolean clickable = col >= 0 && row >= 0 && state == State.PLAYER_TURN
                    && board[row][col] == 0;
            setCursor(clickable
                    ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                    : Cursor.getDefaultCursor());
            repaint();
        }
    }

    private int[] intersectionAt(Point2D point) {
        double gx = BOARD_X + PAD;
        double gy = BOARD_Y + PAD;
        double localX = point.getX() - gx;
        double localY = point.getY() - gy;
        if (localX < -CELL / 2.0 || localY < -CELL / 2.0
                || localX > (SIZE - 1) * CELL + CELL / 2.0
                || localY > (SIZE - 1) * CELL + CELL / 2.0) {
            return null;
        }
        int col = (int) Math.round(localX / CELL);
        int row = (int) Math.round(localY / CELL);
        if (col < 0 || row < 0 || col >= SIZE || row >= SIZE) {
            return null;
        }
        double dx = localX - col * CELL;
        double dy = localY - row * CELL;
        if (Math.hypot(dx, dy) > CELL * 0.62) {
            return null;
        }
        return new int[]{col, row};
    }

    private void newGame() {
        aiTimer.stop();
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                board[y][x] = 0;
            }
        }
        history.clear();
        state = State.PLAYER_TURN;
        hoverCol = -1;
        hoverRow = -1;
        lastCol = -1;
        lastRow = -1;
        hintsLeft = 3;
        hintCol = -1;
        hintRow = -1;
        hintUntil = 0;
        repaint();
    }

    private void play(int col, int row, int player) {
        if (board[row][col] != 0) {
            return;
        }
        board[row][col] = player;
        history.add(new int[]{col, row, player});
        lastCol = col;
        lastRow = row;
        hintCol = -1;
        hintRow = -1;
        hintUntil = 0;

        if (hasFive(col, row, player)) {
            if (player == BLACK) {
                state = State.PLAYER_WON;
                wins++;
                wins = HighScores.submit(WINS_KEY, wins);
                SoundFx.play("win");
            } else {
                state = State.AI_WON;
                SoundFx.play("lose");
            }
            return;
        }
        if (history.size() == SIZE * SIZE) {
            state = State.DRAW;
            SoundFx.play("bump");
            return;
        }

        if (player == BLACK) {
            state = State.AI_THINKING;
            aiTimer.restart();
        } else {
            state = State.PLAYER_TURN;
        }
        SoundFx.play(player == BLACK ? "click" : "place");
        repaint();
    }

    private void aiMove() {
        if (state != State.AI_THINKING) {
            return;
        }
        int[] move = chooseAiMove();
        if (move == null) {
            state = State.DRAW;
            SoundFx.play("bump");
            return;
        }
        SoundFx.play("place");
        play(move[0], move[1], WHITE);
        repaint();
    }

    private void setAiLevel(int level) {
        aiLevel = level;
        SoundFx.play("click");
        repaint();
    }

    private void showHint() {
        if (state != State.PLAYER_TURN || hintsLeft <= 0) {
            return;
        }
        int[] move = hintMove();
        if (move == null) {
            return;
        }
        hintCol = move[0];
        hintRow = move[1];
        hintUntil = System.nanoTime() + 2_500_000_000L;
        hintsLeft--;
        SoundFx.play("flag");
        repaint();
    }

    private int[] hintMove() {
        int[] best = null;
        double bestScore = -1;
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                if (board[y][x] != 0) {
                    continue;
                }
                if (winsAt(x, y, BLACK)) {
                    return new int[]{x, y};
                }
                int attack = evaluatePlacement(x, y, BLACK);
                int defend = evaluatePlacement(x, y, WHITE);
                double center = 14 - (Math.abs(x - 7) + Math.abs(y - 7));
                double score = attack + defend * 1.1 + center * 2.0;
                if (score > bestScore) {
                    bestScore = score;
                    best = new int[]{x, y};
                }
            }
        }
        return best;
    }

    private int[] chooseAiMove() {
        // 1. Win immediately if possible.
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                if (board[y][x] == 0 && winsAt(x, y, WHITE)) {
                    return new int[]{x, y};
                }
            }
        }
        // 2. Block the player's immediate win (easy AI sometimes misses it).
        if (aiLevel >= 2 || random.nextDouble() < 0.55) {
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    if (board[y][x] == 0 && winsAt(x, y, BLACK)) {
                        return new int[]{x, y};
                    }
                }
            }
        }

        boolean[][] candidates = new boolean[SIZE][SIZE];
        boolean any = false;
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                if (board[y][x] == 0) {
                    continue;
                }
                for (int dy = -2; dy <= 2; dy++) {
                    for (int dx = -2; dx <= 2; dx++) {
                        int nx = x + dx;
                        int ny = y + dy;
                        if (nx >= 0 && ny >= 0 && nx < SIZE && ny < SIZE
                                && board[ny][nx] == 0) {
                            candidates[ny][nx] = true;
                            any = true;
                        }
                    }
                }
            }
        }
        if (!any) {
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    if (board[y][x] == 0) {
                        return new int[]{x, y};
                    }
                }
            }
            return null;
        }

        int[] bestMove = null;
        double bestScore = -1;
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                if (!candidates[y][x]) {
                    continue;
                }
                int attack = evaluatePlacement(x, y, WHITE);
                int defend = evaluatePlacement(x, y, BLACK);
                double center = 14 - (Math.abs(x - 7) + Math.abs(y - 7));
                double defenseWeight = aiLevel == 1 ? 0.58 : aiLevel == 2 ? 1.18 : 1.45;
                double noise = aiLevel == 1 ? 90 : aiLevel == 2 ? 8 : 0;
                double score = attack + defend * defenseWeight + center * 2.0
                        + random.nextDouble() * noise;
                if (score > bestScore) {
                    bestScore = score;
                    bestMove = new int[]{x, y};
                }
            }
        }
        return bestMove;
    }

    private boolean winsAt(int col, int row, int player) {
        board[row][col] = player;
        boolean win = hasFive(col, row, player);
        board[row][col] = 0;
        return win;
    }

    private int evaluatePlacement(int col, int row, int player) {
        board[row][col] = player;
        int total = 0;
        int[][] directions = {{1, 0}, {0, 1}, {1, 1}, {1, -1}};
        for (int[] dir : directions) {
            int count = 1;
            int openEnds = 0;

            int x = col + dir[0];
            int y = row + dir[1];
            while (x >= 0 && y >= 0 && x < SIZE && y < SIZE && board[y][x] == player) {
                count++;
                x += dir[0];
                y += dir[1];
            }
            if (x >= 0 && y >= 0 && x < SIZE && y < SIZE && board[y][x] == 0) {
                openEnds++;
            }

            x = col - dir[0];
            y = row - dir[1];
            while (x >= 0 && y >= 0 && x < SIZE && y < SIZE && board[y][x] == player) {
                count++;
                x -= dir[0];
                y -= dir[1];
            }
            if (x >= 0 && y >= 0 && x < SIZE && y < SIZE && board[y][x] == 0) {
                openEnds++;
            }

            total += patternScore(count, openEnds);
        }
        board[row][col] = 0;
        return total;
    }

    private int patternScore(int count, int openEnds) {
        if (count >= 5) {
            return 10_000_000;
        }
        return switch (count) {
            case 4 -> openEnds == 2 ? 1_000_000 : openEnds == 1 ? 120_000 : 0;
            case 3 -> openEnds == 2 ? 30_000 : openEnds == 1 ? 3_000 : 0;
            case 2 -> openEnds == 2 ? 1_000 : openEnds == 1 ? 150 : 0;
            case 1 -> openEnds == 2 ? 20 : 5;
            default -> 0;
        };
    }

    private boolean hasFive(int col, int row, int player) {
        int[][] directions = {{1, 0}, {0, 1}, {1, 1}, {1, -1}};
        for (int[] dir : directions) {
            int count = 1;
            int x = col + dir[0];
            int y = row + dir[1];
            while (x >= 0 && y >= 0 && x < SIZE && y < SIZE && board[y][x] == player) {
                count++;
                x += dir[0];
                y += dir[1];
            }
            x = col - dir[0];
            y = row - dir[1];
            while (x >= 0 && y >= 0 && x < SIZE && y < SIZE && board[y][x] == player) {
                count++;
                x -= dir[0];
                y -= dir[1];
            }
            if (count >= 5) {
                return true;
            }
        }
        return false;
    }

    private void undo() {
        if (state == State.PLAYER_WON || state == State.AI_WON || state == State.DRAW) {
            return;
        }
        aiTimer.stop();
        if (history.isEmpty()) {
            return;
        }
        if (count(BLACK) == count(WHITE)) {
            removeLast();
        }
        if (count(BLACK) > count(WHITE)) {
            removeLast();
        }
        state = State.PLAYER_TURN;
        hintCol = -1;
        hintRow = -1;
        hintUntil = 0;
        if (history.isEmpty()) {
            lastCol = -1;
            lastRow = -1;
        } else {
            int[] last = history.get(history.size() - 1);
            lastCol = last[0];
            lastRow = last[1];
        }
        SoundFx.play("flip");
        repaint();
    }

    private void removeLast() {
        if (history.isEmpty()) {
            return;
        }
        int[] move = history.remove(history.size() - 1);
        board[move[1]][move[0]] = 0;
    }

    private int count(int player) {
        int total = 0;
        for (int[] row : board) {
            for (int value : row) {
                if (value == player) {
                    total++;
                }
            }
        }
        return total;
    }

    @Override
    protected void paintScreen(Graphics2D g, int width, int height, long now) {
        Theme.background(g, width, height);
        drawHeader(g);
        drawBoard(g, now);
        drawStatusBar(g);
        drawOverlay(g);
        drawFooter(g);
    }

    private void drawHeader(Graphics2D g) {
        g.setFont(Theme.bold(32));
        g.setColor(Theme.TEXT);
        g.drawString("五子棋", 48, 52);

        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.PINK, 220));
        String levelName = aiLevel == 1 ? "休闲" : aiLevel == 2 ? "普通" : "挑战";
        g.drawString("GOMOKU  ·  你执黑先行  ·  AI " + levelName, 50, 74);

        g.setColor(Theme.alpha(Theme.PINK, 170));
        g.fill(Theme.round(48, 84, 42, 3, 1.5));

        pill(g, 650, 22, 124, 54, "胜场", String.valueOf(wins), Theme.PINK);
        pill(g, 784, 22, 128, 54, "步数", String.valueOf(history.size()), Theme.TEXT);
    }

    private void pill(Graphics2D g, double x, double y, double w, double h,
                      String label, String value, Color color) {
        Shape pill = Theme.round(x, y, w, h, 14);
        g.setColor(Theme.alpha(Theme.PANEL, 205));
        g.fill(pill);
        g.setColor(Theme.alpha(color, 55));
        g.setStroke(new BasicStroke(1.1f));
        g.draw(pill);
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.MUTED, 220));
        g.drawString(label, (float) (x + 15), (float) (y + 21));
        g.setFont(Theme.bold(21));
        g.setColor(color);
        g.drawString(value, (float) (x + 15), (float) (y + 44));
    }

    private void drawBoard(Graphics2D g, long now) {
        Shape shadow = Theme.round(BOARD_X, BOARD_Y + 9, BOARD, BOARD, 24);
        g.setColor(new Color(0, 0, 0, 100));
        g.fill(shadow);

        Shape outer = Theme.round(BOARD_X, BOARD_Y, BOARD, BOARD, 24);
        g.setPaint(new GradientPaint(
                (float) BOARD_X, (float) BOARD_Y, new Color(46, 37, 27),
                (float) BOARD_X, (float) (BOARD_Y + BOARD), new Color(29, 23, 17)));
        g.fill(outer);
        g.setColor(Theme.alpha(Theme.YELLOW, 55));
        g.setStroke(new BasicStroke(1.3f));
        g.draw(outer);

        double gx = BOARD_X + PAD;
        double gy = BOARD_Y + PAD;
        double gridEndX = gx + (SIZE - 1) * CELL;
        double gridEndY = gy + (SIZE - 1) * CELL;

        g.setColor(new Color(251, 191, 36, 65));
        g.setStroke(new BasicStroke(1f));
        for (int i = 0; i < SIZE; i++) {
            double x = gx + i * CELL;
            double y = gy + i * CELL;
            g.drawLine((int) x, (int) gy, (int) x, (int) gridEndY);
            g.drawLine((int) gx, (int) y, (int) gridEndX, (int) y);
        }
        g.setColor(new Color(251, 191, 36, 105));
        g.setStroke(new BasicStroke(1.4f));
        g.drawRect((int) gx, (int) gy, (int) (gridEndX - gx), (int) (gridEndY - gy));

        int[][] stars = {{3, 3}, {11, 3}, {3, 11}, {11, 11}, {7, 7}};
        for (int[] star : stars) {
            double cx = gx + star[0] * CELL;
            double cy = gy + star[1] * CELL;
            g.setColor(new Color(251, 191, 36, 150));
            g.fill(Theme.circle(cx, cy, 3.4));
        }

        if (state == State.PLAYER_TURN && hoverCol >= 0 && hoverRow >= 0
                && board[hoverRow][hoverCol] == 0) {
            double cx = gx + hoverCol * CELL;
            double cy = gy + hoverRow * CELL;
            g.setColor(new Color(15, 23, 42, 85));
            g.fill(Theme.circle(cx, cy, CELL * 0.4));
            g.setColor(new Color(255, 255, 255, 40));
            g.setStroke(new BasicStroke(1f));
            g.draw(Theme.circle(cx, cy, CELL * 0.4));
        }

        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                if (board[y][x] == 0) {
                    continue;
                }
                drawStone(g, gx + x * CELL, gy + y * CELL, board[y][x] == BLACK, CELL,
                        x == lastCol && y == lastRow, now);
            }
        }

        if (hintCol >= 0 && now < hintUntil && board[hintRow][hintCol] == 0) {
            double cx = gx + hintCol * CELL;
            double cy = gy + hintRow * CELL;
            double pulse = 0.5 + 0.5 * Math.sin(now / 150_000_000.0);
            g.setColor(Theme.alpha(Theme.CYAN, (int) (110 + pulse * 120)));
            g.setStroke(new BasicStroke(2.5f));
            g.draw(Theme.circle(cx, cy, CELL * 0.48));
            g.setColor(Theme.alpha(Theme.CYAN, 55));
            g.fill(Theme.circle(cx, cy, CELL * 0.4));
        }
    }

    private void drawStone(Graphics2D g, double cx, double cy, boolean black,
                           int cell, boolean last, long now) {
        double radius = cell * 0.43;
        g.setColor(new Color(0, 0, 0, 75));
        g.fill(Theme.circle(cx + 2.5, cy + 3.5, radius));

        Paint paint;
        if (black) {
            paint = new RadialGradientPaint(
                    new Point2D.Double(cx - radius * 0.35, cy - radius * 0.4),
                    (float) (radius * 1.5),
                    new float[]{0f, 0.55f, 1f},
                    new Color[]{
                            new Color(100, 116, 139),
                            new Color(30, 41, 59),
                            new Color(5, 9, 17)});
        } else {
            paint = new RadialGradientPaint(
                    new Point2D.Double(cx - radius * 0.35, cy - radius * 0.4),
                    (float) (radius * 1.5),
                    new float[]{0f, 0.6f, 1f},
                    new Color[]{
                            Color.WHITE,
                            new Color(241, 245, 249),
                            new Color(165, 180, 199)});
        }
        g.setPaint(paint);
        g.fill(Theme.circle(cx, cy, radius));
        g.setColor(black ? new Color(255, 255, 255, 70) : new Color(255, 255, 255, 150));
        g.setStroke(new BasicStroke(1f));
        g.draw(Theme.circle(cx, cy, radius));
        g.setColor(new Color(255, 255, 255, black ? 65 : 160));
        g.fill(Theme.circle(cx - radius * 0.35, cy - radius * 0.38, radius * 0.18));

        if (last) {
            double pulse = 0.75 + 0.25 * Math.sin(now / 350_000_000.0);
            g.setColor(Theme.alpha(Theme.PINK, (int) (180 + pulse * 60)));
            g.setStroke(new BasicStroke(2.2f));
            g.draw(Theme.circle(cx, cy, radius * 0.45));
            g.setColor(Theme.alpha(Theme.PINK, 190));
            g.fill(Theme.circle(cx, cy, radius * 0.14));
        }
    }

    private void drawStatusBar(Graphics2D g) {
        Color accent;
        String text;
        switch (state) {
            case PLAYER_TURN -> {
                accent = Theme.PINK;
                text = "你的回合  ·  黑棋";
            }
            case AI_THINKING -> {
                accent = Theme.CYAN;
                text = "AI 思考中…";
            }
            case PLAYER_WON -> {
                accent = Theme.GREEN;
                text = "你赢了！";
            }
            case AI_WON -> {
                accent = Theme.RED;
                text = "AI 获胜";
            }
            default -> {
                accent = Theme.MUTED;
                text = "平局";
            }
        }
        double w = 320;
        double x = (W - w) / 2;
        double y = BOARD_Y + BOARD + 14;
        Shape bar = Theme.round(x, y, w, 30, 15);
        g.setColor(Theme.alpha(Theme.PANEL, 175));
        g.fill(bar);
        g.setColor(Theme.alpha(accent, 60));
        g.setStroke(new BasicStroke(1f));
        g.draw(bar);
        g.setColor(accent);
        g.fill(Theme.circle(x + 24, y + 15, 4));
        g.setFont(Theme.regular(13));
        g.setColor(accent);
        Theme.drawCentered(g, text, W / 2.0, y + 20);
    }

    private void drawOverlay(Graphics2D g) {
        if (state != State.PLAYER_WON && state != State.AI_WON && state != State.DRAW) {
            return;
        }
        Shape board = Theme.round(BOARD_X, BOARD_Y, BOARD, BOARD, 24);
        g.setColor(new Color(4, 7, 12, 172));
        g.fill(board);
        Color accent = state == State.PLAYER_WON
                ? Theme.GREEN
                : state == State.AI_WON ? Theme.RED : Theme.MUTED;

        double cardW = 380;
        double cardH = 220;
        double cardX = BOARD_X + (BOARD - cardW) / 2.0;
        double cardY = BOARD_Y + (BOARD - cardH) / 2.0;
        Shape card = Theme.round(cardX, cardY, cardW, cardH, 22);
        g.setColor(new Color(0, 0, 0, 110));
        g.fill(Theme.round(cardX, cardY + 10, cardW, cardH, 22));
        g.setPaint(new GradientPaint(
                (float) cardX, (float) cardY, new Color(20, 27, 41, 248),
                (float) cardX, (float) (cardY + cardH), new Color(12, 17, 27, 248)));
        g.fill(card);
        g.setColor(Theme.alpha(accent, 135));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(card);

        double cx = BOARD_X + BOARD / 2.0;
        String title = state == State.PLAYER_WON ? "你赢了！"
                : state == State.AI_WON ? "AI 获胜" : "平局";
        g.setFont(Theme.bold(34));
        g.setColor(accent);
        Theme.drawCentered(g, title, cx, cardY + 70);

        g.setFont(Theme.regular(13));
        g.setColor(Theme.alpha(Theme.MUTED, 235));
        Theme.drawCentered(g, "本局共 " + history.size() + " 步  ·  胜场 " + wins,
                cx, cardY + 100);

        g.setFont(Theme.bold(16));
        g.setColor(accent);
        Theme.drawCentered(g, "按 R 再来一局", cx, cardY + 150);
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.DIM, 255));
        Theme.drawCentered(g, "Esc 返回菜单  ·  胜场会自动保存", cx, cardY + 186);
    }

    private void drawFooter(Graphics2D g) {
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.MUTED, 190));
        Theme.drawCentered(g,
                "点击落子  ·  1/2/3 AI 难度  ·  H 提示(" + hintsLeft + ")  ·  U 撤销  ·  R 重开  ·  Esc 菜单",
                W / 2.0, 786);
    }
}
