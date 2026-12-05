package com.game.lights;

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
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Lights Out with three board sizes, guaranteed-solvable puzzles, undo, a
 * row-chase hint solver, particles and per-size high scores.
 */
public final class LightsOutScreen extends ScaledScreen {

    private static final int W = 960;
    private static final int H = 800;
    private static final int BOARD = 620;
    private static final int BOARD_X = (W - BOARD) / 2;
    private static final int BOARD_Y = 132;
    private static final double PAD = 18;
    private static final double GAP = 10;

    private static final class Snapshot {
        final boolean[][] lights;
        final int moves;

        Snapshot(boolean[][] lights, int moves) {
            this.lights = lights;
            this.moves = moves;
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

    private final Runnable exitToMenu;
    private final List<Particle> particles = new ArrayList<>();
    private final ArrayDeque<Snapshot> undo = new ArrayDeque<>();
    private final Random random = new Random();
    private final Timer frameTimer;

    private int size = 5;
    private boolean[][] lights = new boolean[size][size];
    private int hoverCol = -1;
    private int hoverRow = -1;
    private int hintCol = -1;
    private int hintRow = -1;
    private long hintUntil;
    private int moves;
    private boolean running;
    private boolean won;
    private long startNanos;
    private long endNanos;
    private long hiddenAt;
    private int score;
    private int best;
    private boolean newRecord;
    private int hintCount;

    public LightsOutScreen(Runnable exitToMenu) {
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
        bind(KeyEvent.VK_R, "restart", this::resetPuzzle);
        bind(KeyEvent.VK_U, "undo", this::undo);
        bind(KeyEvent.VK_H, "hint", this::showHint);
        bind(KeyEvent.VK_1, "easy", () -> setSize(4));
        bind(KeyEvent.VK_2, "medium", () -> setSize(5));
        bind(KeyEvent.VK_3, "hard", () -> setSize(6));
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
                if (cell != null && !won) {
                    press(cell[0], cell[1]);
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
        int[] sizes = {4, 5, 6};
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
            boolean clickable = col >= 0 || tabAt(point) > 0;
            setCursor(clickable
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
        lights = new boolean[size][size];
        int presses = size * size * 3 + 12;
        for (int i = 0; i < presses; i++) {
            toggle(lights, random.nextInt(size), random.nextInt(size));
        }
        if (isSolved(lights)) {
            toggle(lights, 0, 0);
        }
        undo.clear();
        particles.clear();
        moves = 0;
        running = false;
        won = false;
        startNanos = 0;
        endNanos = 0;
        hiddenAt = 0;
        hintCol = -1;
        hintRow = -1;
        hintUntil = 0;
        hintCount = 0;
        score = 0;
        newRecord = false;
        best = HighScores.best("lights_" + size);
        hoverCol = -1;
        hoverRow = -1;
        repaint();
    }

    private void undo() {
        if (won || undo.isEmpty()) {
            return;
        }
        Snapshot snapshot = undo.removeLast();
        lights = copy(snapshot.lights);
        moves = snapshot.moves;
        hintCol = -1;
        hintRow = -1;
        hintUntil = 0;
        SoundFx.play("flip");
        repaint();
    }

    private void press(int col, int row) {
        if (won) {
            return;
        }
        if (!running) {
            running = true;
            startNanos = System.nanoTime();
        }
        undo.addLast(new Snapshot(copy(lights), moves));
        if (undo.size() > 80) {
            undo.removeFirst();
        }
        toggle(lights, col, row);
        moves++;
        hintCol = -1;
        hintRow = -1;
        hintUntil = 0;
        spawnParticles(col, row);
        SoundFx.play("click");
        if (isSolved(lights)) {
            won = true;
            running = false;
            endNanos = System.nanoTime();
            int seconds = elapsedSeconds();
            score = Math.max(50,
                    size * size * 34 - moves * 8 - seconds * 2 - hintCount * 40);
            int previousBest = best;
            best = Math.max(best, HighScores.submit("lights_" + size, score));
            newRecord = score > previousBest;
            SoundFx.play(newRecord ? "record" : "win");
            spawnConfetti();
        }
        repaint();
    }

    private void toggle(boolean[][] board, int col, int row) {
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (Math.abs(dx) + Math.abs(dy) > 1) {
                    continue;
                }
                int x = col + dx;
                int y = row + dy;
                if (x >= 0 && y >= 0 && x < board.length && y < board.length) {
                    board[y][x] = !board[y][x];
                }
            }
        }
    }

    private boolean isSolved(boolean[][] board) {
        for (boolean[] row : board) {
            for (boolean value : row) {
                if (value) {
                    return false;
                }
            }
        }
        return true;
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

    private void showHint() {
        if (won) {
            return;
        }
        List<int[]> solution = solve(copy(lights));
        if (solution == null || solution.isEmpty()) {
            return;
        }
        int[] first = solution.get(0);
        hintCol = first[0];
        hintRow = first[1];
        hintUntil = System.nanoTime() + 2_500_000_000L;
        hintCount++;
        SoundFx.play("flag");
        repaint();
    }

    private List<int[]> solve(boolean[][] start) {
        int n = start.length;
        for (int mask = 0; mask < (1 << n); mask++) {
            boolean[][] board = copy(start);
            List<int[]> presses = new ArrayList<>();
            for (int c = 0; c < n; c++) {
                if ((mask & (1 << c)) != 0) {
                    toggle(board, c, 0);
                    presses.add(new int[]{c, 0});
                }
            }
            for (int r = 1; r < n; r++) {
                for (int c = 0; c < n; c++) {
                    if (board[r - 1][c]) {
                        toggle(board, c, r);
                        presses.add(new int[]{c, r});
                    }
                }
            }
            boolean solved = true;
            for (int c = 0; c < n; c++) {
                if (board[n - 1][c]) {
                    solved = false;
                    break;
                }
            }
            if (solved) {
                return presses;
            }
        }
        return null;
    }

    private boolean[][] copy(boolean[][] source) {
        boolean[][] result = new boolean[source.length][];
        for (int i = 0; i < source.length; i++) {
            result[i] = source[i].clone();
        }
        return result;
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

    private void spawnParticles(int col, int row) {
        double cell = cellSize();
        double cx = cellX(col) + cell / 2;
        double cy = cellY(row) + cell / 2;
        Color color = lights[row][col] ? Theme.YELLOW : Theme.CYAN;
        for (int i = 0; i < 9; i++) {
            Particle particle = new Particle();
            double angle = random.nextDouble() * Math.PI * 2;
            double speed = 20 + random.nextDouble() * 100;
            particle.x = cx;
            particle.y = cy;
            particle.vx = Math.cos(angle) * speed;
            particle.vy = Math.sin(angle) * speed;
            particle.gravity = 100;
            particle.size = 2 + random.nextDouble() * 3;
            particle.maxLife = 0.25 + random.nextDouble() * 0.3;
            particle.life = particle.maxLife;
            particle.color = random.nextBoolean() ? color : Theme.mix(color, Color.WHITE, 0.5);
            particles.add(particle);
        }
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
            Color[] colors = {Theme.YELLOW, Theme.CYAN, Theme.GREEN, Theme.PINK};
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
        if (hintUntil > 0 && now > hintUntil) {
            hintCol = -1;
            hintRow = -1;
            hintUntil = 0;
        }
        drawHeader(g);
        drawBoard(g, now);
        drawOverlay(g);
        drawFooter(g);
    }

    private void drawHeader(Graphics2D g) {
        g.setFont(Theme.bold(32));
        g.setColor(Theme.TEXT);
        g.drawString("点灯游戏", 48, 52);
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.YELLOW, 215));
        g.drawString("LIGHTS OUT  ·  点击灯格翻转十字，让所有灯熄灭", 50, 74);
        g.setColor(Theme.alpha(Theme.YELLOW, 170));
        g.fill(Theme.round(48, 84, 42, 3, 1.5));

        int[] sizes = {4, 5, 6};
        for (int i = 0; i < sizes.length; i++) {
            boolean active = sizes[i] == size;
            double x = 48 + i * 88;
            Shape tab = Theme.round(x, 92, 80, 26, 9);
            g.setColor(Theme.alpha(active ? Theme.YELLOW : Theme.PANEL, active ? 38 : 170));
            g.fill(tab);
            g.setColor(Theme.alpha(active ? Theme.YELLOW : Theme.TEXT, active ? 150 : 30));
            g.draw(tab);
            g.setFont(active ? Theme.bold(11) : Theme.regular(11));
            g.setColor(active ? Theme.YELLOW : Theme.alpha(Theme.MUTED, 220));
            Theme.drawCentered(g, sizes[i] + "×" + sizes[i], x + 40, 109);
        }

        pill(g, 540, 22, 112, 54, "步数", String.valueOf(moves), Theme.TEXT);
        pill(g, 664, 22, 112, 54, "用时", formatTime(elapsedSeconds()), Theme.YELLOW);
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
                (float) BOARD_X, (float) BOARD_Y, new Color(32, 34, 45),
                (float) BOARD_X, (float) (BOARD_Y + BOARD), new Color(17, 20, 30)));
        g.fill(board);
        g.setColor(Theme.alpha(Theme.YELLOW, 55));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(board);

        double cell = cellSize();
        for (int row = 0; row < size; row++) {
            for (int col = 0; col < size; col++) {
                double x = cellX(col);
                double y = cellY(row);
                boolean on = lights[row][col];
                boolean hover = col == hoverCol && row == hoverRow;
                boolean hinted = col == hintCol && row == hintRow
                        && now < hintUntil;
                Shape slot = Theme.round(x, y, cell, cell, 14);

                if (on) {
                    g.setPaint(new RadialGradientPaint(
                            new Point2D.Double(x + cell / 2, y + cell / 2),
                            (float) (cell * 0.75),
                            new float[]{0f, 1f},
                            new Color[]{Theme.alpha(Theme.YELLOW, 70), Theme.alpha(Theme.YELLOW, 0)}));
                    g.fill(Theme.round(x - 8, y - 8, cell + 16, cell + 16, 20));
                    g.setPaint(new GradientPaint(
                            (float) x, (float) y, new Color(254, 240, 138),
                            (float) x, (float) (y + cell), new Color(245, 158, 11)));
                    g.fill(slot);
                    g.setColor(new Color(255, 255, 255, 95));
                    g.setStroke(new BasicStroke(1.4f));
                    g.draw(slot);
                    g.setColor(new Color(255, 255, 255, 70));
                    g.fill(Theme.round(x + cell * 0.16, y + cell * 0.14,
                            cell * 0.68, cell * 0.12, cell * 0.06));
                } else {
                    g.setColor(new Color(255, 255, 255, 10));
                    g.fill(slot);
                    g.setColor(hover ? new Color(255, 255, 255, 45) : new Color(255, 255, 255, 16));
                    g.setStroke(new BasicStroke(1.2f));
                    g.draw(slot);
                    double radius = cell * 0.12;
                    g.setColor(new Color(255, 255, 255, 25));
                    g.fill(Theme.circle(x + cell / 2, y + cell / 2, radius));
                }

                if (hover) {
                    g.setColor(new Color(255, 255, 255, 60));
                    g.setStroke(new BasicStroke(1.6f));
                    g.draw(Theme.round(x + 1, y + 1, cell - 2, cell - 2, 13));
                }
                if (hinted) {
                    double pulse = 0.5 + 0.5 * Math.sin(now / 150_000_000.0);
                    g.setColor(Theme.alpha(Theme.CYAN, (int) (100 + pulse * 120)));
                    g.setStroke(new BasicStroke(3f));
                    g.draw(Theme.round(x - 2, y - 2, cell + 4, cell + 4, 15));
                    g.setFont(Theme.bold(18));
                    Theme.drawCentered(g, "H", x + cell / 2, y + cell / 2 + 7);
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

    private void drawOverlay(Graphics2D g) {
        if (!won) {
            return;
        }
        Shape board = Theme.round(BOARD_X, BOARD_Y, BOARD, BOARD, 26);
        g.setColor(new Color(4, 7, 12, 170));
        g.fill(board);
        double cardW = 440;
        double cardH = 260;
        double cardX = BOARD_X + (BOARD - cardW) / 2.0;
        double cardY = BOARD_Y + (BOARD - cardH) / 2.0;
        Shape card = Theme.round(cardX, cardY, cardW, cardH, 22);
        g.setColor(new Color(0, 0, 0, 110));
        g.fill(Theme.round(cardX, cardY + 10, cardW, cardH, 22));
        g.setPaint(new GradientPaint(
                (float) cardX, (float) cardY, new Color(20, 27, 41, 248),
                (float) cardX, (float) (cardY + cardH), new Color(11, 17, 27, 248)));
        g.fill(card);
        g.setColor(Theme.alpha(Theme.YELLOW, 135));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(card);
        double cx = BOARD_X + BOARD / 2.0;

        g.setFont(Theme.bold(32));
        g.setColor(Theme.YELLOW);
        Theme.drawCentered(g, "全部熄灭！", cx, cardY + 64);
        g.setFont(Theme.regular(13));
        g.setColor(Theme.alpha(Theme.MUTED, 235));
        Theme.drawCentered(g, size + "×" + size + "  ·  " + moves + " 步  ·  用时 "
                + formatTime(elapsedSeconds()), cx, cardY + 94);
        g.setFont(Theme.bold(36));
        g.setColor(Theme.TEXT);
        Theme.drawCentered(g, String.valueOf(score), cx, cardY + 138);
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.MUTED, 235));
        Theme.drawCentered(g,
                (newRecord ? "新纪录！最高分 " : "最高分 ") + best,
                cx, cardY + 164);
        if (hintCount > 0) {
            g.setFont(Theme.regular(11));
            g.setColor(Theme.alpha(Theme.DIM, 220));
            Theme.drawCentered(g, "使用了 " + hintCount + " 次提示", cx, cardY + 184);
        }
        g.setFont(Theme.bold(16));
        g.setColor(Theme.YELLOW);
        Theme.drawCentered(g, "按 R 生成新谜题", cx, cardY + 220);
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.DIM, 255));
        Theme.drawCentered(g, "1 / 2 / 3 切换尺寸  ·  Esc 返回菜单", cx, cardY + 242);
    }

    private void drawFooter(Graphics2D g) {
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.MUTED, 190));
        Theme.drawCentered(g,
                "点击灯格翻转十字区域   ·   U 撤销   ·   H 提示   ·   1/2/3 尺寸   ·   R 新谜题   ·   Esc 菜单",
                W / 2.0, 778);
    }
}
