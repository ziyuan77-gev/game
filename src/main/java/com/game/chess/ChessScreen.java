package com.game.chess;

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
    private String aiStatus = "AI: " + AiSettings.statusLabel();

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
                int[] cell = squareAt(toDesign(event.getPoint()));
                if (cell != null) {
                    click(cell[0], cell[1]);
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private void updateHover(MouseEvent event) {
        int[] cell = squareAt(toDesign(event.getPoint()));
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
        if (AiSettings.isDeepSeekReady()) {
            aiStatus = "DeepSeek 思考中… · " + AiSettings.statusLabel();
            String fen = fen();
            List<String> uci = legalUciMoves(BLACK);
            String notes = "International chess. FEN position; side to move is Black. "
                    + "Files a-h left to right, ranks 1-8 from White's home edge "
                    + "(bottom) to Black's home edge (top). Choose a legal UCI move. "
                    + "Promotion moves must include the lowercase piece letter q.";
            AiThoughtWindow.begin("国际象棋", "黑方", fen, uci.size(),
                    AiSettings.getModel(), AiSettings.thinkingLabel());
            AiTask.run(
                    () -> DeepSeekClient.chooseMoveDetailed("International chess",
                            fen, "Black", notes, uci),
                    result -> {
                        AiThoughtWindow.finish(result);
                        applyAiUci(token, result.move);
                    },
                    error -> {
                        AiThoughtWindow.fail("国际象棋", error);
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

    private void applyAiUci(int token, String uci) {
        if (token != aiToken || state != State.AI_TURN) {
            return;
        }
        Move move = findMoveByUci(BLACK, uci);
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
        aiStatus = "AI: " + AiSettings.statusLabel();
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

    private String fen() {
        StringBuilder out = new StringBuilder();
        for (int y = 0; y < 8; y++) {
            int empty = 0;
            for (int x = 0; x < 8; x++) {
                int piece = board[y][x];
                if (piece == 0) {
                    empty++;
                } else {
                    if (empty > 0) {
                        out.append(empty);
                        empty = 0;
                    }
                    out.append(pieceChar(piece));
                }
            }
            if (empty > 0) out.append(empty);
            if (y < 7) out.append('/');
        }
        out.append(sideToMove == WHITE ? " w " : " b ");
        if (!castle[0] && !castle[1] && !castle[2] && !castle[3]) {
            out.append('-');
        } else {
            if (castle[0]) out.append('K');
            if (castle[1]) out.append('Q');
            if (castle[2]) out.append('k');
            if (castle[3]) out.append('q');
        }
        out.append(' ');
        if (epX >= 0) {
            out.append((char) ('a' + epX)).append(8 - epY);
        } else {
            out.append('-');
        }
        out.append(" 0 1");
        return out.toString();
    }

    private char pieceChar(int piece) {
        int type = Math.abs(piece);
        char c = switch (type) {
            case PAWN -> 'P';
            case KNIGHT -> 'N';
            case BISHOP -> 'B';
            case ROOK -> 'R';
            case QUEEN -> 'Q';
            default -> 'K';
        };
        return piece > 0 ? c : Character.toLowerCase(c);
    }

    private List<String> legalUciMoves(int side) {
        List<String> result = new ArrayList<>();
        for (Move move : legalMoves(side)) {
            String uci = "" + (char) ('a' + move.fromX) + (8 - move.fromY)
                    + (char) ('a' + move.toX) + (8 - move.toY)
                    + (move.special == 3 ? "q" : "");
            result.add(uci);
        }
        return result;
    }

    private Move findMoveByUci(int side, String uci) {
        if (uci == null) return null;
        String wanted = uci.trim().toLowerCase();
        for (Move move : legalMoves(side)) {
            String code = "" + (char) ('a' + move.fromX) + (8 - move.fromY)
                    + (char) ('a' + move.toX) + (8 - move.toY)
                    + (move.special == 3 ? "q" : "");
            if (code.equalsIgnoreCase(wanted)) {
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
        if (moves.isEmpty()) return null;
        moves.sort(Comparator.comparingInt(m -> -captureValue(m)));
        Move best = moves.get(0);
        long bestValue = Long.MIN_VALUE;
        for (Move move : moves) {
            Snapshot snapshot = captureSnapshot();
            applyMoveOnly(move);
            long value = -alphaBeta(depth - 1, -side, -WIN_SCORE, WIN_SCORE, deadline);
            restore(snapshot);
            value += random.nextInt(3);
            if (value > bestValue) {
                bestValue = value;
                best = move;
            }
            if (System.nanoTime() > deadline) break;
        }
        return best;
    }

    private long alphaBeta(int depth, int side, long alpha, long beta, long deadline) {
        if (System.nanoTime() > deadline) return evaluate(side);
        if (depth <= 0) return evaluate(side);
        List<Move> moves = legalMoves(side);
        if (moves.isEmpty()) {
            return isInCheck(side) ? -WIN_SCORE + (4 - depth) : 0;
        }
        moves.sort(Comparator.comparingInt(m -> -captureValue(m)));
        long best = -WIN_SCORE;
        for (Move move : moves) {
            Snapshot snapshot = captureSnapshot();
            applyMoveOnly(move);
            long value = -alphaBeta(depth - 1, -side, -beta, -alpha, deadline);
            restore(snapshot);
            if (value > best) best = value;
            if (best > alpha) alpha = best;
            if (alpha >= beta) break;
            if (System.nanoTime() > deadline) break;
        }
        return best;
    }

    private int captureValue(Move move) {
        int captured = board[move.toY][move.toX];
        return captured == 0 ? 0 : pieceValue(Math.abs(captured));
    }

    private long evaluate(int side) {
        long white = 0;
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                int piece = board[y][x];
                if (piece == 0) continue;
                int type = Math.abs(piece);
                long value = pieceValue(type);
                if (type == PAWN) {
                    value += (piece > 0 ? 6 - y : y - 1) * 8;
                } else if (type == KNIGHT || type == BISHOP) {
                    value += 8 - (Math.abs(x - 3.5) + Math.abs(y - 3.5)) * 3;
                }
                white += Integer.signum(piece) * value;
            }
        }
        return white * side;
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
        else if (state == State.AI_TURN) text = aiThinking ? aiStatus : "AI 回合";
        else text = "白方行棋" + (isInCheck(WHITE) ? " · 将军！" : "")
                    + "   ·   " + (aiThinking ? aiStatus : "AI: " + AiSettings.statusLabel());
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
                "点击选子 / 落子   ·   U 撤销   ·   R 重开   ·   A AI 设置   ·   T 思考过程/Token   ·   Esc 菜单",
                W / 2.0, 790);
    }
}
