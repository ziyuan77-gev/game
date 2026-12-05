package com.game.mines;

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
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Minesweeper with three difficulties, a safe first click, flood fill, flags,
 * chording, a live clock and persistent best score.
 */
public final class MinesweeperScreen extends ScaledScreen {

    private static final int W = 960;
    private static final int H = 800;
    private static final int BOARD_Y = 132;
    private static final int MAX_BOARD = 612;
    private static final String SCORE_KEY = "minesweeper";

    private enum State { READY, RUNNING, WON, LOST }

    private enum Difficulty {
        EASY("初级", 9, 9, 10, 1000, 5),
        MEDIUM("中级", 12, 12, 22, 2500, 6),
        HARD("高级", 14, 14, 34, 5000, 8);

        final String label;
        final int cols;
        final int rows;
        final int mines;
        final int baseScore;
        final int secondsPenalty;

        Difficulty(String label, int cols, int rows, int mines, int baseScore, int secondsPenalty) {
            this.label = label;
            this.cols = cols;
            this.rows = rows;
            this.mines = mines;
            this.baseScore = baseScore;
            this.secondsPenalty = secondsPenalty;
        }
    }

    private static final class Cell {
        boolean mine;
        boolean revealed;
        boolean flagged;
        int adjacent;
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

    private final Runnable exitToMenu;
    private final List<Particle> particles = new ArrayList<>();
    private final Random random = new Random();
    private final Timer frameTimer;

    private Difficulty difficulty = Difficulty.MEDIUM;
    private Cell[][] cells;
    private State state = State.READY;
    private int cellSize;
    private int boardX;
    private int boardPx;
    private int hoverCol = -1;
    private int hoverRow = -1;
    private int flags;
    private int revealed;
    private int best;
    private int score;
    private boolean newRecord;
    private boolean flagMode;
    private long bestTimeMs;
    private long startNanos;
    private long endNanos;
    private long hiddenAt;

    public MinesweeperScreen(Runnable exitToMenu) {
        super(W, H);
        this.exitToMenu = exitToMenu;
        this.best = HighScores.best(SCORE_KEY);
        this.frameTimer = new Timer(33, event -> {
            updateParticles();
            repaint();
        });
        this.frameTimer.setCoalesce(true);
        installKeys();
        installMouse();
        reset(difficulty);
    }

    @Override
    public void activate() {
        if (hiddenAt > 0) {
            if (startNanos > 0 && endNanos == 0) {
                startNanos += System.nanoTime() - hiddenAt;
            }
            hiddenAt = 0;
        }
        frameTimer.start();
        SwingUtilities.invokeLater(this::requestFocusInWindow);
        repaint();
    }

    @Override
    public void deactivate() {
        frameTimer.stop();
        hiddenAt = System.nanoTime();
    }

    private void installKeys() {
        bind(KeyEvent.VK_R, "restart", () -> reset(difficulty));
        bind(KeyEvent.VK_F, "flag-mode", this::toggleFlagMode);
        bind(KeyEvent.VK_1, "easy", () -> reset(Difficulty.EASY));
        bind(KeyEvent.VK_2, "medium", () -> reset(Difficulty.MEDIUM));
        bind(KeyEvent.VK_3, "hard", () -> reset(Difficulty.HARD));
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
                Point2D point = toDesign(event.getPoint());
                if (handleDifficultyClick(point)) {
                    return;
                }
                if (!insideBoard(point)) {
                    return;
                }
                int col = (int) ((point.getX() - boardX) / cellSize);
                int row = (int) ((point.getY() - BOARD_Y) / cellSize);
                if (col < 0 || row < 0 || col >= difficulty.cols || row >= difficulty.rows) {
                    return;
                }
                if (SwingUtilities.isRightMouseButton(event)) {
                    if (flagMode) {
                        leftClick(col, row);
                    } else {
                        toggleFlag(col, row);
                    }
                } else if (SwingUtilities.isLeftMouseButton(event)) {
                    if (flagMode) {
                        toggleFlag(col, row);
                    } else {
                        leftClick(col, row);
                    }
                }
                repaint();
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private void updateHover(MouseEvent event) {
        Point2D point = toDesign(event.getPoint());
        int col = -1;
        int row = -1;
        if (insideBoard(point)) {
            int c = (int) ((point.getX() - boardX) / cellSize);
            int r = (int) ((point.getY() - BOARD_Y) / cellSize);
            if (c >= 0 && r >= 0 && c < difficulty.cols && r < difficulty.rows) {
                col = c;
                row = r;
            }
        }
        if (col != hoverCol || row != hoverRow) {
            hoverCol = col;
            hoverRow = row;
            boolean interactive = col >= 0 || tabAt(point) != null;
            setCursor(interactive
                    ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                    : Cursor.getDefaultCursor());
            repaint();
        }
    }

    private boolean insideBoard(Point2D point) {
        return point.getX() >= boardX && point.getY() >= BOARD_Y
                && point.getX() < boardX + boardPx
                && point.getY() < BOARD_Y + boardPx;
    }

    private void reset(Difficulty next) {
        difficulty = next;
        cellSize = Math.min(68, MAX_BOARD / Math.max(next.cols, next.rows));
        boardPx = cellSize * next.cols;
        boardX = (W - boardPx) / 2;
        cells = new Cell[next.rows][next.cols];
        for (int y = 0; y < next.rows; y++) {
            for (int x = 0; x < next.cols; x++) {
                cells[y][x] = new Cell();
            }
        }
        particles.clear();
        state = State.READY;
        flags = 0;
        revealed = 0;
        score = 0;
        newRecord = false;
        bestTimeMs = HighScores.bestTime(timeKey());
        startNanos = 0;
        endNanos = 0;
        hiddenAt = 0;
        hoverCol = -1;
        hoverRow = -1;
        repaint();
    }

    private Difficulty tabAt(Point2D point) {
        double y = point.getY();
        if (y < 92 || y > 118) {
            return null;
        }
        double x = point.getX();
        Difficulty[] values = Difficulty.values();
        for (int i = 0; i < values.length; i++) {
            double left = 48 + i * 88;
            if (x >= left && x <= left + 80) {
                return values[i];
            }
        }
        return null;
    }

    private boolean handleDifficultyClick(Point2D point) {
        Difficulty tab = tabAt(point);
        if (tab != null) {
            reset(tab);
            SoundFx.play("click");
            return true;
        }
        return false;
    }

    private void leftClick(int col, int row) {
        if (state == State.WON || state == State.LOST) {
            return;
        }
        Cell cell = cells[row][col];
        if (cell.flagged) {
            return;
        }
        if (cell.revealed) {
            chord(col, row);
            return;
        }
        if (state == State.READY) {
            placeMines(col, row);
            state = State.RUNNING;
            startNanos = System.nanoTime();
            SoundFx.play("start");
        }
        reveal(col, row);
        afterAction();
    }

    private void reveal(int col, int row) {
        Cell cell = cells[row][col];
        if (cell.revealed || cell.flagged) {
            return;
        }
        if (cell.mine) {
            cell.revealed = true;
            lose(col, row);
            return;
        }
        ArrayDequeStack stack = new ArrayDequeStack();
        stack.push(col, row);
        while (!stack.isEmpty()) {
            int[] current = stack.pop();
            int cx = current[0];
            int cy = current[1];
            Cell currentCell = cells[cy][cx];
            if (currentCell.revealed || currentCell.flagged || currentCell.mine) {
                continue;
            }
            currentCell.revealed = true;
            revealed++;
            if (currentCell.adjacent == 0) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        if (dx == 0 && dy == 0) {
                            continue;
                        }
                        int nx = cx + dx;
                        int ny = cy + dy;
                        if (nx >= 0 && ny >= 0 && nx < difficulty.cols && ny < difficulty.rows
                                && !cells[ny][nx].revealed
                                && !cells[ny][nx].flagged
                                && !cells[ny][nx].mine) {
                            stack.push(nx, ny);
                        }
                    }
                }
            }
        }
    }

    // Tiny primitive stack to avoid allocating Point objects during flood fill.
    private static final class ArrayDequeStack {
        private int[] data = new int[64];
        private int size;

        void push(int x, int y) {
            if (size * 2 + 2 > data.length) {
                int[] next = new int[data.length * 2];
                System.arraycopy(data, 0, next, 0, data.length);
                data = next;
            }
            data[size++] = x;
            data[size++] = y;
        }

        boolean isEmpty() {
            return size == 0;
        }

        int[] pop() {
            int y = data[--size];
            int x = data[--size];
            return new int[]{x, y};
        }
    }

    private void chord(int col, int row) {
        Cell cell = cells[row][col];
        if (!cell.revealed || cell.adjacent == 0) {
            return;
        }
        int flagsAround = 0;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                int nx = col + dx;
                int ny = row + dy;
                if (nx >= 0 && ny >= 0 && nx < difficulty.cols && ny < difficulty.rows
                        && cells[ny][nx].flagged) {
                    flagsAround++;
                }
            }
        }
        if (flagsAround != cell.adjacent) {
            return;
        }
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                int nx = col + dx;
                int ny = row + dy;
                if (nx >= 0 && ny >= 0 && nx < difficulty.cols && ny < difficulty.rows
                        && !cells[ny][nx].flagged && !cells[ny][nx].revealed) {
                    reveal(nx, ny);
                    if (state == State.LOST) {
                        return;
                    }
                }
            }
        }
    }

    private void toggleFlagMode() {
        if (state == State.WON || state == State.LOST) {
            return;
        }
        flagMode = !flagMode;
        SoundFx.play("click");
        repaint();
    }

    private String timeKey() {
        return "mines_time_" + difficulty.name().toLowerCase(java.util.Locale.ROOT);
    }

    private void toggleFlag(int col, int row) {
        if (state == State.WON || state == State.LOST) {
            return;
        }
        Cell cell = cells[row][col];
        if (cell.revealed) {
            return;
        }
        cell.flagged = !cell.flagged;
        flags += cell.flagged ? 1 : -1;
        SoundFx.play("flag");
    }

    private void placeMines(int safeCol, int safeRow) {
        List<Integer> candidates = new ArrayList<>();
        for (int y = 0; y < difficulty.rows; y++) {
            for (int x = 0; x < difficulty.cols; x++) {
                if (Math.abs(x - safeCol) <= 1 && Math.abs(y - safeRow) <= 1) {
                    continue;
                }
                candidates.add(y * difficulty.cols + x);
            }
        }
        if (candidates.size() < difficulty.mines) {
            candidates.clear();
            for (int y = 0; y < difficulty.rows; y++) {
                for (int x = 0; x < difficulty.cols; x++) {
                    if (x != safeCol || y != safeRow) {
                        candidates.add(y * difficulty.cols + x);
                    }
                }
            }
        }
        Collections.shuffle(candidates, random);
        for (int i = 0; i < difficulty.mines; i++) {
            int index = candidates.get(i);
            cells[index / difficulty.cols][index % difficulty.cols].mine = true;
        }
        for (int y = 0; y < difficulty.rows; y++) {
            for (int x = 0; x < difficulty.cols; x++) {
                int count = 0;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        if (dx == 0 && dy == 0) {
                            continue;
                        }
                        int nx = x + dx;
                        int ny = y + dy;
                        if (nx >= 0 && ny >= 0 && nx < difficulty.cols && ny < difficulty.rows
                                && cells[ny][nx].mine) {
                            count++;
                        }
                    }
                }
                cells[y][x].adjacent = count;
            }
        }
    }

    private void afterAction() {
        if (state == State.LOST) {
            return;
        }
        if (revealed == difficulty.cols * difficulty.rows - difficulty.mines) {
            win();
        }
    }

    private void win() {
        state = State.WON;
        endNanos = System.nanoTime();
        flags = difficulty.mines;
        for (int y = 0; y < difficulty.rows; y++) {
            for (int x = 0; x < difficulty.cols; x++) {
                if (cells[y][x].mine) {
                    cells[y][x].flagged = true;
                }
            }
        }
        int seconds = elapsedSeconds();
        long millis = Math.max(1, (endNanos - startNanos) / 1_000_000L);
        bestTimeMs = HighScores.submitTime(timeKey(), millis);
        score = Math.max(100,
                difficulty.baseScore - seconds * difficulty.secondsPenalty);
        int previousBest = best;
        best = Math.max(best, HighScores.submit(SCORE_KEY, score));
        newRecord = score > previousBest;
        SoundFx.play(newRecord ? "record" : "win");
        spawnConfetti();
    }

    private void lose(int hitCol, int hitRow) {
        state = State.LOST;
        endNanos = System.nanoTime();
        for (int y = 0; y < difficulty.rows; y++) {
            for (int x = 0; x < difficulty.cols; x++) {
                if (cells[y][x].mine) {
                    cells[y][x].revealed = true;
                }
            }
        }
        SoundFx.play("bomb");
        spawnExplosion(hitCol, hitRow);
    }

    private void spawnExplosion(int col, int row) {
        double cx = boardX + col * cellSize + cellSize / 2.0;
        double cy = BOARD_Y + row * cellSize + cellSize / 2.0;
        for (int i = 0; i < 30; i++) {
            Particle particle = new Particle();
            double angle = random.nextDouble() * Math.PI * 2;
            double speed = 40 + random.nextDouble() * 240;
            particle.x = cx;
            particle.y = cy;
            particle.vx = Math.cos(angle) * speed;
            particle.vy = Math.sin(angle) * speed;
            particle.gravity = 240;
            particle.size = 2 + random.nextDouble() * 5;
            particle.maxLife = 0.4 + random.nextDouble() * 0.6;
            particle.life = particle.maxLife;
            particle.color = random.nextBoolean() ? Theme.RED : Theme.ORANGE;
            particles.add(particle);
        }
    }

    private void spawnConfetti() {
        for (int i = 0; i < 70; i++) {
            Particle particle = new Particle();
            particle.x = boardX + random.nextDouble() * boardPx;
            particle.y = BOARD_Y + random.nextDouble() * 80;
            particle.vx = (random.nextDouble() - 0.5) * 140;
            particle.vy = 20 + random.nextDouble() * 110;
            particle.gravity = 150;
            particle.size = 3 + random.nextDouble() * 4;
            particle.maxLife = 1.0 + random.nextDouble() * 1.0;
            particle.life = particle.maxLife;
            Color[] colors = {Theme.CYAN, Theme.GREEN, Theme.YELLOW, Theme.PINK, Theme.PURPLE};
            particle.color = colors[random.nextInt(colors.length)];
            particles.add(particle);
        }
    }

    private void updateParticles() {
        Iterator<Particle> iterator = particles.iterator();
        while (iterator.hasNext()) {
            Particle particle = iterator.next();
            particle.life -= 1.0 / 30.0;
            if (particle.life <= 0) {
                iterator.remove();
                continue;
            }
            particle.x += particle.vx / 30.0;
            particle.y += particle.vy / 30.0;
            particle.vy += particle.gravity / 30.0;
        }
    }

    private int elapsedSeconds() {
        if (startNanos == 0) {
            return 0;
        }
        long end = endNanos == 0 ? System.nanoTime() : endNanos;
        return (int) Math.max(0, (end - startNanos) / 1_000_000_000L);
    }

    private String formatTime(int seconds) {
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }

    @Override
    protected void paintScreen(Graphics2D g, int width, int height, long now) {
        Theme.background(g, width, height);
        drawHeader(g);
        drawBoard(g, now);
        drawOverlay(g);
        drawFooter(g);
    }

    private void drawHeader(Graphics2D g) {
        g.setFont(Theme.bold(32));
        g.setColor(Theme.TEXT);
        g.drawString("扫雷", 48, 52);

        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.CYAN, 220));
        g.drawString("MINESWEEPER  ·  " + difficulty.label
                        + " " + difficulty.cols + "×" + difficulty.rows
                        + "  ·  " + difficulty.mines + " 雷",
                50, 74);

        g.setColor(Theme.alpha(Theme.CYAN, 170));
        g.fill(Theme.round(48, 84, 42, 3, 1.5));

        Difficulty[] values = Difficulty.values();
        for (int i = 0; i < values.length; i++) {
            Difficulty value = values[i];
            double x = 48 + i * 88;
            Shape tab = Theme.round(x, 92, 80, 26, 9);
            boolean active = value == difficulty;
            g.setColor(Theme.alpha(active ? Theme.CYAN : Theme.PANEL, active ? 40 : 170));
            g.fill(tab);
            g.setColor(Theme.alpha(active ? Theme.CYAN : Theme.TEXT, active ? 150 : 30));
            g.setStroke(new BasicStroke(1f));
            g.draw(tab);
            g.setFont(active ? Theme.bold(11) : Theme.regular(11));
            g.setColor(active ? Theme.CYAN : Theme.alpha(Theme.MUTED, 220));
            Theme.drawCentered(g, value.label, x + 40, 109);
        }

        g.setFont(Theme.regular(10));
        g.setColor(flagMode ? Theme.YELLOW : Theme.alpha(Theme.MUTED, 210));
        g.drawString("最佳 " + (bestTimeMs > 0
                        ? formatTime((int) (bestTimeMs / 1000)) : "--:--")
                        + "   ·   F 插旗模式：" + (flagMode ? "开" : "关"),
                330, 109);

        hudPill(g, 528, 22, 118, 54, "剩余雷", String.valueOf(difficulty.mines - flags), Theme.CYAN);
        hudPill(g, 656, 22, 118, 54, "用时", formatTime(elapsedSeconds()), Theme.TEXT);
        hudPill(g, 784, 22, 118, 54, "最高分", String.valueOf(best), Theme.YELLOW);
    }

    private void hudPill(Graphics2D g, double x, double y, double w, double h,
                         String label, String value, Color color) {
        Shape pill = Theme.round(x, y, w, h, 14);
        g.setColor(Theme.alpha(Theme.PANEL, 205));
        g.fill(pill);
        g.setColor(Theme.alpha(color, 55));
        g.setStroke(new BasicStroke(1.1f));
        g.draw(pill);
        g.setFont(Theme.regular(10));
        g.setColor(Theme.alpha(Theme.MUTED, 220));
        g.drawString(label, (float) (x + 13), (float) (y + 20));
        g.setFont(Theme.bold(19));
        g.setColor(color);
        g.drawString(value, (float) (x + 13), (float) (y + 43));
    }

    private void drawBoard(Graphics2D g, long now) {
        double panelX = boardX - 9;
        double panelY = BOARD_Y - 9;
        double panelSize = boardPx + 18;
        g.setColor(new Color(0, 0, 0, 95));
        g.fill(Theme.round(panelX, panelY + 8, panelSize, panelSize, 24));
        g.setColor(new Color(20, 27, 41));
        g.fill(Theme.round(panelX, panelY, panelSize, panelSize, 24));

        Shape inner = Theme.round(boardX, BOARD_Y, boardPx, boardPx, 16);
        Graphics2D board = (Graphics2D) g.create();
        try {
            board.clip(inner);
            board.setPaint(new GradientPaint(
                    (float) boardX, (float) BOARD_Y, new Color(13, 19, 31),
                    (float) boardX, (float) (BOARD_Y + boardPx), new Color(8, 12, 20)));
            board.fill(inner);

            for (int row = 0; row < difficulty.rows; row++) {
                for (int col = 0; col < difficulty.cols; col++) {
                    drawCell(board, col, row, now);
                }
            }

            for (Particle particle : particles) {
                double ratio = Math.max(0, particle.life / particle.maxLife);
                board.setColor(Theme.alpha(particle.color, (int) (ratio * 215)));
                double size = particle.size * (0.55 + ratio * 0.45);
                board.fill(new Ellipse2D.Double(
                        particle.x - size / 2, particle.y - size / 2, size, size));
            }
        } finally {
            board.dispose();
        }

        g.setColor(Theme.alpha(Theme.CYAN, 60));
        g.setStroke(new BasicStroke(1.3f));
        g.draw(inner);
    }

    private void drawCell(Graphics2D g, int col, int row, long now) {
        Cell cell = cells[row][col];
        double x = boardX + col * cellSize;
        double y = BOARD_Y + row * cellSize;
        boolean hover = col == hoverCol && row == hoverRow;
        Shape shape = Theme.round(x + 1.5, y + 1.5, cellSize - 3, cellSize - 3, 5);

        if (!cell.revealed) {
            Color accent = state == State.LOST && cell.mine
                    ? Theme.RED
                    : hover ? Theme.CYAN : Theme.CYAN;
            g.setPaint(new GradientPaint(
                    (float) x, (float) y,
                    hover ? new Color(45, 62, 84) : new Color(32, 42, 58),
                    (float) x, (float) (y + cellSize),
                    hover ? new Color(27, 39, 55) : new Color(22, 30, 44)));
            g.fill(shape);
            g.setColor(Theme.alpha(accent, hover ? 120 : 35));
            g.setStroke(new BasicStroke(1.1f));
            g.draw(shape);
            g.setColor(new Color(255, 255, 255, 30));
            g.fill(Theme.round(x + 5, y + 5, cellSize - 10, 3, 1.5));

            if (cell.flagged) {
                drawFlag(g, x + cellSize / 2, y + cellSize / 2, cellSize);
                if (state == State.LOST && !cell.mine) {
                    drawWrongFlag(g, x + cellSize / 2, y + cellSize / 2, cellSize);
                }
            }
        } else {
            g.setColor(new Color(10, 15, 24, 235));
            g.fill(shape);
            g.setColor(new Color(255, 255, 255, 16));
            g.setStroke(new BasicStroke(1f));
            g.draw(shape);

            if (cell.mine) {
                if (state == State.LOST && cell.flagged) {
                    drawFlag(g, x + cellSize / 2, y + cellSize / 2, cellSize);
                } else {
                    drawMine(g, x + cellSize / 2, y + cellSize / 2, cellSize,
                            state == State.LOST);
                }
            } else if (state == State.LOST && cell.flagged) {
                drawWrongFlag(g, x + cellSize / 2, y + cellSize / 2, cellSize);
            } else if (cell.adjacent > 0) {
                g.setFont(Theme.bold((float) (cellSize * 0.48)));
                g.setColor(numberColor(cell.adjacent));
                Theme.drawCentered(g, String.valueOf(cell.adjacent),
                        x + cellSize / 2.0, y + cellSize / 2.0 + cellSize * 0.17);
            }
        }
    }

    private Color numberColor(int number) {
        return switch (number) {
            case 1 -> new Color(96, 165, 250);
            case 2 -> new Color(74, 222, 128);
            case 3 -> new Color(248, 113, 113);
            case 4 -> new Color(192, 132, 252);
            case 5 -> new Color(251, 146, 60);
            case 6 -> new Color(45, 212, 191);
            case 7 -> new Color(226, 232, 240);
            default -> new Color(148, 163, 184);
        };
    }

    private void drawFlag(Graphics2D g, double cx, double cy, int size) {
        double poleX = cx + size * 0.04;
        double top = cy - size * 0.24;
        double bottom = cy + size * 0.23;
        g.setColor(new Color(203, 213, 225));
        g.setStroke(new BasicStroke(Math.max(1.6f, size * 0.045f),
                BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawLine((int) poleX, (int) top, (int) poleX, (int) bottom);
        g.setColor(new Color(15, 23, 42));
        g.fill(Theme.round(poleX - size * 0.1, bottom - 1, size * 0.22, size * 0.07, 2));

        Path2D.Double flag = new Path2D.Double();
        flag.moveTo(poleX, top);
        flag.lineTo(poleX - size * 0.3, top + size * 0.13);
        flag.lineTo(poleX, top + size * 0.26);
        flag.closePath();
        g.setColor(Theme.RED);
        g.fill(flag);
        g.setColor(Theme.alpha(Theme.RED, 100));
        g.setStroke(new BasicStroke(1f));
        g.draw(flag);
    }

    private void drawMine(Graphics2D g, double cx, double cy, int size, boolean bright) {
        double radius = size * 0.2;
        g.setColor(bright ? Theme.RED : new Color(71, 85, 105));
        g.setStroke(new BasicStroke(Math.max(1.8f, size * 0.04f),
                BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (int i = 0; i < 8; i++) {
            double angle = Math.PI * i / 4;
            g.drawLine(
                    (int) (cx + Math.cos(angle) * radius * 0.8),
                    (int) (cy + Math.sin(angle) * radius * 0.8),
                    (int) (cx + Math.cos(angle) * radius * 1.7),
                    (int) (cy + Math.sin(angle) * radius * 1.7));
        }
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(cx - radius * 0.3, cy - radius * 0.3),
                (float) (radius * 1.4),
                new float[]{0f, 1f},
                new Color[]{new Color(148, 163, 184), new Color(15, 23, 42)}));
        g.fill(Theme.circle(cx, cy, radius));
        g.setColor(new Color(255, 255, 255, 170));
        g.fill(Theme.circle(cx - radius * 0.35, cy - radius * 0.35, radius * 0.2));
    }

    private void drawWrongFlag(Graphics2D g, double cx, double cy, int size) {
        g.setColor(Theme.RED);
        g.setStroke(new BasicStroke(Math.max(2.2f, size * 0.06f),
                BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        double r = size * 0.25;
        g.drawLine((int) (cx - r), (int) (cy - r), (int) (cx + r), (int) (cy + r));
        g.drawLine((int) (cx + r), (int) (cy - r), (int) (cx - r), (int) (cy + r));
    }

    private void drawOverlay(Graphics2D g) {
        if (state != State.WON && state != State.LOST) {
            return;
        }
        Shape board = Theme.round(boardX, BOARD_Y, boardPx, boardPx, 16);
        g.setColor(new Color(4, 7, 12, 178));
        g.fill(board);
        Color accent = state == State.WON ? Theme.GREEN : Theme.RED;

        double cardW = 420;
        double cardH = 250;
        double cardX = boardX + (boardPx - cardW) / 2.0;
        double cardY = BOARD_Y + (boardPx - cardH) / 2.0;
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

        double cx = boardX + boardPx / 2.0;
        if (state == State.WON) {
            g.setFont(Theme.bold(32));
            g.setColor(Theme.GREEN);
            Theme.drawCentered(g, "扫雷成功！", cx, cardY + 64);
            g.setFont(Theme.regular(13));
            g.setColor(Theme.alpha(Theme.MUTED, 235));
            Theme.drawCentered(g, difficulty.label + "  ·  用时 " + formatTime(elapsedSeconds())
                            + "  ·  最佳 " + formatTime((int) (bestTimeMs / 1000)),
                    cx, cardY + 94);
            g.setFont(Theme.bold(34));
            g.setColor(Theme.TEXT);
            Theme.drawCentered(g, String.valueOf(score), cx, cardY + 138);
            g.setFont(Theme.regular(12));
            g.setColor(Theme.alpha(Theme.MUTED, 235));
            Theme.drawCentered(g,
                    (newRecord ? "新纪录！最高分 " : "最高分 ") + best,
                    cx, cardY + 164);
            if (newRecord) {
                g.setFont(Theme.bold(11));
                String label = "NEW RECORD";
                FontMetrics metrics = g.getFontMetrics();
                double badgeW = metrics.stringWidth(label) + 26;
                Shape badge = Theme.round(cx - badgeW / 2, cardY + 174, badgeW, 22, 11);
                g.setColor(Theme.alpha(Theme.YELLOW, 30));
                g.fill(badge);
                g.setColor(Theme.alpha(Theme.YELLOW, 130));
                g.draw(badge);
                g.setColor(Theme.YELLOW);
                Theme.drawCentered(g, label, cx, cardY + 189);
            }
            g.setFont(Theme.bold(15));
            g.setColor(Theme.GREEN);
            Theme.drawCentered(g, "按 R 再来一局", cx, cardY + 220);
            g.setFont(Theme.regular(11));
            g.setColor(Theme.alpha(Theme.DIM, 255));
            Theme.drawCentered(g, "1 / 2 / 3 切换难度  ·  Esc 返回菜单", cx, cardY + 238);
        } else {
            g.setFont(Theme.bold(32));
            g.setColor(Theme.RED);
            Theme.drawCentered(g, "踩雷了！", cx, cardY + 66);
            g.setFont(Theme.regular(13));
            g.setColor(Theme.alpha(Theme.MUTED, 235));
            Theme.drawCentered(g, "用时 " + formatTime(elapsedSeconds())
                    + "  ·  " + revealed + " / "
                    + (difficulty.cols * difficulty.rows - difficulty.mines) + " 格已排除",
                    cx, cardY + 98);
            g.setFont(Theme.bold(16));
            g.setColor(Theme.RED);
            Theme.drawCentered(g, "按 R 再来一局", cx, cardY + 160);
            g.setFont(Theme.regular(11));
            g.setColor(Theme.alpha(Theme.DIM, 255));
            Theme.drawCentered(g, "1 / 2 / 3 切换难度  ·  Esc 返回菜单", cx, cardY + 208);
        }
    }

    private void drawFooter(Graphics2D g) {
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.MUTED, 190));
        Theme.drawCentered(g,
                "左键 翻开   ·   右键 插旗   ·   F 插旗模式   ·   数字上再次左键 快速展开   ·   1/2/3 难度   ·   R 重开   ·   Esc 菜单",
                W / 2.0, 778);
    }
}
