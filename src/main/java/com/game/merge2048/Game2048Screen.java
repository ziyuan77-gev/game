package com.game.merge2048;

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
import java.awt.Font;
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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * 2048 with merge/spawn pops, undo, particle effects and a persistent best
 * score.
 */
public final class Game2048Screen extends ScaledScreen {

    private static final int W = 960;
    private static final int H = 800;
    private static final int SIZE = 4;
    private static final double BOARD = 620;
    private static final double BOARD_X = (W - BOARD) / 2.0;
    private static final double BOARD_Y = 104;
    private static final double PAD = 18;
    private static final double GAP = 14;
    private static final double CELL = (BOARD - PAD * 2 - GAP * (SIZE - 1)) / SIZE;
    private static final String SCORE_KEY = "2048";

    private enum State { RUNNING, WON, GAME_OVER }

    private enum Direction { LEFT, RIGHT, UP, DOWN }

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

    private static final class Snapshot {
        final int[][] grid;
        final int score;
        final boolean won;

        Snapshot(int[][] grid, int score, boolean won) {
            this.grid = grid;
            this.score = score;
            this.won = won;
        }
    }

    private static final class MergeResult {
        final int[] values = new int[SIZE];
        final boolean[] merged = new boolean[SIZE];
        int gained;
    }

    private final Runnable exitToMenu;
    private final List<Particle> particles = new ArrayList<>();
    private final ArrayDeque<Snapshot> undo = new ArrayDeque<>();
    private final Random random = new Random();
    private final Random fxRandom = new Random();
    private final Timer frameTimer;

    private int[][] grid = new int[SIZE][SIZE];
    private final long[][] popAt = new long[SIZE][SIZE];
    private State state = State.RUNNING;
    private int score;
    private int best;
    private boolean won;
    private boolean newRecord;
    private long shakeUntil;
    private long winShownAt;
    private Point2D dragStart;
    private Point2D dragEnd;
    private int lastGain;
    private long gainAt;

    public Game2048Screen(Runnable exitToMenu) {
        super(W, H);
        this.exitToMenu = exitToMenu;
        this.best = HighScores.best(SCORE_KEY);
        this.frameTimer = new Timer(16, event -> {
            updateParticles();
            repaint();
        });
        this.frameTimer.setCoalesce(true);
        installKeys();
        installMouse();
        newGame();
    }

    @Override
    public void activate() {
        frameTimer.start();
        SwingUtilities.invokeLater(this::requestFocusInWindow);
        repaint();
    }

    @Override
    public void deactivate() {
        frameTimer.stop();
        saveBest();
    }

    private void installKeys() {
        bind(KeyEvent.VK_LEFT, "left", () -> move(Direction.LEFT));
        bind(KeyEvent.VK_A, "a", () -> move(Direction.LEFT));
        bind(KeyEvent.VK_RIGHT, "right", () -> move(Direction.RIGHT));
        bind(KeyEvent.VK_D, "d", () -> move(Direction.RIGHT));
        bind(KeyEvent.VK_UP, "up", () -> move(Direction.UP));
        bind(KeyEvent.VK_W, "w", () -> move(Direction.UP));
        bind(KeyEvent.VK_DOWN, "down", () -> move(Direction.DOWN));
        bind(KeyEvent.VK_S, "s", () -> move(Direction.DOWN));
        bind(KeyEvent.VK_U, "undo", this::undo);
        bind(KeyEvent.VK_R, "restart", this::newGame);
        bind(KeyEvent.VK_SPACE, "continue", this::continueGame);
        bind(KeyEvent.VK_ENTER, "enter", this::continueGame);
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
            public void mousePressed(MouseEvent event) {
                requestFocusInWindow();
                dragStart = toDesign(event.getPoint());
                dragEnd = dragStart;
                repaint();
            }

            @Override
            public void mouseDragged(MouseEvent event) {
                if (dragStart != null) {
                    dragEnd = toDesign(event.getPoint());
                    repaint();
                }
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                if (dragStart == null || dragEnd == null) {
                    dragStart = null;
                    dragEnd = null;
                    return;
                }
                double dx = dragEnd.getX() - dragStart.getX();
                double dy = dragEnd.getY() - dragStart.getY();
                dragStart = null;
                dragEnd = null;
                if (Math.max(Math.abs(dx), Math.abs(dy)) >= 34) {
                    if (Math.abs(dx) > Math.abs(dy)) {
                        move(dx > 0 ? Direction.RIGHT : Direction.LEFT);
                    } else {
                        move(dy > 0 ? Direction.DOWN : Direction.UP);
                    }
                }
                repaint();
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private void newGame() {
        saveBest();
        grid = new int[SIZE][SIZE];
        undo.clear();
        particles.clear();
        score = 0;
        won = false;
        newRecord = false;
        state = State.RUNNING;
        shakeUntil = 0;
        winShownAt = 0;
        lastGain = 0;
        gainAt = 0;
        dragStart = null;
        dragEnd = null;
        for (long[] row : popAt) {
            Arrays.fill(row, 0);
        }
        spawnTile();
        spawnTile();
        repaint();
    }

    private void continueGame() {
        if (state == State.WON) {
            state = State.RUNNING;
            SoundFx.play("click");
            if (!canMove()) {
                gameOver();
            }
        } else if (state == State.GAME_OVER) {
            newGame();
        }
    }

    private void saveBest() {
        if (score > best) {
            best = HighScores.submit(SCORE_KEY, score);
        }
    }

    private void move(Direction direction) {
        if (state != State.RUNNING) {
            return;
        }
        int[][] before = copy(grid);
        int[][] after = new int[SIZE][SIZE];
        boolean[][] mergedCells = new boolean[SIZE][SIZE];
        int gained = 0;

        for (int line = 0; line < SIZE; line++) {
            int[] values = new int[SIZE];
            for (int i = 0; i < SIZE; i++) {
                Point2D cell = cellAt(direction, line, i);
                values[i] = grid[(int) cell.getY()][(int) cell.getX()];
            }
            MergeResult result = merge(values);
            gained += result.gained;
            for (int i = 0; i < SIZE; i++) {
                Point2D cell = cellAt(direction, line, i);
                int x = (int) cell.getX();
                int y = (int) cell.getY();
                after[y][x] = result.values[i];
                mergedCells[y][x] = result.merged[i];
            }
        }

        if (Arrays.deepEquals(before, after)) {
            SoundFx.play("bump");
            return;
        }

        undo.addLast(new Snapshot(before, score, won));
        if (undo.size() > 20) {
            undo.removeFirst();
        }

        long now = System.nanoTime();
        grid = after;
        score += gained;
        if (gained > 0) {
            lastGain = gained;
            gainAt = now;
        }
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                if (mergedCells[y][x]) {
                    popAt[y][x] = now;
                    spawnMergeParticles(x, y, grid[y][x]);
                }
            }
        }
        if (gained >= 128) {
            shakeUntil = now + 90_000_000L;
        }
        SoundFx.play(gained > 0 ? "match" : "move");
        spawnTile();

        int max = maxTile();
        if (max >= 2048 && !won) {
            won = true;
            state = State.WON;
            winShownAt = now;
            SoundFx.play("win");
            spawnConfetti();
        } else if (!canMove()) {
            gameOver();
        }
    }

    private MergeResult merge(int[] values) {
        MergeResult result = new MergeResult();
        int[] compact = new int[SIZE];
        int count = 0;
        for (int value : values) {
            if (value != 0) {
                compact[count++] = value;
            }
        }
        int write = 0;
        for (int i = 0; i < count; ) {
            if (i + 1 < count && compact[i] == compact[i + 1]) {
                int mergedValue = compact[i] * 2;
                result.values[write] = mergedValue;
                result.merged[write] = true;
                result.gained += mergedValue;
                i += 2;
            } else {
                result.values[write] = compact[i];
                i++;
            }
            write++;
        }
        return result;
    }

    private Point2D cellAt(Direction direction, int line, int offset) {
        return switch (direction) {
            case LEFT -> new Point2D.Double(offset, line);
            case RIGHT -> new Point2D.Double(SIZE - 1 - offset, line);
            case UP -> new Point2D.Double(line, offset);
            case DOWN -> new Point2D.Double(line, SIZE - 1 - offset);
        };
    }

    private void spawnTile() {
        List<Point2D> empty = new ArrayList<>();
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                if (grid[y][x] == 0) {
                    empty.add(new Point2D.Double(x, y));
                }
            }
        }
        if (empty.isEmpty()) {
            return;
        }
        Point2D cell = empty.get(random.nextInt(empty.size()));
        int x = (int) cell.getX();
        int y = (int) cell.getY();
        grid[y][x] = random.nextDouble() < 0.9 ? 2 : 4;
        popAt[y][x] = System.nanoTime();
    }

    private void undo() {
        if (undo.isEmpty()) {
            return;
        }
        Snapshot snapshot = undo.removeLast();
        grid = copy(snapshot.grid);
        score = snapshot.score;
        won = snapshot.won;
        state = State.RUNNING;
        newRecord = false;
        shakeUntil = 0;
        for (long[] row : popAt) {
            Arrays.fill(row, 0);
        }
        SoundFx.play("click");
        repaint();
    }

    private boolean canMove() {
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                if (grid[y][x] == 0) {
                    return true;
                }
                if (x + 1 < SIZE && grid[y][x] == grid[y][x + 1]) {
                    return true;
                }
                if (y + 1 < SIZE && grid[y][x] == grid[y + 1][x]) {
                    return true;
                }
            }
        }
        return false;
    }

    private int maxTile() {
        int max = 0;
        for (int[] row : grid) {
            for (int value : row) {
                max = Math.max(max, value);
            }
        }
        return max;
    }

    private void gameOver() {
        state = State.GAME_OVER;
        int previousBest = best;
        saveBest();
        newRecord = score > 0 && score > previousBest;
        shakeUntil = System.nanoTime() + 350_000_000L;
        SoundFx.play(newRecord ? "record" : "lose");
    }

    private void spawnMergeParticles(int x, int y, int value) {
        Color color = tileColor(value);
        double cx = cellX(x) + CELL / 2;
        double cy = cellY(y) + CELL / 2;
        for (int i = 0; i < 7; i++) {
            Particle particle = new Particle();
            double angle = random.nextDouble() * Math.PI * 2;
            double speed = 25 + random.nextDouble() * 95;
            particle.x = cx;
            particle.y = cy;
            particle.vx = Math.cos(angle) * speed;
            particle.vy = Math.sin(angle) * speed;
            particle.gravity = 130;
            particle.size = 2 + random.nextDouble() * 3;
            particle.maxLife = 0.25 + random.nextDouble() * 0.3;
            particle.life = particle.maxLife;
            particle.color = random.nextBoolean() ? color : Theme.mix(color, Color.WHITE, 0.6);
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
            particle.color = tileColor(1 << (2 + random.nextInt(10)));
            particles.add(particle);
        }
    }

    private void updateParticles() {
        Iterator<Particle> iterator = particles.iterator();
        while (iterator.hasNext()) {
            Particle particle = iterator.next();
            particle.life -= 1.0 / 60.0;
            if (particle.life <= 0) {
                iterator.remove();
                continue;
            }
            particle.x += particle.vx / 60.0;
            particle.y += particle.vy / 60.0;
            particle.vy += particle.gravity / 60.0;
        }
    }

    private int[][] copy(int[][] source) {
        int[][] result = new int[source.length][];
        for (int i = 0; i < source.length; i++) {
            result[i] = source[i].clone();
        }
        return result;
    }

    @Override
    protected void paintScreen(Graphics2D g, int width, int height, long now) {
        Theme.background(g, width, height);

        Graphics2D content = (Graphics2D) g.create();
        try {
            if (now < shakeUntil) {
                double remaining = (shakeUntil - now) / 1_000_000_000.0;
                double amplitude = 4.0 * Math.min(1.0, remaining / 0.09);
                content.translate(
                        (fxRandom.nextDouble() * 2 - 1) * amplitude,
                        (fxRandom.nextDouble() * 2 - 1) * amplitude);
            }
            drawHeader(content);
            drawBoard(content, now);
            drawDrag(content, now);
            drawGain(content, now);
            drawOverlay(content, now);
            drawFooter(content);
        } finally {
            content.dispose();
        }
    }

    private void drawHeader(Graphics2D g) {
        g.setFont(Theme.bold(36));
        g.setColor(Theme.TEXT);
        g.drawString("2048", 48, 54);

        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.YELLOW, 220));
        g.drawString("数字合并  ·  MERGE THE TILES", 50, 76);

        g.setColor(Theme.alpha(Theme.YELLOW, 170));
        g.fill(Theme.round(48, 84, 42, 3, 1.5));

        pill(g, 620, 22, 140, 54, "得分", score, Theme.YELLOW);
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
        Shape shadow = Theme.round(BOARD_X, BOARD_Y + 10, BOARD, BOARD, 26);
        g.setColor(new Color(0, 0, 0, 90));
        g.fill(shadow);

        Shape board = Theme.round(BOARD_X, BOARD_Y, BOARD, BOARD, 26);
        g.setPaint(new GradientPaint(
                (float) BOARD_X, (float) BOARD_Y, new Color(33, 39, 52),
                (float) BOARD_X, (float) (BOARD_Y + BOARD), new Color(22, 27, 38)));
        g.fill(board);
        g.setColor(Theme.alpha(Theme.YELLOW, 60));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(board);

        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                Shape slot = Theme.round(cellX(x), cellY(y), CELL, CELL, 12);
                g.setColor(new Color(255, 255, 255, 12));
                g.fill(slot);
                g.setColor(new Color(255, 255, 255, 7));
                g.setStroke(new BasicStroke(1f));
                g.draw(slot);
            }
        }

        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                int value = grid[y][x];
                if (value == 0) {
                    continue;
                }
                drawTile(g, x, y, value, now);
            }
        }

        for (Particle particle : particles) {
            double ratio = Math.max(0, particle.life / particle.maxLife);
            g.setColor(Theme.alpha(particle.color, (int) (ratio * 210)));
            double size = particle.size * (0.55 + ratio * 0.45);
            g.fill(new Ellipse2D.Double(
                    particle.x - size / 2, particle.y - size / 2, size, size));
        }
    }

    private void drawTile(Graphics2D g, int col, int row, int value, long now) {
        double scale = 1.0;
        long pop = popAt[row][col];
        if (pop > 0) {
            double t = (now - pop) / 180_000_000.0;
            if (t >= 0 && t < 1) {
                scale = 1.0 + 0.13 * Math.sin(Math.PI * t);
            }
        }

        double x = cellX(col);
        double y = cellY(row);
        double cx = x + CELL / 2;
        double cy = y + CELL / 2;
        double w = CELL * scale;
        double h = CELL * scale;
        double left = cx - w / 2;
        double top = cy - h / 2;

        Color base = tileColor(value);
        if (value >= 128) {
            g.setPaint(new RadialGradientPaint(
                    new Point2D.Double(cx, cy),
                    (float) (CELL * 0.8),
                    new float[]{0f, 1f},
                    new Color[]{Theme.alpha(base, 55), Theme.alpha(base, 0)}));
            g.fill(Theme.round(left - 10, top - 10, w + 20, h + 20, 20));
        }

        Shape tile = Theme.round(left, top, w, h, 12);
        g.setPaint(new GradientPaint(
                (float) left, (float) top, Theme.mix(base, Color.WHITE, 0.12),
                (float) left, (float) (top + h), base));
        g.fill(tile);
        g.setColor(Theme.alpha(Color.WHITE, 65));
        g.setStroke(new BasicStroke(1.3f));
        g.draw(tile);
        g.setColor(Theme.alpha(Color.WHITE, 45));
        g.fill(Theme.round(left + 8, top + 7, w - 16, 4, 2));

        String text = String.valueOf(value);
        int length = text.length();
        float fontSize = switch (length) {
            case 1, 2 -> 48;
            case 3 -> 40;
            case 4 -> 32;
            default -> 27;
        };
        g.setFont(Theme.bold((float) (fontSize * scale)));
        g.setColor(value <= 4 ? new Color(80, 65, 52) : Color.WHITE);
        Theme.drawCentered(g, text, cx, cy + 15 * scale);
    }

    private Color tileColor(int value) {
        return switch (value) {
            case 2 -> new Color(238, 228, 218);
            case 4 -> new Color(237, 224, 200);
            case 8 -> new Color(242, 177, 121);
            case 16 -> new Color(245, 149, 99);
            case 32 -> new Color(246, 124, 95);
            case 64 -> new Color(246, 94, 59);
            case 128 -> new Color(237, 207, 114);
            case 256 -> new Color(237, 204, 97);
            case 512 -> new Color(237, 200, 80);
            case 1024 -> new Color(237, 197, 63);
            case 2048 -> new Color(237, 194, 46);
            default -> new Color(139, 92, 246);
        };
    }

    private void drawOverlay(Graphics2D g, long now) {
        if (state == State.RUNNING) {
            return;
        }
        Shape board = Theme.round(BOARD_X, BOARD_Y, BOARD, BOARD, 26);
        g.setColor(new Color(4, 7, 12, 172));
        g.fill(board);
        Color accent = state == State.WON ? Theme.YELLOW : Theme.RED;

        double cardW = 440;
        double cardH = 260;
        double cardX = BOARD_X + (BOARD - cardW) / 2.0;
        double cardY = BOARD_Y + (BOARD - cardH) / 2.0;
        Shape card = Theme.round(cardX, cardY, cardW, cardH, 22);
        g.setColor(new Color(0, 0, 0, 110));
        g.fill(Theme.round(cardX, cardY + 10, cardW, cardH, 22));
        g.setPaint(new GradientPaint(
                (float) cardX, (float) cardY, new Color(22, 28, 42, 248),
                (float) cardX, (float) (cardY + cardH), new Color(12, 17, 27, 248)));
        g.fill(card);
        g.setColor(Theme.alpha(accent, 135));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(card);

        double cx = BOARD_X + BOARD / 2.0;
        if (state == State.WON) {
            g.setFont(Theme.bold(34));
            g.setColor(Theme.YELLOW);
            Theme.drawCentered(g, "达成 2048！", cx, cardY + 66);
            g.setFont(Theme.regular(14));
            g.setColor(Theme.alpha(Theme.MUTED, 240));
            Theme.drawCentered(g, "数字还在继续，挑战更高分吧", cx, cardY + 98);
            g.setFont(Theme.bold(34));
            g.setColor(Theme.TEXT);
            Theme.drawCentered(g, String.valueOf(score), cx, cardY + 146);
            g.setFont(Theme.bold(16));
            g.setColor(Theme.YELLOW);
            Theme.drawCentered(g, "Enter / 空格 继续挑战", cx, cardY + 190);
            g.setFont(Theme.regular(12));
            g.setColor(Theme.alpha(Theme.DIM, 255));
            Theme.drawCentered(g, "R 重新开始  ·  Esc 返回菜单", cx, cardY + 226);
        } else {
            g.setFont(Theme.bold(34));
            g.setColor(accent);
            Theme.drawCentered(g, "游戏结束", cx, cardY + 62);
            g.setFont(Theme.bold(36));
            g.setColor(Theme.TEXT);
            Theme.drawCentered(g, String.valueOf(score), cx, cardY + 112);
            g.setFont(Theme.regular(12));
            g.setColor(Theme.alpha(Theme.MUTED, 235));
            Theme.drawCentered(g,
                    (newRecord ? "新纪录！最高分 " : "最高分 ") + best,
                    cx, cardY + 140);
            if (newRecord) {
                g.setFont(Theme.bold(11));
                String label = "NEW RECORD";
                FontMetrics metrics = g.getFontMetrics();
                double badgeW = metrics.stringWidth(label) + 26;
                Shape badge = Theme.round(cx - badgeW / 2, cardY + 152, badgeW, 22, 11);
                g.setColor(Theme.alpha(Theme.YELLOW, 30));
                g.fill(badge);
                g.setColor(Theme.alpha(Theme.YELLOW, 130));
                g.draw(badge);
                g.setColor(Theme.YELLOW);
                Theme.drawCentered(g, label, cx, cardY + 167);
            }
            g.setFont(Theme.bold(16));
            g.setColor(accent);
            Theme.drawCentered(g, "U 撤销一步   ·   R 再来一局", cx, cardY + 204);
            g.setFont(Theme.regular(12));
            g.setColor(Theme.alpha(Theme.DIM, 255));
            Theme.drawCentered(g, "Enter 重开  ·  Esc 返回菜单", cx, cardY + 232);
        }
    }

    private void drawDrag(Graphics2D g, long now) {
        if (dragStart == null || dragEnd == null) {
            return;
        }
        double dx = dragEnd.getX() - dragStart.getX();
        double dy = dragEnd.getY() - dragStart.getY();
        if (Math.max(Math.abs(dx), Math.abs(dy)) < 12) {
            return;
        }
        g.setColor(Theme.alpha(Theme.YELLOW, 110));
        g.setStroke(new BasicStroke(2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawLine((int) dragStart.getX(), (int) dragStart.getY(),
                (int) dragEnd.getX(), (int) dragEnd.getY());
        g.setColor(Theme.alpha(Theme.YELLOW, 170));
        g.fill(Theme.circle(dragEnd.getX(), dragEnd.getY(), 5));
    }

    private void drawGain(Graphics2D g, long now) {
        if (lastGain <= 0 || gainAt == 0) {
            return;
        }
        double progress = (now - gainAt) / 900_000_000.0;
        if (progress < 0 || progress >= 1) {
            return;
        }
        g.setFont(Theme.bold(15));
        g.setColor(Theme.alpha(Theme.YELLOW, (int) ((1 - progress) * 235)));
        Theme.drawCentered(g, "+" + lastGain, W / 2.0, 98 - progress * 20);
    }

    private void drawFooter(Graphics2D g) {
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.MUTED, 190));
        Theme.drawCentered(g,
                "鼠标滑动 / ↑↓←→ / WASD  移动合并     U  撤销一步     R  重新开始     Esc  返回菜单",
                W / 2.0, 774);
    }

    private double cellX(int col) {
        return BOARD_X + PAD + col * (CELL + GAP);
    }

    private double cellY(int row) {
        return BOARD_Y + PAD + row * (CELL + GAP);
    }
}
