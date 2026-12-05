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
    private static final int WIN_SCORE = 100_000_000;
    private static final int[][] DIRECTIONS = {{1, 0}, {0, 1}, {1, 1}, {1, -1}};
    private static final String[] FOUR_PATTERNS = {
            "11110", "01111", "11011", "10111", "11101"
    };
    private static final String[] OPEN_THREE_PATTERNS = {
            "011100", "001110", "011010", "010110"
    };
    private static final String[] THREE_PATTERNS = {
            "11100", "00111", "11010", "01011", "10110", "01101"
    };
    private static final String[] OPEN_TWO_PATTERNS = {
            "001100", "011000", "000110", "010100", "001010", "010010"
    };
    private static final String[] TWO_PATTERNS = {
            "11000", "00011", "10100", "00101", "01010"
    };

    private static final class ScoredMove {
        final int col;
        final int row;
        final long score;

        ScoredMove(int col, int row, long score) {
            this.col = col;
            this.row = row;
            this.score = score;
        }
    }

    private enum State { PLAYER_TURN, AI_THINKING, PLAYER_WON, AI_WON, DRAW }

    private final Runnable exitToMenu;
    private final int[][] board = new int[SIZE][SIZE];
    private final List<int[]> history = new ArrayList<>();
    private final Random random = new Random();
    private final Timer aiTimer;
    private final Timer frameTimer;

    private State state = State.PLAYER_TURN;
    private int wins;
    private int aiLevel = 5;
    private int hoverAiLevel;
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
        bind(KeyEvent.VK_4, "ai-master", () -> setAiLevel(4));
        bind(KeyEvent.VK_5, "ai-super", () -> setAiLevel(5));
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
                hoverAiLevel = 0;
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
                int selectedLevel = difficultyAt(point);
                if (selectedLevel > 0) {
                    setAiLevel(selectedLevel);
                    return;
                }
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
        int levelTab = difficultyAt(point);
        int[] cell = levelTab > 0 ? null : intersectionAt(point);
        int col = cell == null ? -1 : cell[0];
        int row = cell == null ? -1 : cell[1];
        if (col != hoverCol || row != hoverRow || levelTab != hoverAiLevel) {
            hoverCol = col;
            hoverRow = row;
            hoverAiLevel = levelTab;
            boolean clickable = levelTab > 0 || (col >= 0 && row >= 0
                    && state == State.PLAYER_TURN && board[row][col] == 0);
            setCursor(clickable
                    ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                    : Cursor.getDefaultCursor());
            repaint();
        }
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
        aiLevel = Math.max(1, Math.min(5, level));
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
        int[] immediate = immediateWin(BLACK);
        if (immediate != null) {
            return immediate;
        }
        List<int[]> blocks = winningMoves(WHITE, 4);
        if (!blocks.isEmpty()) {
            return bestCellByScore(blocks, BLACK);
        }
        List<int[]> doubleThreats = doubleThreatMoves(BLACK);
        if (!doubleThreats.isEmpty()) {
            return bestCellByScore(doubleThreats, BLACK);
        }
        List<ScoredMove> scored = scoreCandidates(BLACK, 1.12, 0);
        if (scored.isEmpty()) {
            return firstEmptyCell();
        }
        return new int[]{scored.get(0).col, scored.get(0).row};
    }

    private int[] chooseAiMove() {
        int[] immediate = immediateWin(WHITE);
        if (immediate != null) {
            return immediate;
        }

        List<int[]> playerWins = winningMoves(BLACK, 4);
        if (!playerWins.isEmpty()
                && (aiLevel >= 2 || random.nextDouble() >= 0.45)) {
            return bestCellByScore(playerWins, WHITE);
        }

        if (aiLevel >= 2) {
            List<int[]> aiDoubleThreats = doubleThreatMoves(WHITE);
            if (!aiDoubleThreats.isEmpty()) {
                return bestCellByScore(aiDoubleThreats, WHITE);
            }
        }

        if (aiLevel >= 3) {
            // Forced-win search: continuous fours and open-four/double-four
            // threats. This finds wins that a static pattern score misses.
            int forcedDepth = aiLevel >= 5 ? 7 : aiLevel >= 4 ? 6 : 5;
            long forcedBudget = aiLevel >= 5 ? 700_000_000L
                    : aiLevel >= 4 ? 450_000_000L : 300_000_000L;
            int[] forced = vcfMove(WHITE, forcedDepth,
                    System.nanoTime() + forcedBudget);
            if (forced != null) {
                return forced;
            }
        }

        double defenseWeight = aiLevel == 1 ? 0.58 : aiLevel == 2 ? 1.20 : 1.18;
        double noise = aiLevel == 1 ? 120 : aiLevel == 2 ? 8 : 0;
        List<ScoredMove> scored = scoreCandidates(WHITE, defenseWeight, noise);
        if (scored.isEmpty()) {
            return firstEmptyCell();
        }
        if (aiLevel <= 2) {
            return new int[]{scored.get(0).col, scored.get(0).row};
        }

        // Hard mode: simulate the opponent's best tactical reply and then the
        // AI's follow-up. Double threats and forced blocks get explicit
        // penalties, so the AI does not walk into a lost race.
        int defenseDepth = aiLevel >= 5 ? 5 : aiLevel >= 4 ? 4 : 3;
        long defenseBudget = aiLevel >= 5 ? 320_000_000L
                : aiLevel >= 4 ? 220_000_000L : 150_000_000L;
        boolean opponentForced = aiLevel >= 3 && vcfMove(BLACK, defenseDepth,
                System.nanoTime() + defenseBudget) != null;
        int limit = Math.min(aiLevel >= 5 ? 28 : aiLevel >= 4 ? 22 : 18,
                scored.size());
        long bestValue = Long.MIN_VALUE;
        int[] bestMove = new int[]{scored.get(0).col, scored.get(0).row};
        long started = System.nanoTime();
        for (int i = 0; i < limit; i++) {
            ScoredMove move = scored.get(i);
            board[move.row][move.col] = WHITE;
            if (hasFive(move.col, move.row, WHITE)) {
                board[move.row][move.col] = 0;
                return new int[]{move.col, move.row};
            }
            int opponentWins = countWinningMoves(BLACK, 2);
            long defenseBonus = 0;
            if (opponentForced && i < (aiLevel >= 5 ? 12 : aiLevel >= 4 ? 10 : 8)) {
                boolean stillForced = vcfMove(BLACK, defenseDepth,
                        System.nanoTime() + (aiLevel >= 5 ? 140_000_000L
                                : aiLevel >= 4 ? 100_000_000L : 80_000_000L)) != null;
                defenseBonus = stillForced ? -30_000_000L : 30_000_000L;
            }
            int[] reply = bestReplyMove(BLACK);
            long opponentThreat = reply == null ? 0
                    : scoreMove(reply[0], reply[1], BLACK);
            long value;
            if (reply != null && opponentThreat >= WIN_SCORE) {
                value = -WIN_SCORE;
            } else if (reply != null) {
                board[reply[1]][reply[0]] = BLACK;
                if (hasFive(reply[0], reply[1], BLACK)) {
                    value = -WIN_SCORE;
                } else {
                    long followUp = bestReplyScore(WHITE);
                    value = move.score - (long) (opponentThreat * 0.90)
                            + (long) (followUp * 0.30);
                }
                board[reply[1]][reply[0]] = 0;
            } else {
                value = move.score;
            }
            if (opponentWins >= 2) {
                value -= 50_000_000L;
            } else if (opponentWins == 1) {
                value -= 2_000_000L;
            }
            value += defenseBonus;
            board[move.row][move.col] = 0;
            if (value > bestValue) {
                bestValue = value;
                bestMove = new int[]{move.col, move.row};
            }
            if (i >= 5 && System.nanoTime() - started
                    > (aiLevel >= 5 ? 500_000_000L
                    : aiLevel >= 4 ? 350_000_000L : 240_000_000L)) {
                break;
            }
        }
        return bestMove;
    }

    /**
     * Victory-by-continuous-fours search. At every node the AI only considers
     * moves that create a five or a four; the opponent is forced to answer the
     * single winning point. Two winning points mean an unanswerable double
     * threat. A small time budget keeps the UI responsive.
     */
    private int[] vcfMove(int player, int depth, long deadline) {
        List<int[]> roots = forcingMoves(player, 16, deadline);
        for (int[] root : roots) {
            if (System.nanoTime() >= deadline) {
                break;
            }
            board[root[1]][root[0]] = player;
            boolean wins = hasFive(root[0], root[1], player)
                    || (depth > 1 && vcfLine(player, depth - 1, deadline));
            board[root[1]][root[0]] = 0;
            if (wins) {
                return new int[]{root[0], root[1]};
            }
        }
        return null;
    }

    /** The player has just played a forcing move; test the opponent's reply. */
    private boolean vcfLine(int player, int depth, long deadline) {
        if (System.nanoTime() >= deadline) {
            return false;
        }
        int opponent = player == WHITE ? BLACK : WHITE;
        if (!winningMoves(opponent, 1).isEmpty()) {
            return false;
        }
        List<int[]> wins = winningMoves(player, 2);
        if (wins.size() >= 2) {
            return true;
        }
        if (wins.isEmpty()) {
            return false;
        }
        int[] block = wins.get(0);
        board[block[1]][block[0]] = opponent;
        boolean winsLine = !hasFive(block[0], block[1], opponent)
                && depth > 1 && vcfTurn(player, depth - 1, deadline);
        board[block[1]][block[0]] = 0;
        return winsLine;
    }

    private boolean vcfTurn(int player, int depth, long deadline) {
        if (depth <= 0 || System.nanoTime() >= deadline) {
            return false;
        }
        for (int[] root : forcingMoves(player, 16, deadline)) {
            if (System.nanoTime() >= deadline) {
                break;
            }
            board[root[1]][root[0]] = player;
            boolean wins = hasFive(root[0], root[1], player)
                    || vcfLine(player, depth, deadline);
            board[root[1]][root[0]] = 0;
            if (wins) {
                return true;
            }
        }
        return false;
    }

    private List<int[]> forcingMoves(int player, int limit, long deadline) {
        List<ScoredMove> scored = new ArrayList<>();
        for (int[] cell : candidateCells()) {
            if (System.nanoTime() >= deadline) {
                break;
            }
            board[cell[1]][cell[0]] = player;
            int wins = hasFive(cell[0], cell[1], player)
                    ? 2 : countWinningMoves(player, 2);
            board[cell[1]][cell[0]] = 0;
            if (wins > 0) {
                scored.add(new ScoredMove(cell[0], cell[1], wins));
            }
        }
        scored.sort((a, b) -> Long.compare(b.score, a.score));
        List<int[]> moves = new ArrayList<>();
        for (int i = 0; i < Math.min(limit, scored.size()); i++) {
            ScoredMove move = scored.get(i);
            moves.add(new int[]{move.col, move.row});
        }
        return moves;
    }

    private int[] bestReplyMove(int player) {
        int[] immediate = immediateWin(player);
        if (immediate != null) {
            return immediate;
        }
        int[] best = null;
        long bestScore = Long.MIN_VALUE;
        for (int[] cell : candidateCells()) {
            long score = scoreMove(cell[0], cell[1], player);
            if (score > bestScore) {
                bestScore = score;
                best = cell;
            }
        }
        return best;
    }

    private List<ScoredMove> scoreCandidates(int player, double defenseWeight, double noise) {
        List<int[]> cells = candidateCells();
        List<ScoredMove> scored = new ArrayList<>();
        int opponent = player == WHITE ? BLACK : WHITE;
        for (int[] cell : cells) {
            long attack = scoreMove(cell[0], cell[1], player);
            long defend = scoreMove(cell[0], cell[1], opponent);
            double center = 14 - (Math.abs(cell[0] - 7) + Math.abs(cell[1] - 7));
            long value = (long) (attack + defend * defenseWeight + center * 2.0
                    + random.nextDouble() * noise);
            scored.add(new ScoredMove(cell[0], cell[1], value));
        }
        scored.sort((a, b) -> Long.compare(b.score, a.score));
        return scored;
    }

    private long bestReplyScore(int player) {
        int[] move = bestReplyMove(player);
        return move == null ? 0 : scoreMove(move[0], move[1], player);
    }

    private long scoreMove(int col, int row, int player) {
        board[row][col] = player;
        long score;
        if (hasFive(col, row, player)) {
            score = WIN_SCORE;
        } else {
            score = evaluateStone(col, row, player);
            int wins = countWinningMoves(player, 2);
            if (wins >= 2) {
                score += 6_000_000;
            } else if (wins == 1) {
                score += 400_000;
            }
        }
        board[row][col] = 0;
        return score;
    }

    private int[] immediateWin(int player) {
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                if (board[y][x] == 0 && winsAt(x, y, player)) {
                    return new int[]{x, y};
                }
            }
        }
        return null;
    }

    private List<int[]> winningMoves(int player, int limit) {
        List<int[]> moves = new ArrayList<>();
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                if (board[y][x] == 0) {
                    board[y][x] = player;
                    boolean win = hasFive(x, y, player);
                    board[y][x] = 0;
                    if (win) {
                        moves.add(new int[]{x, y});
                        if (moves.size() >= limit) {
                            return moves;
                        }
                    }
                }
            }
        }
        return moves;
    }

    private int countWinningMoves(int player, int limit) {
        int count = 0;
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                if (board[y][x] == 0) {
                    board[y][x] = player;
                    boolean win = hasFive(x, y, player);
                    board[y][x] = 0;
                    if (win && ++count >= limit) {
                        return count;
                    }
                }
            }
        }
        return count;
    }

    private List<int[]> doubleThreatMoves(int player) {
        List<int[]> moves = new ArrayList<>();
        for (int[] cell : candidateCells()) {
            board[cell[1]][cell[0]] = player;
            int wins = countWinningMoves(player, 2);
            board[cell[1]][cell[0]] = 0;
            if (wins >= 2) {
                moves.add(cell);
            }
        }
        return moves;
    }

    private int[] bestCellByScore(List<int[]> cells, int player) {
        int[] best = cells.get(0);
        long bestScore = Long.MIN_VALUE;
        for (int[] cell : cells) {
            long score = scoreMove(cell[0], cell[1], player);
            if (score > bestScore) {
                bestScore = score;
                best = cell;
            }
        }
        return best;
    }

    private List<int[]> candidateCells() {
        boolean[][] marked = new boolean[SIZE][SIZE];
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
                            marked[ny][nx] = true;
                            any = true;
                        }
                    }
                }
            }
        }
        List<int[]> cells = new ArrayList<>();
        if (any) {
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    if (marked[y][x]) {
                        cells.add(new int[]{x, y});
                    }
                }
            }
        } else {
            cells.add(new int[]{SIZE / 2, SIZE / 2});
        }
        return cells;
    }

    private int[] firstEmptyCell() {
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                if (board[y][x] == 0) {
                    return new int[]{x, y};
                }
            }
        }
        return null;
    }

    private boolean winsAt(int col, int row, int player) {
        board[row][col] = player;
        boolean win = hasFive(col, row, player);
        board[row][col] = 0;
        return win;
    }

    /**
     * Evaluates the four lines through a just-placed stone using both contiguous
     * runs and broken patterns such as 11011 / 011010.
     */
    private long evaluateStone(int col, int row, int player) {
        long total = 0;
        int openThrees = 0;
        int fours = 0;
        int opponent = player == WHITE ? BLACK : WHITE;
        for (int[] dir : DIRECTIONS) {
            char[] chars = new char[9];
            for (int i = -4; i <= 4; i++) {
                int x = col + dir[0] * i;
                int y = row + dir[1] * i;
                if (x < 0 || y < 0 || x >= SIZE || y >= SIZE || board[y][x] == opponent) {
                    chars[i + 4] = '2';
                } else if (board[y][x] == player) {
                    chars[i + 4] = '1';
                } else {
                    chars[i + 4] = '0';
                }
            }
            String line = new String(chars);
            long score;
            if (line.contains("11111")) {
                score = WIN_SCORE;
            } else if (line.contains("011110")) {
                score = 1_000_000;
                fours++;
            } else if (containsAny(line, FOUR_PATTERNS)) {
                score = 100_000;
                fours++;
            } else if (containsAny(line, OPEN_THREE_PATTERNS)) {
                score = 14_000;
                openThrees++;
            } else if (containsAny(line, THREE_PATTERNS)) {
                score = 2_400;
            } else if (containsAny(line, OPEN_TWO_PATTERNS)) {
                score = 320;
            } else if (containsAny(line, TWO_PATTERNS)) {
                score = 70;
            } else if (line.indexOf('1') >= 0) {
                score = 2;
            } else {
                score = 0;
            }
            total += score;
        }
        if (openThrees >= 2) {
            total += 30_000;
        }
        if (fours >= 2) {
            total += 600_000;
        }
        return total;
    }

    private static boolean containsAny(String text, String[] patterns) {
        for (String pattern : patterns) {
            if (text.contains(pattern)) {
                return true;
            }
        }
        return false;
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
        String levelName = aiLevel == 1 ? "休闲" : aiLevel == 2 ? "普通"
                : aiLevel == 3 ? "挑战" : aiLevel == 4 ? "大师" : "超级";
        g.drawString("GOMOKU  ·  你执黑先行  ·  AI " + levelName, 50, 74);

        g.setColor(Theme.alpha(Theme.PINK, 170));
        g.fill(Theme.round(48, 84, 42, 3, 1.5));

        g.setFont(Theme.regular(10));
        g.setColor(Theme.alpha(Theme.MUTED, 220));
        g.drawString("AI 难度", 240, 55);
        String[] levelNames = {"休闲", "普通", "挑战", "大师", "超级"};
        for (int i = 0; i < levelNames.length; i++) {
            int level = i + 1;
            boolean active = aiLevel == level;
            boolean hover = hoverAiLevel == level;
            double x = 292 + i * 68;
            Shape tab = Theme.round(x, 30, 64, 40, 12);
            g.setColor(Theme.alpha(active ? Theme.PINK : Theme.PANEL,
                    active ? 42 : hover ? 210 : 165));
            g.fill(tab);
            g.setColor(Theme.alpha(Theme.PINK, active ? 165 : hover ? 115 : 38));
            g.setStroke(new BasicStroke(active ? 1.6f : 1f));
            g.draw(tab);
            g.setFont(active ? Theme.bold(13) : Theme.regular(12));
            g.setColor(active ? Theme.PINK : hover
                    ? Theme.TEXT : Theme.alpha(Theme.MUTED, 225));
            Theme.drawCentered(g, levelNames[i], x + 32, 55);
            g.setFont(Theme.regular(8));
            g.setColor(Theme.alpha(active ? Theme.PINK : Theme.DIM, 190));
            g.drawString(String.valueOf(level), (float) (x + 9), (float) (yTabBaseline()));
        }

        pill(g, 650, 22, 124, 54, "胜场", String.valueOf(wins), Theme.PINK);
        pill(g, 784, 22, 128, 54, "步数", String.valueOf(history.size()), Theme.TEXT);
    }

    private double yTabBaseline() {
        return 42;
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
                "点击落子  ·  1-5 AI 难度  ·  H 提示(" + hintsLeft + ")  ·  U 撤销  ·  R 重开  ·  Esc 菜单",
                W / 2.0, 786);
    }
}
