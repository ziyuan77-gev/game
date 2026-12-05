package com.game.xiangqi;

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
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Chinese chess (Xiangqi) with complete piece movement, check detection, a
 * built-in alpha-beta opponent.
 */
public final class XiangqiScreen extends ScaledScreen {

    private static final int W = 960;
    private static final int H = 800;
    private static final int RED = 1;
    private static final int BLACK = -1;
    private static final int KING = 1;
    private static final int ADVISOR = 2;
    private static final int ELEPHANT = 3;
    private static final int HORSE = 4;
    private static final int ROOK = 5;
    private static final int CANNON = 6;
    private static final int PAWN = 7;
    private static final int BOARD_X = 180;
    private static final int BOARD_Y = 100;
    private static final int BOARD_W = 600;
    private static final int BOARD_H = 650;
    private static final int CELL = 62;
    private static final int GRID_X = 232;
    private static final int GRID_Y = 146;
    private static final String WINS_KEY = "xiangqi_wins";
    private static final long WIN_SCORE = 10_000_000L;

    private enum State { PLAYER_TURN, AI_TURN, PLAYER_WON, AI_WON }

    private static final class Move {
        final int fromX;
        final int fromY;
        final int toX;
        final int toY;

        Move(int fromX, int fromY, int toX, int toY) {
            this.fromX = fromX;
            this.fromY = fromY;
            this.toX = toX;
            this.toY = toY;
        }
    }

    private final Runnable exitToMenu;
    private final int[][] board = new int[10][9];
    private final List<int[]> history = new ArrayList<>();
    private final Random random = new Random();
    private final char[] redNames = {'?', '帅', '仕', '相', '马', '车', '炮', '兵'};
    private final char[] blackNames = {'?', '将', '士', '象', '马', '车', '炮', '卒'};

    private State state = State.PLAYER_TURN;
    private int wins;
    private int selectedX = -1;
    private int selectedY = -1;
    private final List<Move> selectedMoves = new ArrayList<>();
    private int hoverX = -1;
    private int hoverY = -1;
    private int lastFromX = -1;
    private int lastFromY = -1;
    private int lastToX = -1;
    private int lastToY = -1;
    private boolean aiThinking;
    private int aiToken;
    private String aiStatus = "AI: 强化";
    private int aiLevel = 5;
    private int hoverAiLevel;
    private int searchQDepth = 4;
    private boolean checkExtensions;
    private final Move[][] killers = new Move[20][2];
    private final int[][] historyScores = new int[90][90];

    public XiangqiScreen(Runnable exitToMenu) {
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
        bind(KeyEvent.VK_R, "restart", this::newGame);
        bind(KeyEvent.VK_U, "undo", this::undo);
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
                updateHover(event);
            }

            @Override
            public void mouseExited(MouseEvent event) {
                hoverX = -1;
                hoverY = -1;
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
                    click(cell[0], cell[1]);
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private void updateHover(MouseEvent event) {
        Point2D point = toDesign(event.getPoint());
        int level = difficultyAt(point);
        if (level > 0) {
            hoverAiLevel = level;
            hoverX = -1;
            hoverY = -1;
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
            boolean clickable = x >= 0 && state == State.PLAYER_TURN
                    && (board[y][x] > 0 || selectedMoveTo(x, y) != null);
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
            g.setColor(Theme.alpha(active ? Theme.RED : Theme.PANEL,
                    active ? 42 : hover ? 210 : 165));
            g.fill(tab);
            g.setColor(Theme.alpha(Theme.RED, active ? 165 : hover ? 115 : 38));
            g.setStroke(new BasicStroke(active ? 1.6f : 1f));
            g.draw(tab);
            g.setFont(active ? Theme.bold(13) : Theme.regular(12));
            g.setColor(active ? Theme.RED : hover
                    ? Theme.TEXT : Theme.alpha(Theme.MUTED, 225));
            Theme.drawCentered(g, names[i], x + 32, 55);
            g.setFont(Theme.regular(8));
            g.setColor(Theme.alpha(active ? Theme.RED : Theme.DIM, 190));
            g.drawString(String.valueOf(level), (float) (x + 9), 42);
        }
    }

    private int[] intersectionAt(Point2D point) {
        int x = (int) Math.round((point.getX() - GRID_X) / (double) CELL);
        int y = (int) Math.round((point.getY() - GRID_Y) / (double) CELL);
        if (x < 0 || y < 0 || x >= 9 || y >= 10) {
            return null;
        }
        double dx = point.getX() - (GRID_X + x * CELL);
        double dy = point.getY() - (GRID_Y + y * CELL);
        if (Math.hypot(dx, dy) > CELL * 0.55) {
            return null;
        }
        return new int[]{x, y};
    }

    private void newGame() {
        aiToken++;
        aiThinking = false;
        state = State.PLAYER_TURN;
        for (int y = 0; y < 10; y++) {
            for (int x = 0; x < 9; x++) {
                board[y][x] = 0;
            }
        }
        int[] back = {ROOK, HORSE, ELEPHANT, ADVISOR, KING, ADVISOR, ELEPHANT, HORSE, ROOK};
        for (int x = 0; x < 9; x++) {
            board[0][x] = -back[x];
            board[9][x] = back[x];
        }
        board[2][1] = -CANNON;
        board[2][7] = -CANNON;
        board[7][1] = CANNON;
        board[7][7] = CANNON;
        for (int x = 0; x < 9; x += 2) {
            board[3][x] = -PAWN;
            board[6][x] = PAWN;
        }
        history.clear();
        selectedX = -1;
        selectedY = -1;
        selectedMoves.clear();
        lastFromX = -1;
        lastFromY = -1;
        lastToX = -1;
        lastToY = -1;
        aiStatus = "AI: 强化";
        repaint();
    }

    private void click(int x, int y) {
        if (selectedX < 0) {
            if (board[y][x] > 0) {
                select(x, y);
            }
            return;
        }
        Move move = selectedMoveTo(x, y);
        if (move != null) {
            makeMove(move);
            selectedX = -1;
            selectedY = -1;
            selectedMoves.clear();
            afterPlayerMove();
            return;
        }
        if (board[y][x] > 0) {
            select(x, y);
        } else {
            selectedX = -1;
            selectedY = -1;
            selectedMoves.clear();
            repaint();
        }
    }

    private void select(int x, int y) {
        selectedX = x;
        selectedY = y;
        selectedMoves.clear();
        for (Move move : legalMoves(RED)) {
            if (move.fromX == x && move.fromY == y) {
                selectedMoves.add(move);
            }
        }
        SoundFx.play("click");
        repaint();
    }

    private Move selectedMoveTo(int x, int y) {
        for (Move move : selectedMoves) {
            if (move.toX == x && move.toY == y) {
                return move;
            }
        }
        return null;
    }

    private void afterPlayerMove() {
        if (legalMoves(BLACK).isEmpty()) {
            state = State.PLAYER_WON;
            wins++;
            wins = HighScores.submit(WINS_KEY, wins);
            SoundFx.play("win");
            repaint();
            return;
        }
        state = State.AI_TURN;
        startAiTurn();
    }

    private void startAiTurn() {
        if (state != State.AI_TURN) {
            return;
        }
        aiThinking = true;
        aiToken++;
        int token = aiToken;
        aiStatus = "AI 思考中…";
        repaint();
        SwingUtilities.invokeLater(() -> runBuiltinAi(token));
    }

    private void runBuiltinAi(int token) {
        if (token != aiToken || state != State.AI_TURN) {
            return;
        }
        aiThinking = true;
        Move move = findBestMove(BLACK);
        if (token != aiToken || state != State.AI_TURN) {
            return;
        }
        aiThinking = false;
        if (move == null) {
            state = State.PLAYER_WON;
            wins++;
            wins = HighScores.submit(WINS_KEY, wins);
            SoundFx.play("win");
            repaint();
            return;
        }
        makeMove(move);
        afterAiMove();
    }

    private void afterAiMove() {
        selectedX = -1;
        selectedY = -1;
        selectedMoves.clear();
        if (legalMoves(RED).isEmpty()) {
            state = State.AI_WON;
            SoundFx.play("lose");
        } else {
            state = State.PLAYER_TURN;
            aiStatus = "AI: 强化";
        }
        repaint();
    }

    private void undo() {
        if (state == State.PLAYER_WON || state == State.AI_WON) {
            return;
        }
        if (state == State.AI_TURN && aiThinking) {
            aiToken++;
            aiThinking = false;
        }
        if (history.isEmpty()) {
            return;
        }
        int[] last = history.get(history.size() - 1);
        undoLast();
        if (last[6] == BLACK && !history.isEmpty()) {
            undoLast();
        }
        state = State.PLAYER_TURN;
        selectedX = -1;
        selectedY = -1;
        selectedMoves.clear();
        aiStatus = "AI: 强化";
        SoundFx.play("click");
        repaint();
    }

    private void makeMove(Move move) {
        int piece = board[move.fromY][move.fromX];
        int captured = board[move.toY][move.toX];
        board[move.toY][move.toX] = piece;
        board[move.fromY][move.fromX] = 0;
        history.add(new int[]{move.fromX, move.fromY, move.toX, move.toY,
                piece, captured, Integer.signum(piece)});
        lastFromX = move.fromX;
        lastFromY = move.fromY;
        lastToX = move.toX;
        lastToY = move.toY;
        SoundFx.play(captured == 0 ? "move" : "click");
    }

    private void undoLast() {
        if (history.isEmpty()) {
            return;
        }
        int[] move = history.remove(history.size() - 1);
        board[move[1]][move[0]] = move[4];
        board[move[3]][move[2]] = move[5];
        if (history.isEmpty()) {
            lastFromX = -1;
            lastFromY = -1;
            lastToX = -1;
            lastToY = -1;
        } else {
            int[] previous = history.get(history.size() - 1);
            lastFromX = previous[0];
            lastFromY = previous[1];
            lastToX = previous[2];
            lastToY = previous[3];
        }
    }

    private List<Move> legalMoves(int side) {
        List<Move> result = new ArrayList<>();
        for (int y = 0; y < 10; y++) {
            for (int x = 0; x < 9; x++) {
                int piece = board[y][x];
                if (piece == 0 || Integer.signum(piece) != side) {
                    continue;
                }
                for (Move move : pseudoMoves(x, y)) {
                    if (isLegal(move, side)) {
                        result.add(move);
                    }
                }
            }
        }
        return result;
    }

    private boolean isLegal(Move move, int side) {
        int piece = board[move.fromY][move.fromX];
        int captured = board[move.toY][move.toX];
        board[move.toY][move.toX] = piece;
        board[move.fromY][move.fromX] = 0;
        boolean legal = !isInCheck(side);
        board[move.fromY][move.fromX] = piece;
        board[move.toY][move.toX] = captured;
        return legal;
    }

    private boolean isInCheck(int side) {
        int kingX = -1;
        int kingY = -1;
        for (int y = 0; y < 10; y++) {
            for (int x = 0; x < 9; x++) {
                if (board[y][x] == side * KING) {
                    kingX = x;
                    kingY = y;
                }
            }
        }
        if (kingX < 0) {
            return true;
        }
        int enemyKing = -side * KING;
        for (int y = 0; y < 10; y++) {
            if (board[y][kingX] == enemyKing) {
                int minY = Math.min(y, kingY) + 1;
                int maxY = Math.max(y, kingY);
                boolean clear = true;
                for (int yy = minY; yy < maxY; yy++) {
                    if (board[yy][kingX] != 0) {
                        clear = false;
                        break;
                    }
                }
                if (clear) {
                    return true;
                }
            }
        }
        int opponent = -side;
        for (int y = 0; y < 10; y++) {
            for (int x = 0; x < 9; x++) {
                int piece = board[y][x];
                if (piece == 0 || Integer.signum(piece) != opponent) {
                    continue;
                }
                for (Move move : pseudoMoves(x, y)) {
                    if (move.toX == kingX && move.toY == kingY) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private List<Move> pseudoMoves(int fromX, int fromY) {
        List<Move> moves = new ArrayList<>();
        int piece = board[fromY][fromX];
        int side = Integer.signum(piece);
        int type = Math.abs(piece);
        switch (type) {
            case KING -> {
                int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
                for (int[] dir : dirs) {
                    int x = fromX + dir[0];
                    int y = fromY + dir[1];
                    if (inPalace(x, y, side) && !own(x, y, side)) {
                        moves.add(new Move(fromX, fromY, x, y));
                    }
                }
            }
            case ADVISOR -> {
                int[][] dirs = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
                for (int[] dir : dirs) {
                    int x = fromX + dir[0];
                    int y = fromY + dir[1];
                    if (inPalace(x, y, side) && !own(x, y, side)) {
                        moves.add(new Move(fromX, fromY, x, y));
                    }
                }
            }
            case ELEPHANT -> {
                int[][] dirs = {{2, 2}, {2, -2}, {-2, 2}, {-2, -2}};
                for (int[] dir : dirs) {
                    int x = fromX + dir[0];
                    int y = fromY + dir[1];
                    int eyeX = fromX + dir[0] / 2;
                    int eyeY = fromY + dir[1] / 2;
                    if (sameSideOfRiver(y, side) && inBoard(x, y)
                            && board[eyeY][eyeX] == 0 && !own(x, y, side)) {
                        moves.add(new Move(fromX, fromY, x, y));
                    }
                }
            }
            case HORSE -> {
                int[][] deltas = {{1, 2}, {2, 1}, {2, -1}, {1, -2},
                        {-1, -2}, {-2, -1}, {-2, 1}, {-1, 2}};
                for (int[] d : deltas) {
                    int x = fromX + d[0];
                    int y = fromY + d[1];
                    if (!inBoard(x, y) || own(x, y, side)) {
                        continue;
                    }
                    int legX = fromX + (Math.abs(d[0]) == 2 ? Integer.signum(d[0]) : 0);
                    int legY = fromY + (Math.abs(d[1]) == 2 ? Integer.signum(d[1]) : 0);
                    if (board[legY][legX] == 0) {
                        moves.add(new Move(fromX, fromY, x, y));
                    }
                }
            }
            case ROOK -> {
                int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
                for (int[] dir : dirs) {
                    int x = fromX + dir[0];
                    int y = fromY + dir[1];
                    while (inBoard(x, y)) {
                        if (board[y][x] == 0) {
                            moves.add(new Move(fromX, fromY, x, y));
                        } else {
                            if (!own(x, y, side)) {
                                moves.add(new Move(fromX, fromY, x, y));
                            }
                            break;
                        }
                        x += dir[0];
                        y += dir[1];
                    }
                }
            }
            case CANNON -> {
                int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
                for (int[] dir : dirs) {
                    int x = fromX + dir[0];
                    int y = fromY + dir[1];
                    boolean screen = false;
                    while (inBoard(x, y)) {
                        if (!screen) {
                            if (board[y][x] == 0) {
                                moves.add(new Move(fromX, fromY, x, y));
                            } else {
                                screen = true;
                            }
                        } else if (board[y][x] != 0) {
                            if (!own(x, y, side)) {
                                moves.add(new Move(fromX, fromY, x, y));
                            }
                            break;
                        }
                        x += dir[0];
                        y += dir[1];
                    }
                }
            }
            case PAWN -> {
                int forward = side == RED ? -1 : 1;
                addIfAvailable(moves, fromX, fromY, fromX, fromY + forward, side);
                boolean crossed = side == RED ? fromY <= 4 : fromY >= 5;
                if (crossed) {
                    addIfAvailable(moves, fromX, fromY, fromX - 1, fromY, side);
                    addIfAvailable(moves, fromX, fromY, fromX + 1, fromY, side);
                }
            }
            default -> {
            }
        }
        return moves;
    }

    private void addIfAvailable(List<Move> moves, int fx, int fy, int tx, int ty, int side) {
        if (inBoard(tx, ty) && !own(tx, ty, side)) {
            moves.add(new Move(fx, fy, tx, ty));
        }
    }

    private boolean inBoard(int x, int y) {
        return x >= 0 && y >= 0 && x < 9 && y < 10;
    }

    private boolean own(int x, int y, int side) {
        return board[y][x] != 0 && Integer.signum(board[y][x]) == side;
    }

    private boolean inPalace(int x, int y, int side) {
        if (x < 3 || x > 5) {
            return false;
        }
        return side == RED ? (y >= 7 && y <= 9) : (y >= 0 && y <= 2);
    }

    private boolean sameSideOfRiver(int y, int side) {
        return side == RED ? y >= 5 : y <= 4;
    }

    private Move findBestMove(int side) {
        long budget = aiLevel == 1 ? 280_000_000L
                : aiLevel == 2 ? 900_000_000L
                : aiLevel == 3 ? 2_400_000_000L
                : aiLevel == 4 ? 3_400_000_000L : 5_000_000_000L;
        int maxDepth = aiLevel == 1 ? 2 : aiLevel == 2 ? 4
                : aiLevel == 3 ? 6 : aiLevel == 4 ? 8 : 10;
        searchQDepth = aiLevel == 1 ? 1 : aiLevel == 2 ? 2
                : aiLevel == 3 ? 4 : aiLevel == 4 ? 5 : 6;
        checkExtensions = aiLevel >= 4;
        long deadline = System.nanoTime() + budget;
        List<Move> rootMoves = legalMoves(side);
        if (rootMoves.isEmpty()) {
            return null;
        }
        for (Move[] pair : killers) {
            pair[0] = null;
            pair[1] = null;
        }
        for (int[] row : historyScores) {
            java.util.Arrays.fill(row, 0);
        }
        Move best = orderMoves(rootMoves, side, 0, null).get(0);
        for (int depth = 1; depth <= maxDepth; depth++) {
            Move depthBest = null;
            long depthBestValue = Long.MIN_VALUE;
            boolean complete = true;
            List<Move> ordered = orderMoves(rootMoves, side, 0, best);
            for (Move move : ordered) {
                int piece = board[move.fromY][move.fromX];
                int captured = board[move.toY][move.toX];
                board[move.toY][move.toX] = piece;
                board[move.fromY][move.fromX] = 0;
                long value = -alphaBeta(depth - 1, -side, -WIN_SCORE,
                        WIN_SCORE, 1, deadline);
                board[move.fromY][move.fromX] = piece;
                board[move.toY][move.toX] = captured;
                value += random.nextInt(3);
                if (value > depthBestValue) {
                    depthBestValue = value;
                    depthBest = move;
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
        return best;
    }

    private long alphaBeta(int depth, int side, long alpha, long beta,
                           int ply, long deadline) {
        if (System.nanoTime() >= deadline) {
            return evaluate(side);
        }
        if (depth <= 0) {
            return quiescence(side, alpha, beta, ply, deadline, searchQDepth);
        }
        if (checkExtensions && depth < (aiLevel >= 5 ? 12 : 10)
                && ply < (aiLevel >= 5 ? 14 : 12) && isInCheck(side)) {
            depth++;
        }
        List<Move> moves = legalMoves(side);
        if (moves.isEmpty()) {
            return -WIN_SCORE + ply;
        }
        moves = orderMoves(moves, side, ply, null);
        long best = -WIN_SCORE;
        for (Move move : moves) {
            int piece = board[move.fromY][move.fromX];
            int captured = board[move.toY][move.toX];
            board[move.toY][move.toX] = piece;
            board[move.fromY][move.fromX] = 0;
            long value = -alphaBeta(depth - 1, -side, -beta, -alpha,
                    ply + 1, deadline);
            board[move.fromY][move.fromX] = piece;
            board[move.toY][move.toX] = captured;
            if (value > best) {
                best = value;
            }
            if (best > alpha) {
                alpha = best;
            }
            if (alpha >= beta) {
                rememberCutoff(move, ply, depth);
                break;
            }
            if (System.nanoTime() >= deadline) {
                break;
            }
        }
        return best;
    }

    /**
     * Capture-only search. When the side to move is in check, all evasions are
     * considered so the main search cannot stop in the middle of a mating net.
     */
    private long quiescence(int side, long alpha, long beta, int ply,
                            long deadline, int qdepth) {
        if (System.nanoTime() >= deadline) {
            return evaluate(side);
        }
        boolean inCheck = isInCheck(side);
        long standPat = evaluate(side);
        if (!inCheck) {
            if (standPat >= beta) {
                return standPat;
            }
            if (standPat > alpha) {
                alpha = standPat;
            }
        }
        if (qdepth <= 0) {
            return inCheck ? evaluate(side) : standPat;
        }
        List<Move> legal = legalMoves(side);
        if (legal.isEmpty()) {
            return -WIN_SCORE + ply;
        }
        List<Move> moves = new ArrayList<>();
        for (Move move : legal) {
            if (inCheck || board[move.toY][move.toX] != 0) {
                moves.add(move);
            }
        }
        if (moves.isEmpty()) {
            return inCheck ? -WIN_SCORE + ply : standPat;
        }
        moves = orderMoves(moves, side, ply, null);
        long best = inCheck ? -WIN_SCORE : standPat;
        for (Move move : moves) {
            int piece = board[move.fromY][move.fromX];
            int captured = board[move.toY][move.toX];
            board[move.toY][move.toX] = piece;
            board[move.fromY][move.fromX] = 0;
            long value = -quiescence(-side, -beta, -alpha, ply + 1,
                    deadline, qdepth - 1);
            board[move.fromY][move.fromX] = piece;
            board[move.toY][move.toX] = captured;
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

    private List<Move> orderMoves(List<Move> moves, int side, int ply, Move preferred) {
        List<Move> ordered = new ArrayList<>(moves);
        ordered.sort((a, b) -> Long.compare(
                moveOrderScore(b, side, ply, preferred),
                moveOrderScore(a, side, ply, preferred)));
        return ordered;
    }

    private long moveOrderScore(Move move, int side, int ply, Move preferred) {
        if (preferred != null && sameMove(move, preferred)) {
            return 1_000_000_000L;
        }
        long score = 0;
        int captured = board[move.toY][move.toX];
        if (captured != 0) {
            score += 100_000L + pieceValue(Math.abs(captured)) * 12L
                    - pieceValue(Math.abs(board[move.fromY][move.fromX])) * 2L;
        }
        if (ply >= 0 && ply < killers.length) {
            if (sameMove(move, killers[ply][0])) {
                score += 50_000;
            } else if (sameMove(move, killers[ply][1])) {
                score += 35_000;
            }
        }
        int from = move.fromY * 9 + move.fromX;
        int to = move.toY * 9 + move.toX;
        score += Math.min(historyScores[from][to], 20_000);
        return score;
    }

    private void rememberCutoff(Move move, int ply, int depth) {
        if (ply >= 0 && ply < killers.length) {
            if (!sameMove(move, killers[ply][0])) {
                killers[ply][1] = killers[ply][0];
                killers[ply][0] = move;
            }
        }
        int from = move.fromY * 9 + move.fromX;
        int to = move.toY * 9 + move.toX;
        historyScores[from][to] = Math.min(100_000,
                historyScores[from][to] + depth * depth * 8);
    }

    private boolean sameMove(Move a, Move b) {
        return a != null && b != null
                && a.fromX == b.fromX && a.fromY == b.fromY
                && a.toX == b.toX && a.toY == b.toY;
    }

    private long evaluate(int side) {
        if (findKing(RED) == null) {
            return side == RED ? -WIN_SCORE : WIN_SCORE;
        }
        if (findKing(BLACK) == null) {
            return side == BLACK ? -WIN_SCORE : WIN_SCORE;
        }
        int[] redPawnFiles = new int[9];
        int[] blackPawnFiles = new int[9];
        int redAdvisors = 0;
        int redElephants = 0;
        int blackAdvisors = 0;
        int blackElephants = 0;
        for (int y = 0; y < 10; y++) {
            for (int x = 0; x < 9; x++) {
                int piece = board[y][x];
                if (Math.abs(piece) == PAWN) {
                    if (piece > 0) {
                        redPawnFiles[x]++;
                    } else if (piece < 0) {
                        blackPawnFiles[x]++;
                    }
                } else if (Math.abs(piece) == ADVISOR) {
                    if (piece > 0) redAdvisors++; else blackAdvisors++;
                } else if (Math.abs(piece) == ELEPHANT) {
                    if (piece > 0) redElephants++; else blackElephants++;
                }
            }
        }

        long redScore = 0;
        for (int y = 0; y < 10; y++) {
            for (int x = 0; x < 9; x++) {
                int piece = board[y][x];
                if (piece == 0) {
                    continue;
                }
                int type = Math.abs(piece);
                int sy = Integer.signum(piece);
                int rank = sy == RED ? 9 - y : y;
                long value = pieceValue(type);
                switch (type) {
                    case PAWN -> {
                        value += rank * 7L;
                        if (rank >= 5) {
                            value += 75;
                        }
                        if (x >= 3 && x <= 5) {
                            value += 10;
                        }
                        if (rank >= 7) {
                            value += 20;
                        }
                    }
                    case HORSE -> {
                        value += Math.max(0, 4 - (Math.abs(x - 4)
                                + Math.abs(rank - 4) / 2)) * 11L;
                        if (rank >= 5) {
                            value += 12;
                        }
                    }
                    case CANNON -> {
                        value += Math.max(0, 4 - Math.abs(x - 4)) * 7L;
                        value += Math.max(0, 5 - Math.abs(rank - 5)) * 4L;
                        if (x == 4) {
                            value += 18;
                        }
                    }
                    case ROOK -> {
                        value += rank * 4L;
                        int ownPawns = sy == RED ? redPawnFiles[x] : blackPawnFiles[x];
                        int enemyPawns = sy == RED ? blackPawnFiles[x] : redPawnFiles[x];
                        if (ownPawns == 0) {
                            value += enemyPawns == 0 ? 24 : 12;
                        }
                        if (rank >= 7) {
                            value += 20;
                        }
                    }
                    case ADVISOR, ELEPHANT -> {
                        value += sy == RED ? rank * 2L : rank * 2L;
                    }
                    case KING -> value += 12;
                    default -> {
                    }
                }
                redScore += sy * value;
            }
        }
        redScore += redAdvisors * 14L + redElephants * 10L;
        redScore -= blackAdvisors * 14L + blackElephants * 10L;
        // Doubled pawns are usually a weakness in xiangqi.
        for (int x = 0; x < 9; x++) {
            if (redPawnFiles[x] > 1) redScore -= (redPawnFiles[x] - 1) * 8L;
            if (blackPawnFiles[x] > 1) redScore += (blackPawnFiles[x] - 1) * 8L;
        }
        return redScore * side;
    }

    private int pieceValue(int type) {
        return switch (type) {
            case KING -> 100_000;
            case ROOK -> 900;
            case CANNON -> 450;
            case HORSE -> 400;
            case ADVISOR -> 210;
            case ELEPHANT -> 210;
            default -> 100;
        };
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
        g.drawString("中国象棋", 48, 52);
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.RED, 220));
        g.drawString("XIANGQI  ·  你执红先行", 50, 74);
        g.setColor(Theme.alpha(Theme.RED, 165));
        g.fill(Theme.round(48, 84, 42, 3, 1.5));
        drawDifficultyTabs(g);
        pill(g, 650, 22, 124, 54, "胜场", String.valueOf(wins), Theme.RED);
        pill(g, 784, 22, 128, 54, "步数", String.valueOf(history.size()), Theme.TEXT);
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
                (float) BOARD_X, (float) BOARD_Y, new Color(94, 67, 42),
                (float) BOARD_X, (float) (BOARD_Y + BOARD_H), new Color(53, 36, 24)));
        g.fill(panel);
        g.setColor(Theme.alpha(Theme.YELLOW, 55));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(panel);

        Graphics2D boardG = (Graphics2D) g.create();
        try {
            boardG.clip(panel);
            boardG.setColor(new Color(43, 27, 16, 190));
            boardG.setStroke(new BasicStroke(1.1f));
            for (int x = 0; x < 9; x++) {
                int px = GRID_X + x * CELL;
                if (x == 0 || x == 8) {
                    boardG.drawLine(px, GRID_Y, px, GRID_Y + 9 * CELL);
                } else {
                    boardG.drawLine(px, GRID_Y, px, GRID_Y + 4 * CELL);
                    boardG.drawLine(px, GRID_Y + 5 * CELL, px, GRID_Y + 9 * CELL);
                }
            }
            for (int y = 0; y < 10; y++) {
                int py = GRID_Y + y * CELL;
                boardG.drawLine(GRID_X, py, GRID_X + 8 * CELL, py);
            }
            boardG.setColor(new Color(43, 27, 16, 160));
            boardG.draw(new Line2D.Double(GRID_X + 3 * CELL, GRID_Y,
                    GRID_X + 5 * CELL, GRID_Y + 2 * CELL));
            boardG.draw(new Line2D.Double(GRID_X + 5 * CELL, GRID_Y,
                    GRID_X + 3 * CELL, GRID_Y + 2 * CELL));
            boardG.draw(new Line2D.Double(GRID_X + 3 * CELL, GRID_Y + 7 * CELL,
                    GRID_X + 5 * CELL, GRID_Y + 9 * CELL));
            boardG.draw(new Line2D.Double(GRID_X + 5 * CELL, GRID_Y + 7 * CELL,
                    GRID_X + 3 * CELL, GRID_Y + 9 * CELL));
            boardG.setFont(new Font(Font.SERIF, Font.BOLD, 24));
            boardG.setColor(new Color(66, 40, 22, 170));
            boardG.drawString("楚  河", GRID_X + CELL, GRID_Y + (int) (4.65 * CELL));
            boardG.drawString("汉  界", GRID_X + 5 * CELL, GRID_Y + (int) (4.65 * CELL));

            for (int y = 0; y < 10; y++) {
                for (int x = 0; x < 9; x++) {
                    if (board[y][x] != 0) {
                        drawPiece(boardG, x, y, board[y][x]);
                    }
                }
            }

            if (selectedX >= 0) {
                int sx = GRID_X + selectedX * CELL;
                int sy = GRID_Y + selectedY * CELL;
                boardG.setColor(Theme.alpha(Theme.GREEN, 150));
                boardG.setStroke(new BasicStroke(3f));
                boardG.draw(Theme.circle(sx, sy, 30));
                for (Move move : selectedMoves) {
                    int tx = GRID_X + move.toX * CELL;
                    int ty = GRID_Y + move.toY * CELL;
                    if (board[move.toY][move.toX] == 0) {
                        boardG.setColor(Theme.alpha(Theme.GREEN, 170));
                        boardG.fill(Theme.circle(tx, ty, 8));
                    } else {
                        boardG.setColor(Theme.alpha(Theme.RED, 160));
                        boardG.setStroke(new BasicStroke(3f));
                        boardG.draw(Theme.circle(tx, ty, 27));
                    }
                }
            }
            if (lastFromX >= 0) {
                boardG.setColor(Theme.alpha(Theme.YELLOW, 90));
                boardG.setStroke(new BasicStroke(2f));
                boardG.draw(Theme.round(GRID_X + lastFromX * CELL - 27,
                        GRID_Y + lastFromY * CELL - 27, 54, 54, 10));
                boardG.draw(Theme.round(GRID_X + lastToX * CELL - 27,
                        GRID_Y + lastToY * CELL - 27, 54, 54, 10));
            }
            int checkSide = state == State.AI_TURN || state == State.AI_WON ? BLACK : RED;
            if (isInCheck(checkSide)) {
                int[] king = findKing(checkSide);
                if (king != null) {
                    boardG.setColor(Theme.alpha(Theme.RED, 150));
                    boardG.setStroke(new BasicStroke(3f));
                    boardG.draw(Theme.circle(GRID_X + king[0] * CELL,
                            GRID_Y + king[1] * CELL, 30));
                }
            }
        } finally {
            boardG.dispose();
        }
    }

    private void drawPiece(Graphics2D g, int x, int y, int piece) {
        int px = GRID_X + x * CELL;
        int py = GRID_Y + y * CELL;
        boolean red = piece > 0;
        g.setColor(new Color(0, 0, 0, 75));
        g.fill(Theme.circle(px + 2, py + 3, 26));
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(px - 7, py - 9), 35f,
                new float[]{0f, 0.65f, 1f},
                new Color[]{new Color(248, 232, 194), new Color(218, 190, 133),
                        new Color(154, 116, 63)}));
        g.fill(Theme.circle(px, py, 26));
        g.setColor(red ? new Color(158, 26, 26) : new Color(35, 30, 25));
        g.setStroke(new BasicStroke(2f));
        g.draw(Theme.circle(px, py, 26));
        g.setFont(new Font(Font.SERIF, Font.BOLD, 23));
        char name = red ? redNames[Math.abs(piece)] : blackNames[Math.abs(piece)];
        g.setColor(red ? new Color(160, 24, 24) : new Color(28, 25, 22));
        Theme.drawCentered(g, String.valueOf(name), px, py + 8);
    }

    private int[] findKing(int side) {
        for (int y = 0; y < 10; y++) {
            for (int x = 0; x < 9; x++) {
                if (board[y][x] == side * KING) {
                    return new int[]{x, y};
                }
            }
        }
        return null;
    }

    private void drawStatus(Graphics2D g) {
        String text;
        if (state == State.PLAYER_WON) {
            text = "红方胜！ · 按 R 再来一局";
        } else if (state == State.AI_WON) {
            text = "黑方胜 · 按 R 再来一局";
        } else if (state == State.AI_TURN) {
            text = aiThinking ? "AI 思考中…" : "AI 回合";
        } else {
            text = "红方行棋" + (isInCheck(RED) ? " · 将军！" : "")
                    + "   ·   AI: " + aiLevelName();
        }
        g.setFont(Theme.regular(10));
        g.setColor(Theme.alpha(Theme.MUTED, 220));
        Theme.drawCentered(g, text, W / 2.0, 768);
    }

    private void drawOverlay(Graphics2D g) {
        if (state != State.PLAYER_WON && state != State.AI_WON) {
            return;
        }
        double cardW = 430;
        double cardH = 210;
        double cardX = (W - cardW) / 2;
        double cardY = (H - cardH) / 2 - 20;
        Shape card = Theme.round(cardX, cardY, cardW, cardH, 22);
        g.setColor(new Color(0, 0, 0, 120));
        g.fill(Theme.round(cardX, cardY + 10, cardW, cardH, 22));
        g.setPaint(new GradientPaint(
                (float) cardX, (float) cardY, new Color(20, 27, 41, 248),
                (float) cardX, (float) (cardY + cardH), new Color(11, 17, 27, 248)));
        g.fill(card);
        Color accent = state == State.PLAYER_WON ? Theme.GREEN : Theme.RED;
        g.setColor(Theme.alpha(accent, 140));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(card);
        g.setFont(Theme.bold(32));
        g.setColor(accent);
        Theme.drawCentered(g, state == State.PLAYER_WON ? "你赢了！" : "AI 获胜",
                W / 2.0, cardY + 66);
        g.setFont(Theme.regular(13));
        g.setColor(Theme.alpha(Theme.MUTED, 235));
        Theme.drawCentered(g, "共 " + history.size() + " 步  ·  胜场 " + wins,
                W / 2.0, cardY + 100);
        g.setFont(Theme.bold(16));
        g.setColor(accent);
        Theme.drawCentered(g, "按 R 再来一局", W / 2.0, cardY + 150);
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.DIM, 255));
        Theme.drawCentered(g, "Esc 返回菜单", W / 2.0, cardY + 181);
    }

    private void drawFooter(Graphics2D g) {
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.MUTED, 180));
        Theme.drawCentered(g,
                "点击选子 / 落子   ·   1-5 AI 难度   ·   U 撤销   ·   R 重开   ·   Esc 菜单",
                W / 2.0, 790);
    }
}
