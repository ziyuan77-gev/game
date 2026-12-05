package com.game.whack;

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
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Sixty-second whack-a-mole with combos, golden moles, bombs, particles and a
 * persistent best score.
 */
public final class WhackScreen extends ScaledScreen {

    private static final int W = 960;
    private static final int H = 800;
    private static final int BOARD_X = 170;
    private static final int BOARD_Y = 104;
    private static final int BOARD = 620;
    private static final double CELL = BOARD / 3.0;
    private static final double GAME_SECONDS = 60;
    private static final String SCORE_KEY = "whack";

    private enum State { READY, RUNNING, PAUSED, GAME_OVER }

    private enum MoleType { NORMAL, GOLDEN, BOMB }

    private static final class Mole {
        MoleType type;
        double spawnedAt;
        double hideAt;
        boolean hit;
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
    private final Mole[] holes = new Mole[9];
    private final List<Particle> particles = new ArrayList<>();
    private final Random random = new Random();
    private final Random fxRandom = new Random();
    private final Timer frameTimer;

    private State state = State.READY;
    private double timeLeft = GAME_SECONDS;
    private double spawnTimer;
    private double elapsed;
    private int score;
    private int best;
    private int combo = 1;
    private double comboLeft;
    private int hovered = -1;
    private boolean newRecord;
    private long shakeUntil;
    private long lastFrame;

    public WhackScreen(Runnable exitToMenu) {
        super(W, H);
        this.exitToMenu = exitToMenu;
        this.best = HighScores.best(SCORE_KEY);
        this.frameTimer = new Timer(30, event -> frame());
        this.frameTimer.setCoalesce(true);
        installKeys();
        installMouse();
        newGame();
        setCursor(Cursor.getDefaultCursor());
    }

    @Override
    public void activate() {
        lastFrame = 0;
        frameTimer.start();
        SwingUtilities.invokeLater(this::requestFocusInWindow);
        repaint();
    }

    @Override
    public void deactivate() {
        frameTimer.stop();
        if (state == State.RUNNING) {
            state = State.PAUSED;
        }
        saveBest();
    }

    private void saveBest() {
        if (score > best) {
            best = HighScores.submit(SCORE_KEY, score);
        }
    }

    private void installKeys() {
        bind(KeyEvent.VK_SPACE, "space", this::handleSpace);
        bind(KeyEvent.VK_ENTER, "enter", this::handleSpace);
        bind(KeyEvent.VK_P, "pause", this::togglePause);
        bind(KeyEvent.VK_R, "restart", this::newGame);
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
                hovered = -1;
                repaint();
            }

            @Override
            public void mousePressed(MouseEvent event) {
                requestFocusInWindow();
                if (state == State.READY) {
                    startGame();
                    return;
                }
                if (state != State.RUNNING) {
                    return;
                }
                Point2D point = toDesign(event.getPoint());
                int index = holeAt(point);
                if (index >= 0) {
                    whack(index);
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private void updateHover(MouseEvent event) {
        Point2D point = toDesign(event.getPoint());
        int index = holeAt(point);
        if (index != hovered) {
            hovered = index;
            boolean clickable = index >= 0 && holes[index] != null && !holes[index].hit;
            setCursor(clickable
                    ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                    : Cursor.getDefaultCursor());
            repaint();
        }
    }

    private int holeAt(Point2D point) {
        double x = point.getX() - BOARD_X;
        double y = point.getY() - BOARD_Y;
        if (x < 0 || y < 0 || x >= BOARD || y >= BOARD) {
            return -1;
        }
        int col = (int) (x / CELL);
        int row = (int) (y / CELL);
        return row * 3 + col;
    }

    private void newGame() {
        saveBest();
        for (int i = 0; i < holes.length; i++) {
            holes[i] = null;
        }
        particles.clear();
        state = State.READY;
        timeLeft = GAME_SECONDS;
        spawnTimer = 0.5;
        elapsed = 0;
        score = 0;
        combo = 1;
        comboLeft = 0;
        hovered = -1;
        newRecord = false;
        shakeUntil = 0;
        lastFrame = 0;
        repaint();
    }

    private void startGame() {
        if (state != State.READY) {
            return;
        }
        for (int i = 0; i < holes.length; i++) {
            holes[i] = null;
        }
        particles.clear();
        timeLeft = GAME_SECONDS;
        spawnTimer = 0.35;
        elapsed = 0;
        score = 0;
        combo = 1;
        comboLeft = 0;
        state = State.RUNNING;
        lastFrame = 0;
        SoundFx.play("start");
    }

    private void handleSpace() {
        if (state == State.READY) {
            startGame();
        } else if (state == State.PAUSED) {
            state = State.RUNNING;
            lastFrame = 0;
        } else if (state == State.GAME_OVER) {
            newGame();
            startGame();
        } else if (state == State.RUNNING) {
            state = State.PAUSED;
        }
    }

    private void togglePause() {
        if (state == State.RUNNING) {
            state = State.PAUSED;
        } else if (state == State.PAUSED) {
            state = State.RUNNING;
            lastFrame = 0;
        } else if (state == State.READY) {
            startGame();
        }
    }

    private void frame() {
        long now = System.nanoTime();
        double dt = lastFrame == 0
                ? 1.0 / 30.0
                : Math.min(0.06, (now - lastFrame) / 1_000_000_000.0);
        lastFrame = now;
        updateParticles(dt);

        if (state == State.RUNNING) {
            elapsed += dt;
            timeLeft -= dt;
            if (comboLeft > 0) {
                comboLeft -= dt;
                if (comboLeft <= 0) {
                    combo = 1;
                }
            }
            spawnTimer -= dt;
            if (spawnTimer <= 0) {
                spawnMole();
                double progress = 1 - timeLeft / GAME_SECONDS;
                spawnTimer = Math.max(0.28, 0.72 - progress * 0.34);
            }
            updateMoles(now);
            if (timeLeft <= 0) {
                timeLeft = 0;
                gameOver();
            }
        }
        repaint();
    }

    private void spawnMole() {
        List<Integer> free = new ArrayList<>();
        for (int i = 0; i < holes.length; i++) {
            if (holes[i] == null || holes[i].hit) {
                free.add(i);
            }
        }
        if (free.isEmpty()) {
            return;
        }
        int index = free.get(random.nextInt(free.size()));
        Mole mole = new Mole();
        double roll = random.nextDouble();
        if (roll < 0.10 && timeLeft < 53) {
            mole.type = MoleType.GOLDEN;
        } else if (roll > 0.87 && timeLeft < 48) {
            mole.type = MoleType.BOMB;
        } else {
            mole.type = MoleType.NORMAL;
        }
        mole.spawnedAt = System.nanoTime();
        double lifetime = mole.type == MoleType.GOLDEN
                ? 0.78
                : mole.type == MoleType.BOMB ? 1.05 : 0.92;
        mole.hideAt = mole.spawnedAt + lifetime * 1_000_000_000L;
        holes[index] = mole;
    }

    private void updateMoles(long now) {
        for (int i = 0; i < holes.length; i++) {
            Mole mole = holes[i];
            if (mole == null) {
                continue;
            }
            if (mole.hit) {
                if (now > mole.hideAt + 140_000_000L) {
                    holes[i] = null;
                }
                continue;
            }
            if (now > mole.hideAt) {
                if (mole.type != MoleType.BOMB) {
                    combo = 1;
                    comboLeft = 0;
                }
                holes[i] = null;
            }
        }
    }

    private void whack(int index) {
        Mole mole = holes[index];
        if (mole == null || mole.hit) {
            return;
        }
        long now = System.nanoTime();
        if (now > mole.hideAt) {
            return;
        }
        mole.hit = true;
        mole.hideAt = now + 120_000_000L;
        double cx = holeCenterX(index % 3);
        double cy = holeCenterY(index / 3) - 16;

        if (mole.type == MoleType.BOMB) {
            score = Math.max(0, score - 40);
            timeLeft = Math.max(0, timeLeft - 2.5);
            combo = 1;
            comboLeft = 0;
            shakeUntil = now + 300_000_000L;
            spawnBurst(cx, cy, 24, Theme.RED);
            SoundFx.play("bomb");
            return;
        }

        if (comboLeft > 0) {
            combo = Math.min(9, combo + 1);
        } else {
            combo = 1;
        }
        comboLeft = 1.7;
        int base = mole.type == MoleType.GOLDEN ? 50 : 10;
        int gained = base * Math.min(5, combo);
        score += gained;
        if (mole.type == MoleType.GOLDEN) {
            timeLeft = Math.min(GAME_SECONDS, timeLeft + 2.0);
            spawnBurst(cx, cy, 26, Theme.YELLOW);
            SoundFx.play("coin");
        } else {
            spawnBurst(cx, cy, 16, Theme.ORANGE);
            SoundFx.play("hit");
        }
    }

    private void gameOver() {
        state = State.GAME_OVER;
        int previousBest = best;
        saveBest();
        newRecord = score > 0 && score > previousBest;
        SoundFx.play(newRecord ? "record" : "lose");
    }

    private void spawnBurst(double x, double y, int count, Color color) {
        for (int i = 0; i < count; i++) {
            Particle particle = new Particle();
            double angle = random.nextDouble() * Math.PI * 2;
            double speed = 40 + random.nextDouble() * 160;
            particle.x = x;
            particle.y = y;
            particle.vx = Math.cos(angle) * speed;
            particle.vy = Math.sin(angle) * speed - 40;
            particle.gravity = 220;
            particle.size = 2 + random.nextDouble() * 4;
            particle.maxLife = 0.35 + random.nextDouble() * 0.5;
            particle.life = particle.maxLife;
            particle.color = random.nextBoolean() ? color : Theme.mix(color, Color.WHITE, 0.55);
            particles.add(particle);
        }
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
            particle.vx *= 1 - 0.5 * dt;
        }
    }

    @Override
    protected void paintScreen(Graphics2D g, int width, int height, long now) {
        Theme.background(g, width, height);
        Graphics2D content = (Graphics2D) g.create();
        try {
            if (now < shakeUntil) {
                double remaining = (shakeUntil - now) / 1_000_000_000.0;
                double amplitude = 5.0 * Math.min(1.0, remaining / 0.3);
                content.translate(
                        (fxRandom.nextDouble() * 2 - 1) * amplitude,
                        (fxRandom.nextDouble() * 2 - 1) * amplitude);
            }
            drawHeader(content);
            drawBoard(content, now);
            drawOverlay(content, now);
            drawFooter(content);
        } finally {
            content.dispose();
        }
    }

    private void drawHeader(Graphics2D g) {
        g.setFont(Theme.bold(32));
        g.setColor(Theme.TEXT);
        g.drawString("打地鼠", 48, 52);
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.ORANGE, 215));
        g.drawString("WHACK-A-MOLE  ·  60 SECONDS", 50, 74);
        g.setColor(Theme.alpha(Theme.ORANGE, 170));
        g.fill(Theme.round(48, 84, 42, 3, 1.5));

        hud(g, 480, "得分", String.valueOf(score), Theme.ORANGE);
        hud(g, 594, "剩余", formatTime(timeLeft), timeLeft < 10 ? Theme.RED : Theme.CYAN);
        hud(g, 708, "最高", String.valueOf(Math.max(best, score)), Theme.YELLOW);
        hud(g, 822, "连击", "x" + combo, combo > 1 ? Theme.PINK : Theme.MUTED);
    }

    private void hud(Graphics2D g, double x, String label, String value, Color color) {
        double w = 90;
        Shape pill = Theme.round(x, 22, w, 54, 14);
        g.setColor(Theme.alpha(Theme.PANEL, 205));
        g.fill(pill);
        g.setColor(Theme.alpha(color, 52));
        g.setStroke(new BasicStroke(1f));
        g.draw(pill);
        g.setFont(Theme.regular(10));
        g.setColor(Theme.alpha(Theme.MUTED, 220));
        g.drawString(label, (float) (x + 11), (float) (34 + 7));
        g.setFont(Theme.bold(18));
        g.setColor(color);
        g.drawString(value, (float) (x + 11), (float) (34 + 29));
    }

    private String formatTime(double seconds) {
        return String.format("%.1fs", Math.max(0, seconds));
    }

    private void drawBoard(Graphics2D g, long now) {
        Shape shadow = Theme.round(BOARD_X, BOARD_Y + 10, BOARD, BOARD, 26);
        g.setColor(new Color(0, 0, 0, 95));
        g.fill(shadow);
        Shape board = Theme.round(BOARD_X, BOARD_Y, BOARD, BOARD, 26);
        g.setPaint(new GradientPaint(
                (float) BOARD_X, (float) BOARD_Y, new Color(21, 54, 42),
                (float) BOARD_X, (float) (BOARD_Y + BOARD), new Color(9, 28, 23)));
        g.fill(board);
        g.setColor(Theme.alpha(Theme.GREEN, 55));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(board);

        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                drawHole(g, row * 3 + col, now);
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

    private void drawHole(Graphics2D g, int index, long now) {
        double cx = holeCenterX(index % 3);
        double cy = holeCenterY(index / 3);
        boolean hover = index == hovered && state == State.RUNNING;

        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(cx, cy + 14),
                (float) (CELL * 0.42),
                new float[]{0f, 1f},
                new Color[]{Theme.alpha(Theme.GREEN, 30), Theme.alpha(Theme.GREEN, 0)}));
        g.fill(Theme.circle(cx, cy + 14, CELL * 0.42));

        g.setColor(new Color(4, 12, 10, 200));
        g.fill(new Ellipse2D.Double(cx - 70, cy - 8, 140, 54));
        g.setColor(new Color(28, 80, 57));
        g.fill(new Ellipse2D.Double(cx - 76, cy - 20, 152, 54));
        g.setColor(new Color(13, 43, 31));
        g.fill(new Ellipse2D.Double(cx - 62, cy - 12, 124, 40));

        g.setColor(new Color(74, 222, 128, 50));
        g.setStroke(new BasicStroke(2f));
        g.draw(new Ellipse2D.Double(cx - 76, cy - 20, 152, 54));
        for (int i = 0; i < 5; i++) {
            double gx = cx - 62 + i * 31;
            g.setColor(new Color(74, 222, 128, 95));
            g.drawLine((int) gx, (int) (cy - 18), (int) (gx - 5), (int) (cy - 30));
            g.drawLine((int) gx, (int) (cy - 18), (int) (gx + 4), (int) (cy - 32));
        }

        Mole mole = holes[index];
        if (mole != null) {
            double age = (now - mole.spawnedAt) / 1_000_000_000.0;
            double remaining = (mole.hideAt - now) / 1_000_000_000.0;
            double rise = Math.min(1, age / 0.13);
            if (remaining < 0.12) {
                rise = Math.max(0, remaining / 0.12);
            }
            if (mole.hit) {
                rise = 0.65;
            }
            Graphics2D m = (Graphics2D) g.create();
            try {
                m.clip(new java.awt.geom.Rectangle2D.Double(
                        cx - CELL * 0.4, cy - CELL * 0.7,
                        CELL * 0.8, CELL * 0.7 + 12));
                drawMole(m, cx, cy + 8 - rise * 62, mole.type, rise, hover, now);
            } finally {
                m.dispose();
            }
            g.setColor(new Color(16, 52, 38, 160));
            g.setStroke(new BasicStroke(2.2f));
            g.draw(new Ellipse2D.Double(cx - 62, cy - 12, 124, 40));
        }

        if (hover && mole != null) {
            g.setColor(Theme.alpha(Theme.YELLOW, 60));
            g.setStroke(new BasicStroke(2f));
            g.draw(new Ellipse2D.Double(cx - 70, cy - 42, 140, 74));
        }
    }

    private void drawMole(Graphics2D g, double cx, double cy, MoleType type,
                          double rise, boolean hover, long now) {
        double scale = (0.55 + rise * 0.45) * (hover ? 1.04 : 1);
        Graphics2D m = (Graphics2D) g.create();
        try {
            m.translate(cx, cy);
            m.scale(scale, scale);
            if (type == MoleType.BOMB) {
                m.setPaint(new RadialGradientPaint(
                        new Point2D.Double(-12, -16),
                        54f,
                        new float[]{0f, 1f},
                        new Color[]{new Color(100, 116, 139), new Color(15, 23, 42)}));
                m.fill(new Ellipse2D.Double(-38, -38, 76, 76));
                m.setColor(new Color(248, 113, 113));
                m.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                m.drawLine(20, -34, 32, -52);
                m.setColor(Theme.YELLOW);
                m.fill(new Ellipse2D.Double(28, -62, 14, 14));
                m.setColor(new Color(255, 255, 255, 160));
                m.fill(Theme.circle(-14, -18, 8));
                m.setColor(new Color(15, 23, 42));
                m.fill(Theme.circle(-14, -18, 4));
                m.setColor(new Color(248, 113, 113));
                m.setStroke(new BasicStroke(2.5f));
                m.drawLine(-22, 4, -10, 12);
                m.drawLine(-10, 4, -22, 12);
                return;
            }

            Color body = type == MoleType.GOLDEN
                    ? new Color(250, 204, 21)
                    : new Color(180, 124, 82);
            Color dark = type == MoleType.GOLDEN
                    ? new Color(161, 98, 7)
                    : new Color(120, 72, 48);
            m.setColor(new Color(0, 0, 0, 60));
            m.fill(new Ellipse2D.Double(-34, 30, 68, 16));
            m.setColor(dark);
            m.fill(Theme.circle(-26, -24, 13));
            m.fill(Theme.circle(26, -24, 13));
            m.setColor(body);
            m.fill(Theme.circle(0, 0, 38));
            m.setColor(Theme.alpha(Color.WHITE, 45));
            m.setStroke(new BasicStroke(2f));
            m.draw(Theme.circle(0, 0, 38));

            m.setColor(type == MoleType.GOLDEN ? new Color(161, 98, 7) : new Color(92, 55, 37));
            m.fill(new Ellipse2D.Double(-24, 3, 48, 28));
            m.setColor(body);
            m.fill(new Ellipse2D.Double(-19, 6, 38, 21));
            m.setColor(new Color(255, 255, 255));
            m.fill(Theme.circle(-13, -8, 9));
            m.fill(Theme.circle(13, -8, 9));
            m.setColor(new Color(20, 20, 20));
            m.fill(Theme.circle(-11, -7, 4.2));
            m.fill(Theme.circle(15, -7, 4.2));
            m.setColor(new Color(253, 186, 116));
            m.fill(Theme.circle(0, 10, 6.5));

            if (type == MoleType.GOLDEN) {
                double pulse = 0.5 + 0.5 * Math.sin(now / 180_000_000.0);
                m.setColor(Theme.alpha(Theme.YELLOW, (int) (120 + pulse * 80)));
                m.setStroke(new BasicStroke(1.5f));
                for (int i = 0; i < 6; i++) {
                    double angle = i * Math.PI / 3;
                    m.drawLine(
                            (int) (Math.cos(angle) * 44), (int) (Math.sin(angle) * 44),
                            (int) (Math.cos(angle) * 52), (int) (Math.sin(angle) * 52));
                }
            }
        } finally {
            m.dispose();
        }
    }

    private double holeCenterX(int col) {
        return BOARD_X + (col + 0.5) * CELL;
    }

    private double holeCenterY(int row) {
        return BOARD_Y + (row + 0.5) * CELL + 20;
    }

    private void drawOverlay(Graphics2D g, long now) {
        if (state == State.RUNNING) {
            return;
        }
        Shape board = Theme.round(BOARD_X, BOARD_Y, BOARD, BOARD, 26);
        g.setColor(new Color(4, 7, 12, state == State.READY ? 115 : 175));
        g.fill(board);
        Color accent = state == State.GAME_OVER
                ? (newRecord ? Theme.GREEN : Theme.ORANGE)
                : Theme.ORANGE;
        double cardW = 460;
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
        g.setColor(Theme.alpha(accent, 135));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(card);
        double cx = BOARD_X + BOARD / 2.0;

        switch (state) {
            case READY -> {
                title(g, "打地鼠", cx, cardY + 64, Theme.ORANGE);
                g.setFont(Theme.regular(14));
                g.setColor(Theme.alpha(Theme.MUTED, 240));
                Theme.drawCentered(g, "60 秒内敲中更多地鼠，小心炸弹！", cx, cardY + 94);
                g.setFont(Theme.bold(17));
                g.setColor(Theme.ORANGE);
                Theme.drawCentered(g, "点击 / 空格 开始", cx, cardY + 146);
                g.setFont(Theme.regular(11));
                g.setColor(Theme.alpha(Theme.DIM, 255));
                Theme.drawCentered(g, "金鼠加时  ·  连击加分  ·  P 暂停  ·  R 重开  ·  Esc 菜单",
                        cx, cardY + 204);
            }
            case PAUSED -> {
                title(g, "已暂停", cx, cardY + 72, Theme.CYAN);
                g.setFont(Theme.bold(17));
                g.setColor(Theme.CYAN);
                Theme.drawCentered(g, "按 P / 空格 继续", cx, cardY + 146);
                g.setFont(Theme.regular(11));
                g.setColor(Theme.alpha(Theme.DIM, 255));
                Theme.drawCentered(g, "R 重开  ·  Esc 返回菜单", cx, cardY + 205);
            }
            case GAME_OVER -> {
                title(g, "时间到！", cx, cardY + 62, accent);
                g.setFont(Theme.bold(38));
                g.setColor(Theme.TEXT);
                Theme.drawCentered(g, String.valueOf(score), cx, cardY + 110);
                g.setFont(Theme.regular(13));
                g.setColor(Theme.alpha(Theme.MUTED, 235));
                Theme.drawCentered(g,
                        (newRecord ? "新纪录！最高分 " : "最高分 ") + best,
                        cx, cardY + 138);
                g.setFont(Theme.bold(16));
                g.setColor(accent);
                Theme.drawCentered(g, "按 R / 空格 再来一局", cx, cardY + 190);
                g.setFont(Theme.regular(11));
                g.setColor(Theme.alpha(Theme.DIM, 255));
                Theme.drawCentered(g, "Esc 返回菜单", cx, cardY + 218);
            }
            default -> {
            }
        }
    }

    private void title(Graphics2D g, String text, double cx, double baseline, Color color) {
        g.setFont(Theme.bold(32));
        g.setColor(Theme.alpha(Color.BLACK, 110));
        Theme.drawCentered(g, text, cx + 1.5, baseline + 2.5);
        g.setColor(color);
        Theme.drawCentered(g, text, cx, baseline);
    }

    private void drawFooter(Graphics2D g) {
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.MUTED, 190));
        Theme.drawCentered(g,
                "鼠标点击地鼠   ·   金鼠 +2 秒   ·   炸弹 -40 分 / -2.5 秒   ·   P 暂停   ·   R 重开   ·   Esc 菜单",
                W / 2.0, 780);
    }
}
