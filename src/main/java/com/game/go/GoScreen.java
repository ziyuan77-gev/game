package com.game.go;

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
 * built-in opponent.
 */
public final class GoScreen extends ScaledScreen {

    private static final int W = 960;
    private static final int H = 800;
    private static final int N = 9;
    private static final int BLACK = 1;
    private static final int WHITE = 2;
    private static final int BOARD_X = 155;
    private static final int BOARD_Y = 92;
    private static final int BOARD_W = 650;
    private static final int BOARD_H = 650;
    private static final int CELL = 74;
    private static final int GRID_X = 184;
    private static final int GRID_Y = 121;
    private static final int STONE_R = 27;
    private static final long SEARCH_INF = 1_000_000_000L;
    private static final double KOMI = 6.5;
    private static final String WINS_KEY = "go_wins";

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
    private String aiStatus = "AI: 强化";
    private int aiLevel = 5;
    private int hoverAiLevel;
    private int searchBranchLimit = 16;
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
        bind(KeyEvent.VK_1, "ai-simple", () -> setAiLevel(1));
        bind(KeyEvent.VK_2, "ai-normal", () -> setAiLevel(2));
        bind(KeyEvent.VK_3, "ai-strong", () -> setAiLevel(3));
        bind(KeyEvent.VK_4, "ai-master", () -> setAiLevel(4));
        bind(KeyEvent.VK_5, "ai-super", () -> setAiLevel(5));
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
                Point2D point = toDesign(event.getPoint());
                int level = difficultyAt(point);
                if (level > 0) {
                    hoverAiLevel = level;
                    hoverX = hoverY = -1;
                    setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                    repaint();
                    return;
                }
                hoverAiLevel = 0;
                int[] cell = intersectionAt(point);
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
                hoverAiLevel = 0;
                setCursor(Cursor.getDefaultCursor());
                repaint();
            }

            @Override
            public void mousePressed(MouseEvent event) {
                requestFocusInWindow();
                Point2D point = toDesign(event.getPoint());
                int level = difficultyAt(point);
                if (level > 0) {
                    setAiLevel(level);
                    return;
                }
                if (state != State.PLAYER_TURN || aiThinking) {
                    return;
                }
                int[] cell = intersectionAt(point);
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

    private int difficultyAt(Point2D point) {
        double y = point.getY();
        if (y < 30 || y > 72) {
            return 0;
        }
        for (int i = 0; i < 5; i++) {
            double x = 292 + i * 68;
            if (point.getX() >= x && point.getX() <= x + 64) {
                return i + 1;
            }
        }
        return 0;
    }

    private void setAiLevel(int level) {
        aiLevel = Math.max(1, Math.min(5, level));
        aiStatus = "AI: " + aiLevelName();
        SoundFx.play("click");
        repaint();
    }

    private String aiLevelName() {
        return aiLevel == 1 ? "简单" : aiLevel == 2 ? "标准"
                : aiLevel == 3 ? "强化" : aiLevel == 4 ? "大师" : "超级";
    }

    private void drawDifficultyTabs(Graphics2D g) {
        g.setFont(Theme.regular(10));
        g.setColor(Theme.alpha(Theme.MUTED, 220));
        g.drawString("AI 难度", 240, 55);
        String[] names = {"简单", "标准", "强化", "大师", "超级"};
        for (int i = 0; i < names.length; i++) {
            int level = i + 1;
            boolean active = aiLevel == level;
            boolean hover = hoverAiLevel == level;
            double x = 292 + i * 68;
            Shape tab = Theme.round(x, 30, 64, 40, 12);
            g.setColor(Theme.alpha(active ? Theme.GREEN : Theme.PANEL,
                    active ? 42 : hover ? 210 : 165));
            g.fill(tab);
            g.setColor(Theme.alpha(Theme.GREEN, active ? 165 : hover ? 115 : 38));
            g.setStroke(new BasicStroke(active ? 1.6f : 1f));
            g.draw(tab);
            g.setFont(active ? Theme.bold(13) : Theme.regular(12));
            g.setColor(active ? Theme.GREEN : hover
                    ? Theme.TEXT : Theme.alpha(Theme.MUTED, 225));
            Theme.drawCentered(g, names[i], x + 32, 55);
            g.setFont(Theme.regular(8));
            g.setColor(Theme.alpha(active ? Theme.GREEN : Theme.DIM, 190));
            g.drawString(String.valueOf(level), (float) (x + 9), 42);
        }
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
        aiStatus = "AI: 强化";
        repaint();
    }

    private void tryPlayerMove(int x, int y) {
        if (state == State.GAME_OVER) {
            return;
        }
        if (isBoardFull()) {
            endAndScore();
            return;
        }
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
        if (isBoardFull()) {
            endAndScore();
            return;
        }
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
        if (consecutivePasses >= 2 || isBoardFull()) {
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
            aiStatus = "AI: 强化";
            repaint();
        }
    }

    private void startAiTurn() {
        if (state != State.AI_TURN) return;
        if (isBoardFull()) {
            endAndScore();
            return;
        }
        aiThinking = true;
        int token = ++aiToken;
        aiStatus = "AI 思考中…";
        repaint();
        SwingUtilities.invokeLater(() -> runBuiltinAi(token));
    }

    private void runBuiltinAi(int token) {
        if (token != aiToken || state != State.AI_TURN) return;
        aiThinking = true;
        int[] move = chooseBuiltinMove();
        if (token != aiToken || state != State.AI_TURN) return;
        aiThinking = false;
        aiStatus = "AI: 强化";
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
        if (isBoardFull()) {
            endAndScore();
            return;
        }
        repaint();
    }

    private static final class Candidate {
        final int x;
        final int y;
        final Result result;
        final long heuristic;

        Candidate(int x, int y, Result result, long heuristic) {
            this.x = x;
            this.y = y;
            this.result = result;
            this.heuristic = heuristic;
        }
    }

    private int[] chooseBuiltinMove() {
        int[] opening = openingMove();
        if (opening != null) {
            return opening;
        }
        int rootLimit = aiLevel == 1 ? 12 : aiLevel == 2 ? 18
                : aiLevel == 3 ? 24 : aiLevel == 4 ? 30 : 36;
        searchBranchLimit = aiLevel == 1 ? 8 : aiLevel == 2 ? 12
                : aiLevel == 3 ? 16 : aiLevel == 4 ? 20 : 24;
        List<Candidate> roots = orderedCandidates(board, WHITE, positions, rootLimit, true);
        if (roots.isEmpty()) {
            return null;
        }
        Candidate best = roots.get(0);
        long budget = aiLevel == 1 ? 150_000_000L
                : aiLevel == 2 ? 700_000_000L
                : aiLevel == 3 ? 1_500_000_000L
                : aiLevel == 4 ? 2_500_000_000L : 3_500_000_000L;
        int maxDepth = aiLevel == 1 ? 1 : aiLevel == 2 ? 3
                : aiLevel == 3 ? 4 : aiLevel == 4 ? 5 : 6;
        long deadline = System.nanoTime() + budget;
        for (int depth = 1; depth <= maxDepth; depth++) {
            Candidate depthBest = null;
            long depthBestValue = Long.MIN_VALUE;
            boolean complete = true;
            for (Candidate candidate : roots) {
                List<String> line = new ArrayList<>(positions);
                line.add(boardString(candidate.result.board));
                long value = -goSearch(candidate.result.board, BLACK, depth - 1,
                        -SEARCH_INF, SEARCH_INF, deadline, line, 1);
                value += candidate.heuristic / 8;
                if (value > depthBestValue) {
                    depthBestValue = value;
                    depthBest = candidate;
                }
                if (System.nanoTime() >= deadline) {
                    complete = false;
                    break;
                }
            }
            if (depthBest != null) {
                best = depthBest;
            }
            if (!complete) {
                break;
            }
        }
        return new int[]{best.x, best.y};
    }

    /** Alpha-beta over legal Go moves, including captures and the ko rule. */
    private long goSearch(int[][] b, int side, int depth, long alpha, long beta,
                          long deadline, List<String> line, int ply) {
        if (depth <= 0 || System.nanoTime() >= deadline) {
            return evaluateGo(b, side);
        }
        List<Candidate> moves = orderedCandidates(b, side, line, searchBranchLimit, false);
        if (moves.isEmpty()) {
            return evaluateGo(b, side);
        }
        long best = -SEARCH_INF;
        for (Candidate move : moves) {
            line.add(boardString(move.result.board));
            int opponent = side == BLACK ? WHITE : BLACK;
            long value = -goSearch(move.result.board, opponent, depth - 1,
                    -beta, -alpha, deadline, line, ply + 1);
            line.remove(line.size() - 1);
            if (value > best) {
                best = value;
            }
            if (best > alpha) {
                alpha = best;
            }
            if (alpha >= beta) {
                break;
            }
            if (System.nanoTime() >= deadline) {
                break;
            }
        }
        return best;
    }

    private List<Candidate> orderedCandidates(int[][] b, int side, List<String> line,
                                              int limit, boolean root) {
        List<Candidate> candidates = new ArrayList<>();
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
                if (b[y][x] != 0 || isOwnEye(b, x, y, side)) {
                    continue;
                }
                Result result = playMove(b, x, y, side, line);
                if (result == null) {
                    continue;
                }
                candidates.add(new Candidate(x, y, result,
                        moveHeuristic(b, result, x, y, side, root)));
            }
        }
        candidates.sort((a, b1) -> Long.compare(b1.heuristic, a.heuristic));
        if (candidates.size() > limit) {
            return new ArrayList<>(candidates.subList(0, limit));
        }
        return candidates;
    }

    private long moveHeuristic(int[][] before, Result result, int x, int y,
                               int side, boolean root) {
        int opponent = side == BLACK ? WHITE : BLACK;
        int liberties = libertiesAt(result.board, x, y, side);
        long score = result.captured * 140L + Math.min(liberties, 8) * 9L;
        if (liberties == 1) {
            score -= 170;
        }
        int ownAtariBefore = atariGroups(before, side);
        int ownAtariAfter = atariGroups(result.board, side);
        int enemyAtariBefore = atariGroups(before, opponent);
        int enemyAtariAfter = atariGroups(result.board, opponent);
        score += (ownAtariBefore - ownAtariAfter) * 110L;
        score += (enemyAtariAfter - enemyAtariBefore) * 38L;
        for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            int nx = x + d[0];
            int ny = y + d[1];
            if (inBoard(nx, ny) && result.board[ny][nx] == side) {
                score += 3;
            }
        }
        if (root) {
            score += 6 - (Math.abs(x - 4) + Math.abs(y - 4));
            if (lastX >= 0) {
                score += Math.max(0, 9 - (Math.abs(x - lastX) + Math.abs(y - lastY)));
            }
            score += random.nextInt(3);
        }
        return score;
    }

    private int[] openingMove() {
        if (stoneCount(board, WHITE) != 0) {
            return null;
        }
        int blackStones = stoneCount(board, BLACK);
        if (blackStones == 0) {
            return legalPoint(4, 4);
        }
        int[] best = null;
        int bestDistance = -1;
        for (int[] corner : new int[][]{{2, 2}, {6, 2}, {2, 6}, {6, 6}}) {
            if (board[corner[1]][corner[0]] != 0) {
                continue;
            }
            int distance = lastX < 0 ? 0
                    : Math.abs(corner[0] - lastX) + Math.abs(corner[1] - lastY);
            if (distance > bestDistance) {
                bestDistance = distance;
                best = corner;
            }
        }
        if (best == null) {
            return null;
        }
        return legalPoint(best[0], best[1]);
    }

    private int[] legalPoint(int x, int y) {
        if (board[y][x] != 0 || isOwnEye(board, x, y, WHITE)) {
            return null;
        }
        return playMove(board, x, y, WHITE, positions) == null
                ? null : new int[]{x, y};
    }

    private int stoneCount(int[][] b, int color) {
        int count = 0;
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
                if (b[y][x] == color) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * Static evaluation from the perspective of {@code perspective}. It blends
     * group safety, liberties and true eyes so the shallow search values both
     * immediate tactics and long-term shape.
     */
    private long evaluateGo(int[][] b, int perspective) {
        long score = 0;
        boolean[][] seen = new boolean[N][N];
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
                int color = b[y][x];
                if (color == 0 || seen[y][x]) {
                    continue;
                }
                int[] stats = groupStats(b, x, y, seen);
                long value = stats[0] * 20L + Math.min(stats[1], 8) * 8L;
                if (stats[1] >= 3) {
                    value += 7;
                } else if (stats[1] == 2) {
                    value -= 4;
                }
                // Keep a group's value positive even when it has one liberty.
                // Otherwise removing an opponent's weak group would look like
                // a loss of score, and the AI would avoid capturing it.
                value = Math.max(4L, value);
                score += color == perspective ? value : -value;
            }
        }
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
                if (b[y][x] != 0) {
                    continue;
                }
                if (isOwnEye(b, x, y, BLACK)) {
                    score += perspective == BLACK ? 7 : -7;
                }
                if (isOwnEye(b, x, y, WHITE)) {
                    score += perspective == WHITE ? 7 : -7;
                }
            }
        }
        score += territoryScore(b, perspective);
        return score;
    }

    /**
     * Count only empty regions bordered by a single colour. Early regions
     * usually touch both players' stones and remain neutral; enclosed or
     * one-sided regions become real territory.
     */
    private long territoryScore(int[][] b, int perspective) {
        boolean[][] seen = new boolean[N][N];
        long score = 0;
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
                if (b[y][x] != 0 || seen[y][x]) {
                    continue;
                }
                List<int[]> region = new ArrayList<>();
                int[] border = new int[2];
                collectTerritory(b, x, y, seen, region, border);
                if (border[0] > 0 && border[1] == 0) {
                    score += perspective == BLACK ? region.size() * 3L : -region.size() * 3L;
                } else if (border[1] > 0 && border[0] == 0) {
                    score += perspective == WHITE ? region.size() * 3L : -region.size() * 3L;
                }
            }
        }
        return score;
    }

    private void collectTerritory(int[][] b, int x, int y, boolean[][] seen,
                                  List<int[]> region, int[] border) {
        List<int[]> stack = new ArrayList<>();
        stack.add(new int[]{x, y});
        while (!stack.isEmpty()) {
            int[] point = stack.remove(stack.size() - 1);
            int px = point[0];
            int py = point[1];
            if (!inBoard(px, py) || seen[py][px]) {
                continue;
            }
            seen[py][px] = true;
            if (b[py][px] == BLACK) {
                border[0]++;
                continue;
            }
            if (b[py][px] == WHITE) {
                border[1]++;
                continue;
            }
            region.add(point);
            stack.add(new int[]{px + 1, py});
            stack.add(new int[]{px - 1, py});
            stack.add(new int[]{px, py + 1});
            stack.add(new int[]{px, py - 1});
        }
    }

    private int[] groupStats(int[][] b, int startX, int startY, boolean[][] seen) {
        int color = b[startY][startX];
        int stones = 0;
        int liberties = 0;
        boolean[][] libertySeen = new boolean[N][N];
        List<int[]> stack = new ArrayList<>();
        stack.add(new int[]{startX, startY});
        while (!stack.isEmpty()) {
            int[] point = stack.remove(stack.size() - 1);
            int x = point[0];
            int y = point[1];
            if (!inBoard(x, y) || seen[y][x] || b[y][x] != color) {
                continue;
            }
            seen[y][x] = true;
            stones++;
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int nx = x + d[0];
                int ny = y + d[1];
                if (!inBoard(nx, ny)) {
                    continue;
                }
                if (b[ny][nx] == 0 && !libertySeen[ny][nx]) {
                    libertySeen[ny][nx] = true;
                    liberties++;
                } else if (b[ny][nx] == color) {
                    stack.add(new int[]{nx, ny});
                }
            }
        }
        return new int[]{stones, liberties};
    }

    private boolean isOwnEye(int[][] b, int x, int y, int who) {
        if (b[y][x] != 0) return false;
        int diagonalOwn = 0;
        int[][] orth = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : orth) {
            int nx = x + d[0];
            int ny = y + d[1];
            if (inBoard(nx, ny) && b[ny][nx] != who) return false;
        }
        int[][] diag = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
        for (int[] d : diag) {
            int nx = x + d[0];
            int ny = y + d[1];
            if (!inBoard(nx, ny) || b[ny][nx] == who) diagonalOwn++;
        }
        return diagonalOwn >= 3;
    }

    private int atariGroups(int[][] b, int who) {
        boolean[][] seen = new boolean[N][N];
        int count = 0;
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
                if (b[y][x] != who || seen[y][x]) continue;
                List<int[]> stack = new ArrayList<>();
                boolean[][] libSeen = new boolean[N][N];
                int liberties = 0;
                boolean stones = false;
                stack.add(new int[]{x, y});
                while (!stack.isEmpty()) {
                    int[] p = stack.remove(stack.size() - 1);
                    int px = p[0], py = p[1];
                    if (!inBoard(px, py) || seen[py][px] || b[py][px] != who) continue;
                    seen[py][px] = true;
                    stones = true;
                    for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                        int nx = px + d[0], ny = py + d[1];
                        if (inBoard(nx, ny) && b[ny][nx] == 0 && !libSeen[ny][nx]) {
                            libSeen[ny][nx] = true;
                            liberties++;
                        }
                        if (inBoard(nx, ny) && b[ny][nx] == who) {
                            stack.add(new int[]{nx, ny});
                        }
                    }
                }
                if (stones && liberties == 1) count++;
            }
        }
        return count;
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
        aiStatus = "AI: 强化";
        SoundFx.play("click");
        repaint();
    }

    private boolean isBoardFull() {
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
                if (board[y][x] == 0) {
                    return false;
                }
            }
        }
        return true;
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
        g.drawString("GO  ·  9×9 大棋盘  ·  你执黑  ·  贴目 6.5", 50, 74);
        g.setColor(Theme.alpha(Theme.GREEN, 165));
        g.fill(Theme.round(48, 84, 42, 3, 1.5));
        drawDifficultyTabs(g);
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
                b.fillOval(GRID_X + star[0] * CELL - 4,
                        GRID_Y + star[1] * CELL - 4, 8, 8);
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
                b.fill(new Ellipse2D.Double(GRID_X + hoverX * CELL - STONE_R,
                        GRID_Y + hoverY * CELL - STONE_R, STONE_R * 2.0, STONE_R * 2.0));
            }
            if (lastX >= 0) {
                b.setColor(Theme.alpha(Theme.PINK, 200));
                b.setStroke(new BasicStroke(2f));
                b.draw(new Ellipse2D.Double(GRID_X + lastX * CELL - 9,
                        GRID_Y + lastY * CELL - 9, 18, 18));
            }
        } finally {
            b.dispose();
        }
    }

    private void drawStone(Graphics2D g, int x, int y, int color) {
        int px = GRID_X + x * CELL;
        int py = GRID_Y + y * CELL;
        g.setColor(new Color(0, 0, 0, 80));
        g.fill(new Ellipse2D.Double(px - STONE_R + 2, py - STONE_R + 4,
                STONE_R * 2.0, STONE_R * 2.0));
        if (color == BLACK) {
            g.setPaint(new RadialGradientPaint(
                    new Point2D.Double(px - 8, py - 10), 39f,
                    new float[]{0f, 0.65f, 1f},
                    new Color[]{new Color(105, 116, 133),
                            new Color(35, 42, 53), new Color(8, 12, 18)}));
        } else {
            g.setPaint(new RadialGradientPaint(
                    new Point2D.Double(px - 8, py - 10), 39f,
                    new float[]{0f, 0.65f, 1f},
                    new Color[]{Color.WHITE, new Color(232, 236, 240),
                            new Color(163, 174, 188)}));
        }
        g.fill(new Ellipse2D.Double(px - STONE_R, py - STONE_R,
                STONE_R * 2.0, STONE_R * 2.0));
        g.setColor(color == BLACK ? new Color(255, 255, 255, 55)
                : new Color(255, 255, 255, 165));
        g.setStroke(new BasicStroke(1.2f));
        g.draw(new Ellipse2D.Double(px - STONE_R, py - STONE_R,
                STONE_R * 2.0, STONE_R * 2.0));
    }

    private void drawStatus(Graphics2D g) {
        String text = switch (state) {
            case PLAYER_TURN -> "黑方行棋 · 提子 " + blackCaptures + "  ·  AI: " + aiLevelName();
            case AI_TURN -> aiThinking ? "AI 思考中…" : "白方回合";
            case GAME_OVER -> "黑 " + blackScore + "  ·  白 " + whiteScore + " + 6.5  ·  "
                    + (blackWon ? "黑胜" : "白胜");
        };
        g.setFont(Theme.regular(10));
        g.setColor(Theme.alpha(Theme.MUTED, 220));
        Theme.drawCentered(g, text, W / 2.0, 758);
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
                "点击交叉点落子   ·   1-5 AI 难度   ·   P 停一手   ·   U 撤销   ·   R 重开   ·   Esc 菜单",
                W / 2.0, 790);
    }
}
