package com.game.snake;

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
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Random;

/**
 * A polished take on the arcade classic: smooth rounded snake, glowing food,
 * particles, progressive speed, pause and a persistent high score.
 */
public final class SnakeScreen extends ScaledScreen {

    private static final int W = 960;
    private static final int H = 800;
    private static final int COLS = 26;
    private static final int ROWS = 26;
    private static final int CELL = 25;
    private static final int BOARD = COLS * CELL;
    private static final int BOARD_X = (W - BOARD) / 2;
    private static final int BOARD_Y = 100;
    private static final int BASE_DELAY = 132;
    private static final int MIN_DELAY = 62;
    private static final String SCORE_KEY = "snake";

    private enum State { READY, RUNNING, PAUSED, GAME_OVER }

    private enum Dir {
        UP(0, -1), DOWN(0, 1), LEFT(-1, 0), RIGHT(1, 0);

        final int dx;
        final int dy;

        Dir(int dx, int dy) {
            this.dx = dx;
            this.dy = dy;
        }

        Dir opposite() {
            return switch (this) {
                case UP -> DOWN;
                case DOWN -> UP;
                case LEFT -> RIGHT;
                case RIGHT -> LEFT;
            };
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
    private final LinkedList<Point2D.Double> snake = new LinkedList<>();
    private final ArrayDeque<Dir> turnQueue = new ArrayDeque<>();
    private final List<Particle> particles = new ArrayList<>();
    private final Random random = new Random();
    private final Random fxRandom = new Random();
    private final Timer logicTimer;
    private final Timer renderTimer;

    private State state = State.READY;
    private Dir direction = Dir.RIGHT;
    private Point2D.Double food = new Point2D.Double(18, 13);
    private int score;
    private int eaten;
    private int best;
    private boolean newRecord;
    private boolean boardFull;
    private Point2D.Double bonusFood;
    private long bonusUntil;
    private int combo = 1;
    private long comboUntil;
    private boolean wrapMode;
    private final List<FloatText> floatTexts = new ArrayList<>();
    private long shakeUntil;
    private long lastRender;

    public SnakeScreen(Runnable exitToMenu) {
        super(W, H);
        this.exitToMenu = exitToMenu;
        this.best = HighScores.best(SCORE_KEY);
        this.logicTimer = new Timer(BASE_DELAY, event -> tick());
        this.logicTimer.setCoalesce(true);
        this.renderTimer = new Timer(16, event -> {
            updateEffects();
            repaint();
        });
        this.renderTimer.setCoalesce(true);
        installKeys();
        restart();
    }

    @Override
    public void activate() {
        renderTimer.start();
        if (state == State.RUNNING) {
            logicTimer.start();
        }
        SwingUtilities.invokeLater(this::requestFocusInWindow);
        repaint();
    }

    @Override
    public void deactivate() {
        if (state == State.RUNNING) {
            state = State.PAUSED;
        }
        logicTimer.stop();
        renderTimer.stop();
        if (score > 0) {
            best = Math.max(best, HighScores.submit(SCORE_KEY, score));
        }
    }

    private void installKeys() {
        bind(KeyEvent.VK_LEFT, "left", () -> turn(Dir.LEFT));
        bind(KeyEvent.VK_A, "a", () -> turn(Dir.LEFT));
        bind(KeyEvent.VK_RIGHT, "right", () -> turn(Dir.RIGHT));
        bind(KeyEvent.VK_D, "d", () -> turn(Dir.RIGHT));
        bind(KeyEvent.VK_UP, "up", () -> turn(Dir.UP));
        bind(KeyEvent.VK_W, "w", () -> turn(Dir.UP));
        bind(KeyEvent.VK_DOWN, "down", () -> turn(Dir.DOWN));
        bind(KeyEvent.VK_S, "s", () -> turn(Dir.DOWN));
        bind(KeyEvent.VK_SPACE, "space", this::handleSpace);
        bind(KeyEvent.VK_M, "wrap", this::toggleWrap);
        bind(KeyEvent.VK_ENTER, "enter", this::handleEnter);
        bind(KeyEvent.VK_R, "restart", this::restart);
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

    private void restart() {
        if (score > 0) {
            best = Math.max(best, HighScores.submit(SCORE_KEY, score));
        }
        logicTimer.stop();
        turnQueue.clear();
        snake.clear();
        particles.clear();
        int centerX = COLS / 2;
        int centerY = ROWS / 2;
        for (int i = 0; i < 4; i++) {
            snake.add(new Point2D.Double(centerX - i, centerY));
        }
        direction = Dir.RIGHT;
        score = 0;
        eaten = 0;
        newRecord = false;
        boardFull = false;
        bonusFood = null;
        bonusUntil = 0;
        combo = 1;
        comboUntil = 0;
        floatTexts.clear();
        shakeUntil = 0;
        lastRender = 0;
        state = State.READY;
        spawnFood();
        logicTimer.setDelay(delay());
        repaint();
    }

    private void toggleWrap() {
        if (state == State.READY) {
            wrapMode = !wrapMode;
            SoundFx.play("click");
            repaint();
        }
    }

    private void handleSpace() {
        switch (state) {
            case READY -> startRunning();
            case RUNNING -> {
                state = State.PAUSED;
                logicTimer.stop();
            }
            case PAUSED -> {
                state = State.RUNNING;
                logicTimer.start();
            }
            case GAME_OVER -> restart();
        }
    }

    private void handleEnter() {
        switch (state) {
            case READY -> startRunning();
            case PAUSED -> {
                state = State.RUNNING;
                logicTimer.start();
            }
            case GAME_OVER -> restart();
            case RUNNING -> {
            }
        }
    }

    private void startRunning() {
        if (state != State.READY) {
            return;
        }
        state = State.RUNNING;
        logicTimer.setDelay(delay());
        logicTimer.start();
        SoundFx.play("start");
    }

    private void turn(Dir next) {
        if (state == State.READY) {
            if (next != direction) {
                rebuildBody(next);
            }
            direction = next;
            startRunning();
            return;
        }
        if (state != State.RUNNING) {
            return;
        }
        Dir last = turnQueue.peekLast();
        if (last == null) {
            last = direction;
        }
        if (next == last || next == last.opposite()) {
            return;
        }
        if (turnQueue.size() < 2) {
            turnQueue.addLast(next);
        }
    }

    private void rebuildBody(Dir next) {
        Point2D.Double head = snake.getFirst();
        snake.clear();
        for (int i = 0; i < 4; i++) {
            snake.add(new Point2D.Double(
                    head.x - next.dx * i,
                    head.y - next.dy * i));
        }
        spawnFood();
    }

    private int delay() {
        return Math.max(MIN_DELAY, BASE_DELAY - (eaten / 3) * 7);
    }

    private void tick() {
        if (state != State.RUNNING) {
            return;
        }
        if (!turnQueue.isEmpty()) {
            direction = turnQueue.removeFirst();
        }

        Point2D.Double head = snake.getFirst();
        Point2D.Double next = new Point2D.Double(head.x + direction.dx, head.y + direction.dy);
        if (wrapMode) {
            next.x = (next.x + COLS) % COLS;
            next.y = (next.y + ROWS) % ROWS;
        } else if (next.x < 0 || next.y < 0 || next.x >= COLS || next.y >= ROWS) {
            endGame(false, next);
            return;
        }

        boolean grow = sameCell(next, food);
        boolean golden = bonusFood != null && sameCell(next, bonusFood);
        boolean growing = grow || golden;
        Point2D.Double tail = snake.getLast();
        for (Point2D.Double part : snake) {
            if (sameCell(part, next) && (growing || part != tail)) {
                endGame(false, next);
                return;
            }
        }

        snake.addFirst(next);
        if (golden) {
            bonusFood = null;
            bonusUntil = 0;
            award(50, cellCenterX(next), cellCenterY(next), Theme.YELLOW);
            spawnBurst(cellCenterX(next), cellCenterY(next), 28, Theme.YELLOW);
            SoundFx.play("coin");
        } else if (grow) {
            int base = 10 + Math.min(10, eaten / 5) * 2;
            award(base, cellCenterX(next), cellCenterY(next), Theme.GREEN);
            eaten++;
            logicTimer.setDelay(delay());
            spawnBurst(cellCenterX(food), cellCenterY(food), 16, Theme.GREEN);
            SoundFx.play("eat");
            if (!spawnFood()) {
                boardFull = true;
                endGame(true, next);
                return;
            }
            if (eaten % 5 == 0) {
                spawnBonus();
            }
        } else {
            snake.removeLast();
        }
        if (bonusFood != null && System.nanoTime() > bonusUntil) {
            bonusFood = null;
            bonusUntil = 0;
        }
    }

    private void award(int base, double x, double y, Color color) {
        long now = System.nanoTime();
        if (now < comboUntil) {
            combo = Math.min(5, combo + 1);
        } else {
            combo = 1;
        }
        comboUntil = now + 2_400_000_000L;
        int gained = base * combo;
        score += gained;
        FloatText text = new FloatText();
        text.x = x;
        text.y = y - 12;
        text.text = combo > 1 ? "+" + gained + "  x" + combo : "+" + gained;
        text.color = color;
        text.start = now;
        text.end = now + 1_000_000_000L;
        floatTexts.add(text);
    }

    private void spawnBonus() {
        if (bonusFood != null) {
            return;
        }
        List<Point2D.Double> free = new ArrayList<>();
        for (int y = 0; y < ROWS; y++) {
            for (int x = 0; x < COLS; x++) {
                Point2D.Double cell = new Point2D.Double(x, y);
                if (!occupied(cell) && !sameCell(cell, food)) {
                    free.add(cell);
                }
            }
        }
        if (free.isEmpty()) {
            return;
        }
        bonusFood = free.get(random.nextInt(free.size()));
        bonusUntil = System.nanoTime() + 7_000_000_000L;
        FloatText text = new FloatText();
        text.x = cellCenterX(bonusFood);
        text.y = cellCenterY(bonusFood) - 18;
        text.text = "金果！";
        text.color = Theme.YELLOW;
        text.start = System.nanoTime();
        text.end = text.start + 1_100_000_000L;
        floatTexts.add(text);
    }

    private boolean spawnFood() {
        int avoided = bonusFood == null ? 0 : 1;
        int free = COLS * ROWS - snake.size() - avoided;
        if (free <= 0) {
            return false;
        }
        int pick = random.nextInt(free);
        for (int y = 0; y < ROWS; y++) {
            for (int x = 0; x < COLS; x++) {
                Point2D.Double candidate = new Point2D.Double(x, y);
                if (occupied(candidate)
                        || (bonusFood != null && sameCell(candidate, bonusFood))) {
                    continue;
                }
                if (pick-- == 0) {
                    food = candidate;
                    return true;
                }
            }
        }
        return false;
    }

    private boolean occupied(Point2D.Double cell) {
        for (Point2D.Double part : snake) {
            if (sameCell(part, cell)) {
                return true;
            }
        }
        return false;
    }

    private static boolean sameCell(Point2D.Double a, Point2D.Double b) {
        return a.x == b.x && a.y == b.y;
    }

    private void endGame(boolean full, Point2D.Double impact) {
        boardFull = full;
        state = State.GAME_OVER;
        logicTimer.stop();
        turnQueue.clear();
        int previousBest = best;
        best = Math.max(best, HighScores.submit(SCORE_KEY, score));
        newRecord = score > 0 && score > previousBest;
        shakeUntil = System.nanoTime() + 380_000_000L;
        SoundFx.play(newRecord ? "record" : "lose");
        if (impact != null) {
            double px = Theme.clamp(impact.x, 0, COLS - 1);
            double py = Theme.clamp(impact.y, 0, ROWS - 1);
            spawnBurst(
                    BOARD_X + (px + 0.5) * CELL,
                    BOARD_Y + (py + 0.5) * CELL,
                    24, Theme.RED);
        }
        repaint();
    }

    private double cellCenterX(Point2D.Double cell) {
        return BOARD_X + (cell.x + 0.5) * CELL;
    }

    private double cellCenterY(Point2D.Double cell) {
        return BOARD_Y + (cell.y + 0.5) * CELL;
    }

    private void spawnBurst(double x, double y, int count, Color base) {
        for (int i = 0; i < count; i++) {
            Particle particle = new Particle();
            double angle = random.nextDouble() * Math.PI * 2;
            double speed = 35 + random.nextDouble() * 175;
            particle.x = x;
            particle.y = y;
            particle.vx = Math.cos(angle) * speed;
            particle.vy = Math.sin(angle) * speed - 25;
            particle.gravity = 160;
            particle.size = 2 + random.nextDouble() * 3.6;
            particle.maxLife = 0.35 + random.nextDouble() * 0.45;
            particle.life = particle.maxLife;
            particle.color = random.nextBoolean()
                    ? base
                    : Theme.mix(base, Color.WHITE, 0.55);
            particles.add(particle);
        }
    }

    private void updateEffects() {
        long now = System.nanoTime();
        double dt = lastRender == 0
                ? 1.0 / 60.0
                : Math.min(0.05, (now - lastRender) / 1_000_000_000.0);
        lastRender = now;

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
            particle.vx *= 1 - 1.1 * dt;
        }
        floatTexts.removeIf(text -> now >= text.end);
    }

    @Override
    protected void paintScreen(Graphics2D g, int width, int height, long now) {
        Theme.background(g, width, height);

        Graphics2D content = (Graphics2D) g.create();
        try {
            if (now < shakeUntil) {
                double remaining = (shakeUntil - now) / 1_000_000_000.0;
                double amplitude = 5.5 * Math.min(1.0, remaining / 0.38);
                content.translate(
                        (fxRandom.nextDouble() * 2 - 1) * amplitude,
                        (fxRandom.nextDouble() * 2 - 1) * amplitude);
            }
            drawSideLabels(content);
            drawHeader(content);
            drawBoard(content, now);
            drawParticles(content);
            drawOverlay(content, now);
            drawFooter(content);
        } finally {
            content.dispose();
        }
    }

    private void drawSideLabels(Graphics2D g) {
        Graphics2D left = (Graphics2D) g.create();
        try {
            left.translate(56, 445);
            left.rotate(-Math.PI / 2);
            left.setFont(Theme.bold(38));
            left.setColor(Theme.alpha(Theme.GREEN, 13));
            left.drawString("SNAKE", 0, 0);
        } finally {
            left.dispose();
        }

        Graphics2D right = (Graphics2D) g.create();
        try {
            right.translate(908, 545);
            right.rotate(-Math.PI / 2);
            right.setFont(Theme.bold(30));
            right.setColor(Theme.alpha(Theme.CYAN, 12));
            right.drawString("ARCADE", 0, 0);
        } finally {
            right.dispose();
        }
    }

    private void drawHeader(Graphics2D g) {
        g.setFont(Theme.bold(32));
        g.setColor(Theme.TEXT);
        g.drawString("贪吃蛇", 48, 52);

        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.GREEN, 210));
        g.drawString("SNAKE  ·  CLASSIC", 50, 74);

        g.setColor(Theme.alpha(Theme.GREEN, 170));
        g.fill(Theme.round(48, 84, 42, 3, 1.5));

        if (wrapMode) {
            Shape badge = Theme.round(290, 26, 104, 30, 10);
            g.setColor(Theme.alpha(Theme.CYAN, 32));
            g.fill(badge);
            g.setColor(Theme.alpha(Theme.CYAN, 100));
            g.draw(badge);
            g.setFont(Theme.bold(11));
            g.setColor(Theme.CYAN);
            Theme.drawCentered(g, "穿墙模式", 342, 46);
        }

        statPill(g, 620, 22, 140, 54, "得分", score, Theme.GREEN);
        statPill(g, 772, 22, 140, 54, "最高分", Math.max(best, score), Theme.TEXT);
    }

    private void statPill(Graphics2D g, double x, double y, double w, double h,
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
        Shape outer = Theme.round(BOARD_X - 7, BOARD_Y - 7, BOARD + 14, BOARD + 14, 27);
        g.setColor(new Color(0, 0, 0, 95));
        g.fill(Theme.round(BOARD_X - 7, BOARD_Y + 3, BOARD + 14, BOARD + 14, 27));
        g.setColor(new Color(23, 30, 44));
        g.fill(outer);

        Shape inner = Theme.round(BOARD_X, BOARD_Y, BOARD, BOARD, 22);
        Graphics2D board = (Graphics2D) g.create();
        try {
            board.clip(inner);
            board.setPaint(new GradientPaint(
                    (float) BOARD_X, (float) BOARD_Y, new Color(13, 20, 31),
                    (float) BOARD_X, (float) (BOARD_Y + BOARD), new Color(8, 13, 21)));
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
            for (int i = 1; i < COLS; i++) {
                int x = BOARD_X + i * CELL;
                board.drawLine(x, BOARD_Y, x, BOARD_Y + BOARD);
            }
            for (int i = 1; i < ROWS; i++) {
                int y = BOARD_Y + i * CELL;
                board.drawLine(BOARD_X, y, BOARD_X + BOARD, y);
            }
            board.setColor(new Color(255, 255, 255, 10));
            board.drawLine(BOARD_X, BOARD_Y + 1, BOARD_X + BOARD, BOARD_Y + 1);
        } finally {
            board.dispose();
        }

        g.setColor(Theme.alpha(Theme.GREEN, 70));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(inner);

        drawFood(g, now);
        drawBonus(g, now);
        drawSnake(g);
        drawFloats(g, now);
        if (combo > 1 && System.nanoTime() < comboUntil) {
            String text = "连击 x" + combo;
            g.setFont(Theme.bold(11));
            FontMetrics metrics = g.getFontMetrics();
            double width = metrics.stringWidth(text) + 24;
            Shape chip = Theme.round(BOARD_X + BOARD - width - 14, BOARD_Y + 14, width, 24, 12);
            g.setColor(new Color(8, 16, 23, 190));
            g.fill(chip);
            g.setColor(Theme.alpha(Theme.YELLOW, 110));
            g.draw(chip);
            g.setColor(Theme.YELLOW);
            Theme.drawCentered(g, text, BOARD_X + BOARD - 14 - width / 2.0, BOARD_Y + 31);
        }
    }

    private void drawBonus(Graphics2D g, long now) {
        if (bonusFood == null || now > bonusUntil) {
            return;
        }
        double x = cellCenterX(bonusFood);
        double y = cellCenterY(bonusFood);
        double pulse = 1.0 + 0.08 * Math.sin(now / 130_000_000.0);
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(x, y),
                27f,
                new float[]{0f, 0.55f, 1f},
                new Color[]{
                        Theme.alpha(Theme.YELLOW, 90),
                        Theme.alpha(Theme.ORANGE, 35),
                        Theme.alpha(Theme.ORANGE, 0)}));
        g.fill(new Ellipse2D.Double(x - 27, y - 27, 54, 54));

        double remaining = Theme.clamp((bonusUntil - now) / 7_000_000_000.0, 0, 1);
        g.setColor(Theme.alpha(Theme.YELLOW, 120));
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Arc2D.Double(x - 16, y - 16, 32, 32, 90, -360 * remaining, Arc2D.OPEN));

        Path2D.Double star = new Path2D.Double();
        for (int i = 0; i < 10; i++) {
            double angle = -Math.PI / 2 + i * Math.PI / 5;
            double radius = i % 2 == 0 ? 9.5 * pulse : 4.4 * pulse;
            double px = x + Math.cos(angle) * radius;
            double py = y + Math.sin(angle) * radius;
            if (i == 0) {
                star.moveTo(px, py);
            } else {
                star.lineTo(px, py);
            }
        }
        star.closePath();
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(x - 2, y - 3),
                11f,
                new float[]{0f, 1f},
                new Color[]{new Color(254, 249, 195), new Color(250, 204, 21)}));
        g.fill(star);
        g.setColor(new Color(146, 64, 14, 180));
        g.setStroke(new BasicStroke(1f));
        g.draw(star);
    }

    private void drawFloats(Graphics2D g, long now) {
        for (FloatText text : floatTexts) {
            double progress = Theme.clamp((now - text.start)
                    / (double) Math.max(1, text.end - text.start), 0, 1);
            g.setFont(Theme.bold(13));
            g.setColor(Theme.alpha(text.color, (int) ((1 - progress) * 230)));
            Theme.drawCentered(g, text.text, text.x, text.y - progress * 28);
        }
    }

    private void drawSnake(Graphics2D g) {
        if (snake.isEmpty()) {
            return;
        }
        List<Point2D.Double> body = new ArrayList<>(snake);
        int count = body.size();

        g.setStroke(new BasicStroke(CELL * 0.84f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(new Color(0, 0, 0, 80));
        for (int i = count - 1; i > 0; i--) {
            g.drawLine(
                    (int) Math.round(cellCenterX(body.get(i))),
                    (int) Math.round(cellCenterY(body.get(i))),
                    (int) Math.round(cellCenterX(body.get(i - 1))),
                    (int) Math.round(cellCenterY(body.get(i - 1))));
        }

        g.setStroke(new BasicStroke(CELL * 0.74f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (int i = count - 1; i > 0; i--) {
            double t = 1.0 - (i - 1) / (double) Math.max(1, count - 1);
            g.setColor(Theme.mix(new Color(18, 75, 44), Theme.GREEN, t));
            g.drawLine(
                    (int) Math.round(cellCenterX(body.get(i))),
                    (int) Math.round(cellCenterY(body.get(i))),
                    (int) Math.round(cellCenterX(body.get(i - 1))),
                    (int) Math.round(cellCenterY(body.get(i - 1))));
        }

        g.setStroke(new BasicStroke(4.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(new Color(255, 255, 255, 24));
        for (int i = count - 1; i > 0; i--) {
            g.drawLine(
                    (int) Math.round(cellCenterX(body.get(i))),
                    (int) Math.round(cellCenterY(body.get(i))),
                    (int) Math.round(cellCenterX(body.get(i - 1))),
                    (int) Math.round(cellCenterY(body.get(i - 1))));
        }

        Point2D.Double head = body.get(0);
        double hx = cellCenterX(head);
        double hy = cellCenterY(head);
        Paint headPaint = new RadialGradientPaint(
                new Point2D.Double(hx - 3, hy - 4),
                12f,
                new float[]{0f, 1f},
                new Color[]{new Color(134, 239, 172), new Color(34, 197, 94)});
        g.setPaint(headPaint);
        g.fill(new Ellipse2D.Double(hx - 11.5, hy - 11.5, 23, 23));
        g.setColor(Theme.alpha(Theme.GREEN, 65));
        g.setStroke(new BasicStroke(1.5f));
        g.draw(new Ellipse2D.Double(hx - 11.5, hy - 11.5, 23, 23));

        double px = -direction.dy;
        double py = direction.dx;
        for (int side = -1; side <= 1; side += 2) {
            double ex = hx + direction.dx * 3.4 + px * 4.5 * side;
            double ey = hy + direction.dy * 3.4 + py * 4.5 * side;
            g.setColor(new Color(245, 250, 255));
            g.fill(Theme.circle(ex, ey, 3.2));
            g.setColor(new Color(13, 25, 18));
            g.fill(Theme.circle(ex + direction.dx * 1.3, ey + direction.dy * 1.3, 1.7));
        }
    }

    private void drawFood(Graphics2D g, long now) {
        double x = cellCenterX(food);
        double y = cellCenterY(food);
        double pulse = 1.0 + 0.055 * Math.sin(now / 170_000_000.0);

        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(x, y),
                22f,
                new float[]{0f, 0.5f, 1f},
                new Color[]{
                        Theme.alpha(Theme.ORANGE, 85),
                        Theme.alpha(Theme.RED, 32),
                        Theme.alpha(Theme.RED, 0)}));
        g.fill(new Ellipse2D.Double(x - 22, y - 22, 44, 44));

        g.setColor(new Color(151, 97, 58));
        g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawLine((int) Math.round(x + 1), (int) Math.round(y - 8),
                (int) Math.round(x + 3), (int) Math.round(y - 13));

        Graphics2D leaf = (Graphics2D) g.create();
        try {
            leaf.translate(x + 6, y - 12);
            leaf.rotate(-0.55);
            leaf.setColor(new Color(74, 222, 128));
            leaf.fill(new Ellipse2D.Double(0, -2.5, 9, 5));
        } finally {
            leaf.dispose();
        }

        Paint apple = new RadialGradientPaint(
                new Point2D.Double(x - 2.5, y - 3.5),
                (float) (11.0 * pulse),
                new float[]{0f, 0.65f, 1f},
                new Color[]{
                        new Color(254, 202, 202),
                        new Color(248, 113, 113),
                        new Color(220, 38, 38)});
        g.setPaint(apple);
        g.fill(Theme.circle(x, y, 9.2 * pulse));
        g.setColor(Theme.alpha(Theme.RED, 120));
        g.setStroke(new BasicStroke(1f));
        g.draw(Theme.circle(x, y, 9.2 * pulse));

        g.setColor(new Color(255, 255, 255, 165));
        g.fill(new Ellipse2D.Double(x - 4.6, y - 5.2, 3.2, 2.3));
    }

    private void drawParticles(Graphics2D g) {
        for (Particle particle : particles) {
            double ratio = Math.max(0, particle.life / particle.maxLife);
            int alpha = (int) (ratio * 215);
            g.setColor(Theme.alpha(particle.color, alpha));
            double size = particle.size * (0.55 + ratio * 0.45);
            g.fill(new Ellipse2D.Double(
                    particle.x - size / 2, particle.y - size / 2, size, size));
        }
    }

    private void drawOverlay(Graphics2D g, long now) {
        if (state == State.RUNNING) {
            return;
        }
        if (state == State.READY) {
            drawReadyBanner(g, now);
            return;
        }
        Shape board = Theme.round(BOARD_X, BOARD_Y, BOARD, BOARD, 22);
        g.setColor(new Color(4, 7, 12, state == State.READY ? 120 : 176));
        g.fill(board);

        Color accent = switch (state) {
            case READY -> Theme.GREEN;
            case PAUSED -> Theme.CYAN;
            case GAME_OVER -> boardFull ? Theme.YELLOW : Theme.RED;
            default -> Theme.GREEN;
        };

        double cardW = 460;
        double cardH = 252;
        double cardX = BOARD_X + (BOARD - cardW) / 2.0;
        double cardY = BOARD_Y + (BOARD - cardH) / 2.0;

        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(cardX + cardW / 2, cardY + cardH / 2),
                (float) (cardW * 0.74),
                new float[]{0f, 1f},
                new Color[]{Theme.alpha(accent, 32), Theme.alpha(accent, 0)}));
        g.fill(new Ellipse2D.Double(cardX - 60, cardY - 60, cardW + 120, cardH + 120));

        Shape card = Theme.round(cardX, cardY, cardW, cardH, 22);
        g.setColor(new Color(0, 0, 0, 105));
        g.fill(Theme.round(cardX, cardY + 10, cardW, cardH, 22));
        g.setPaint(new GradientPaint(
                (float) cardX, (float) cardY, new Color(20, 27, 41, 248),
                (float) cardX, (float) (cardY + cardH), new Color(12, 17, 27, 248)));
        g.fill(card);
        g.setColor(Theme.alpha(accent, 135));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(card);

        switch (state) {
            case READY -> {
                drawCenteredTitle(g, "准备出发", cardY + 66, Theme.GREEN);
                g.setFont(Theme.regular(15));
                g.setColor(Theme.alpha(Theme.MUTED, 240));
                Theme.drawCentered(g, "吃掉果实不断成长，别撞上墙壁和自己", W / 2.0, cardY + 98);
                g.setFont(Theme.bold(18));
                g.setColor(Theme.GREEN);
                Theme.drawCentered(g, "按方向键 / WASD 开始", W / 2.0, cardY + 152);
                g.setFont(Theme.regular(12));
                g.setColor(Theme.alpha(Theme.DIM, 255));
                Theme.drawCentered(g, "空格 暂停  ·  R 重开  ·  Esc 返回菜单", W / 2.0, cardY + 210);
            }
            case PAUSED -> {
                drawCenteredTitle(g, "已暂停", cardY + 72, Theme.CYAN);
                g.setFont(Theme.regular(15));
                g.setColor(Theme.alpha(Theme.MUTED, 240));
                Theme.drawCentered(g, "休息一下，随时回来", W / 2.0, cardY + 104);
                double pulse = 0.75 + 0.25 * Math.sin(now / 400_000_000.0);
                g.setFont(Theme.bold(18));
                g.setColor(Theme.alpha(Theme.CYAN, (int) (180 + pulse * 70)));
                Theme.drawCentered(g, "按 空格 继续游戏", W / 2.0, cardY + 154);
                g.setFont(Theme.regular(12));
                g.setColor(Theme.alpha(Theme.DIM, 255));
                Theme.drawCentered(g, "R 重开  ·  Esc 返回菜单", W / 2.0, cardY + 210);
            }
            case GAME_OVER -> {
                drawCenteredTitle(g, boardFull ? "全盘通关！" : "游戏结束", cardY + 62, accent);
                g.setFont(Theme.bold(38));
                g.setColor(Theme.TEXT);
                Theme.drawCentered(g, String.valueOf(score), W / 2.0, cardY + 112);
                g.setFont(Theme.regular(13));
                g.setColor(Theme.alpha(Theme.MUTED, 235));
                Theme.drawCentered(g,
                        (newRecord ? "新纪录！最高分 " : "最高分 ") + best,
                        W / 2.0, cardY + 142);
                if (newRecord) {
                    g.setFont(Theme.bold(11));
                    String label = "NEW RECORD";
                    FontMetrics metrics = g.getFontMetrics();
                    double badgeW = metrics.stringWidth(label) + 26;
                    Shape badge = Theme.round(W / 2.0 - badgeW / 2, cardY + 154, badgeW, 22, 11);
                    g.setColor(Theme.alpha(Theme.YELLOW, 30));
                    g.fill(badge);
                    g.setColor(Theme.alpha(Theme.YELLOW, 130));
                    g.draw(badge);
                    g.setColor(Theme.YELLOW);
                    Theme.drawCentered(g, label, W / 2.0, cardY + 169);
                }
                g.setFont(Theme.bold(17));
                g.setColor(accent);
                Theme.drawCentered(g, "按 R 再来一局", W / 2.0, cardY + 207);
                g.setFont(Theme.regular(12));
                g.setColor(Theme.alpha(Theme.DIM, 255));
                Theme.drawCentered(g, "Enter 重开  ·  Esc 返回菜单", W / 2.0, cardY + 233);
            }
            default -> {
            }
        }
    }


    private void drawReadyBanner(Graphics2D g, long now) {
        double cardW = 500;
        double cardH = 192;
        double cardX = BOARD_X + (BOARD - cardW) / 2.0;
        double cardY = BOARD_Y + 36;
        g.setPaint(new java.awt.RadialGradientPaint(
                new java.awt.geom.Point2D.Double(cardX + cardW / 2, cardY + cardH / 2),
                (float) (cardW * 0.72),
                new float[]{0f, 1f},
                new Color[]{Theme.alpha(Theme.GREEN, 26), Theme.alpha(Theme.GREEN, 0)}));
        g.fill(new Ellipse2D.Double(cardX - 60, cardY - 60, cardW + 120, cardH + 120));

        Shape card = Theme.round(cardX, cardY, cardW, cardH, 20);
        g.setColor(new Color(9, 14, 23, 232));
        g.fill(card);
        g.setColor(Theme.alpha(Theme.GREEN, 110));
        g.setStroke(new BasicStroke(1.3f));
        g.draw(card);

        g.setFont(Theme.bold(30));
        g.setColor(Theme.GREEN);
        Theme.drawCentered(g, "准备出发", W / 2.0, cardY + 48);
        g.setFont(Theme.regular(14));
        g.setColor(Theme.alpha(Theme.MUTED, 240));
        Theme.drawCentered(g, "吃掉果实不断成长，别撞上墙壁和自己", W / 2.0, cardY + 76);
        double pulse = 0.72 + 0.28 * Math.sin(now / 380_000_000.0);
        g.setFont(Theme.bold(16));
        g.setColor(Theme.alpha(Theme.GREEN, (int) (165 + pulse * 80)));
        Theme.drawCentered(g, "按方向键 / WASD 开始", W / 2.0, cardY + 120);
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.DIM, 255));
        Theme.drawCentered(g, "空格 暂停  ·  M 穿墙：" + (wrapMode ? "开" : "关")
                + "  ·  R 重开  ·  Esc 返回菜单", W / 2.0, cardY + 168);
    }

    private void drawCenteredTitle(Graphics2D g, String text, double baseline, Color color) {
        g.setFont(Theme.bold(34));
        g.setColor(Theme.alpha(Color.BLACK, 110));
        Theme.drawCentered(g, text, W / 2.0 + 1.5, baseline + 2.5);
        g.setColor(color);
        Theme.drawCentered(g, text, W / 2.0, baseline);
    }

    private void drawFooter(Graphics2D g) {
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.MUTED, 190));
        Theme.drawCentered(g,
                "↑↓←→ / WASD  移动     空格  暂停     M  穿墙模式     R  重开     Esc  返回菜单",
                W / 2.0, 786);

        g.setFont(Theme.regular(10));
        g.setColor(Theme.alpha(Theme.DIM, 110));
        Theme.drawRight(g, "SNAKE", 912, 786);
    }
}
