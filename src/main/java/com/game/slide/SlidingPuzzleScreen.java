package com.game.slide;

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
import java.util.List;
import java.util.Random;

/**
 * Sliding number puzzle (3x3, 4x4, 5x5) with guaranteed-solvable shuffles,
 * mouse/keyboard controls, timer and per-size best scores.
 */
public final class SlidingPuzzleScreen extends ScaledScreen {

    private static final int W = 960;
    private static final int H = 800;
    private static final int BOARD = 620;
    private static final int BOARD_X = (W - BOARD) / 2;
    private static final int BOARD_Y = 132;
    private static final double PAD = 18;
    private static final double GAP = 10;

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

    private int size = 4;
    private int[][] tiles = new int[size][size];
    private int blankCol = size - 1;
    private int blankRow = size - 1;
    private int moves;
    private boolean running;
    private boolean solved;
    private long startNanos;
    private long endNanos;
    private long hiddenAt;
    private int score;
    private int best;
    private boolean newRecord;
    private int hoverCol = -1;
    private int hoverRow = -1;

    public SlidingPuzzleScreen(Runnable exitToMenu) {
        super(W, H);
        this.exitToMenu = exitToMenu;
        this.frameTimer = new Timer(33, event -> repaint());
        this.frameTimer.setCoalesce(true);
        installKeys();
        installMouse();
        resetPuzzle();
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
        bind(KeyEvent.VK_LEFT, "left", () -> arrow(-1, 0));
        bind(KeyEvent.VK_A, "a", () -> arrow(-1, 0));
        bind(KeyEvent.VK_RIGHT, "right", () -> arrow(1, 0));
        bind(KeyEvent.VK_D, "d", () -> arrow(1, 0));
        bind(KeyEvent.VK_UP, "up", () -> arrow(0, -1));
        bind(KeyEvent.VK_W, "w", () -> arrow(0, -1));
        bind(KeyEvent.VK_DOWN, "down", () -> arrow(0, 1));
        bind(KeyEvent.VK_S, "s", () -> arrow(0, 1));
        bind(KeyEvent.VK_R, "restart", this::resetPuzzle);
        bind(KeyEvent.VK_1, "size-3", () -> setSize(3));
        bind(KeyEvent.VK_2, "size-4", () -> setSize(4));
        bind(KeyEvent.VK_3, "size-5", () -> setSize(5));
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
                hoverCol = -1;
                hoverRow = -1;
                setCursor(Cursor.getDefaultCursor());
                repaint();
            }

            @Override
            public void mousePressed(MouseEvent event) {
                requestFocusInWindow();
                Point2D point = toDesign(event.getPoint());
                int tab = tabAt(point);
                if (tab > 0) {
                    setSize(tab);
                    return;
                }
                int[] cell = cellAt(point);
                if (cell != null) {
                    slide(cell[0], cell[1]);
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private int tabAt(Point2D point) {
        double y = point.getY();
        if (y < 92 || y > 118) {
            return 0;
        }
        int[] sizes = {3, 4, 5};
        for (int i = 0; i < sizes.length; i++) {
            double x = 48 + i * 88;
            if (point.getX() >= x && point.getX() <= x + 80) {
                return sizes[i];
            }
        }
        return 0;
    }

    private int[] cellAt(Point2D point) {
        double cell = cellSize();
        double total = cell * size + GAP * (size - 1);
        double originX = BOARD_X + (BOARD - total) / 2.0;
        double originY = BOARD_Y + (BOARD - total) / 2.0;
        double x = point.getX() - originX;
        double y = point.getY() - originY;
        if (x < 0 || y < 0) {
            return null;
        }
        int col = (int) (x / (cell + GAP));
        int row = (int) (y / (cell + GAP));
        if (col < 0 || row < 0 || col >= size || row >= size) {
            return null;
        }
        double localX = x - col * (cell + GAP);
        double localY = y - row * (cell + GAP);
        if (localX > cell || localY > cell) {
            return null;
        }
        return new int[]{col, row};
    }

    private void updateHover(MouseEvent event) {
        Point2D point = toDesign(event.getPoint());
        int[] cell = cellAt(point);
        int col = cell == null ? -1 : cell[0];
        int row = cell == null ? -1 : cell[1];
        if (col != hoverCol || row != hoverRow) {
            hoverCol = col;
            hoverRow = row;
            boolean clickable = col >= 0 && isAdjacent(col, row);
            setCursor(clickable || tabAt(point) > 0
                    ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                    : Cursor.getDefaultCursor());
            repaint();
        }
    }

    private void setSize(int newSize) {
        if (size == newSize) {
            return;
        }
        size = newSize;
        resetPuzzle();
        SoundFx.play("click");
    }

    private void resetPuzzle() {
        tiles = new int[size][size];
        int n = 1;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                tiles[y][x] = n++;
            }
        }
        tiles[size - 1][size - 1] = 0;
        blankCol = size - 1;
        blankRow = size - 1;
        shuffleTiles();
        moves = 0;
        running = false;
        solved = false;
        startNanos = 0;
        endNanos = 0;
        hiddenAt = 0;
        score = 0;
        newRecord = false;
        hoverCol = -1;
        hoverRow = -1;
        particles.clear();
        best = HighScores.best("slide_" + size);
        repaint();
    }

    private void shuffleTiles() {
        int shuffles = size * size * 90;
        int lastBlankCol = -1;
        int lastBlankRow = -1;
        for (int i = 0; i < shuffles; i++) {
            List<int[]> options = new ArrayList<>();
            int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            for (int[] dir : dirs) {
                int x = blankCol + dir[0];
                int y = blankRow + dir[1];
                if (x >= 0 && y >= 0 && x < size && y < size
                        && !(x == lastBlankCol && y == lastBlankRow)) {
                    options.add(new int[]{x, y});
                }
            }
            int[] pick = options.get(random.nextInt(options.size()));
            lastBlankCol = blankCol;
            lastBlankRow = blankRow;
            swapWithBlank(pick[0], pick[1]);
        }
        if (isSolved()) {
            int[] pick = blankCol == 0
                    ? new int[]{1, blankRow}
                    : new int[]{blankCol - 1, blankRow};
            swapWithBlank(pick[0], pick[1]);
        }
    }

    private void swapWithBlank(int col, int row) {
        tiles[blankRow][blankCol] = tiles[row][col];
        tiles[row][col] = 0;
        blankCol = col;
        blankRow = row;
    }

    private boolean isAdjacent(int col, int row) {
        return Math.abs(col - blankCol) + Math.abs(row - blankRow) == 1;
    }

    private void arrow(int dx, int dy) {
        if (solved) {
            return;
        }
        int col = blankCol - dx;
        int row = blankRow - dy;
        if (col >= 0 && row >= 0 && col < size && row < size) {
            slide(col, row);
        }
    }

    private void slide(int col, int row) {
        if (solved || !isAdjacent(col, row)) {
            return;
        }
        if (!running) {
            running = true;
            startNanos = System.nanoTime();
        }
        swapWithBlank(col, row);
        moves++;
        SoundFx.play("move");
        if (checkSolved()) {
            solved = true;
            running = false;
            endNanos = System.nanoTime();
            int seconds = elapsedSeconds();
            score = Math.max(100, size * size * 120 - moves * 4 - seconds * 3);
            int previousBest = best;
            best = Math.max(best, HighScores.submit("slide_" + size, score));
            newRecord = score > previousBest;
            SoundFx.play(newRecord ? "record" : "win");
            spawnConfetti();
        }
        repaint();
    }

    private boolean isSolved() {
        if (tiles[size - 1][size - 1] != 0) {
            return false;
        }
        int expected = 1;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (y == size - 1 && x == size - 1) {
                    continue;
                }
                if (tiles[y][x] != expected++) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean checkSolved() {
        return isSolved();
    }

    private double cellSize() {
        return (BOARD - PAD * 2 - GAP * (size - 1)) / size;
    }

    private double cellX(int col) {
        double cell = cellSize();
        double total = cell * size + GAP * (size - 1);
        return BOARD_X + (BOARD - total) / 2.0 + col * (cell + GAP);
    }

    private double cellY(int row) {
        double cell = cellSize();
        double total = cell * size + GAP * (size - 1);
        return BOARD_Y + (BOARD - total) / 2.0 + row * (cell + GAP);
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

    private void spawnConfetti() {
        for (int i = 0; i < 80; i++) {
            Particle particle = new Particle();
            particle.x = BOARD_X + random.nextDouble() * BOARD;
            particle.y = BOARD_Y + random.nextDouble() * 120;
            particle.vx = (random.nextDouble() - 0.5) * 150;
            particle.vy = 30 + random.nextDouble() * 110;
            particle.gravity = 150;
            particle.size = 3 + random.nextDouble() * 4;
            particle.maxLife = 1.0 + random.nextDouble() * 1.2;
            particle.life = particle.maxLife;
            Color[] colors = {Theme.CYAN, Theme.PURPLE, Theme.YELLOW, Theme.GREEN};
            particle.color = colors[random.nextInt(colors.length)];
            particles.add(particle);
        }
    }

    private void updateParticles() {
        double dt = 1.0 / 30.0;
        java.util.Iterator<Particle> iterator = particles.iterator();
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
            particle.vx *= 1 - 0.6 * dt;
        }
    }

    @Override
    protected void paintScreen(Graphics2D g, int width, int height, long now) {
        Theme.background(g, width, height);
        updateParticles();
        drawHeader(g);
        drawBoard(g, now);
        drawOverlay(g);
        drawFooter(g);
    }

    private void drawHeader(Graphics2D g) {
        g.setFont(Theme.bold(32));
        g.setColor(Theme.TEXT);
        g.drawString("数字华容道", 48, 52);
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.PURPLE, 215));
        g.drawString("SLIDE  ·  把数字按顺序排好", 50, 74);
        g.setColor(Theme.alpha(Theme.PURPLE, 170));
        g.fill(Theme.round(48, 84, 42, 3, 1.5));

        int[] sizes = {3, 4, 5};
        for (int i = 0; i < sizes.length; i++) {
            boolean active = sizes[i] == size;
            double x = 48 + i * 88;
            Shape tab = Theme.round(x, 92, 80, 26, 9);
            g.setColor(Theme.alpha(active ? Theme.PURPLE : Theme.PANEL, active ? 42 : 170));
            g.fill(tab);
            g.setColor(Theme.alpha(active ? Theme.PURPLE : Theme.TEXT, active ? 155 : 30));
            g.draw(tab);
            g.setFont(active ? Theme.bold(11) : Theme.regular(11));
            g.setColor(active ? Theme.PURPLE : Theme.alpha(Theme.MUTED, 220));
            Theme.drawCentered(g, sizes[i] + "×" + sizes[i], x + 40, 109);
        }

        pill(g, 540, 22, 112, 54, "步数", String.valueOf(moves), Theme.TEXT);
        pill(g, 664, 22, 112, 54, "用时", formatTime(elapsedSeconds()), Theme.PURPLE);
        pill(g, 788, 22, 124, 54, "最高分", String.valueOf(best), Theme.GREEN);
    }

    private void pill(Graphics2D g, double x, double y, double w, double h,
                      String label, String value, Color color) {
        Shape pill = Theme.round(x, y, w, h, 14);
        g.setColor(Theme.alpha(Theme.PANEL, 205));
        g.fill(pill);
        g.setColor(Theme.alpha(color, 52));
        g.setStroke(new BasicStroke(1f));
        g.draw(pill);
        g.setFont(Theme.regular(10));
        g.setColor(Theme.alpha(Theme.MUTED, 220));
        g.drawString(label, (float) (x + 12), (float) (y + 20));
        g.setFont(Theme.bold(18));
        g.setColor(color);
        g.drawString(value, (float) (x + 12), (float) (y + 42));
    }

    private void drawBoard(Graphics2D g, long now) {
        Shape shadow = Theme.round(BOARD_X, BOARD_Y + 10, BOARD, BOARD, 26);
        g.setColor(new Color(0, 0, 0, 90));
        g.fill(shadow);
        Shape board = Theme.round(BOARD_X, BOARD_Y, BOARD, BOARD, 26);
        g.setPaint(new GradientPaint(
                (float) BOARD_X, (float) BOARD_Y, new Color(30, 33, 47),
                (float) BOARD_X, (float) (BOARD_Y + BOARD), new Color(16, 19, 30)));
        g.fill(board);
        g.setColor(Theme.alpha(Theme.PURPLE, 55));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(board);

        double cell = cellSize();
        for (int row = 0; row < size; row++) {
            for (int col = 0; col < size; col++) {
                double x = cellX(col);
                double y = cellY(row);
                int value = tiles[row][col];
                if (value == 0) {
                    Shape blank = Theme.round(x + 1.5, y + 1.5, cell - 3, cell - 3, 13);
                    g.setColor(new Color(5, 9, 17, 200));
                    g.fill(blank);
                    g.setColor(new Color(255, 255, 255, 18));
                    g.setStroke(new BasicStroke(1.2f));
                    g.draw(blank);
                    g.setColor(new Color(255, 255, 255, 8));
                    g.fill(Theme.round(x + cell * 0.25, y + cell * 0.25,
                            cell * 0.5, cell * 0.5, 10));
                    continue;
                }

                boolean hover = col == hoverCol && row == hoverRow && isAdjacent(col, row);
                boolean correct = value == row * size + col + 1;
                double scale = hover ? 1.025 : 1.0;
                double w = cell * scale;
                double h = cell * scale;
                double left = x + (cell - w) / 2;
                double top = y + (cell - h) / 2;
                Color base = tileColor(value);
                if (hover) {
                    g.setPaint(new RadialGradientPaint(
                            new Point2D.Double(x + cell / 2, y + cell / 2),
                            (float) (cell * 0.75),
                            new float[]{0f, 1f},
                            new Color[]{Theme.alpha(Theme.PURPLE, 50), Theme.alpha(Theme.PURPLE, 0)}));
                    g.fill(Theme.circle(x + cell / 2, y + cell / 2, cell * 0.75));
                }
                Shape tile = Theme.round(left, top, w, h, 13);
                g.setPaint(new GradientPaint(
                        (float) left, (float) top, base.brighter(),
                        (float) left, (float) (top + h), base.darker()));
                g.fill(tile);
                g.setColor(new Color(255, 255, 255, 75));
                g.setStroke(new BasicStroke(1.4f));
                g.draw(tile);
                g.setColor(new Color(255, 255, 255, 40));
                g.fill(Theme.round(left + 10, top + 8, w - 20, 4, 2));

                float fontSize = value >= 100 ? (float) (cell * 0.28)
                        : value >= 10 ? (float) (cell * 0.34)
                        : (float) (cell * 0.4);
                g.setFont(Theme.bold(fontSize * (float) scale));
                g.setColor(Color.WHITE);
                Theme.drawCentered(g, String.valueOf(value),
                        left + w / 2.0, top + h / 2.0 + cell * 0.12);

                if (correct) {
                    g.setColor(Theme.alpha(Theme.GREEN, 180));
                    g.fill(Theme.circle(left + w - 13, top + 13, 3.5));
                }
            }
        }

        for (Particle particle : particles) {
            double ratio = Math.max(0, particle.life / particle.maxLife);
            g.setColor(Theme.alpha(particle.color, (int) (ratio * 215)));
            double size = particle.size * (0.55 + ratio * 0.45);
            g.fill(new Ellipse2D.Double(
                    particle.x - size / 2, particle.y - size / 2, size, size));
        }
    }

    private Color tileColor(int value) {
        double t = (value - 1) / (double) Math.max(1, size * size - 1);
        return Theme.mix(Theme.CYAN, Theme.PURPLE, Math.min(1, t * 1.4));
    }

    private void drawOverlay(Graphics2D g) {
        if (!solved) {
            return;
        }
        Shape board = Theme.round(BOARD_X, BOARD_Y, BOARD, BOARD, 26);
        g.setColor(new Color(4, 7, 12, 170));
        g.fill(board);
        double cardW = 440;
        double cardH = 250;
        double cardX = BOARD_X + (BOARD - cardW) / 2.0;
        double cardY = BOARD_Y + (BOARD - cardH) / 2.0;
        Shape card = Theme.round(cardX, cardY, cardW, cardH, 22);
        g.setColor(new Color(0, 0, 0, 110));
        g.fill(Theme.round(cardX, cardY + 10, cardW, cardH, 22));
        g.setPaint(new GradientPaint(
                (float) cardX, (float) cardY, new Color(20, 27, 41, 248),
                (float) cardX, (float) (cardY + cardH), new Color(11, 17, 27, 248)));
        g.fill(card);
        g.setColor(Theme.alpha(Theme.GREEN, 135));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(card);
        double cx = BOARD_X + BOARD / 2.0;

        g.setFont(Theme.bold(32));
        g.setColor(Theme.GREEN);
        Theme.drawCentered(g, "拼图完成！", cx, cardY + 62);
        g.setFont(Theme.regular(13));
        g.setColor(Theme.alpha(Theme.MUTED, 235));
        Theme.drawCentered(g, size + "×" + size + "  ·  " + moves + " 步  ·  用时 "
                + formatTime(elapsedSeconds()), cx, cardY + 92);
        g.setFont(Theme.bold(36));
        g.setColor(Theme.TEXT);
        Theme.drawCentered(g, String.valueOf(score), cx, cardY + 136);
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.MUTED, 235));
        Theme.drawCentered(g,
                (newRecord ? "新纪录！最高分 " : "最高分 ") + best,
                cx, cardY + 162);
        g.setFont(Theme.bold(16));
        g.setColor(Theme.GREEN);
        Theme.drawCentered(g, "按 R 再来一局", cx, cardY + 204);
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.DIM, 255));
        Theme.drawCentered(g, "1 / 2 / 3 切换尺寸  ·  Esc 返回菜单", cx, cardY + 230);
    }

    private void drawFooter(Graphics2D g) {
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.MUTED, 190));
        Theme.drawCentered(g,
                "点击空格相邻的方块   ·   方向键滑动   ·   1/2/3 尺寸   ·   R 新局   ·   Esc 菜单",
                W / 2.0, 778);
    }
}
