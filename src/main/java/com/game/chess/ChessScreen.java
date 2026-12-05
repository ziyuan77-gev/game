package com.game.chess;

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
import java.awt.Shape;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/** Chess with castling, en passant, promotion, check/mate detection and AI. */
public final class ChessScreen extends ScaledScreen {

    private static final int W = 960;
    private static final int H = 800;
    private static final int WHITE = 1;
    private static final int BLACK = -1;
    private static final int PAWN = 1;
    private static final int KNIGHT = 2;
    private static final int BISHOP = 3;
    private static final int ROOK = 4;
    private static final int QUEEN = 5;
    private static final int KING = 6;
    private static final int CELL = 70;
    private static final int BOARD_X = 200;
    private static final int BOARD_Y = 130;
    private static final int PANEL_X = 170;
    private static final int PANEL_Y = 100;
    private static final int PANEL_W = 620;
    private static final int PANEL_H = 620;
    private static final String WINS_KEY = "chess_wins";
    private static final long WIN_SCORE = 10_000_000L;
    private static final char[] GLYPHS = {'?', '♙', '♘', '♗', '♖', '♕', '♔',
            '♟', '♞', '♝', '♜', '♛', '♚'};

    private enum State { PLAYER_TURN, AI_TURN, PLAYER_WON, AI_WON, DRAW }

    private static final class Move {
        final int fromX, fromY, toX, toY, special;

        Move(int fromX, int fromY, int toX, int toY, int special) {
            this.fromX = fromX;
            this.fromY = fromY;
            this.toX = toX;
            this.toY = toY;
            this.special = special;
        }
    }

    private static final class Snapshot {
        final int[][] board;
        final boolean[] castle;
        final int epX, epY, side;
        final int lastFromX, lastFromY, lastToX, lastToY;

        Snapshot(int[][] board, boolean[] castle, int epX, int epY, int side,
                 int lastFromX, int lastFromY, int lastToX, int lastToY) {
            this.board = board;
            this.castle = castle;
            this.epX = epX;
            this.epY = epY;
            this.side = side;
            this.lastFromX = lastFromX;
            this.lastFromY = lastFromY;
            this.lastToX = lastToX;
            this.lastToY = lastToY;
        }
    }

    private final Runnable exitToMenu;
    private final int[][] board = new int[8][8];
    private final boolean[] castle = new boolean[4]; // WK,WQ,BK,BQ
    private final List<Snapshot> history = new ArrayList<>();
    private final Random random = new Random();
    private final Font pieceFont = new Font("Segoe UI Symbol", Font.PLAIN, 46);

    private State state = State.PLAYER_TURN;
    private int sideToMove = WHITE;
    private int epX = -1;
    private int epY = -1;
    private int wins;
    private int selectedX = -1;
    private int selectedY = -1;
    private final List<Move> selectedMoves = new ArrayList<>();
    private int lastFromX = -1;
    private int lastFromY = -1;
    private int lastToX = -1;
    private int lastToY = -1;
    private int hoverX = -1;
    private int hoverY = -1;
    private boolean aiThinking;
    private int aiToken;
    private String aiStatus = "AI: 强化";
    private int aiLevel = 5;
    private int hoverAiLevel;
    private int searchQDepth = 4;
    private boolean checkExtensions;
    private final Move[][] killers = new Move[20][2];
    private final int[][] historyScores = new int[64][64];

    public ChessScreen(Runnable exitToMenu) {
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
                int[] cell = squareAt(point);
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
        int[] cell = squareAt(point);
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
            g.setColor(Theme.alpha(active ? Theme.CYAN : Theme.PANEL,
                    active ? 42 : hover ? 210 : 165));
            g.fill(tab);
            g.setColor(Theme.alpha(Theme.CYAN, active ? 165 : hover ? 115 : 38));
            g.setStroke(new BasicStroke(active ? 1.6f : 1f));
            g.draw(tab);
            g.setFont(active ? Theme.bold(13) : Theme.regular(12));
            g.setColor(active ? Theme.CYAN : hover
                    ? Theme.TEXT : Theme.alpha(Theme.MUTED, 225));
            Theme.drawCentered(g, names[i], x + 32, 55);
            g.setFont(Theme.regular(8));
            g.setColor(Theme.alpha(active ? Theme.CYAN : Theme.DIM, 190));
            g.drawString(String.valueOf(level), (float) (x + 9), 42);
        }
    }

    private int[] squareAt(Point2D point) {
        int x = (int) Math.floor((point.getX() - BOARD_X) / CELL);
        int y = (int) Math.floor((point.getY() - BOARD_Y) / CELL);
        if (x < 0 || y < 0 || x >= 8 || y >= 8) {
            return null;
        }
        return new int[]{x, y};
    }

    private void newGame() {
        aiToken++;
        aiThinking = false;
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                board[y][x] = 0;
            }
        }
        int[] back = {ROOK, KNIGHT, BISHOP, QUEEN, KING, BISHOP, KNIGHT, ROOK};
        for (int x = 0; x < 8; x++) {
            board[0][x] = -back[x];
            board[7][x] = back[x];
            board[1][x] = -PAWN;
            board[6][x] = PAWN;
        }
        castle[0] = castle[1] = castle[2] = castle[3] = true;
        sideToMove = WHITE;
        epX = -1;
        epY = -1;
        history.clear();
        state = State.PLAYER_TURN;
        selectedX = -1;
        selectedY = -1;
        selectedMoves.clear();
        lastFromX = lastFromY = lastToX = lastToY = -1;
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
            selectedX = selectedY = -1;
            selectedMoves.clear();
            repaint();
        }
    }

    private void select(int x, int y) {
        selectedX = x;
        selectedY = y;
        selectedMoves.clear();
        for (Move move : legalMoves(WHITE)) {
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
        List<Move> replies = legalMoves(BLACK);
        if (replies.isEmpty()) {
            if (isInCheck(BLACK)) {
                state = State.PLAYER_WON;
                wins++;
                wins = HighScores.submit(WINS_KEY, wins);
                SoundFx.play("win");
            } else {
                state = State.DRAW;
                SoundFx.play("bump");
            }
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
        int token = ++aiToken;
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
        selectedX = selectedY = -1;
        selectedMoves.clear();
        List<Move> replies = legalMoves(WHITE);
        if (replies.isEmpty()) {
            if (isInCheck(WHITE)) {
                state = State.AI_WON;
            } else {
                state = State.DRAW;
            }
            SoundFx.play("lose");
        } else {
            state = State.PLAYER_TURN;
            aiStatus = "AI: 强化";
        }
        repaint();
    }

    private void undo() {
        if (state == State.PLAYER_WON || state == State.AI_WON || state == State.DRAW) {
            return;
        }
        if (state == State.AI_TURN && aiThinking) {
            aiToken++;
            aiThinking = false;
        }
        if (history.isEmpty()) {
            return;
        }
        restore(history.remove(history.size() - 1));
        while (!history.isEmpty() && sideToMove != WHITE) {
            restore(history.remove(history.size() - 1));
        }
        state = State.PLAYER_TURN;
        selectedX = selectedY = -1;
        selectedMoves.clear();
        aiStatus = "AI: 强化";
        SoundFx.play("click");
        repaint();
    }

    private void makeMove(Move move) {
        history.add(captureSnapshot());
        applyMoveOnly(move);
        lastFromX = move.fromX;
        lastFromY = move.fromY;
        lastToX = move.toX;
        lastToY = move.toY;
        SoundFx.play(board[move.toY][move.toX] == 0 ? "move" : "click");
    }

    private Snapshot captureSnapshot() {
        int[][] copy = new int[8][8];
        for (int y = 0; y < 8; y++) {
            System.arraycopy(board[y], 0, copy[y], 0, 8);
        }
        return new Snapshot(copy, castle.clone(), epX, epY, sideToMove,
                lastFromX, lastFromY, lastToX, lastToY);
    }

    private void restore(Snapshot snapshot) {
        for (int y = 0; y < 8; y++) {
            System.arraycopy(snapshot.board[y], 0, board[y], 0, 8);
        }
        System.arraycopy(snapshot.castle, 0, castle, 0, 4);
        epX = snapshot.epX;
        epY = snapshot.epY;
        sideToMove = snapshot.side;
        lastFromX = snapshot.lastFromX;
        lastFromY = snapshot.lastFromY;
        lastToX = snapshot.lastToX;
        lastToY = snapshot.lastToY;
    }

    private void applyMoveOnly(Move move) {
        int piece = board[move.fromY][move.fromX];
        int side = Integer.signum(piece);
        int type = Math.abs(piece);
        if (move.special == 2) {
            board[move.fromY][move.toX] = 0;
        }
        board[move.toY][move.toX] = move.special == 3
                ? side * QUEEN : piece;
        board[move.fromY][move.fromX] = 0;

        if (move.special == 1) {
            if (move.toX == 6) {
                board[move.toY][5] = board[move.toY][7];
                board[move.toY][7] = 0;
            } else {
                board[move.toY][3] = board[move.toY][0];
                board[move.toY][0] = 0;
            }
        }

        if (type == KING) {
            if (side == WHITE) {
                castle[0] = castle[1] = false;
            } else {
                castle[2] = castle[3] = false;
            }
        }
        if (move.fromX == 0 && move.fromY == 7) castle[1] = false;
        if (move.fromX == 7 && move.fromY == 7) castle[0] = false;
        if (move.fromX == 0 && move.fromY == 0) castle[3] = false;
        if (move.fromX == 7 && move.fromY == 0) castle[2] = false;
        if (move.toX == 0 && move.toY == 7) castle[1] = false;
        if (move.toX == 7 && move.toY == 7) castle[0] = false;
        if (move.toX == 0 && move.toY == 0) castle[3] = false;
        if (move.toX == 7 && move.toY == 0) castle[2] = false;

        epX = -1;
        epY = -1;
        if (type == PAWN && Math.abs(move.toY - move.fromY) == 2) {
            epX = move.fromX;
            epY = (move.fromY + move.toY) / 2;
        }
        sideToMove = -side;
    }

    private List<Move> legalMoves(int side) {
        List<Move> result = new ArrayList<>();
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                int piece = board[y][x];
                if (piece == 0 || Integer.signum(piece) != side) {
                    continue;
                }
                for (Move move : pseudoMoves(x, y, side)) {
                    if (isLegal(move, side)) {
                        result.add(move);
                    }
                }
            }
        }
        return result;
    }

    private boolean isLegal(Move move, int side) {
        Snapshot snapshot = captureSnapshot();
        applyMoveOnly(move);
        boolean legal = !isInCheck(side);
        restore(snapshot);
        return legal;
    }

    private List<Move> pseudoMoves(int x, int y, int side) {
        List<Move> moves = new ArrayList<>();
        int piece = board[y][x];
        int type = Math.abs(piece);
        switch (type) {
            case PAWN -> {
                int forward = side == WHITE ? -1 : 1;
                int startRow = side == WHITE ? 6 : 1;
                int promotionRow = side == WHITE ? 0 : 7;
                int oneY = y + forward;
                if (withinBoard(x, oneY) && board[oneY][x] == 0) {
                    moves.add(new Move(x, y, x, oneY, oneY == promotionRow ? 3 : 0));
                    if (y == startRow) {
                        int twoY = y + forward * 2;
                        if (board[twoY][x] == 0) {
                            moves.add(new Move(x, y, x, twoY, 0));
                        }
                    }
                }
                for (int dx : new int[]{-1, 1}) {
                    int nx = x + dx;
                    if (!withinBoard(nx, oneY)) continue;
                    if (board[oneY][nx] * side < 0) {
                        moves.add(new Move(x, y, nx, oneY, oneY == promotionRow ? 3 : 0));
                    } else if (board[oneY][nx] == 0 && epX == nx && epY == oneY) {
                        moves.add(new Move(x, y, nx, oneY, 2));
                    }
                }
            }
            case KNIGHT -> {
                int[][] d = {{1, 2}, {2, 1}, {2, -1}, {1, -2},
                        {-1, -2}, {-2, -1}, {-2, 1}, {-1, 2}};
                for (int[] dir : d) {
                    int nx = x + dir[0], ny = y + dir[1];
                    if (withinBoard(nx, ny) && board[ny][nx] * side <= 0) {
                        moves.add(new Move(x, y, nx, ny, 0));
                    }
                }
            }
            case BISHOP, ROOK, QUEEN -> {
                int[][] dirs = type == BISHOP
                        ? new int[][]{{1, 1}, {1, -1}, {-1, 1}, {-1, -1}}
                        : type == ROOK
                        ? new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}
                        : new int[][]{{1, 1}, {1, -1}, {-1, 1}, {-1, -1},
                        {1, 0}, {-1, 0}, {0, 1}, {0, -1}};
                for (int[] dir : dirs) {
                    int nx = x + dir[0], ny = y + dir[1];
                    while (withinBoard(nx, ny)) {
                        if (board[ny][nx] == 0) {
                            moves.add(new Move(x, y, nx, ny, 0));
                        } else {
                            if (board[ny][nx] * side < 0) {
                                moves.add(new Move(x, y, nx, ny, 0));
                            }
                            break;
                        }
                        nx += dir[0];
                        ny += dir[1];
                    }
                }
            }
            case KING -> {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        if (dx == 0 && dy == 0) continue;
                        int nx = x + dx, ny = y + dy;
                        if (withinBoard(nx, ny) && board[ny][nx] * side <= 0) {
                            moves.add(new Move(x, y, nx, ny, 0));
                        }
                    }
                }
                if (!isInCheck(side)) {
                    if (side == WHITE && x == 4 && y == 7) {
                        if (castle[0] && board[7][5] == 0 && board[7][6] == 0
                                && !isAttacked(5, 7, BLACK) && !isAttacked(6, 7, BLACK)) {
                            moves.add(new Move(4, 7, 6, 7, 1));
                        }
                        if (castle[1] && board[7][3] == 0 && board[7][2] == 0
                                && board[7][1] == 0 && !isAttacked(3, 7, BLACK)
                                && !isAttacked(2, 7, BLACK)) {
                            moves.add(new Move(4, 7, 2, 7, 1));
                        }
                    } else if (side == BLACK && x == 4 && y == 0) {
                        if (castle[2] && board[0][5] == 0 && board[0][6] == 0
                                && !isAttacked(5, 0, WHITE) && !isAttacked(6, 0, WHITE)) {
                            moves.add(new Move(4, 0, 6, 0, 1));
                        }
                        if (castle[3] && board[0][3] == 0 && board[0][2] == 0
                                && board[0][1] == 0 && !isAttacked(3, 0, WHITE)
                                && !isAttacked(2, 0, WHITE)) {
                            moves.add(new Move(4, 0, 2, 0, 1));
                        }
                    }
                }
            }
            default -> {
            }
        }
        return moves;
    }

    private boolean isInCheck(int side) {
        int[] king = findKing(side);
        return king == null || isAttacked(king[0], king[1], -side);
    }

    private int[] findKing(int side) {
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                if (board[y][x] == side * KING) {
                    return new int[]{x, y};
                }
            }
        }
        return null;
    }

    private boolean isAttacked(int x, int y, int bySide) {
        int pawnRow = bySide == WHITE ? y + 1 : y - 1;
        for (int dx : new int[]{-1, 1}) {
            int px = x + dx;
            if (withinBoard(px, pawnRow) && board[pawnRow][px] == bySide * PAWN) {
                return true;
            }
        }
        int[][] knight = {{1, 2}, {2, 1}, {2, -1}, {1, -2},
                {-1, -2}, {-2, -1}, {-2, 1}, {-1, 2}};
        for (int[] d : knight) {
            int nx = x + d[0], ny = y + d[1];
            if (withinBoard(nx, ny) && board[ny][nx] == bySide * KNIGHT) return true;
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                if (dx == 0 && dy == 0) continue;
                int nx = x + dx, ny = y + dy;
                if (withinBoard(nx, ny) && board[ny][nx] == bySide * KING) return true;
            }
        }
        int[][] orth = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : orth) {
            int nx = x + d[0], ny = y + d[1];
            while (withinBoard(nx, ny)) {
                int piece = board[ny][nx];
                if (piece != 0) {
                    if (piece * bySide > 0 && (Math.abs(piece) == ROOK
                            || Math.abs(piece) == QUEEN)) return true;
                    break;
                }
                nx += d[0];
                ny += d[1];
            }
        }
        int[][] diag = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
        for (int[] d : diag) {
            int nx = x + d[0], ny = y + d[1];
            while (withinBoard(nx, ny)) {
                int piece = board[ny][nx];
                if (piece != 0) {
                    if (piece * bySide > 0 && (Math.abs(piece) == BISHOP
                            || Math.abs(piece) == QUEEN)) return true;
                    break;
                }
                nx += d[0];
                ny += d[1];
            }
        }
        return false;
    }

    private boolean withinBoard(int x, int y) {
        return x >= 0 && y >= 0 && x < 8 && y < 8;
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
            for (Move move : orderMoves(rootMoves, side, 0, best)) {
                Snapshot snapshot = captureSnapshot();
                applyMoveOnly(move);
                long value = -alphaBeta(depth - 1, -side, -WIN_SCORE,
                        WIN_SCORE, 1, deadline);
                restore(snapshot);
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
            return quiescence(side, alpha, beta, deadline, searchQDepth, ply);
        }
        if (checkExtensions && depth < (aiLevel >= 5 ? 12 : 10)
                && ply < (aiLevel >= 5 ? 14 : 12) && isInCheck(side)) {
            depth++;
        }
        List<Move> moves = legalMoves(side);
        if (moves.isEmpty()) {
            return isInCheck(side) ? -WIN_SCORE + ply : 0;
        }
        moves = orderMoves(moves, side, ply, null);
        long best = -WIN_SCORE;
        for (Move move : moves) {
            Snapshot snapshot = captureSnapshot();
            applyMoveOnly(move);
            long value = -alphaBeta(depth - 1, -side, -beta, -alpha,
                    ply + 1, deadline);
            restore(snapshot);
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
     * Search only forcing moves (captures and promotions). If the side to move
     * is in check, every evasion is examined so mating lines are not truncated.
     */
    private long quiescence(int side, long alpha, long beta, long deadline,
                            int qdepth, int ply) {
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
            return inCheck ? -WIN_SCORE + ply : 0;
        }
        List<Move> moves = new ArrayList<>();
        for (Move move : legal) {
            if (inCheck || board[move.toY][move.toX] != 0
                    || move.special == 2 || move.special == 3) {
                moves.add(move);
            }
        }
        if (moves.isEmpty()) {
            return inCheck ? -WIN_SCORE + ply : standPat;
        }
        moves = orderMoves(moves, side, ply, null);
        long best = inCheck ? -WIN_SCORE : standPat;
        for (Move move : moves) {
            Snapshot snapshot = captureSnapshot();
            applyMoveOnly(move);
            long value = -quiescence(-side, -beta, -alpha, deadline,
                    qdepth - 1, ply + 1);
            restore(snapshot);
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
        long score = captureValue(move) * 12L;
        if (move.special == 3) {
            score += pieceValue(QUEEN) * 8L;
        } else if (move.special == 1) {
            score += 6_000;
        }
        if (board[move.toY][move.toX] != 0) {
            score += 100_000L - pieceValue(Math.abs(board[move.fromY][move.fromX])) * 2L;
        }
        if (ply >= 0 && ply < killers.length) {
            if (sameMove(move, killers[ply][0])) {
                score += 50_000;
            } else if (sameMove(move, killers[ply][1])) {
                score += 35_000;
            }
        }
        int from = move.fromY * 8 + move.fromX;
        int to = move.toY * 8 + move.toX;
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
        int from = move.fromY * 8 + move.fromX;
        int to = move.toY * 8 + move.toX;
        historyScores[from][to] = Math.min(100_000,
                historyScores[from][to] + depth * depth * 8);
    }

    private boolean sameMove(Move a, Move b) {
        return a != null && b != null
                && a.fromX == b.fromX && a.fromY == b.fromY
                && a.toX == b.toX && a.toY == b.toY;
    }

    private int captureValue(Move move) {
        int captured = board[move.toY][move.toX];
        if (captured == 0 && move.special == 2) {
            return pieceValue(PAWN);
        }
        return captured == 0 ? 0 : pieceValue(Math.abs(captured));
    }

    private long evaluate(int side) {
        long whiteScore = 0;
        int whiteBishops = 0;
        int blackBishops = 0;
        int[] whitePawnFiles = new int[8];
        int[] blackPawnFiles = new int[8];
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                int piece = board[y][x];
                if (Math.abs(piece) == PAWN) {
                    if (piece > 0) whitePawnFiles[x]++;
                    else if (piece < 0) blackPawnFiles[x]++;
                }
            }
        }
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                int piece = board[y][x];
                if (piece == 0) {
                    continue;
                }
                int type = Math.abs(piece);
                int sy = Integer.signum(piece);
                int rank = sy == WHITE ? 7 - y : y;
                long value = pieceValue(type);
                switch (type) {
                    case PAWN -> {
                        int advance = sy == WHITE ? 6 - y : y - 1;
                        value += advance * 12L;
                        if (x >= 2 && x <= 5) {
                            value += 8;
                        }
                        if (isPassedPawn(x, y, sy)) {
                            value += 12 + advance * advance * 2L;
                        }
                    }
                    case KNIGHT -> {
                        value += Math.max(0, 4 - (Math.abs(x - 3) + Math.abs(rank - 3))) * 9L;
                        if (x == 0 || x == 7) {
                            value -= 8;
                        }
                    }
                    case BISHOP -> {
                        value += Math.max(0, 4 - (Math.abs(x - 3) + Math.abs(rank - 3))) * 7L;
                        if (piece > 0) whiteBishops++; else blackBishops++;
                    }
                    case ROOK -> {
                        if (piece > 0 && y == 1) value += 20;
                        if (piece < 0 && y == 6) value += 20;
                        int own = piece > 0 ? whitePawnFiles[x] : blackPawnFiles[x];
                        int enemy = piece > 0 ? blackPawnFiles[x] : whitePawnFiles[x];
                        if (own == 0) {
                            value += enemy == 0 ? 24 : 12;
                        }
                        if (x >= 3 && x <= 4) value += 4;
                    }
                    case QUEEN -> value += Math.max(0, 3 - Math.abs(x - 3.5));
                    case KING -> value += kingSafety(x, y, sy);
                    default -> {
                    }
                }
                whiteScore += sy * value;
            }
        }
        if (whiteBishops >= 2) whiteScore += 32;
        if (blackBishops >= 2) whiteScore -= 32;
        for (int x = 0; x < 8; x++) {
            if (whitePawnFiles[x] > 1) whiteScore -= (whitePawnFiles[x] - 1) * 9L;
            if (blackPawnFiles[x] > 1) whiteScore += (blackPawnFiles[x] - 1) * 9L;
            if (whitePawnFiles[x] > 0 && (x == 0 || whitePawnFiles[x - 1] == 0)
                    && (x == 7 || whitePawnFiles[x + 1] == 0)) {
                whiteScore -= 10;
            }
            if (blackPawnFiles[x] > 0 && (x == 0 || blackPawnFiles[x - 1] == 0)
                    && (x == 7 || blackPawnFiles[x + 1] == 0)) {
                whiteScore += 10;
            }
        }
        return whiteScore * side;
    }

    private boolean isPassedPawn(int x, int y, int side) {
        int direction = side == WHITE ? -1 : 1;
        for (int yy = y + direction; yy >= 0 && yy < 8; yy += direction) {
            for (int xx = Math.max(0, x - 1); xx <= Math.min(7, x + 1); xx++) {
                if (board[yy][xx] == -side * PAWN) {
                    return false;
                }
            }
        }
        return true;
    }

    private long kingSafety(int x, int y, int side) {
        long value = 0;
        int homeY = side == WHITE ? 7 : 0;
        if (y == homeY) {
            if (x == 6 || x == 2) {
                value += 28;
            }
            for (int xx = Math.max(0, x - 1); xx <= Math.min(7, x + 1); xx++) {
                int shieldY = side == WHITE ? 6 : 1;
                int piece = board[shieldY][xx];
                if (piece * side > 0 && Math.abs(piece) == PAWN) {
                    value += 9;
                }
            }
        } else if (y == homeY - side) {
            value -= 12;
        }
        return value;
    }

    private int pieceValue(int type) {
        return switch (type) {
            case PAWN -> 100;
            case KNIGHT -> 320;
            case BISHOP -> 330;
            case ROOK -> 500;
            case QUEEN -> 900;
            default -> 20_000;
        };
    }

    @Override
    protected void paintScreen(Graphics2D g, int width, int height, long now) {
        Theme.background(g, width, height);
        drawHeader(g);
        drawBoard(g);
        drawStatus(g);
        drawOverlay(g);
        drawFooter(g);
    }

    private void drawHeader(Graphics2D g) {
        g.setFont(Theme.bold(32));
        g.setColor(Theme.TEXT);
        g.drawString("国际象棋", 48, 52);
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.CYAN, 220));
        g.drawString("CHESS  ·  你执白先行", 50, 74);
        g.setColor(Theme.alpha(Theme.CYAN, 165));
        g.fill(Theme.round(48, 84, 42, 3, 1.5));
        drawDifficultyTabs(g);
        pill(g, 650, 22, 124, 54, "胜场", String.valueOf(wins), Theme.CYAN);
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

    private void drawBoard() {
        // Kept as a no-op hook so geometry remains explicit in drawBoard(Graphics2D).
    }

    private void drawBoard(Graphics2D g) {
        Shape panel = Theme.round(PANEL_X, PANEL_Y, PANEL_W, PANEL_H, 22);
        g.setColor(new Color(0, 0, 0, 100));
        g.fill(Theme.round(PANEL_X, PANEL_Y + 9, PANEL_W, PANEL_H, 22));
        g.setPaint(new GradientPaint(
                (float) PANEL_X, (float) PANEL_Y, new Color(46, 54, 66),
                (float) PANEL_X, (float) (PANEL_Y + PANEL_H), new Color(21, 27, 36)));
        g.fill(panel);
        g.setColor(Theme.alpha(Theme.CYAN, 55));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(panel);

        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                int px = BOARD_X + x * CELL;
                int py = BOARD_Y + y * CELL;
                g.setColor((x + y) % 2 == 0
                        ? new Color(207, 193, 166) : new Color(73, 94, 89));
                g.fillRect(px, py, CELL, CELL);
            }
        }
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                if (board[y][x] != 0) {
                    drawPiece(g, x, y, board[y][x]);
                }
            }
        }

        if (selectedX >= 0) {
            int sx = BOARD_X + selectedX * CELL;
            int sy = BOARD_Y + selectedY * CELL;
            g.setColor(Theme.alpha(Theme.YELLOW, 120));
            g.fillRect(sx, sy, CELL, CELL);
            g.setColor(Theme.alpha(Theme.YELLOW, 170));
            g.setStroke(new BasicStroke(2.5f));
            for (Move move : selectedMoves) {
                if (board[move.toY][move.toX] == 0) {
                    g.fillOval(BOARD_X + move.toX * CELL + CELL / 2 - 7,
                            BOARD_Y + move.toY * CELL + CELL / 2 - 7, 14, 14);
                } else {
                    g.drawRect(BOARD_X + move.toX * CELL + 3,
                            BOARD_Y + move.toY * CELL + 3, CELL - 6, CELL - 6);
                }
            }
        }
        if (lastFromX >= 0) {
            g.setColor(Theme.alpha(Theme.YELLOW, 70));
            g.fillRect(BOARD_X + lastFromX * CELL, BOARD_Y + lastFromY * CELL, CELL, CELL);
            g.fillRect(BOARD_X + lastToX * CELL, BOARD_Y + lastToY * CELL, CELL, CELL);
        }
        if (isInCheck(sideToMove)) {
            int[] king = findKing(sideToMove);
            if (king != null) {
                g.setColor(Theme.alpha(Theme.RED, 180));
                g.setStroke(new BasicStroke(3f));
                g.drawOval(BOARD_X + king[0] * CELL + 5,
                        BOARD_Y + king[1] * CELL + 5, CELL - 10, CELL - 10);
            }
        }
        // Coordinates.
        g.setFont(Theme.regular(9));
        g.setColor(new Color(245, 245, 240, 100));
        for (int x = 0; x < 8; x++) {
            g.drawString(String.valueOf((char) ('a' + x)),
                    BOARD_X + x * CELL + CELL / 2 - 3, BOARD_Y + 8 * CELL + 16);
        }
        for (int y = 0; y < 8; y++) {
            g.drawString(String.valueOf(8 - y),
                    BOARD_X - 18, BOARD_Y + y * CELL + CELL / 2 + 4);
        }
    }

    private void drawPiece(Graphics2D g, int x, int y, int piece) {
        int px = BOARD_X + x * CELL + CELL / 2;
        int py = BOARD_Y + y * CELL + CELL / 2;
        boolean white = piece > 0;
        int glyph = Math.abs(piece) + (white ? 0 : 6);
        g.setFont(pieceFont);
        g.setColor(new Color(0, 0, 0, 75));
        Theme.drawCentered(g, String.valueOf(GLYPHS[glyph]), px + 2, py + 18);
        g.setColor(white ? new Color(251, 247, 235) : new Color(24, 29, 38));
        Theme.drawCentered(g, String.valueOf(GLYPHS[glyph]), px, py + 16);
        if (!white) {
            g.setColor(new Color(255, 255, 255, 80));
            g.setStroke(new BasicStroke(1f));
            g.drawString(String.valueOf(GLYPHS[glyph]), px - 1, py + 15);
        }
    }

    private void drawStatus(Graphics2D g) {
        String text;
        if (state == State.PLAYER_WON) text = "白方胜！ · 按 R 再来一局";
        else if (state == State.AI_WON) text = "黑方胜 · 按 R 再来一局";
        else if (state == State.DRAW) text = "和棋 · 按 R 再来一局";
        else if (state == State.AI_TURN) text = aiThinking ? "AI 思考中…" : "AI 回合";
        else text = "白方行棋" + (isInCheck(WHITE) ? " · 将军！" : "")
                    + "   ·   AI: " + aiLevelName();
        g.setFont(Theme.regular(10));
        g.setColor(Theme.alpha(Theme.MUTED, 220));
        Theme.drawCentered(g, text, W / 2.0, 770);
    }

    private void drawOverlay(Graphics2D g) {
        if (state != State.PLAYER_WON && state != State.AI_WON && state != State.DRAW) {
            return;
        }
        double cardW = 430, cardH = 210;
        double cardX = (W - cardW) / 2, cardY = (H - cardH) / 2 - 20;
        Shape card = Theme.round(cardX, cardY, cardW, cardH, 22);
        g.setColor(new Color(0, 0, 0, 120));
        g.fill(Theme.round(cardX, cardY + 10, cardW, cardH, 22));
        g.setPaint(new GradientPaint(
                (float) cardX, (float) cardY, new Color(20, 27, 41, 248),
                (float) cardX, (float) (cardY + cardH), new Color(11, 17, 27, 248)));
        g.fill(card);
        Color accent = state == State.PLAYER_WON ? Theme.GREEN
                : state == State.DRAW ? Theme.YELLOW : Theme.RED;
        g.setColor(Theme.alpha(accent, 140));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(card);
        g.setFont(Theme.bold(32));
        g.setColor(accent);
        Theme.drawCentered(g, state == State.PLAYER_WON ? "你赢了！"
                : state == State.DRAW ? "和棋" : "AI 获胜", W / 2.0, cardY + 66);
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
