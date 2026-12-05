package com.game.tetris;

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
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Paint;
import java.awt.Shape;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Point2D;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Traditional 20x10 Tetris with a 7-bag randomiser, ghost piece, hold slot,
 * three-piece preview, progressive levels and line-clear particles.
 */
public final class TetrisScreen extends ScaledScreen {

    private static final int W = 960;
    private static final int H = 800;
    private static final int COLS = 10;
    private static final int ROWS = 20;
    private static final int CELL = 30;
    private static final int BOARD_W = COLS * CELL;
    private static final int BOARD_H = ROWS * CELL;
    private static final int BOARD_X = (W - BOARD_W) / 2;
    private static final int BOARD_Y = 104;
    private static final String SCORE_KEY = "tetris";

    private enum State { READY, RUNNING, PAUSED, GAME_OVER }

    private enum PieceType {
        I("I", new Color(34, 211, 238), new int[][]{
                {0, 0, 0, 0},
                {1, 1, 1, 1},
                {0, 0, 0, 0},
                {0, 0, 0, 0}}),
        O("O", new Color(250, 204, 21), new int[][]{
                {1, 1},
                {1, 1}}),
        T("T", new Color(167, 139, 250), new int[][]{
                {0, 1, 0},
                {1, 1, 1},
                {0, 0, 0}}),
        S("S", new Color(74, 222, 128), new int[][]{
                {0, 1, 1},
                {1, 1, 0},
                {0, 0, 0}}),
        Z("Z", new Color(248, 113, 113), new int[][]{
                {1, 1, 0},
                {0, 1, 1},
                {0, 0, 0}}),
        J("J", new Color(96, 165, 250), new int[][]{
                {1, 0, 0},
                {1, 1, 1},
                {0, 0, 0}}),
        L("L", new Color(251, 146, 60), new int[][]{
                {0, 0, 1},
                {1, 1, 1},
                {0, 0, 0}});

        final String label;
        final Color color;
        final int[][] base;

        PieceType(String label, Color color, int[][] base) {
            this.label = label;
            this.color = color;
            this.base = base;
        }
    }

    private static final class Piece {
        final PieceType type;
        int[][] shape;
        int x;
        int y;

        Piece(PieceType type, int[][] shape, int x, int y) {
            this.type = type;
            this.shape = shape;
            this.x = x;
            this.y = y;
        }
    }

    private static final class Particle {
        double x;
        double y;
        double vx;
        double vy;
        double gravity;
        double size;
        double life;
        double maxLife;
        Color color;
    }

    private static final class FloatText {
        double x;
        double y;
        String text;
        Color color;
        long start;
        long end;
    }

    private final Runnable exitToMenu;
    private final PieceType[][] grid = new PieceType[ROWS][COLS];
    private final ArrayDeque<PieceType> bag = new ArrayDeque<>();
    private final ArrayDeque<PieceType> next = new ArrayDeque<>();
    private final List<Particle> particles = new ArrayList<>();
    private final List<FloatText> floatTexts = new ArrayList<>();
    private final Random random = new Random();
    private final Random fxRandom = new Random();
    private final Timer frameTimer;

    private State state = State.READY;
    private Piece current;
    private PieceType hold;
    private boolean canHold = true;
    private int score;
    private int lines;
    private int level = 1;
    private int comboStreak;
    private int best;
    private boolean newRecord;
    private double dropAccumulator;
    private long lastFrame;
    private long shakeUntil;

    public TetrisScreen(Runnable exitToMenu) {
        super(W, H);
        this.exitToMenu = exitToMenu;
        this.best = HighScores.best(SCORE_KEY);
        this.frameTimer = new Timer(16, event -> frame());
        this.frameTimer.setCoalesce(true);
        installKeys();
        newGame();
    }

    @Override
    public void activate() {
        frameTimer.start();
        if (state == State.RUNNING) {
            dropAccumulator = 0;
        }
        SwingUtilities.invokeLater(this::requestFocusInWindow);
        repaint();
    }

    @Override
    public void deactivate() {
        frameTimer.stop();
        if (state == State.RUNNING) {
            state = State.PAUSED;
        }
        if (score > 0) {
            best = Math.max(best, HighScores.submit(SCORE_KEY, score));
        }
    }

    private void installKeys() {
        bind(KeyEvent.VK_LEFT, "left", () -> moveHorizontal(-1));
        bind(KeyEvent.VK_A, "a", () -> moveHorizontal(-1));
        bind(KeyEvent.VK_RIGHT, "right", () -> moveHorizontal(1));
        bind(KeyEvent.VK_D, "d", () -> moveHorizontal(1));
        bind(KeyEvent.VK_DOWN, "down", this::softDrop);
        bind(KeyEvent.VK_S, "s", this::softDrop);
        bind(KeyEvent.VK_UP, "rotate", this::rotateClockwise);
        bind(KeyEvent.VK_X, "rotate-x", this::rotateClockwise);
        bind(KeyEvent.VK_Z, "rotate-z", this::rotateCounterClockwise);
        bind(KeyEvent.VK_SPACE, "hard-drop", this::hardDrop);
        bind(KeyEvent.VK_C, "hold", this::holdPiece);
        bind(KeyEvent.VK_SHIFT, "hold-shift", this::holdPiece);
        bind(KeyEvent.VK_P, "pause", this::togglePause);
        bind(KeyEvent.VK_R, "restart", this::newGame);
        bind(KeyEvent.VK_ENTER, "enter", this::handleEnter);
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

    private void newGame() {
        if (score > 0) {
            best = Math.max(best, HighScores.submit(SCORE_KEY, score));
        }
        for (int y = 0; y < ROWS; y++) {
            for (int x = 0; x < COLS; x++) {
                grid[y][x] = null;
            }
        }
        bag.clear();
        next.clear();
        particles.clear();
        floatTexts.clear();
        hold = null;
        canHold = true;
        score = 0;
        lines = 0;
        level = 1;
        comboStreak = 0;
        newRecord = false;
        dropAccumulator = 0;
        lastFrame = 0;
        shakeUntil = 0;
        state = State.READY;
        for (int i = 0; i < 3; i++) {
            next.addLast(pullType());
        }
        current = null;
        spawnPiece();
        repaint();
    }

    private void startRunning() {
        if (state == State.READY) {
            state = State.RUNNING;
            dropAccumulator = 0;
            SoundFx.play("start");
        }
    }

    private void handleEnter() {
        switch (state) {
            case READY -> startRunning();
            case PAUSED -> state = State.RUNNING;
            case GAME_OVER -> newGame();
            case RUNNING -> {
            }
        }
    }

    private void togglePause() {
        if (state == State.RUNNING) {
            state = State.PAUSED;
        } else if (state == State.PAUSED) {
            state = State.RUNNING;
            dropAccumulator = 0;
        } else if (state == State.READY) {
            startRunning();
        }
    }

    private PieceType pullType() {
        if (bag.isEmpty()) {
            List<PieceType> pieces = new ArrayList<>(List.of(PieceType.values()));
            Collections.shuffle(pieces, random);
            bag.addAll(pieces);
        }
        return bag.removeFirst();
    }

    private void spawnPiece() {
        if (current != null && state == State.RUNNING) {
            return;
        }
        PieceType type = next.isEmpty() ? pullType() : next.removeFirst();
        while (next.size() < 3) {
            next.addLast(pullType());
        }
        int[][] shape = copy(type.base);
        int x = (COLS - shape.length) / 2;
        int y = 0;
        current = new Piece(type, shape, x, y);
        dropAccumulator = 0;
        if (collides(shape, x, y)) {
            gameOver();
        }
    }

    private int[][] copy(int[][] source) {
        int[][] result = new int[source.length][];
        for (int i = 0; i < source.length; i++) {
            result[i] = source[i].clone();
        }
        return result;
    }

    private void moveHorizontal(int dx) {
        if (state == State.READY) {
            startRunning();
        }
        if (state != State.RUNNING || current == null) {
            return;
        }
        if (!collides(current.shape, current.x + dx, current.y)) {
            current.x += dx;
            SoundFx.play("move");
        }
    }

    private void softDrop() {
        if (state == State.READY) {
            startRunning();
        }
        if (state != State.RUNNING || current == null) {
            return;
        }
        if (!collides(current.shape, current.x, current.y + 1)) {
            current.y++;
            score++;
            dropAccumulator = 0;
        }
    }

    private void hardDrop() {
        if (state == State.READY) {
            startRunning();
            return;
        }
        if (state != State.RUNNING || current == null) {
            return;
        }
        while (!collides(current.shape, current.x, current.y + 1)) {
            current.y++;
            score += 2;
        }
        lockPiece();
    }

    private void rotateClockwise() {
        if (state == State.READY) {
            startRunning();
        }
        if (state != State.RUNNING || current == null) {
            return;
        }
        int[][] rotated = rotate(current.shape);
        if (tryKick(rotated)) {
            SoundFx.play("rotate");
        }
    }

    private void rotateCounterClockwise() {
        if (state == State.READY) {
            startRunning();
        }
        if (state != State.RUNNING || current == null) {
            return;
        }
        int[][] rotated = rotate(rotate(rotate(current.shape)));
        if (tryKick(rotated)) {
            SoundFx.play("rotate");
        }
    }

    private boolean tryKick(int[][] rotated) {
        int[][] offsets = {
                {0, 0}, {-1, 0}, {1, 0}, {-2, 0}, {2, 0}, {0, -1}, {0, 1}
        };
        for (int[] offset : offsets) {
            int nx = current.x + offset[0];
            int ny = current.y + offset[1];
            if (!collides(rotated, nx, ny)) {
                current.shape = rotated;
                current.x = nx;
                current.y = ny;
                return true;
            }
        }
        return false;
    }

    private static int[][] rotate(int[][] matrix) {
        int n = matrix.length;
        int[][] result = new int[n][n];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                result[y][x] = matrix[n - 1 - x][y];
            }
        }
        return result;
    }

    private void holdPiece() {
        if (state == State.READY) {
            startRunning();
        }
        if (state != State.RUNNING || current == null || !canHold) {
            return;
        }
        PieceType previous = hold;
        hold = current.type;
        canHold = false;
        if (previous == null) {
            current = null;
            spawnPiece();
        } else {
            int[][] shape = copy(previous.base);
            current = new Piece(previous, shape, (COLS - shape.length) / 2, 0);
            if (collides(shape, current.x, current.y)) {
                gameOver();
            }
        }
        SoundFx.play("place");
    }

    private boolean collides(int[][] shape, int px, int py) {
        for (int row = 0; row < shape.length; row++) {
            for (int col = 0; col < shape[row].length; col++) {
                if (shape[row][col] == 0) {
                    continue;
                }
                int x = px + col;
                int y = py + row;
                if (x < 0 || x >= COLS || y >= ROWS) {
                    return true;
                }
                if (y >= 0 && grid[y][x] != null) {
                    return true;
                }
            }
        }
        return false;
    }

    private void lockPiece() {
        if (current == null) {
            return;
        }
        for (int row = 0; row < current.shape.length; row++) {
            for (int col = 0; col < current.shape[row].length; col++) {
                if (current.shape[row][col] == 0) {
                    continue;
                }
                int x = current.x + col;
                int y = current.y + row;
                if (y >= 0 && y < ROWS && x >= 0 && x < COLS) {
                    grid[y][x] = current.type;
                }
            }
        }
        int cleared = clearLines();
        long now = System.nanoTime();
        if (cleared > 0) {
            int base = switch (cleared) {
                case 1 -> 100;
                case 2 -> 300;
                case 3 -> 500;
                default -> 800;
            };
            comboStreak++;
            int gained = base * level;
            if (comboStreak > 1) {
                gained += (comboStreak - 1) * 50 * level;
            }
            boolean perfectClear = gridEmpty();
            if (perfectClear) {
                gained += 1000 * level;
            }
            score += gained;
            lines += cleared;
            int nextLevel = 1 + lines / 10;
            if (nextLevel > level) {
                level = nextLevel;
                SoundFx.play("level");
            }
            spawnLineParticles(cleared);
            SoundFx.play(perfectClear ? "record" : "clear");
            shakeUntil = now + 220_000_000L;
            addFloat("+" + gained, Theme.PURPLE, BOARD_Y + BOARD_H * 0.56);
            if (comboStreak > 1) {
                addFloat("COMBO x" + comboStreak, Theme.PINK, BOARD_Y + BOARD_H * 0.48);
            }
            if (perfectClear) {
                addFloat("PERFECT CLEAR", Theme.YELLOW, BOARD_Y + BOARD_H * 0.4);
            }
        } else {
            comboStreak = 0;
            SoundFx.play("place");
        }
        floatTexts.removeIf(text -> now >= text.end);
        canHold = true;
        dropAccumulator = 0;
        current = null;
        spawnPiece();
        if (state == State.RUNNING) {
            repaint();
        }
    }

    private int clearLines() {
        int cleared = 0;
        for (int y = ROWS - 1; y >= 0; y--) {
            boolean full = true;
            for (int x = 0; x < COLS; x++) {
                if (grid[y][x] == null) {
                    full = false;
                    break;
                }
            }
            if (!full) {
                continue;
            }
            cleared++;
            for (int row = y; row > 0; row--) {
                System.arraycopy(grid[row - 1], 0, grid[row], 0, COLS);
            }
            for (int x = 0; x < COLS; x++) {
                grid[0][x] = null;
            }
            y++;
        }
        return cleared;
    }

    private boolean gridEmpty() {
        for (int y = 0; y < ROWS; y++) {
            for (int x = 0; x < COLS; x++) {
                if (grid[y][x] != null) {
                    return false;
                }
            }
        }
        return true;
    }

    private void addFloat(String text, Color color, double y) {
        long now = System.nanoTime();
        FloatText floatText = new FloatText();
        floatText.x = BOARD_X + BOARD_W / 2.0;
        floatText.y = y;
        floatText.text = text;
        floatText.color = color;
        floatText.start = now;
        floatText.end = now + 1_300_000_000L;
        floatTexts.add(floatText);
    }

    private void spawnLineParticles(int cleared) {
        for (int i = 0; i < cleared * 18; i++) {
            Particle particle = new Particle();
            particle.x = BOARD_X + random.nextDouble() * BOARD_W;
            particle.y = BOARD_Y + (ROWS - 1 - random.nextInt(Math.max(2, cleared))) * CELL + CELL / 2.0;
            particle.vx = (random.nextDouble() - 0.5) * 220;
            particle.vy = -30 - random.nextDouble() * 120;
            particle.gravity = 280;
            particle.size = 2.5 + random.nextDouble() * 4;
            particle.maxLife = 0.35 + random.nextDouble() * 0.45;
            particle.life = particle.maxLife;
            particle.color = PieceType.values()[random.nextInt(PieceType.values().length)].color;
            particles.add(particle);
        }
    }

    private void gameOver() {
        state = State.GAME_OVER;
        int previousBest = best;
        best = Math.max(best, HighScores.submit(SCORE_KEY, score));
        newRecord = score > 0 && score > previousBest;
        shakeUntil = System.nanoTime() + 380_000_000L;
        SoundFx.play(newRecord ? "record" : "lose");
        spawnBurst(BOARD_X + BOARD_W / 2.0, BOARD_Y + BOARD_H / 2.0, 26);
    }

    private void spawnBurst(double x, double y, int count) {
        for (int i = 0; i < count; i++) {
            Particle particle = new Particle();
            double angle = random.nextDouble() * Math.PI * 2;
            double speed = 30 + random.nextDouble() * 150;
            particle.x = x;
            particle.y = y;
            particle.vx = Math.cos(angle) * speed;
            particle.vy = Math.sin(angle) * speed;
            particle.gravity = 170;
            particle.size = 2 + random.nextDouble() * 3.5;
            particle.maxLife = 0.35 + random.nextDouble() * 0.45;
            particle.life = particle.maxLife;
            particle.color = PieceType.values()[random.nextInt(PieceType.values().length)].color;
            particles.add(particle);
        }
    }

    private void frame() {
        long now = System.nanoTime();
        double dt = lastFrame == 0
                ? 1.0 / 60.0
                : Math.min(0.05, (now - lastFrame) / 1_000_000_000.0);
        lastFrame = now;
        updateParticles(dt);

        if (state == State.RUNNING && current != null) {
            dropAccumulator += dt * 1000;
            double interval = Math.max(70, 800 - (level - 1) * 65);
            while (dropAccumulator >= interval && state == State.RUNNING) {
                dropAccumulator -= interval;
                if (!collides(current.shape, current.x, current.y + 1)) {
                    current.y++;
                } else {
                    lockPiece();
                    break;
                }
            }
        }
        repaint();
    }

    private void updateParticles(double dt) {
        Iterator<Particle> iterator = particles.iterator();
        while (iterator.hasNext()) {
            Particle particle = iterator.next();
            particle.life -= dt;
            if (particle.life <= 0) {
                iterator.remove();
                continue;
            }
            particle.x += particle.vx * dt;
            particle.y += particle.vy * dt;
            particle.vy += particle.gravity * dt;
            particle.vx *= 1 - 0.8 * dt;
        }
        long now = System.nanoTime();
        floatTexts.removeIf(text -> now >= text.end);
    }

    @Override
    protected void paintScreen(Graphics2D g, int width, int height, long now) {
        Theme.background(g, width, height);

        Graphics2D content = (Graphics2D) g.create();
        try {
            if (now < shakeUntil) {
                double remaining = (shakeUntil - now) / 1_000_000_000.0;
                double amplitude = 5.0 * Math.min(1.0, remaining / 0.38);
                content.translate(
                        (fxRandom.nextDouble() * 2 - 1) * amplitude,
                        (fxRandom.nextDouble() * 2 - 1) * amplitude);
            }
            drawHeader(content);
            drawBoard(content, now);
            drawLeftPanel(content);
            drawRightPanel(content);
            drawOverlay(content, now);
            drawFooter(content);
        } finally {
            content.dispose();
        }
    }

    private void drawHeader(Graphics2D g) {
        g.setFont(Theme.bold(32));
        g.setColor(Theme.TEXT);
        g.drawString("俄罗斯方块", 48, 52);

        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.PURPLE, 220));
        g.drawString("TETRIS  ·  STACK & CLEAR", 50, 74);

        g.setColor(Theme.alpha(Theme.PURPLE, 170));
        g.fill(Theme.round(48, 84, 42, 3, 1.5));

        pill(g, 620, 22, 140, 54, "得分", score, Theme.PURPLE);
        pill(g, 772, 22, 140, 54, "最高分", Math.max(best, score), Theme.TEXT);
    }

    private void pill(Graphics2D g, double x, double y, double w, double h,
                      String label, int value, Color color) {
        Shape pill = Theme.round(x, y, w, h, 14);
        g.setColor(Theme.alpha(Theme.PANEL, 205));
        g.fill(pill);
        g.setColor(Theme.alpha(color, 55));
        g.setStroke(new BasicStroke(1.1f));
        g.draw(pill);
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.MUTED, 220));
        g.drawString(label, (float) (x + 16), (float) (y + 21));
        g.setFont(Theme.bold(21));
        g.setColor(color);
        g.drawString(String.valueOf(value), (float) (x + 16), (float) (y + 44));
    }

    private void drawBoard(Graphics2D g, long now) {
        Shape outer = Theme.round(BOARD_X - 7, BOARD_Y - 7, BOARD_W + 14, BOARD_H + 14, 24);
        g.setColor(new Color(0, 0, 0, 95));
        g.fill(Theme.round(BOARD_X - 7, BOARD_Y + 4, BOARD_W + 14, BOARD_H + 14, 24));
        g.setColor(new Color(23, 29, 43));
        g.fill(outer);

        Shape inner = Theme.round(BOARD_X, BOARD_Y, BOARD_W, BOARD_H, 18);
        Graphics2D board = (Graphics2D) g.create();
        try {
            board.clip(inner);
            board.setPaint(new GradientPaint(
                    (float) BOARD_X, (float) BOARD_Y, new Color(13, 19, 31),
                    (float) BOARD_X, (float) (BOARD_Y + BOARD_H), new Color(8, 12, 20)));
            board.fill(inner);

            for (int y = 0; y < ROWS; y++) {
                for (int x = 0; x < COLS; x++) {
                    if ((x + y) % 2 == 0) {
                        board.setColor(new Color(255, 255, 255, 4));
                        board.fillRect(BOARD_X + x * CELL, BOARD_Y + y * CELL, CELL, CELL);
                    }
                }
            }
            board.setColor(new Color(255, 255, 255, 8));
            board.setStroke(new BasicStroke(1f));
            for (int x = 1; x < COLS; x++) {
                int px = BOARD_X + x * CELL;
                board.drawLine(px, BOARD_Y, px, BOARD_Y + BOARD_H);
            }
            for (int y = 1; y < ROWS; y++) {
                int py = BOARD_Y + y * CELL;
                board.drawLine(BOARD_X, py, BOARD_X + BOARD_W, py);
            }

            for (int y = 0; y < ROWS; y++) {
                for (int x = 0; x < COLS; x++) {
                    PieceType type = grid[y][x];
                    if (type != null) {
                        drawBlock(board, BOARD_X + x * CELL, BOARD_Y + y * CELL, CELL, type, 255);
                    }
                }
            }

            if (current != null) {
                int ghostY = current.y;
                while (!collides(current.shape, current.x, ghostY + 1)) {
                    ghostY++;
                }
                if (ghostY != current.y) {
                    for (int row = 0; row < current.shape.length; row++) {
                        for (int col = 0; col < current.shape[row].length; col++) {
                            if (current.shape[row][col] == 0) {
                                continue;
                            }
                            int x = current.x + col;
                            int y = ghostY + row;
                            if (y >= 0) {
                                drawGhost(board, BOARD_X + x * CELL, BOARD_Y + y * CELL, CELL, current.type);
                            }
                        }
                    }
                }
                for (int row = 0; row < current.shape.length; row++) {
                    for (int col = 0; col < current.shape[row].length; col++) {
                        if (current.shape[row][col] != 0) {
                            int x = current.x + col;
                            int y = current.y + row;
                            if (y >= 0) {
                                drawBlock(board, BOARD_X + x * CELL, BOARD_Y + y * CELL, CELL, current.type, 255);
                            }
                        }
                    }
                }
            }

            drawParticles(board);
            drawFloats(board, now);
        } finally {
            board.dispose();
        }

        g.setColor(Theme.alpha(Theme.PURPLE, 70));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(inner);
    }

    private void drawBlock(Graphics2D g, double x, double y, double size, PieceType type, int alpha) {
        Color color = type.color;
        Shape shape = Theme.round(x + 1.5, y + 1.5, size - 3, size - 3, 5);
        g.setPaint(new GradientPaint(
                (float) x, (float) y, Theme.alpha(color.brighter(), alpha),
                (float) x, (float) (y + size), Theme.alpha(color.darker(), alpha)));
        g.fill(shape);
        g.setColor(Theme.alpha(Color.WHITE, Math.min(alpha, 70)));
        g.setStroke(new BasicStroke(1.2f));
        g.draw(shape);
        g.setColor(Theme.alpha(Color.WHITE, Math.min(alpha, 85)));
        g.fill(Theme.round(x + 4, y + 4, size - 8, 3, 1.5));
        g.setColor(Theme.alpha(Color.BLACK, Math.min(alpha, 35)));
        g.fill(Theme.round(x + 4, y + size - 7, size - 8, 3, 1.5));
    }

    private void drawGhost(Graphics2D g, double x, double y, double size, PieceType type) {
        Shape shape = Theme.round(x + 2, y + 2, size - 4, size - 4, 5);
        g.setColor(Theme.alpha(type.color, 25));
        g.fill(shape);
        g.setColor(Theme.alpha(type.color, 85));
        g.setStroke(new BasicStroke(1.3f));
        g.draw(shape);
    }

    private void drawParticles(Graphics2D g) {
        for (Particle particle : particles) {
            double ratio = Math.max(0, particle.life / particle.maxLife);
            int alpha = (int) (ratio * 220);
            g.setColor(Theme.alpha(particle.color, alpha));
            double size = particle.size * (0.55 + ratio * 0.45);
            g.fill(new Ellipse2D.Double(
                    particle.x - size / 2, particle.y - size / 2, size, size));
        }
    }

    private void drawFloats(Graphics2D g, long now) {
        for (FloatText text : floatTexts) {
            double progress = Theme.clamp((now - text.start)
                    / (double) Math.max(1, text.end - text.start), 0, 1);
            g.setFont(Theme.bold(18));
            g.setColor(Theme.alpha(text.color, (int) ((1 - progress) * 235)));
            Theme.drawCentered(g, text.text, text.x, text.y - progress * 34);
        }
    }

    private void drawLeftPanel(Graphics2D g) {
        panel(g, 70, 140, 210, 220);
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.MUTED, 220));
        g.drawString("LEVEL", 90, 166);
        g.setFont(Theme.bold(48));
        g.setColor(Theme.PURPLE);
        g.drawString(String.valueOf(level), 88, 218);

        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.MUTED, 220));
        g.drawString("消行", 90, 258);
        g.setFont(Theme.bold(28));
        g.setColor(Theme.TEXT);
        g.drawString(String.valueOf(lines), 88, 290);
        if (comboStreak > 1) {
            g.setFont(Theme.bold(11));
            g.setColor(Theme.PINK);
            g.drawString("COMBO x" + comboStreak, 90, 328);
        }

        String[] controls = {
                "← →   移动",
                "↑ / X   顺时针",
                "Z   逆时针",
                "↓   软降",
                "空格   硬降",
                "C   暂存方块",
                "P   暂停",
                "R   重新开始"
        };
        panel(g, 70, 382, 210, 286);
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.MUTED, 220));
        g.drawString("操作", 90, 408);
        g.setFont(Theme.regular(13));
        for (int i = 0; i < controls.length; i++) {
            g.setColor(i < 5 ? Theme.alpha(Theme.TEXT, 215) : Theme.alpha(Theme.MUTED, 220));
            g.drawString(controls[i], 90, 438 + i * 27);
        }
    }

    private void drawRightPanel(Graphics2D g) {
        panel(g, 680, 140, 210, 310);
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.MUTED, 220));
        g.drawString("NEXT", 700, 166);

        int index = 0;
        for (PieceType type : next) {
            double boxY = 178 + index * 86;
            g.setColor(new Color(255, 255, 255, 12));
            g.fill(Theme.round(696, boxY, 178, 76, 12));
            drawPreview(g, type, 696, boxY, 178, 76, 18);
            index++;
        }

        panel(g, 680, 472, 210, 196);
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.MUTED, 220));
        g.drawString("HOLD", 700, 498);
        g.setColor(new Color(255, 255, 255, 12));
        g.fill(Theme.round(696, 512, 178, 132, 12));
        if (hold != null) {
            drawPreview(g, hold, 696, 512, 178, 132, 22);
        } else {
            g.setFont(Theme.regular(12));
            g.setColor(Theme.alpha(Theme.DIM, 180));
            Theme.drawCentered(g, "空", 785, 585);
        }
    }

    private void panel(Graphics2D g, double x, double y, double w, double h) {
        Shape shape = Theme.round(x, y, w, h, 18);
        g.setColor(Theme.alpha(Theme.PANEL, 175));
        g.fill(shape);
        g.setColor(new Color(255, 255, 255, 24));
        g.setStroke(new BasicStroke(1f));
        g.draw(shape);
    }

    private void drawPreview(Graphics2D g, PieceType type, double areaX, double areaY,
                             double areaW, double areaH, double cellSize) {
        int[][] shape = type.base;
        int minRow = shape.length;
        int maxRow = -1;
        int minCol = shape.length;
        int maxCol = -1;
        for (int row = 0; row < shape.length; row++) {
            for (int col = 0; col < shape[row].length; col++) {
                if (shape[row][col] != 0) {
                    minRow = Math.min(minRow, row);
                    maxRow = Math.max(maxRow, row);
                    minCol = Math.min(minCol, col);
                    maxCol = Math.max(maxCol, col);
                }
            }
        }
        if (maxRow < 0) {
            return;
        }
        double width = (maxCol - minCol + 1) * cellSize;
        double height = (maxRow - minRow + 1) * cellSize;
        double ox = areaX + (areaW - width) / 2 - minCol * cellSize;
        double oy = areaY + (areaH - height) / 2 - minRow * cellSize;
        for (int row = 0; row < shape.length; row++) {
            for (int col = 0; col < shape[row].length; col++) {
                if (shape[row][col] != 0) {
                    drawBlock(g, ox + col * cellSize, oy + row * cellSize, cellSize, type, 255);
                }
            }
        }
    }

    private void drawOverlay(Graphics2D g, long now) {
        if (state == State.RUNNING) {
            return;
        }
        Shape board = Theme.round(BOARD_X, BOARD_Y, BOARD_W, BOARD_H, 18);
        g.setColor(new Color(4, 7, 12, 176));
        g.fill(board);

        Color accent = switch (state) {
            case READY -> Theme.PURPLE;
            case PAUSED -> Theme.CYAN;
            case GAME_OVER -> newRecord ? Theme.GREEN : Theme.RED;
            default -> Theme.PURPLE;
        };
        double cardW = 350;
        double cardH = 238;
        double cardX = BOARD_X + (BOARD_W - cardW) / 2.0;
        double cardY = BOARD_Y + (BOARD_H - cardH) / 2.0;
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

        double cx = BOARD_X + BOARD_W / 2.0;
        switch (state) {
            case READY -> {
                title(g, "俄罗斯方块", cx, cardY + 66, Theme.PURPLE);
                g.setFont(Theme.regular(14));
                g.setColor(Theme.alpha(Theme.MUTED, 240));
                Theme.drawCentered(g, "堆叠方块，消除整行", cx, cardY + 96);
                g.setFont(Theme.bold(17));
                g.setColor(Theme.PURPLE);
                Theme.drawCentered(g, "按方向键 / 空格 开始", cx, cardY + 148);
                g.setFont(Theme.regular(11));
                g.setColor(Theme.alpha(Theme.DIM, 255));
                Theme.drawCentered(g, "P 暂停  ·  R 重开  ·  Esc 返回", cx, cardY + 204);
            }
            case PAUSED -> {
                title(g, "已暂停", cx, cardY + 72, Theme.CYAN);
                g.setFont(Theme.bold(17));
                g.setColor(Theme.CYAN);
                Theme.drawCentered(g, "按 P 继续游戏", cx, cardY + 142);
                g.setFont(Theme.regular(11));
                g.setColor(Theme.alpha(Theme.DIM, 255));
                Theme.drawCentered(g, "R 重开  ·  Esc 返回菜单", cx, cardY + 202);
            }
            case GAME_OVER -> {
                title(g, "游戏结束", cx, cardY + 60, accent);
                g.setFont(Theme.bold(36));
                g.setColor(Theme.TEXT);
                Theme.drawCentered(g, String.valueOf(score), cx, cardY + 108);
                g.setFont(Theme.regular(12));
                g.setColor(Theme.alpha(Theme.MUTED, 235));
                Theme.drawCentered(g,
                        (newRecord ? "新纪录！最高分 " : "最高分 ") + best,
                        cx, cardY + 136);
                g.setFont(Theme.bold(16));
                g.setColor(accent);
                Theme.drawCentered(g, "按 R 再来一局", cx, cardY + 186);
                g.setFont(Theme.regular(11));
                g.setColor(Theme.alpha(Theme.DIM, 255));
                Theme.drawCentered(g, "Enter 重开  ·  Esc 返回菜单", cx, cardY + 212);
            }
            default -> {
            }
        }
    }

    private void title(Graphics2D g, String text, double centerX, double baseline, Color color) {
        g.setFont(Theme.bold(30));
        g.setColor(Theme.alpha(Color.BLACK, 110));
        Theme.drawCentered(g, text, centerX + 1.5, baseline + 2.5);
        g.setColor(color);
        Theme.drawCentered(g, text, centerX, baseline);
    }

    private void drawFooter(Graphics2D g) {
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.MUTED, 190));
        Theme.drawCentered(g,
                "← → 移动   ↑ / X 旋转   Z 逆旋转   空格 硬降   C 暂存   P 暂停   R 重开   Esc 菜单",
                W / 2.0, 776);
    }
}
