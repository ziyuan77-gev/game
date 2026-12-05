package com.game.simon;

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
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Simon-style sequence memory with four glowing pads, synthesized notes,
 * speeding-up rounds and a persistent best score.
 */
public final class SimonScreen extends ScaledScreen {

    private static final int W = 960;
    private static final int H = 800;
    private static final int BOARD = 620;
    private static final int BOARD_X = (W - BOARD) / 2;
    private static final int BOARD_Y = 104;
    private static final int GAP = 16;
    private static final double CELL = (BOARD - GAP) / 2.0;
    private static final String SCORE_KEY = "simon";

    private enum State { READY, SHOWING, INPUT, GAME_OVER }

    private static final Color[] PAD_COLORS = {
            new Color(74, 222, 128),
            new Color(248, 113, 113),
            new Color(250, 204, 21),
            new Color(56, 189, 248)
    };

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
    private final List<Integer> sequence = new ArrayList<>();
    private final List<Particle> particles = new ArrayList<>();
    private final Random random = new Random();
    private final Random fxRandom = new Random();
    private final Timer frameTimer;

    private State state = State.READY;
    private int level = 1;
    private int score;
    private int best;
    private int showingIndex = -1;
    private int lightPad = -1;
    private int flashPad = -1;
    private int inputIndex;
    private long nextShowAt;
    private long lightUntil;
    private long flashUntil;
    private long hiddenAtThisVisit;
    private long shakeUntil;
    private boolean newRecord;

    public SimonScreen(Runnable exitToMenu) {
        super(W, H);
        this.exitToMenu = exitToMenu;
        this.best = HighScores.best(SCORE_KEY);
        this.frameTimer = new Timer(16, event -> frame());
        this.frameTimer.setCoalesce(true);
        installKeys();
        installMouse();
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    @Override
    public void activate() {
        if (hiddenAtThisVisit > 0) {
            long delta = System.currentTimeMillis() - hiddenAtThisVisit;
            if (state == State.SHOWING) {
                if (nextShowAt > 0) {
                    nextShowAt += delta;
                }
                if (lightUntil > 0) {
                    lightUntil += delta;
                }
            }
            hiddenAtThisVisit = 0;
        }
        frameTimer.start();
        SwingUtilities.invokeLater(this::requestFocusInWindow);
        repaint();
    }

    @Override
    public void deactivate() {
        frameTimer.stop();
        hiddenAtThisVisit = System.currentTimeMillis();
        if (score > best) {
            best = HighScores.submit(SCORE_KEY, score);
        }
    }

    private void installKeys() {
        bind(KeyEvent.VK_SPACE, "space", this::handleSpace);
        bind(KeyEvent.VK_ENTER, "enter", this::handleSpace);
        bind(KeyEvent.VK_R, "restart", this::newGame);
        bind(KeyEvent.VK_1, "pad-1", () -> padInput(0));
        bind(KeyEvent.VK_2, "pad-2", () -> padInput(1));
        bind(KeyEvent.VK_3, "pad-3", () -> padInput(2));
        bind(KeyEvent.VK_4, "pad-4", () -> padInput(3));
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
                int pad = padAt(point);
                if (pad < 0) {
                    return;
                }
                if (state == State.READY) {
                    startGame();
                } else if (state == State.INPUT) {
                    padInput(pad);
                }
            }
        });
    }

    private int padAt(Point2D point) {
        double x = point.getX() - BOARD_X;
        double y = point.getY() - BOARD_Y;
        if (x < 0 || y < 0 || x >= BOARD || y >= BOARD) {
            return -1;
        }
        double cx = BOARD / 2.0;
        double cy = BOARD / 2.0;
        if (Math.hypot(x - cx, y - cy) < 96) {
            return -1;
        }
        int col = x < cx ? 0 : 1;
        int row = y < cy ? 0 : 1;
        return row * 2 + col;
    }

    private void newGame() {
        if (score > best) {
            best = HighScores.submit(SCORE_KEY, score);
        }
        sequence.clear();
        particles.clear();
        state = State.READY;
        level = 1;
        score = 0;
        showingIndex = -1;
        inputIndex = 0;
        lightPad = -1;
        flashPad = -1;
        nextShowAt = 0;
        lightUntil = 0;
        flashUntil = 0;
        shakeUntil = 0;
        newRecord = false;
        repaint();
    }

    private void startGame() {
        if (state != State.READY) {
            return;
        }
        sequence.clear();
        particles.clear();
        level = 1;
        score = 0;
        newRecord = false;
        sequence.add(random.nextInt(4));
        startShowing(650);
        SoundFx.play("start");
    }

    private void startShowing(long delayMillis) {
        state = State.SHOWING;
        showingIndex = -1;
        inputIndex = 0;
        lightPad = -1;
        flashPad = -1;
        nextShowAt = System.currentTimeMillis() + delayMillis;
    }

    private void handleSpace() {
        if (state == State.READY) {
            startGame();
        } else if (state == State.GAME_OVER) {
            newGame();
            startGame();
        }
    }

    private void frame() {
        long now = System.currentTimeMillis();
        updateParticles();

        if (state == State.SHOWING) {
            if (lightPad >= 0 && now >= lightUntil) {
                lightPad = -1;
            }
            if (now >= nextShowAt && lightPad < 0) {
                showingIndex++;
                if (showingIndex < sequence.size()) {
                    lightPad = sequence.get(showingIndex);
                    int on = Math.max(150, 340 - (level - 1) * 18);
                    int gap = Math.max(90, 250 - (level - 1) * 10);
                    lightUntil = now + on;
                    nextShowAt = now + on + gap;
                    SoundFx.play("simon" + lightPad);
                    spawnPadParticles(lightPad, 5);
                } else {
                    state = State.INPUT;
                    inputIndex = 0;
                    lightPad = -1;
                    flashPad = -1;
                }
            }
        }
        if (flashPad >= 0 && now >= flashUntil) {
            flashPad = -1;
        }
        repaint();
    }

    private void padInput(int pad) {
        if (state != State.INPUT) {
            return;
        }
        long now = System.currentTimeMillis();
        flashPad = pad;
        flashUntil = now + 190;
        SoundFx.play("simon" + pad);
        spawnPadParticles(pad, 6);

        if (sequence.get(inputIndex) != pad) {
            gameOver();
            return;
        }
        inputIndex++;
        if (inputIndex >= sequence.size()) {
            score = sequence.size();
            level++;
            sequence.add(random.nextInt(4));
            SoundFx.play("match");
            spawnBurst(BOARD_X + BOARD / 2.0, BOARD_Y + BOARD / 2.0, 16,
                    PAD_COLORS[pad]);
            startShowing(560);
        }
        repaint();
    }

    private void gameOver() {
        state = State.GAME_OVER;
        int previousBest = best;
        score = Math.max(score, level - 1);
        best = Math.max(best, HighScores.submit(SCORE_KEY, score));
        newRecord = score > 0 && score > previousBest;
        shakeUntil = System.nanoTime() + 380_000_000L;
        SoundFx.play(newRecord ? "record" : "wrong");
    }

    private void spawnPadParticles(int pad, int count) {
        double cx = padX(pad) + CELL / 2.0;
        double cy = padY(pad) + CELL / 2.0;
        spawnBurst(cx, cy, count, PAD_COLORS[pad]);
    }

    private void spawnBurst(double x, double y, int count, Color color) {
        for (int i = 0; i < count; i++) {
            Particle particle = new Particle();
            double angle = random.nextDouble() * Math.PI * 2;
            double speed = 25 + random.nextDouble() * 150;
            particle.x = x;
            particle.y = y;
            particle.vx = Math.cos(angle) * speed;
            particle.vy = Math.sin(angle) * speed;
            particle.gravity = 140;
            particle.size = 2 + random.nextDouble() * 3.5;
            particle.maxLife = 0.3 + random.nextDouble() * 0.4;
            particle.life = particle.maxLife;
            particle.color = random.nextBoolean() ? color : Theme.mix(color, Color.WHITE, 0.55);
            particles.add(particle);
        }
    }

    private void updateParticles() {
        double dt = 1.0 / 60.0;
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
            particle.vx *= 1 - 0.7 * dt;
        }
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
            drawPads(content, now);
            drawHub(content, now);
            drawParticles(content);
            drawOverlay(content);
            drawFooter(content);
        } finally {
            content.dispose();
        }
    }

    private void drawHeader(Graphics2D g) {
        g.setFont(Theme.bold(32));
        g.setColor(Theme.TEXT);
        g.drawString("西蒙记忆", 48, 52);
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(new Color(45, 212, 191), 215));
        g.drawString("SIMON  ·  记住闪烁顺序", 50, 74);
        g.setColor(Theme.alpha(new Color(45, 212, 191), 170));
        g.fill(Theme.round(48, 84, 42, 3, 1.5));

        pill(g, 540, 22, 112, 54, "关卡", String.valueOf(level), Theme.TEXT);
        pill(g, 664, 22, 112, 54, "已通关", String.valueOf(score),
                new Color(45, 212, 191));
        pill(g, 788, 22, 124, 54, "最高分", String.valueOf(Math.max(best, score)),
                Theme.YELLOW);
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

    private void drawPads(Graphics2D g, long now) {
        Shape shadow = Theme.round(BOARD_X, BOARD_Y + 12, BOARD, BOARD, 32);
        g.setColor(new Color(0, 0, 0, 95));
        g.fill(shadow);
        for (int i = 0; i < 4; i++) {
            boolean active = i == lightPad || (i == flashPad && now / 1_000_000 < flashUntil);
            drawPad(g, i, active, now);
        }
    }

    private void drawPad(Graphics2D g, int index, boolean active, long now) {
        Color color = PAD_COLORS[index];
        double x = padX(index);
        double y = padY(index);
        Shape pad = Theme.round(x, y, CELL, CELL, 30);
        Color top = active ? color.brighter() : Theme.mix(color, new Color(16, 22, 33), 0.64);
        Color bottom = active ? color : Theme.mix(color, new Color(7, 11, 19), 0.78);
        if (active) {
            g.setPaint(new RadialGradientPaint(
                    new Point2D.Double(x + CELL / 2, y + CELL / 2),
                    (float) (CELL * 0.75),
                    new float[]{0f, 1f},
                    new Color[]{Theme.alpha(color, 65), Theme.alpha(color, 0)}));
            g.fill(Theme.round(x - 20, y - 20, CELL + 40, CELL + 40, 50));
        }
        g.setPaint(new GradientPaint(
                (float) x, (float) y, top,
                (float) x, (float) (y + CELL), bottom));
        g.fill(pad);
        g.setColor(active ? new Color(255, 255, 255, 180) : new Color(255, 255, 255, 35));
        g.setStroke(new BasicStroke(active ? 2.4f : 1.2f));
        g.draw(pad);
        g.setColor(active ? new Color(255, 255, 255, 115) : new Color(255, 255, 255, 25));
        g.fill(Theme.round(x + 28, y + 22, CELL - 56, 7, 3.5));
        g.fill(Theme.round(x + 28, y + CELL - 30, CELL - 56, 5, 2.5));

        if (active) {
            g.setColor(new Color(255, 255, 255, 60));
            g.setFont(Theme.bold(22));
            Theme.drawCentered(g, String.valueOf(index + 1),
                    x + CELL / 2, y + CELL / 2 + 8);
        }
    }

    private void drawHub(Graphics2D g, long now) {
        double cx = BOARD_X + BOARD / 2.0;
        double cy = BOARD_Y + BOARD / 2.0;
        double radius = 88;
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(cx, cy),
                (float) (radius * 1.5),
                new float[]{0f, 1f},
                new Color[]{Theme.alpha(new Color(45, 212, 191), 30), Theme.alpha(new Color(45, 212, 191), 0)}));
        g.fill(Theme.circle(cx, cy, radius * 1.5));
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(cx - 12, cy - 14),
                (float) radius,
                new float[]{0f, 1f},
                new Color[]{new Color(30, 42, 58), new Color(8, 12, 20)}));
        g.fill(Theme.circle(cx, cy, radius));
        g.setColor(Theme.alpha(new Color(45, 212, 191), 95));
        g.setStroke(new BasicStroke(2f));
        g.draw(Theme.circle(cx, cy, radius));

        g.setFont(Theme.bold(18));
        g.setColor(Theme.TEXT);
        Theme.drawCentered(g, "SIMON", cx, cy - 22);

        String status;
        Color color;
        switch (state) {
            case READY -> {
                status = "点击开始";
                color = new Color(45, 212, 191);
            }
            case SHOWING -> {
                status = "观察…";
                color = Theme.YELLOW;
            }
            case INPUT -> {
                status = "轮到你了";
                color = Theme.GREEN;
            }
            default -> {
                status = "游戏结束";
                color = Theme.RED;
            }
        }
        g.setFont(Theme.bold(15));
        g.setColor(color);
        Theme.drawCentered(g, status, cx, cy + 6);

        if (state == State.INPUT && !sequence.isEmpty()) {
            int total = sequence.size();
            double dotRadius = 2.5;
            double spacing = 10;
            double startX = cx - (total - 1) * spacing / 2.0;
            for (int i = 0; i < total; i++) {
                g.setColor(i < inputIndex
                        ? new Color(45, 212, 191)
                        : new Color(255, 255, 255, 35));
                g.fill(Theme.circle(startX + i * spacing, cy + 30, dotRadius));
            }
        }
    }

    private void drawParticles(Graphics2D g) {
        for (Particle particle : particles) {
            double ratio = Math.max(0, particle.life / particle.maxLife);
            g.setColor(Theme.alpha(particle.color, (int) (ratio * 215)));
            double size = particle.size * (0.55 + ratio * 0.45);
            g.fill(new Ellipse2D.Double(
                    particle.x - size / 2, particle.y - size / 2, size, size));
        }
    }

    private void drawOverlay(Graphics2D g) {
        if (state != State.GAME_OVER) {
            return;
        }
        Shape board = Theme.round(BOARD_X, BOARD_Y, BOARD, BOARD, 32);
        g.setColor(new Color(4, 7, 12, 175));
        g.fill(board);
        double cardW = 440;
        double cardH = 252;
        double cardX = BOARD_X + (BOARD - cardW) / 2.0;
        double cardY = BOARD_Y + (BOARD - cardH) / 2.0;
        Shape card = Theme.round(cardX, cardY, cardW, cardH, 22);
        g.setColor(new Color(0, 0, 0, 110));
        g.fill(Theme.round(cardX, cardY + 10, cardW, cardH, 22));
        g.setPaint(new GradientPaint(
                (float) cardX, (float) cardY, new Color(20, 27, 41, 248),
                (float) cardX, (float) (cardY + cardH), new Color(11, 17, 27, 248)));
        g.fill(card);
        g.setColor(Theme.alpha(Theme.RED, 135));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(card);
        double cx = BOARD_X + BOARD / 2.0;

        g.setFont(Theme.bold(32));
        g.setColor(Theme.RED);
        Theme.drawCentered(g, "顺序错误！", cx, cardY + 64);
        g.setFont(Theme.bold(38));
        g.setColor(Theme.TEXT);
        Theme.drawCentered(g, String.valueOf(score), cx, cardY + 112);
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.MUTED, 235));
        Theme.drawCentered(g,
                "通关 " + score + " 轮  ·  " +
                        (newRecord ? "新纪录！最高分 " : "最高分 ") + best,
                cx, cardY + 142);
        g.setFont(Theme.bold(16));
        g.setColor(Theme.YELLOW);
        Theme.drawCentered(g, "按 R / 空格 再来一次", cx, cardY + 194);
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.DIM, 255));
        Theme.drawCentered(g, "Esc 返回菜单", cx, cardY + 224);
    }

    private void drawFooter(Graphics2D g) {
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.MUTED, 190));
        Theme.drawCentered(g,
                "观察闪烁顺序，再按相同顺序点击色块   ·   空格 开始 / 重开   ·   1-4 对应色块   ·   Esc 菜单",
                W / 2.0, 780);
    }

    private double padX(int index) {
        return BOARD_X + (index % 2) * (CELL + GAP);
    }

    private double padY(int index) {
        return BOARD_Y + (index / 2) * (CELL + GAP);
    }
}
