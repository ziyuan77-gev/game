package com.game.maze;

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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Procedural perfect-maze exploration with coins, breadcrumbs, a limited BFS
 * hint, three sizes and per-size best scores.
 */
public final class MazeScreen extends ScaledScreen {

    private static final int W = 960;
    private static final int H = 800;
    private static final int BOARD_Y = 132;
    private static final int MAX_BOARD = 620;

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
    private final List<int[]> trail = new ArrayList<>();
    private final List<int[]> hintPath = new ArrayList<>();
    private final Random random = new Random();
    private final Timer frameTimer;

    private int size = 13;
    private int gridN;
    private int tile;
    private int boardX;
    private boolean[][] walls;
    private boolean[][] coins;
    private int coinTotal;
    private int coinsCollected;
    private int playerX;
    private int playerY;
    private int exitX;
    private int exitY;
    private int facing = 1;
    private int moves;
    private boolean running;
    private boolean solved;
    private long startNanos;
    private long endNanos;
    private long hiddenAt;
    private long hintUntil;
    private int hintsLeft = 3;
    private int score;
    private int best;
    private boolean newRecord;

    public MazeScreen(Runnable exitToMenu) {
        super(W, H);
        this.exitToMenu = exitToMenu;
        this.frameTimer = new Timer(33, event -> repaint());
        this.frameTimer.setCoalesce(true);
        installKeys();
        installMouse();
        generate();
        setCursor(Cursor.getDefaultCursor());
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
        bind(KeyEvent.VK_UP, "up", () -> movePlayer(0, -1));
        bind(KeyEvent.VK_W, "w", () -> movePlayer(0, -1));
        bind(KeyEvent.VK_DOWN, "down", () -> movePlayer(0, 1));
        bind(KeyEvent.VK_S, "s", () -> movePlayer(0, 1));
        bind(KeyEvent.VK_LEFT, "left", () -> movePlayer(-1, 0));
        bind(KeyEvent.VK_A, "a", () -> movePlayer(-1, 0));
        bind(KeyEvent.VK_RIGHT, "right", () -> movePlayer(1, 0));
        bind(KeyEvent.VK_D, "d", () -> movePlayer(1, 0));
        bind(KeyEvent.VK_H, "hint", this::showHint);
        bind(KeyEvent.VK_R, "restart", this::generate);
        bind(KeyEvent.VK_1, "size-9", () -> setSize(9));
        bind(KeyEvent.VK_2, "size-13", () -> setSize(13));
        bind(KeyEvent.VK_3, "size-17", () -> setSize(17));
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
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent event) {
                requestFocusInWindow();
                Point2D point = toDesign(event.getPoint());
                int tab = tabAt(point);
                if (tab > 0) {
                    setSize(tab);
                }
            }
        });
        addMouseMotionListener(new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent event) {
                setCursor(tabAt(toDesign(event.getPoint())) > 0
                        ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                        : Cursor.getDefaultCursor());
            }
        });
    }

    private int tabAt(Point2D point) {
        double y = point.getY();
        if (y < 92 || y > 118) {
            return 0;
        }
        int[] sizes = {9, 13, 17};
        for (int i = 0; i < sizes.length; i++) {
            double x = 48 + i * 88;
            if (point.getX() >= x && point.getX() <= x + 80) {
                return sizes[i];
            }
        }
        return 0;
    }

    private void setSize(int newSize) {
        if (size == newSize) {
            return;
        }
        size = newSize;
        generate();
        SoundFx.play("click");
    }

    private void generate() {
        gridN = size * 2 + 1;
        tile = Math.max(12, Math.min(34, MAX_BOARD / gridN));
        boardX = (W - gridN * tile) / 2;
        walls = new boolean[gridN][gridN];
        for (int y = 0; y < gridN; y++) {
            for (int x = 0; x < gridN; x++) {
                walls[y][x] = true;
            }
        }

        ArrayDeque<int[]> stack = new ArrayDeque<>();
        stack.push(new int[]{0, 0});
        walls[1][1] = false;
        boolean[][] visited = new boolean[size][size];
        visited[0][0] = true;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!stack.isEmpty()) {
            int[] cell = stack.peek();
            List<int[]> options = new ArrayList<>();
            for (int[] dir : dirs) {
                int nx = cell[0] + dir[0];
                int ny = cell[1] + dir[1];
                if (nx >= 0 && ny >= 0 && nx < size && ny < size && !visited[ny][nx]) {
                    options.add(new int[]{nx, ny});
                }
            }
            if (options.isEmpty()) {
                stack.pop();
                continue;
            }
            int[] next = options.get(random.nextInt(options.size()));
            int cx = cell[0] * 2 + 1;
            int cy = cell[1] * 2 + 1;
            int nx = next[0] * 2 + 1;
            int ny = next[1] * 2 + 1;
            walls[(cy + ny) / 2][(cx + nx) / 2] = false;
            walls[ny][nx] = false;
            visited[next[1]][next[0]] = true;
            stack.push(next);
        }

        playerX = 1;
        playerY = 1;
        exitX = gridN - 2;
        exitY = gridN - 2;
        walls[exitY][exitX] = false;
        coins = new boolean[gridN][gridN];
        coinTotal = Math.max(3, size / 2);
        coinsCollected = 0;
        List<int[]> open = new ArrayList<>();
        for (int y = 1; y < gridN - 1; y++) {
            for (int x = 1; x < gridN - 1; x++) {
                if (!walls[y][x] && !(x == playerX && y == playerY)
                        && !(x == exitX && y == exitY)) {
                    open.add(new int[]{x, y});
                }
            }
        }
        for (int i = 0; i < coinTotal && !open.isEmpty(); i++) {
            int[] pick = open.remove(random.nextInt(open.size()));
            coins[pick[1]][pick[0]] = true;
        }

        moves = 0;
        trail.clear();
        trail.add(new int[]{playerX, playerY});
        running = false;
        solved = false;
        startNanos = 0;
        endNanos = 0;
        hiddenAt = 0;
        hintsLeft = 3;
        hintPath.clear();
        hintUntil = 0;
        score = 0;
        newRecord = false;
        particles.clear();
        facing = 1;
        best = HighScores.best("maze_" + size);
        repaint();
    }

    private void movePlayer(int dx, int dy) {
        if (solved) {
            return;
        }
        facing = dx < 0 ? 0 : dx > 0 ? 1 : dy < 0 ? 2 : 3;
        int nx = playerX + dx;
        int ny = playerY + dy;
        if (nx < 0 || ny < 0 || nx >= gridN || ny >= gridN || walls[ny][nx]) {
            SoundFx.play("bump");
            return;
        }
        if (!running) {
            running = true;
            startNanos = System.nanoTime();
        }
        playerX = nx;
        playerY = ny;
        moves++;
        trail.add(new int[]{nx, ny});
        if (trail.size() > 600) {
            trail.remove(0);
        }
        hintPath.clear();
        hintUntil = 0;
        if (coins[ny][nx]) {
            coins[ny][nx] = false;
            coinsCollected++;
            spawnBurst(cellCenterX(nx), cellCenterY(ny), 14, Theme.YELLOW);
            SoundFx.play("coin");
        } else {
            SoundFx.play("move");
        }
        if (playerX == exitX && playerY == exitY) {
            solved = true;
            running = false;
            endNanos = System.nanoTime();
            int seconds = elapsedSeconds();
            score = Math.max(100, size * size * 10 + coinsCollected * 70
                    + hintsLeft * 90 - seconds * 4 - moves);
            int previousBest = best;
            best = Math.max(best, HighScores.submit("maze_" + size, score));
            newRecord = score > previousBest;
            SoundFx.play(newRecord ? "record" : "win");
            spawnConfetti();
        }
        repaint();
    }

    private void showHint() {
        if (solved || hintsLeft <= 0) {
            return;
        }
        List<int[]> path = solvePath();
        if (path.isEmpty()) {
            return;
        }
        hintsLeft--;
        hintPath.clear();
        hintPath.addAll(path);
        hintUntil = System.nanoTime() + 2_500_000_000L;
        SoundFx.play("flag");
        repaint();
    }

    private List<int[]> solvePath() {
        int[][] parent = new int[gridN][gridN];
        for (int y = 0; y < gridN; y++) {
            for (int x = 0; x < gridN; x++) {
                parent[y][x] = -1;
            }
        }
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        queue.add(new int[]{playerX, playerY});
        parent[playerY][playerX] = -2;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!queue.isEmpty()) {
            int[] cell = queue.removeFirst();
            if (cell[0] == exitX && cell[1] == exitY) {
                break;
            }
            for (int[] dir : dirs) {
                int nx = cell[0] + dir[0];
                int ny = cell[1] + dir[1];
                if (nx >= 0 && ny >= 0 && nx < gridN && ny < gridN
                        && !walls[ny][nx] && parent[ny][nx] == -1) {
                    parent[ny][nx] = cell[1] * gridN + cell[0];
                    queue.addLast(new int[]{nx, ny});
                }
            }
        }
        List<int[]> path = new ArrayList<>();
        if (parent[exitY][exitX] == -1) {
            return path;
        }
        int x = exitX;
        int y = exitY;
        while (!(x == playerX && y == playerY)) {
            path.add(0, new int[]{x, y});
            int parentValue = parent[y][x];
            if (parentValue < 0) {
                break;
            }
            x = parentValue % gridN;
            y = parentValue / gridN;
        }
        return path;
    }

    private void spawnBurst(double x, double y, int count, Color color) {
        for (int i = 0; i < count; i++) {
            Particle particle = new Particle();
            double angle = random.nextDouble() * Math.PI * 2;
            double speed = 25 + random.nextDouble() * 110;
            particle.x = x;
            particle.y = y;
            particle.vx = Math.cos(angle) * speed;
            particle.vy = Math.sin(angle) * speed;
            particle.gravity = 120;
            particle.size = 2 + random.nextDouble() * 3;
            particle.maxLife = 0.3 + random.nextDouble() * 0.4;
            particle.life = particle.maxLife;
            particle.color = random.nextBoolean() ? color : Theme.mix(color, Color.WHITE, 0.5);
            particles.add(particle);
        }
    }

    private void spawnConfetti() {
        for (int i = 0; i < 90; i++) {
            Particle particle = new Particle();
            particle.x = boardX + random.nextDouble() * gridN * tile;
            particle.y = BOARD_Y + random.nextDouble() * 100;
            particle.vx = (random.nextDouble() - 0.5) * 150;
            particle.vy = 30 + random.nextDouble() * 110;
            particle.gravity = 150;
            particle.size = 3 + random.nextDouble() * 4;
            particle.maxLife = 1.0 + random.nextDouble() * 1.2;
            particle.life = particle.maxLife;
            Color[] colors = {Theme.CYAN, Theme.GREEN, Theme.YELLOW, Theme.PINK};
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
        updateParticles();
        if (hintUntil > 0 && now > hintUntil) {
            hintPath.clear();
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
        g.drawString("迷宫探险", 48, 52);
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.GREEN, 215));
        g.drawString("MAZE  ·  找到出口，顺便收集金币", 50, 74);
        g.setColor(Theme.alpha(Theme.GREEN, 170));
        g.fill(Theme.round(48, 84, 42, 3, 1.5));

        int[] sizes = {9, 13, 17};
        String[] labels = {"小", "中", "大"};
        for (int i = 0; i < sizes.length; i++) {
            boolean active = sizes[i] == size;
            double x = 48 + i * 88;
            Shape tab = Theme.round(x, 92, 80, 26, 9);
            g.setColor(Theme.alpha(active ? Theme.GREEN : Theme.PANEL, active ? 40 : 170));
            g.fill(tab);
            g.setColor(Theme.alpha(active ? Theme.GREEN : Theme.TEXT, active ? 150 : 30));
            g.draw(tab);
            g.setFont(active ? Theme.bold(11) : Theme.regular(11));
            g.setColor(active ? Theme.GREEN : Theme.alpha(Theme.MUTED, 220));
            Theme.drawCentered(g, labels[i] + " " + sizes[i] + "×" + sizes[i], x + 40, 109);
        }

        hPill(g, 480, "步数", String.valueOf(moves), Theme.TEXT);
        hPill(g, 590, "金币", coinsCollected + "/" + coinTotal, Theme.YELLOW);
        hPill(g, 700, "用时", formatTime(elapsedSeconds()), Theme.CYAN);
        hPill(g, 810, "最高", String.valueOf(best), Theme.GREEN);
    }

    private void hPill(Graphics2D g, double x, String label, String value, Color color) {
        double w = 98;
        Shape pill = Theme.round(x, 22, w, 54, 14);
        g.setColor(Theme.alpha(Theme.PANEL, 205));
        g.fill(pill);
        g.setColor(Theme.alpha(color, 50));
        g.setStroke(new BasicStroke(1f));
        g.draw(pill);
        g.setFont(Theme.regular(10));
        g.setColor(Theme.alpha(Theme.MUTED, 220));
        g.drawString(label, (float) (x + 11), (float) (yBase(20)));
        g.setFont(Theme.bold(17));
        g.setColor(color);
        g.drawString(value, (float) (x + 11), (float) (yBase(41)));
    }

    private double yBase(double offset) {
        return 22 + offset;
    }

    private void drawBoard(Graphics2D g, long now) {
        int boardPx = gridN * tile;
        Shape panel = Theme.round(boardX - 10, BOARD_Y - 10, boardPx + 20, boardPx + 20, 22);
        g.setColor(new Color(0, 0, 0, 95));
        g.fill(Theme.round(boardX - 10, BOARD_Y, boardPx + 20, boardPx + 20, 22));
        g.setPaint(new GradientPaint(
                (float) boardX, (float) BOARD_Y, new Color(28, 35, 46),
                (float) boardX, (float) (BOARD_Y + boardPx), new Color(14, 20, 29)));
        g.fill(panel);
        g.setColor(Theme.alpha(Theme.GREEN, 50));
        g.setStroke(new BasicStroke(1.3f));
        g.draw(panel);

        for (int y = 0; y < gridN; y++) {
            for (int x = 0; x < gridN; x++) {
                double px = boardX + x * tile;
                double py = BOARD_Y + y * tile;
                if (walls[y][x]) {
                    Shape wall = Theme.round(px + 1, py + 1, tile - 2, tile - 2, 3);
                    g.setPaint(new GradientPaint(
                            (float) px, (float) py, new Color(62, 72, 86),
                            (float) px, (float) (py + tile), new Color(33, 41, 53)));
                    g.fill(wall);
                    g.setColor(new Color(255, 255, 255, 18));
                    g.setStroke(new BasicStroke(0.7f));
                    g.draw(wall);
                } else {
                    g.setColor((x + y) % 2 == 0
                            ? new Color(255, 255, 255, 7)
                            : new Color(255, 255, 255, 3));
                    g.fillRect((int) px, (int) py, tile, tile);
                    if (tile >= 20) {
                        g.setColor(new Color(255, 255, 255, 8));
                        g.fill(Theme.circle(px + tile / 2.0, py + tile / 2.0, 1.2));
                    }
                }
            }
        }

        for (int i = 0; i < trail.size() - 1; i++) {
            int[] cell = trail.get(i);
            double x = boardX + cell[0] * tile + tile / 2.0;
            double y = BOARD_Y + cell[1] * tile + tile / 2.0;
            g.setColor(new Color(74, 222, 128, 30));
            g.fill(Theme.circle(x, y, Math.max(1.5, tile * 0.1)));
        }

        if (now < hintUntil) {
            for (int[] cell : hintPath) {
                double x = boardX + cell[0] * tile + tile / 2.0;
                double y = BOARD_Y + cell[1] * tile + tile / 2.0;
                g.setColor(new Color(56, 189, 248, 55));
                g.fill(Theme.circle(x, y, tile * 0.28));
                g.setColor(new Color(56, 189, 248, 130));
                g.fill(Theme.circle(x, y, tile * 0.08));
            }
        }

        for (int y = 0; y < gridN; y++) {
            for (int x = 0; x < gridN; x++) {
                if (!coins[y][x]) {
                    continue;
                }
                double cx = boardX + x * tile + tile / 2.0;
                double cy = BOARD_Y + y * tile + tile / 2.0;
                double pulse = 0.85 + 0.15 * Math.sin(now / 230_000_000.0 + x + y);
                g.setPaint(new RadialGradientPaint(
                        new Point2D.Double(cx, cy),
                        (float) (tile * 0.4),
                        new float[]{0f, 1f},
                        new Color[]{Theme.alpha(Theme.YELLOW, 65), Theme.alpha(Theme.YELLOW, 0)}));
                g.fill(Theme.circle(cx, cy, tile * 0.4));
                g.setColor(Theme.YELLOW);
                g.fill(Theme.circle(cx, cy, tile * 0.22 * pulse));
                g.setColor(new Color(255, 255, 255, 150));
                g.fill(Theme.circle(cx - tile * 0.06, cy - tile * 0.07, tile * 0.06));
            }
        }

        double exitCx = boardX + exitX * tile + tile / 2.0;
        double exitCy = BOARD_Y + exitY * tile + tile / 2.0;
        double pulse = 0.75 + 0.25 * Math.sin(now / 280_000_000.0);
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(exitCx, exitCy),
                (float) (tile * 0.65),
                new float[]{0f, 1f},
                new Color[]{Theme.alpha(Theme.GREEN, (int) (70 * pulse)), Theme.alpha(Theme.GREEN, 0)}));
        g.fill(Theme.circle(exitCx, exitCy, tile * 0.65));
        g.setColor(Theme.GREEN);
        g.setStroke(new BasicStroke(2f));
        g.draw(Theme.circle(exitCx, exitCy, tile * 0.3));
        g.fill(Theme.circle(exitCx, exitCy, tile * 0.1));

        double px = boardX + playerX * tile + tile / 2.0;
        double py = BOARD_Y + playerY * tile + tile / 2.0;
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(px, py),
                (float) (tile * 0.85),
                new float[]{0f, 1f},
                new Color[]{Theme.alpha(Theme.CYAN, 55), Theme.alpha(Theme.CYAN, 0)}));
        g.fill(Theme.circle(px, py, tile * 0.85));
        g.setColor(new Color(0, 0, 0, 65));
        g.fill(Theme.circle(px + 2, py + 3, tile * 0.32));
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(px - tile * 0.1, py - tile * 0.12),
                (float) (tile * 0.5),
                new float[]{0f, 1f},
                new Color[]{new Color(165, 243, 252), new Color(8, 145, 178)}));
        g.fill(Theme.circle(px, py, tile * 0.32));
        g.setColor(new Color(255, 255, 255, 100));
        g.setStroke(new BasicStroke(1f));
        g.draw(Theme.circle(px, py, tile * 0.32));
        double ex = facing == 0 ? -tile * 0.12 : facing == 1 ? tile * 0.12 : 0;
        double ey = facing == 2 ? -tile * 0.12 : facing == 3 ? tile * 0.12 : 0;
        g.setColor(new Color(8, 47, 73));
        g.fill(Theme.circle(px + ex - tile * 0.08, py + ey, Math.max(1.2, tile * 0.05)));
        g.fill(Theme.circle(px + ex + tile * 0.08, py + ey, Math.max(1.2, tile * 0.05)));

        for (Particle particle : particles) {
            double ratio = Math.max(0, particle.life / particle.maxLife);
            g.setColor(Theme.alpha(particle.color, (int) (ratio * 215)));
            double size = particle.size * (0.55 + ratio * 0.45);
            g.fill(new Ellipse2D.Double(
                    particle.x - size / 2, particle.y - size / 2, size, size));
        }
    }

    private void drawOverlay(Graphics2D g) {
        if (!solved) {
            return;
        }
        int boardPx = gridN * tile;
        Shape board = Theme.round(boardX, BOARD_Y, boardPx, boardPx, 20);
        g.setColor(new Color(4, 7, 12, 170));
        g.fill(board);
        double cardW = 440;
        double cardH = 252;
        double cardX = boardX + (boardPx - cardW) / 2.0;
        double cardY = BOARD_Y + (boardPx - cardH) / 2.0;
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
        double cx = boardX + boardPx / 2.0;

        g.setFont(Theme.bold(32));
        g.setColor(Theme.GREEN);
        Theme.drawCentered(g, "找到出口！", cx, cardY + 62);
        g.setFont(Theme.regular(13));
        g.setColor(Theme.alpha(Theme.MUTED, 235));
        Theme.drawCentered(g, moves + " 步  ·  金币 " + coinsCollected + "/" + coinTotal
                + "  ·  用时 " + formatTime(elapsedSeconds()), cx, cardY + 92);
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
        Theme.drawCentered(g, "按 R 再走一次", cx, cardY + 204);
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.DIM, 255));
        Theme.drawCentered(g, "1 / 2 / 3 切换难度  ·  Esc 返回菜单", cx, cardY + 230);
    }

    private void drawFooter(Graphics2D g) {
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.MUTED, 190));
        Theme.drawCentered(g,
                "方向键 / WASD 移动   ·   H 提示(" + hintsLeft + ")   ·   1/2/3 难度   ·   R 新迷宫   ·   Esc 菜单",
                W / 2.0, 778);
    }

    private double cellCenterX(int x) {
        return boardX + x * tile + tile / 2.0;
    }

    private double cellCenterY(int y) {
        return BOARD_Y + y * tile + tile / 2.0;
    }
}
