package com.game.sokoban;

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
import java.awt.RadialGradientPaint;
import java.awt.Shape;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Compact Sokoban with four hand-made levels, undo, per-level scoring and a
 * persistent best run score.
 */
public final class SokobanScreen extends ScaledScreen {

    private static final int W = 960;
    private static final int H = 800;
    private static final int TILE = 64;
    private static final int CONTENT_TOP = 110;
    private static final int CONTENT_HEIGHT = 620;
    private static final String SCORE_KEY = "sokoban";

    private static final String[][] LEVELS = {
            {
                    "#######",
                    "#     #",
                    "#  .  #",
                    "#  $  #",
                    "#  @  #",
                    "#     #",
                    "#######"
            },
            {
                    "########",
                    "#      #",
                    "# .  . #",
                    "# $  $ #",
                    "#   @  #",
                    "#      #",
                    "########"
            },
            {
                    "#########",
                    "#   #   #",
                    "# . # . #",
                    "# $   $ #",
                    "#   @   #",
                    "#       #",
                    "#########"
            },
            {
                    "##########",
                    "#        #",
                    "#  .  .  #",
                    "#  $  $  #",
                    "#   @    #",
                    "#  $  .  #",
                    "#        #",
                    "##########"
            },
            {
                    "#########",
                    "#       #",
                    "#  . .  #",
                    "#  $ $  #",
                    "#   #   #",
                    "#  $ .  #",
                    "#   @   #",
                    "#########"
            },
            {
                    "##########",
                    "#   #    #",
                    "# . # .  #",
                    "# $   $  #",
                    "#   #    #",
                    "# . #    #",
                    "# $   @  #",
                    "#        #",
                    "##########"
            },
            {
                    "##########",
                    "#        #",
                    "#  . .   #",
                    "#  $ $   #",
                    "#   ##   #",
                    "#  $ .   #",
                    "#   @    #",
                    "#        #",
                    "##########"
            },
            {
                    "###########",
                    "#         #",
                    "# . . . . #",
                    "# $ $ $ $ #",
                    "#    @    #",
                    "#   $ .   #",
                    "#         #",
                    "###########"
            }
    };

    private static final int[] PAR = {1, 8, 10, 13, 17, 17, 20, 20};

    private enum State { PLAYING, LEVEL_COMPLETE, ALL_COMPLETE }

    private static final class Snapshot {
        final int playerX;
        final int playerY;
        final boolean[][] boxes;
        final int steps;

        Snapshot(int playerX, int playerY, boolean[][] boxes, int steps) {
            this.playerX = playerX;
            this.playerY = playerY;
            this.boxes = boxes;
            this.steps = steps;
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

    private boolean[][] walls;
    private boolean[][] targets;
    private boolean[][] boxes;
    private int playerX;
    private int playerY;
    private int facing = 1;
    private int cols;
    private int rows;
    private int boardX;
    private int boardY;
    private int levelIndex;
    private int steps;
    private int totalSteps;
    private int score;
    private int best;
    private int lastBonus;
    private int lastStars;
    private int totalStars;
    private boolean newRecord;
    private State state = State.PLAYING;
    private long levelCompleteAt;

    public SokobanScreen(Runnable exitToMenu) {
        super(W, H);
        this.exitToMenu = exitToMenu;
        this.best = HighScores.best(SCORE_KEY);
        this.frameTimer = new Timer(33, event -> {
            updateParticles();
            repaint();
        });
        this.frameTimer.setCoalesce(true);
        installKeys();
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
    }

    private void installKeys() {
        bind(KeyEvent.VK_LEFT, "left", () -> tryMove(-1, 0));
        bind(KeyEvent.VK_A, "a", () -> tryMove(-1, 0));
        bind(KeyEvent.VK_RIGHT, "right", () -> tryMove(1, 0));
        bind(KeyEvent.VK_D, "d", () -> tryMove(1, 0));
        bind(KeyEvent.VK_UP, "up", () -> tryMove(0, -1));
        bind(KeyEvent.VK_W, "w", () -> tryMove(0, -1));
        bind(KeyEvent.VK_DOWN, "down", () -> tryMove(0, 1));
        bind(KeyEvent.VK_S, "s", () -> tryMove(0, 1));
        bind(KeyEvent.VK_U, "undo", this::undo);
        bind(KeyEvent.VK_R, "restart", this::restart);
        bind(KeyEvent.VK_N, "new-game", this::newGame);
        bind(KeyEvent.VK_ENTER, "enter", this::advance);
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
        levelIndex = 0;
        score = 0;
        steps = 0;
        totalSteps = 0;
        totalStars = 0;
        lastStars = 0;
        newRecord = false;
        state = State.PLAYING;
        particles.clear();
        undo.clear();
        loadLevel(0);
    }

    private void restart() {
        if (state == State.ALL_COMPLETE) {
            newGame();
            return;
        }
        if (state != State.PLAYING) {
            return;
        }
        loadLevel(levelIndex);
        SoundFx.play("click");
    }

    private void advance() {
        if (state == State.LEVEL_COMPLETE) {
            loadLevel(levelIndex + 1);
            SoundFx.play("click");
        } else if (state == State.ALL_COMPLETE) {
            newGame();
        }
    }

    private void loadLevel(int index) {
        levelIndex = index;
        String[] map = LEVELS[index];
        rows = map.length;
        cols = map[0].length();
        for (String line : map) {
            cols = Math.max(cols, line.length());
        }
        walls = new boolean[rows][cols];
        targets = new boolean[rows][cols];
        boxes = new boolean[rows][cols];
        playerX = 1;
        playerY = 1;
        facing = 1;
        for (int y = 0; y < rows; y++) {
            String line = map[y];
            for (int x = 0; x < cols; x++) {
                char c = x < line.length() ? line.charAt(x) : ' ';
                switch (c) {
                    case '#' -> walls[y][x] = true;
                    case '.' -> targets[y][x] = true;
                    case '$' -> boxes[y][x] = true;
                    case '*' -> {
                        boxes[y][x] = true;
                        targets[y][x] = true;
                    }
                    case '@' -> {
                        playerX = x;
                        playerY = y;
                    }
                    case '+' -> {
                        playerX = x;
                        playerY = y;
                        targets[y][x] = true;
                    }
                    default -> {
                    }
                }
            }
        }
        boardX = (W - cols * TILE) / 2;
        boardY = CONTENT_TOP + (CONTENT_HEIGHT - rows * TILE) / 2;
        steps = 0;
        undo.clear();
        particles.clear();
        state = State.PLAYING;
        levelCompleteAt = System.nanoTime();
        repaint();
    }

    private void tryMove(int dx, int dy) {
        if (state != State.PLAYING) {
            return;
        }
        facing = dx < 0 ? 0 : dx > 0 ? 1 : dy < 0 ? 2 : 3;
        int nx = playerX + dx;
        int ny = playerY + dy;
        if (!isInside(nx, ny) || walls[ny][nx]) {
            SoundFx.play("bump");
            return;
        }

        if (boxes[ny][nx]) {
            int bx = nx + dx;
            int by = ny + dy;
            if (!isInside(bx, by) || walls[by][bx] || boxes[by][bx]) {
                SoundFx.play("bump");
                return;
            }
            pushUndo();
            boxes[ny][nx] = false;
            boxes[by][bx] = true;
            playerX = nx;
            playerY = ny;
            steps++;
            spawnPushParticles(bx, by);
            if (targets[by][bx]) {
                SoundFx.play("match");
            } else {
                SoundFx.play("place");
            }
            checkComplete();
        } else {
            pushUndo();
            playerX = nx;
            playerY = ny;
            steps++;
            SoundFx.play("move");
        }
        repaint();
    }

    private boolean isInside(int x, int y) {
        return x >= 0 && y >= 0 && x < cols && y < rows;
    }

    private void pushUndo() {
        undo.addLast(new Snapshot(playerX, playerY, copy(boxes), steps));
        if (undo.size() > 250) {
            undo.removeFirst();
        }
    }

    private void undo() {
        if (state != State.PLAYING || undo.isEmpty()) {
            return;
        }
        Snapshot snapshot = undo.removeLast();
        playerX = snapshot.playerX;
        playerY = snapshot.playerY;
        boxes = copy(snapshot.boxes);
        steps = snapshot.steps;
        SoundFx.play("flip");
        repaint();
    }

    private boolean[][] copy(boolean[][] source) {
        boolean[][] result = new boolean[source.length][];
        for (int i = 0; i < source.length; i++) {
            result[i] = source[i].clone();
        }
        return result;
    }

    private void checkComplete() {
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                if (targets[y][x] && !boxes[y][x]) {
                    return;
                }
            }
        }
        lastBonus = Math.max(100, 900 - steps * 10);
        lastStars = starsFor(steps);
        totalStars += lastStars;
        score += lastBonus;
        totalSteps += steps;
        levelCompleteAt = System.nanoTime();
        if (levelIndex >= LEVELS.length - 1) {
            state = State.ALL_COMPLETE;
            int previousBest = best;
            best = Math.max(best, HighScores.submit(SCORE_KEY, score));
            newRecord = score > previousBest;
            SoundFx.play(newRecord ? "record" : "win");
            spawnConfetti();
        } else {
            state = State.LEVEL_COMPLETE;
            SoundFx.play("level");
            spawnLevelBurst();
        }
    }

    private int starsFor(int steps) {
        int par = PAR[Math.min(levelIndex, PAR.length - 1)];
        if (steps <= par) {
            return 3;
        }
        if (steps <= par + 6) {
            return 2;
        }
        return 1;
    }

    private void drawStars(Graphics2D g, double cx, double y, int filled, double size) {
        for (int i = 0; i < 3; i++) {
            double x = cx + (i - 1) * (size + 10);
            Path2D.Double star = new Path2D.Double();
            for (int j = 0; j < 10; j++) {
                double angle = -Math.PI / 2 + j * Math.PI / 5;
                double radius = j % 2 == 0 ? size : size * 0.45;
                double px = x + Math.cos(angle) * radius;
                double py = y + Math.sin(angle) * radius;
                if (j == 0) {
                    star.moveTo(px, py);
                } else {
                    star.lineTo(px, py);
                }
            }
            star.closePath();
            if (i < filled) {
                g.setPaint(new GradientPaint(
                        (float) (x - size), (float) (y - size), new Color(254, 240, 138),
                        (float) x, (float) (y + size), new Color(245, 158, 11)));
                g.fill(star);
                g.setColor(Theme.alpha(Theme.YELLOW, 120));
                g.setStroke(new BasicStroke(1f));
                g.draw(star);
            } else {
                g.setColor(new Color(255, 255, 255, 22));
                g.fill(star);
                g.setColor(new Color(255, 255, 255, 60));
                g.setStroke(new BasicStroke(1f));
                g.draw(star);
            }
        }
    }

    private void spawnPushParticles(int boxX, int boxY) {
        double cx = boardX + boxX * TILE + TILE / 2.0;
        double cy = boardY + boxY * TILE + TILE / 2.0;
        for (int i = 0; i < 7; i++) {
            Particle particle = new Particle();
            double angle = random.nextDouble() * Math.PI * 2;
            double speed = 15 + random.nextDouble() * 70;
            particle.x = cx;
            particle.y = cy + TILE * 0.32;
            particle.vx = Math.cos(angle) * speed;
            particle.vy = -10 - random.nextDouble() * 40;
            particle.gravity = 150;
            particle.size = 2 + random.nextDouble() * 3;
            particle.maxLife = 0.3 + random.nextDouble() * 0.35;
            particle.life = particle.maxLife;
            particle.color = targetColor(boxX, boxY);
            particles.add(particle);
        }
    }

    private Color targetColor(int x, int y) {
        return targets[y][x] ? Theme.GREEN : Theme.ORANGE;
    }

    private void spawnLevelBurst() {
        double cx = boardX + cols * TILE / 2.0;
        double cy = boardY + rows * TILE / 2.0;
        for (int i = 0; i < 50; i++) {
            Particle particle = new Particle();
            double angle = random.nextDouble() * Math.PI * 2;
            double speed = 40 + random.nextDouble() * 200;
            particle.x = cx;
            particle.y = cy;
            particle.vx = Math.cos(angle) * speed;
            particle.vy = Math.sin(angle) * speed - 40;
            particle.gravity = 180;
            particle.size = 2.5 + random.nextDouble() * 4;
            particle.maxLife = 0.6 + random.nextDouble() * 0.8;
            particle.life = particle.maxLife;
            Color[] colors = {Theme.ORANGE, Theme.GREEN, Theme.YELLOW, Theme.CYAN};
            particle.color = colors[random.nextInt(colors.length)];
            particles.add(particle);
        }
    }

    private void spawnConfetti() {
        for (int i = 0; i < 100; i++) {
            Particle particle = new Particle();
            particle.x = boardX - 20 + random.nextDouble() * (cols * TILE + 40);
            particle.y = boardY + random.nextDouble() * 100;
            particle.vx = (random.nextDouble() - 0.5) * 160;
            particle.vy = 20 + random.nextDouble() * 120;
            particle.gravity = 150;
            particle.size = 3 + random.nextDouble() * 4;
            particle.maxLife = 1.2 + random.nextDouble() * 1.2;
            particle.life = particle.maxLife;
            Color[] colors = {Theme.ORANGE, Theme.GREEN, Theme.YELLOW, Theme.CYAN, Theme.PINK};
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
        g.drawString("推箱子", 48, 52);

        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.ORANGE, 220));
        g.drawString("SOKOBAN  ·  把所有箱子推到目标点", 50, 74);

        g.setColor(Theme.alpha(Theme.ORANGE, 170));
        g.fill(Theme.round(48, 84, 42, 3, 1.5));

        hudPill(g, 528, 22, 118, 54, "关卡",
                (levelIndex + 1) + "/" + LEVELS.length, Theme.ORANGE);
        hudPill(g, 656, 22, 118, 54, "步数", String.valueOf(steps), Theme.TEXT);
        hudPill(g, 784, 22, 118, 54, "累计得分", String.valueOf(score), Theme.YELLOW);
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
        double boardW = cols * TILE;
        double boardH = rows * TILE;
        double panelX = boardX - 18;
        double panelY = boardY - 18;
        double panelW = boardW + 36;
        double panelH = boardH + 36;
        Shape panel = Theme.round(panelX, panelY, panelW, panelH, 24);
        g.setColor(new Color(0, 0, 0, 95));
        g.fill(Theme.round(panelX, panelY + 9, panelW, panelH, 24));
        g.setPaint(new GradientPaint(
                (float) panelX, (float) panelY, new Color(33, 34, 41),
                (float) panelX, (float) (panelY + panelH), new Color(19, 21, 27)));
        g.fill(panel);
        g.setColor(Theme.alpha(Theme.ORANGE, 55));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(panel);

        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                double cellX = boardX + x * TILE;
                double cellY = boardY + y * TILE;
                if (walls[y][x]) {
                    drawWall(g, cellX, cellY);
                    continue;
                }
                g.setColor((x + y) % 2 == 0
                        ? new Color(255, 255, 255, 9)
                        : new Color(255, 255, 255, 4));
                g.fillRect((int) cellX, (int) cellY, TILE, TILE);
                g.setColor(new Color(255, 255, 255, 8));
                g.setStroke(new BasicStroke(1f));
                g.drawRect((int) cellX, (int) cellY, TILE, TILE);
                if (targets[y][x]) {
                    drawTarget(g, cellX, cellY, now);
                }
            }
        }

        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                if (boxes[y][x]) {
                    drawBox(g, boardX + x * TILE, boardY + y * TILE, targets[y][x], now);
                }
            }
        }

        drawPlayer(g, boardX + playerX * TILE, boardY + playerY * TILE, now);

        for (Particle particle : particles) {
            double ratio = Math.max(0, particle.life / particle.maxLife);
            g.setColor(Theme.alpha(particle.color, (int) (ratio * 210)));
            double size = particle.size * (0.55 + ratio * 0.45);
            g.fill(new Ellipse2D.Double(
                    particle.x - size / 2, particle.y - size / 2, size, size));
        }
    }

    private void drawWall(Graphics2D g, double x, double y) {
        Shape wall = Theme.round(x + 2.5, y + 2.5, TILE - 5, TILE - 5, 8);
        g.setPaint(new GradientPaint(
                (float) x, (float) y, new Color(79, 75, 88),
                (float) x, (float) (y + TILE), new Color(43, 42, 52)));
        g.fill(wall);
        g.setColor(new Color(255, 255, 255, 32));
        g.setStroke(new BasicStroke(1f));
        g.draw(wall);
        g.setColor(new Color(255, 255, 255, 30));
        g.fill(Theme.round(x + 8, y + 8, TILE - 16, 4, 2));
        g.setColor(new Color(0, 0, 0, 45));
        g.fill(Theme.round(x + 8, y + TILE - 13, TILE - 16, 3, 1.5));
    }

    private void drawTarget(Graphics2D g, double x, double y, long now) {
        double cx = x + TILE / 2.0;
        double cy = y + TILE / 2.0;
        double pulse = 0.86 + 0.14 * Math.sin(now / 380_000_000.0);
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(cx, cy),
                (float) (TILE * 0.34 * pulse),
                new float[]{0f, 1f},
                new Color[]{Theme.alpha(Theme.GREEN, 60), Theme.alpha(Theme.GREEN, 0)}));
        g.fill(Theme.circle(cx, cy, TILE * 0.34 * pulse));
        g.setColor(Theme.alpha(Theme.GREEN, 110));
        g.setStroke(new BasicStroke(1.6f));
        g.draw(Theme.circle(cx, cy, TILE * 0.17));
        g.setColor(Theme.alpha(Theme.GREEN, 90));
        g.fill(Theme.circle(cx, cy, TILE * 0.06));
    }

    private void drawBox(Graphics2D g, double x, double y, boolean onTarget, long now) {
        double inset = 8;
        Shape box = Theme.round(x + inset, y + inset, TILE - inset * 2, TILE - inset * 2, 9);
        if (onTarget) {
            g.setPaint(new RadialGradientPaint(
                    new Point2D.Double(x + TILE / 2, y + TILE / 2),
                    (float) (TILE * 0.55),
                    new float[]{0f, 1f},
                    new Color[]{Theme.alpha(Theme.GREEN, 65), Theme.alpha(Theme.GREEN, 0)}));
            g.fill(Theme.circle(x + TILE / 2, y + TILE / 2, TILE * 0.55));
            g.setPaint(new GradientPaint(
                    (float) x, (float) y, new Color(134, 239, 172),
                    (float) x, (float) (y + TILE), new Color(22, 163, 74)));
        } else {
            g.setPaint(new GradientPaint(
                    (float) x, (float) y, new Color(253, 186, 116),
                    (float) x, (float) (y + TILE), new Color(194, 65, 12)));
        }
        g.fill(box);
        g.setColor(new Color(80, 35, 12, 160));
        g.setStroke(new BasicStroke(1.6f));
        g.draw(box);
        g.setColor(new Color(255, 255, 255, 55));
        g.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        double pad = TILE * 0.28;
        g.drawLine((int) (x + pad), (int) (y + pad), (int) (x + TILE - pad), (int) (y + TILE - pad));
        g.drawLine((int) (x + TILE - pad), (int) (y + pad), (int) (x + pad), (int) (y + TILE - pad));
        g.setColor(new Color(255, 255, 255, 65));
        g.fill(Theme.round(x + inset + 6, y + inset + 5, TILE - inset * 2 - 12, 4, 2));
        if (onTarget) {
            g.setColor(new Color(240, 253, 244, 200));
            g.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.drawLine((int) (x + TILE * 0.38), (int) (y + TILE * 0.5),
                    (int) (x + TILE * 0.47), (int) (y + TILE * 0.6));
            g.drawLine((int) (x + TILE * 0.47), (int) (y + TILE * 0.6),
                    (int) (x + TILE * 0.65), (int) (y + TILE * 0.38));
        }
    }

    private void drawPlayer(Graphics2D g, double x, double y, long now) {
        double cx = x + TILE / 2.0;
        double cy = y + TILE / 2.0;
        double radius = TILE * 0.3;
        g.setColor(new Color(0, 0, 0, 70));
        g.fill(Theme.circle(cx + 2, cy + 4, radius));
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(cx - radius * 0.35, cy - radius * 0.4),
                (float) (radius * 1.6),
                new float[]{0f, 0.65f, 1f},
                new Color[]{new Color(165, 243, 252), new Color(34, 211, 238), new Color(8, 145, 178)}));
        g.fill(Theme.circle(cx, cy, radius));
        g.setColor(new Color(255, 255, 255, 110));
        g.setStroke(new BasicStroke(1.2f));
        g.draw(Theme.circle(cx, cy, radius));

        double eyeOffsetX = facing == 0 ? -radius * 0.24 : facing == 1 ? radius * 0.24 : 0;
        double eyeOffsetY = facing == 2 ? -radius * 0.22 : facing == 3 ? radius * 0.18 : 0;
        double perpX = facing == 0 || facing == 1 ? 0 : 1;
        double perpY = facing == 0 || facing == 1 ? 1 : 0;
        double ex = cx + eyeOffsetX;
        double ey = cy + eyeOffsetY;
        g.setColor(new Color(248, 252, 255));
        g.fill(Theme.circle(ex + perpX * radius * 0.32, ey + perpY * radius * 0.32, radius * 0.18));
        g.fill(Theme.circle(ex - perpX * radius * 0.32, ey - perpY * radius * 0.32, radius * 0.18));
        g.setColor(new Color(8, 47, 73));
        g.fill(Theme.circle(ex + perpX * radius * 0.32 + eyeOffsetX * 0.3,
                ey + perpY * radius * 0.32 + eyeOffsetY * 0.3, radius * 0.09));
        g.fill(Theme.circle(ex - perpX * radius * 0.32 + eyeOffsetX * 0.3,
                ey - perpY * radius * 0.32 + eyeOffsetY * 0.3, radius * 0.09));

        double pulse = 0.75 + 0.25 * Math.sin(now / 400_000_000.0);
        g.setColor(Theme.alpha(Theme.CYAN, (int) (50 + pulse * 40)));
        g.setStroke(new BasicStroke(1.5f));
        g.draw(Theme.circle(cx, cy, radius + 4));
    }

    private void drawOverlay(Graphics2D g) {
        if (state == State.PLAYING) {
            return;
        }
        double boardW = cols * TILE;
        double boardH = rows * TILE;
        Shape board = Theme.round(boardX - 18, boardY - 18, boardW + 36, boardH + 36, 24);
        g.setColor(new Color(4, 7, 12, 175));
        g.fill(board);
        Color accent = state == State.ALL_COMPLETE ? Theme.YELLOW : Theme.GREEN;

        double cardW = 470;
        double cardH = 282;
        double cardX = (W - cardW) / 2.0;
        double cardY = (H - cardH) / 2.0 - 10;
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

        double cx = W / 2.0;
        if (state == State.LEVEL_COMPLETE) {
            g.setFont(Theme.bold(32));
            g.setColor(Theme.GREEN);
            Theme.drawCentered(g, "第 " + (levelIndex + 1) + " 关完成！", cx, cardY + 54);
            drawStars(g, cx, cardY + 92, lastStars, 15);
            g.setFont(Theme.regular(13));
            g.setColor(Theme.alpha(Theme.MUTED, 235));
            Theme.drawCentered(g, steps + " 步  ·  三星线 " + PAR[levelIndex]
                    + " 步  ·  本关奖励", cx, cardY + 122);
            g.setFont(Theme.bold(32));
            g.setColor(Theme.YELLOW);
            Theme.drawCentered(g, "+" + lastBonus + " 分", cx, cardY + 158);
            g.setFont(Theme.regular(12));
            g.setColor(Theme.alpha(Theme.MUTED, 235));
            Theme.drawCentered(g, "累计得分 " + score + "  ·  星星 " + totalStars
                    + " / " + (LEVELS.length * 3), cx, cardY + 184);
            g.setFont(Theme.bold(16));
            g.setColor(Theme.GREEN);
            Theme.drawCentered(g, "按 Enter 进入第 " + (levelIndex + 2) + " 关", cx, cardY + 220);
            g.setFont(Theme.regular(11));
            g.setColor(Theme.alpha(Theme.DIM, 255));
            Theme.drawCentered(g, "Esc 返回菜单", cx, cardY + 250);
        } else {
            g.setFont(Theme.bold(32));
            g.setColor(Theme.YELLOW);
            Theme.drawCentered(g, "全部通关！", cx, cardY + 54);
            g.setFont(Theme.regular(13));
            g.setColor(Theme.alpha(Theme.MUTED, 235));
            Theme.drawCentered(g, LEVELS.length + " 关全部完成  ·  共 " + totalSteps + " 步",
                    cx, cardY + 84);
            drawStars(g, cx, cardY + 116, totalStars >= LEVELS.length * 2 ? 3
                    : totalStars >= LEVELS.length ? 2 : 1, 15);
            g.setFont(Theme.bold(38));
            g.setColor(Theme.TEXT);
            Theme.drawCentered(g, String.valueOf(score), cx, cardY + 158);
            g.setFont(Theme.regular(12));
            g.setColor(Theme.alpha(Theme.MUTED, 235));
            Theme.drawCentered(g, "星星 " + totalStars + " / " + (LEVELS.length * 3)
                    + "  ·  " + (newRecord ? "新纪录！最高分 " : "最高分 ") + best,
                    cx, cardY + 184);
            g.setFont(Theme.bold(16));
            g.setColor(Theme.YELLOW);
            Theme.drawCentered(g, "按 R 再来一次", cx, cardY + 224);
            g.setFont(Theme.regular(11));
            g.setColor(Theme.alpha(Theme.DIM, 255));
            Theme.drawCentered(g, "Esc 返回菜单", cx, cardY + 252);
        }
    }

    private void drawFooter(Graphics2D g) {
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.MUTED, 190));
        Theme.drawCentered(g,
                "↑↓←→ / WASD  移动     U  撤销     R  重来本关     N  新游戏     Esc  菜单",
                W / 2.0, 778);

        g.setFont(Theme.regular(10));
        g.setColor(Theme.alpha(Theme.DIM, 130));
        Theme.drawRight(g, "最高分 " + best, 912, 778);
    }
}
