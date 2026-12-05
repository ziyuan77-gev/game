package com.game.xiangqi;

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
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Chinese chess (Xiangqi) with complete piece movement, check detection, a
 * built-in alpha-beta opponent and optional DeepSeek play.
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
    private String aiStatus = "AI: " + AiSettings.statusLabel();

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
        bind(KeyEvent.VK_A, "ai", this::openAiSettings);
        bind(KeyEvent.VK_T, "thought-window", () -> AiThoughtWindow.showWindow(this));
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
                    click(cell[0], cell[1]);
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private void updateHover(MouseEvent event) {
        int[] cell = intersectionAt(toDesign(event.getPoint()));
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
        aiStatus = "AI: " + AiSettings.statusLabel();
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
        if (AiSettings.isDeepSeekReady()) {
            aiStatus = "DeepSeek 思考中… · " + AiSettings.statusLabel();
            String boardText = boardText();
            String notes = "Chinese chess (Xiangqi). Red pieces are uppercase, "
                    + "black lowercase. Files a-i run left to right; ranks 0-9 run "
                    + "from red's home edge (bottom) to black's home edge (top). "
                    + "Black is the AI; choose a legal move in from-to coordinate form.";
            List<String> legalStrings = legalMoveStrings(BLACK);
            AiThoughtWindow.begin("中国象棋", "黑方", boardText, legalStrings.size(),
                    AiSettings.getModel(), AiSettings.thinkingLabel());
            AiTask.run(
                    () -> DeepSeekClient.chooseMoveDetailed("Chinese chess (Xiangqi)",
                            boardText, "Black", notes, legalStrings),
                    result -> {
                        AiThoughtWindow.finish(result);
                        applyAiString(token, result.move);
                    },
                    error -> {
                        AiThoughtWindow.fail("中国象棋", error);
                        if (token != aiToken || state != State.AI_TURN) {
                            return;
                        }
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

    private void applyAiString(int token, String moveString) {
        if (token != aiToken || state != State.AI_TURN) {
            return;
        }
        Move move = findMoveByString(BLACK, moveString);
        if (move == null) {
            aiStatus = "DeepSeek 返回非法着法，改用内置 AI";
            repaint();
            runBuiltinAi(token);
            return;
        }
        aiThinking = false;
        makeMove(move);
        afterAiMove();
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
            aiStatus = "AI: " + AiSettings.statusLabel();
        }
        repaint();
    }

    private void openAiSettings() {
        AiSettingsDialog.show(this);
        aiStatus = "AI: " + AiSettings.statusLabel();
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
        aiStatus = "AI: " + AiSettings.statusLabel();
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

    private String boardText() {
        StringBuilder out = new StringBuilder();
        char[] red = {'?', 'K', 'A', 'B', 'N', 'R', 'C', 'P'};
        char[] black = {'?', 'k', 'a', 'b', 'n', 'r', 'c', 'p'};
        for (int y = 0; y < 10; y++) {
            for (int x = 0; x < 9; x++) {
                int piece = board[y][x];
                if (piece == 0) {
                    out.append('.');
                } else if (piece > 0) {
                    out.append(red[Math.abs(piece)]);
                } else {
                    out.append(black[Math.abs(piece)]);
                }
            }
            out.append('\n');
        }
        return out.toString();
    }

    private List<String> legalMoveStrings(int side) {
        List<String> result = new ArrayList<>();
        for (Move move : legalMoves(side)) {
            result.add(moveString(move));
        }
        return result;
    }

    private String moveString(Move move) {
        return "" + (char) ('a' + move.fromX) + (9 - move.fromY)
                + (char) ('a' + move.toX) + (9 - move.toY);
    }

    private Move findMoveByString(int side, String text) {
        if (text == null) {
            return null;
        }
        String wanted = text.trim().toLowerCase();
        for (Move move : legalMoves(side)) {
            if (moveString(move).equalsIgnoreCase(wanted)) {
                return move;
            }
        }
        return null;
    }

    private Move findBestMove(int side) {
        int depth = switch (AiSettings.getThinking()) {
            case "fast" -> 1;
            case "deep" -> 3;
            default -> 2;
        };
        long deadline = System.nanoTime() + 950_000_000L;
        List<Move> moves = legalMoves(side);
        if (moves.isEmpty()) {
            return null;
        }
        moves.sort(Comparator.comparingInt(m -> -captureValue(m)));
        Move best = moves.get(0);
        long bestValue = Long.MIN_VALUE;
        for (Move move : moves) {
            int piece = board[move.fromY][move.fromX];
            int captured = board[move.toY][move.toX];
            board[move.toY][move.toX] = piece;
            board[move.fromY][move.fromX] = 0;
            long value = -alphaBeta(depth - 1, -side, -WIN_SCORE, WIN_SCORE, deadline);
            board[move.fromY][move.fromX] = piece;
            board[move.toY][move.toX] = captured;
            value += random.nextInt(3);
            if (value > bestValue) {
                bestValue = value;
                best = move;
            }
            if (System.nanoTime() > deadline) {
                break;
            }
        }
        return best;
    }

    private long alphaBeta(int depth, int side, long alpha, long beta, long deadline) {
        if (System.nanoTime() > deadline) {
            return evaluate(side);
        }
        if (depth <= 0) {
            return evaluate(side);
        }
        List<Move> moves = legalMoves(side);
        if (moves.isEmpty()) {
            return -WIN_SCORE + (3 - depth);
        }
        moves.sort(Comparator.comparingInt(m -> -captureValue(m)));
        long best = -WIN_SCORE;
        for (Move move : moves) {
            int piece = board[move.fromY][move.fromX];
            int captured = board[move.toY][move.toX];
            board[move.toY][move.toX] = piece;
            board[move.fromY][move.fromX] = 0;
            long value = -alphaBeta(depth - 1, -side, -beta, -alpha, deadline);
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
            if (System.nanoTime() > deadline) {
                break;
            }
        }
        return best;
    }

    private int captureValue(Move move) {
        int captured = board[move.toY][move.toX];
        return captured == 0 ? 0 : pieceValue(Math.abs(captured));
    }

    private long evaluate(int side) {
        long redScore = 0;
        for (int y = 0; y < 10; y++) {
            for (int x = 0; x < 9; x++) {
                int piece = board[y][x];
                if (piece == 0) {
                    continue;
                }
                int type = Math.abs(piece);
                long value = pieceValue(type);
                int sy = Integer.signum(piece);
                if (type == PAWN) {
                    boolean crossed = sy == RED ? y <= 4 : y >= 5;
                    if (crossed) {
                        value += 80;
                    }
                    int advance = sy == RED ? 9 - y : y;
                    value += advance * 4;
                } else if (type == HORSE || type == CANNON) {
                    value += 12 - (Math.abs(x - 4) + Math.abs(y - 4.5) * 0.6) * 2;
                }
                redScore += sy * value;
            }
        }
        return redScore * side;
    }

    private int pieceValue(int type) {
        return switch (type) {
            case KING -> 100_000;
            case ROOK -> 900;
            case CANNON -> 450;
            case HORSE -> 400;
            case ADVISOR -> 200;
            case ELEPHANT -> 200;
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
            text = aiThinking ? aiStatus : "AI 回合";
        } else {
            text = "红方行棋" + (isInCheck(RED) ? " · 将军！" : "")
                    + "   ·   " + (aiThinking ? aiStatus : "AI: " + AiSettings.statusLabel());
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
                "点击选子 / 落子   ·   U 撤销   ·   R 重开   ·   A AI 设置   ·   T 思考过程/Token   ·   Esc 菜单",
                W / 2.0, 790);
    }
}
