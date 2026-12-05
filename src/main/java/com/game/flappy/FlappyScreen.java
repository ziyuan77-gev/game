package com.game.flappy;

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
 * One-button flappy-style game with parallax scenery, particles, medals and a
 * persistent best score.
 */
public final class FlappyScreen extends ScaledScreen {

    private static final int W = 960;
    private static final int H = 800;
    private static final int FX = 140;
    private static final int FY = 104;
    private static final int FW = 680;
    private static final int FH = 626;
    private static final int INNER_L = FX + 10;
    private static final int INNER_R = FX + FW - 10;
    private static final int INNER_T = FY + 10;
    private static final int INNER_B = FY + FH - 10;
    private static final double GRAVITY = 1500;
    private static final double FLAP = -455;
    private static final String SCORE_KEY = "flappy";

    private enum State { READY, RUNNING, PAUSED, GAME_OVER }

    private static final class Pipe {
        double x;
        double top;
        double gap;
        boolean scored;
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

    private static final class Cloud {
        double x;
        double y;
        double scale;
        double speed;
        int alpha;
    }

    private final Runnable exitToMenu;
    private final List<Pipe> pipes = new ArrayList<>();
    private final List<Particle> particles = new ArrayList<>();
    private final List<Cloud> clouds = new ArrayList<>();
    private final Random random = new Random();
    private final Random fxRandom = new Random();
    private final Timer frameTimer;

    private State state = State.READY;
    private double birdX = FX + FW * 0.34;
    private double birdY = FY + FH * 0.46;
    private double vy;
    private double wingPhase;
    private double groundOffset;
    private double time;
    private int score;
    private int best;
    private boolean newRecord;
    private long lastFrame;
    private long shakeUntil;

    public FlappyScreen(Runnable exitToMenu) {
        super(W, H);
        this.exitToMenu = exitToMenu;
        this.best = HighScores.best(SCORE_KEY);
        this.frameTimer = new Timer(16, event -> frame());
        this.frameTimer.setCoalesce(true);
        createClouds();
        installKeys();
        installMouse();
        newGame();
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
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

    private void createClouds() {
        clouds.clear();
        for (int i = 0; i < 8; i++) {
            Cloud cloud = new Cloud();
            cloud.x = INNER_L + random.nextDouble() * (INNER_R - INNER_L);
            cloud.y = INNER_T + 40 + random.nextDouble() * 230;
            cloud.scale = 0.6 + random.nextDouble() * 0.9;
            cloud.speed = 8 + random.nextDouble() * 16;
            cloud.alpha = 14 + random.nextInt(24);
            clouds.add(cloud);
        }
    }

    private void installMouse() {
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent event) {
                requestFocusInWindow();
                flapAction();
            }
        });
    }

    private void installKeys() {
        bind(KeyEvent.VK_SPACE, "flap", this::flapAction);
        bind(KeyEvent.VK_UP, "flap-up", this::flapAction);
        bind(KeyEvent.VK_W, "flap-w", this::flapAction);
        bind(KeyEvent.VK_P, "pause", this::togglePause);
        bind(KeyEvent.VK_R, "restart", this::newGame);
        bind(KeyEvent.VK_ENTER, "enter", this::flapAction);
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

    private void flapAction() {
        if (state == State.READY) {
            startGame();
        } else if (state == State.RUNNING) {
            vy = FLAP;
            wingPhase = 0;
            SoundFx.play("flap");
            spawnFlapParticles();
        } else if (state == State.GAME_OVER) {
            newGame();
            startGame();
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

    private void newGame() {
        saveBest();
        pipes.clear();
        particles.clear();
        state = State.READY;
        birdX = FX + FW * 0.34;
        birdY = FY + FH * 0.46;
        vy = 0;
        wingPhase = 0;
        groundOffset = 0;
        time = 0;
        score = 0;
        newRecord = false;
        shakeUntil = 0;
        lastFrame = 0;
        repaint();
    }

    private void startGame() {
        state = State.RUNNING;
        birdY = FY + FH * 0.46;
        vy = FLAP;
        pipes.clear();
        particles.clear();
        score = 0;
        spawnPipe(INNER_R + 60);
        SoundFx.play("start");
    }

    private void spawnPipe(double x) {
        Pipe pipe = new Pipe();
        pipe.x = x;
        pipe.gap = Math.max(150, 188 - score * 2.2);
        double margin = 78;
        pipe.top = margin + random.nextDouble() * (FH - pipe.gap - margin * 2 - 30);
        pipes.add(pipe);
    }

    private void frame() {
        long now = System.nanoTime();
        double dt = lastFrame == 0
                ? 1.0 / 60.0
                : Math.min(0.033, (now - lastFrame) / 1_000_000_000.0);
        lastFrame = now;
        time += dt;
        wingPhase += dt;
        updateClouds(dt);
        updateParticles(dt);

        if (state == State.READY) {
            birdY = FY + FH * 0.46 + Math.sin(time * 3.1) * 10;
            vy = 0;
        } else if (state == State.RUNNING) {
            updateBird(dt);
            updatePipes(dt, now);
            groundOffset = (groundOffset + pipeSpeed() * dt) % 58;
        }
        repaint();
    }

    private double pipeSpeed() {
        return 215 + Math.min(115, score * 4.2);
    }

    private void updateClouds(double dt) {
        for (Cloud cloud : clouds) {
            cloud.x -= cloud.speed * dt;
            if (cloud.x < INNER_L - 120) {
                cloud.x = INNER_R + 80;
                cloud.y = INNER_T + 40 + random.nextDouble() * 230;
            }
        }
    }

    private void updateBird(double dt) {
        vy = Math.min(760, vy + GRAVITY * dt);
        birdY += vy * dt;
        if (birdY - 14 < INNER_T) {
            birdY = INNER_T + 14;
            vy = Math.max(0, vy);
        }
        if (birdY + 14 >= INNER_B - 48) {
            birdY = INNER_B - 48 - 14;
            gameOver();
            return;
        }
        if (birdX - 11 < INNER_L) {
            birdX = INNER_L + 11;
        }
    }

    private void updatePipes(double dt, long now) {
        if (pipes.isEmpty() || pipes.get(pipes.size() - 1).x < INNER_R - 300) {
            spawnPipe(INNER_R + 40);
        }
        double speed = pipeSpeed();
        Iterator<Pipe> iterator = pipes.iterator();
        while (iterator.hasNext()) {
            Pipe pipe = iterator.next();
            pipe.x -= speed * dt;
            if (pipe.x + 78 < INNER_L) {
                iterator.remove();
                continue;
            }
            if (collides(pipe)) {
                spawnFeathers();
                gameOver();
                return;
            }
            if (!pipe.scored && pipe.x + 78 < birdX - 11) {
                pipe.scored = true;
                score++;
                SoundFx.play("point");
                spawnScoreParticles(pipe.x + 39, birdY);
            }
        }
    }

    private boolean collides(Pipe pipe) {
        return circleRect(birdX, birdY, 11,
                pipe.x, INNER_T, 78, pipe.top)
                || circleRect(birdX, birdY, 11,
                pipe.x, INNER_T + pipe.top + pipe.gap, 78,
                INNER_B - 48 - (INNER_T + pipe.top + pipe.gap));
    }

    private static boolean circleRect(double cx, double cy, double radius,
                                      double x, double y, double w, double h) {
        double closestX = Theme.clamp(cx, x, x + w);
        double closestY = Theme.clamp(cy, y, y + h);
        double dx = cx - closestX;
        double dy = cy - closestY;
        return dx * dx + dy * dy <= radius * radius;
    }

    private void gameOver() {
        if (state == State.GAME_OVER) {
            return;
        }
        int previousBest = best;
        state = State.GAME_OVER;
        best = Math.max(best, HighScores.submit(SCORE_KEY, score));
        newRecord = score > previousBest && score > 0;
        shakeUntil = System.nanoTime() + 350_000_000L;
        spawnFeathers();
        SoundFx.play(newRecord ? "record" : "hit");
    }

    private void spawnFlapParticles() {
        for (int i = 0; i < 5; i++) {
            Particle particle = new Particle();
            particle.x = birdX - 14 + random.nextDouble() * 8;
            particle.y = birdY + 8 + random.nextDouble() * 6;
            particle.vx = -40 - random.nextDouble() * 60;
            particle.vy = 20 + random.nextDouble() * 40;
            particle.gravity = 50;
            particle.size = 2 + random.nextDouble() * 3;
            particle.maxLife = 0.25 + random.nextDouble() * 0.2;
            particle.life = particle.maxLife;
            particle.color = new Color(255, 255, 255, 190);
            particles.add(particle);
        }
    }

    private void spawnFeathers() {
        for (int i = 0; i < 22; i++) {
            Particle particle = new Particle();
            double angle = random.nextDouble() * Math.PI * 2;
            double speed = 30 + random.nextDouble() * 180;
            particle.x = birdX;
            particle.y = birdY;
            particle.vx = Math.cos(angle) * speed;
            particle.vy = Math.sin(angle) * speed - 40;
            particle.gravity = 240;
            particle.size = 2 + random.nextDouble() * 4;
            particle.maxLife = 0.4 + random.nextDouble() * 0.6;
            particle.life = particle.maxLife;
            particle.color = random.nextBoolean() ? Theme.YELLOW : Theme.ORANGE;
            particles.add(particle);
        }
    }

    private void spawnScoreParticles(double x, double y) {
        for (int i = 0; i < 10; i++) {
            Particle particle = new Particle();
            double angle = random.nextDouble() * Math.PI * 2;
            double speed = 20 + random.nextDouble() * 80;
            particle.x = x;
            particle.y = y;
            particle.vx = Math.cos(angle) * speed;
            particle.vy = Math.sin(angle) * speed;
            particle.gravity = 80;
            particle.size = 2 + random.nextDouble() * 2.5;
            particle.maxLife = 0.3 + random.nextDouble() * 0.3;
            particle.life = particle.maxLife;
            particle.color = Theme.YELLOW;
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
            particle.vx *= 1 - 0.3 * dt;
        }
    }

    @Override
    protected void paintScreen(Graphics2D g, int width, int height, long now) {
        Theme.background(g, width, height);
        Graphics2D content = (Graphics2D) g.create();
        try {
            if (now < shakeUntil) {
                double remaining = (shakeUntil - now) / 1_000_000_000.0;
                double amplitude = 4.5 * Math.min(1.0, remaining / 0.35);
                content.translate(
                        (fxRandom.nextDouble() * 2 - 1) * amplitude,
                        (fxRandom.nextDouble() * 2 - 1) * amplitude);
            }
            drawHeader(content);
            drawField(content, now);
            drawOverlay(content, now);
            drawFooter(content);
        } finally {
            content.dispose();
        }
    }

    private void drawHeader(Graphics2D g) {
        g.setFont(Theme.bold(32));
        g.setColor(Theme.TEXT);
        g.drawString("像素小鸟", 48, 52);
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.YELLOW, 210));
        g.drawString("FLAPPY  ·  ONE BUTTON", 50, 74);
        g.setColor(Theme.alpha(Theme.YELLOW, 170));
        g.fill(Theme.round(48, 84, 42, 3, 1.5));

        pill(g, 620, 22, 140, 54, "得分", String.valueOf(score), Theme.YELLOW);
        pill(g, 772, 22, 140, 54, "最高分", String.valueOf(Math.max(best, score)), Theme.TEXT);
    }

    private void pill(Graphics2D g, double x, double y, double w, double h,
                      String label, String value, Color color) {
        Shape pill = Theme.round(x, y, w, h, 14);
        g.setColor(Theme.alpha(Theme.PANEL, 205));
        g.fill(pill);
        g.setColor(Theme.alpha(color, 52));
        g.setStroke(new BasicStroke(1.1f));
        g.draw(pill);
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.MUTED, 220));
        g.drawString(label, (float) (x + 15), (float) (y + 21));
        g.setFont(Theme.bold(21));
        g.setColor(color);
        g.drawString(value, (float) (x + 15), (float) (y + 44));
    }

    private void drawField(Graphics2D g, long now) {
        Shape outer = Theme.round(FX - 7, FY - 7, FW + 14, FH + 14, 26);
        g.setColor(new Color(0, 0, 0, 100));
        g.fill(Theme.round(FX - 7, FY + 4, FW + 14, FH + 14, 26));
        g.setColor(new Color(20, 31, 44));
        g.fill(outer);
        Shape inner = Theme.round(FX, FY, FW, FH, 21);
        Graphics2D f = (Graphics2D) g.create();
        try {
            f.clip(inner);
            f.setPaint(new GradientPaint(
                    (float) FX, (float) FY, new Color(19, 52, 82),
                    (float) FX, (float) (FY + FH), new Color(9, 28, 45)));
            f.fill(inner);

            f.setPaint(new RadialGradientPaint(
                    new Point2D.Double(FX + FW * 0.74, FY + 100),
                    260f,
                    new float[]{0f, 1f},
                    new Color[]{Theme.alpha(Theme.YELLOW, 65), Theme.alpha(Theme.YELLOW, 0)}));
            f.fill(inner);
            f.setColor(new Color(253, 230, 138, 210));
            f.fill(Theme.circle(FX + FW * 0.74, FY + 100, 34));
            f.setColor(new Color(254, 243, 199, 90));
            f.fill(Theme.circle(FX + FW * 0.74 - 10, FY + 90, 15));

            for (Cloud cloud : clouds) {
                drawCloud(f, cloud);
            }
            drawHills(f);
            for (Pipe pipe : pipes) {
                drawPipe(f, pipe);
            }
            drawGround(f);
            drawBird(f, now);
            drawParticles(f);
            if (state == State.RUNNING && score > 0) {
                g.setFont(Theme.bold(54));
                g.setColor(new Color(255, 255, 255, 65));
                Theme.drawCentered(g, String.valueOf(score), FX + FW / 2.0, FY + 100);
            }
        } finally {
            f.dispose();
        }
        g.setColor(Theme.alpha(Theme.YELLOW, 55));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(inner);
    }

    private void drawCloud(Graphics2D g, Cloud cloud) {
        g.setColor(new Color(255, 255, 255, cloud.alpha));
        double s = cloud.scale;
        g.fill(new Ellipse2D.Double(cloud.x, cloud.y, 70 * s, 26 * s));
        g.fill(new Ellipse2D.Double(cloud.x + 20 * s, cloud.y - 12 * s, 42 * s, 28 * s));
        g.fill(new Ellipse2D.Double(cloud.x + 46 * s, cloud.y + 4 * s, 36 * s, 20 * s));
    }

    private void drawHills(Graphics2D g) {
        g.setColor(new Color(15, 47, 56, 150));
        for (int i = 0; i < 5; i++) {
            double x = FX + i * 160 - 40;
            g.fill(new Ellipse2D.Double(x, INNER_B - 135, 210, 120));
        }
        g.setColor(new Color(10, 38, 46, 220));
        for (int i = 0; i < 6; i++) {
            double x = FX + i * 135 - 20;
            g.fill(new Ellipse2D.Double(x, INNER_B - 95, 170, 90));
        }
    }

    private void drawPipe(Graphics2D g, Pipe pipe) {
        double topBottom = INNER_T + pipe.top;
        double bottomTop = topBottom + pipe.gap;
        double bottomHeight = INNER_B - 48 - bottomTop;

        drawPipeBody(g, pipe.x, INNER_T, 78, pipe.top, true);
        drawPipeBody(g, pipe.x, bottomTop, 78, bottomHeight, false);
    }

    private void drawPipeBody(Graphics2D g, double x, double y, double w, double h, boolean topCapAtBottom) {
        if (h <= 0) {
            return;
        }
        g.setPaint(new GradientPaint(
                (float) x, (float) y, new Color(74, 222, 128),
                (float) (x + w), (float) y, new Color(21, 128, 61)));
        g.fill(new java.awt.geom.Rectangle2D.Double(x, y, w, h));
        g.setColor(new Color(22, 163, 74, 140));
        g.fill(new java.awt.geom.Rectangle2D.Double(x + 8, y, 8, h));
        g.setColor(new Color(255, 255, 255, 55));
        g.fill(new java.awt.geom.Rectangle2D.Double(x + 18, y, 5, h));
        g.setColor(new Color(5, 46, 22, 180));
        g.setStroke(new BasicStroke(2f));
        g.draw(new java.awt.geom.Rectangle2D.Double(x, y, w, h));

        double capY = topCapAtBottom ? y + h - 22 : y;
        Shape cap = Theme.round(x - 5, capY, w + 10, 22, 4);
        g.setPaint(new GradientPaint(
                (float) x, (float) capY, new Color(134, 239, 172),
                (float) x, (float) (capY + 22), new Color(22, 101, 52)));
        g.fill(cap);
        g.setColor(new Color(5, 46, 22, 180));
        g.draw(cap);
        g.setColor(new Color(255, 255, 255, 55));
        g.fill(Theme.round(x - 2, capY + 3, w + 4, 3, 1.5));
    }

    private void drawGround(Graphics2D g) {
        double y = INNER_B - 48;
        g.setColor(new Color(15, 40, 36));
        g.fillRect(FX, (int) y, FW, 50);
        g.setColor(new Color(74, 222, 128, 80));
        g.fillRect(FX, (int) y, FW, 2);
        g.setColor(new Color(74, 222, 128, 38));
        for (int i = -1; i < 14; i++) {
            double x = FX + i * 58 - groundOffset;
            g.fill(Theme.round(x, y + 14, 28, 7, 3));
            g.fill(Theme.round(x + 30, y + 30, 18, 5, 2));
        }
    }

    private void drawBird(Graphics2D g, long now) {
        Graphics2D b = (Graphics2D) g.create();
        try {
            b.translate(birdX, birdY);
            double rotation = state == State.RUNNING
                    ? Theme.clamp(vy / 820.0, -0.45, 1.15)
                    : Math.sin(now / 260_000_000.0) * 0.08;
            b.rotate(rotation);
            b.setPaint(new RadialGradientPaint(
                    new Point2D.Double(0, 0),
                    34f,
                    new float[]{0f, 1f},
                    new Color[]{Theme.alpha(Theme.YELLOW, 60), Theme.alpha(Theme.YELLOW, 0)}));
            b.fill(Theme.circle(0, 0, 34));

            b.setColor(new Color(0, 0, 0, 80));
            b.fill(new Ellipse2D.Double(-14, 21, 28, 8));
            b.setPaint(new GradientPaint(
                    -15, -15, new Color(254, 240, 138),
                    9, 15, new Color(245, 158, 11)));
            b.fill(new Ellipse2D.Double(-15, -13, 30, 26));
            b.setColor(new Color(255, 255, 255, 65));
            b.setStroke(new BasicStroke(1.2f));
            b.draw(new Ellipse2D.Double(-15, -13, 30, 26));

            double wing = Math.sin(now / 65_000_000.0) * 0.45;
            b.rotate(wing, -4, 3);
            b.setColor(new Color(251, 191, 36));
            b.fill(new Ellipse2D.Double(-10, -2, 15, 10));
            b.setColor(new Color(180, 83, 9, 140));
            b.draw(new Ellipse2D.Double(-10, -2, 15, 10));
            b.rotate(-wing, -4, 3);

            b.setColor(new Color(255, 255, 255));
            b.fill(Theme.circle(7, -4, 5));
            b.setColor(new Color(15, 23, 42));
            b.fill(Theme.circle(8.5, -3.5, 2.2));
            Path2D.Double beak = new Path2D.Double();
            beak.moveTo(14, 1);
            beak.lineTo(25, 5);
            beak.lineTo(14, 9);
            beak.closePath();
            b.setColor(new Color(251, 146, 60));
            b.fill(beak);
        } finally {
            b.dispose();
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

    private void drawOverlay(Graphics2D g, long now) {
        if (state == State.RUNNING) {
            return;
        }
        Shape inner = Theme.round(FX, FY, FW, FH, 21);
        g.setColor(new Color(4, 7, 12, state == State.READY ? 105 : 178));
        g.fill(inner);
        Color accent = switch (state) {
            case READY -> Theme.YELLOW;
            case PAUSED -> Theme.CYAN;
            case GAME_OVER -> newRecord ? Theme.GREEN : Theme.YELLOW;
            default -> Theme.YELLOW;
        };
        double cardW = 450;
        double cardH = state == State.GAME_OVER ? 280 : 235;
        double cardX = FX + (FW - cardW) / 2.0;
        double cardY = state == State.READY
                ? FY + 36
                : FY + (FH - cardH) / 2.0;
        Shape card = Theme.round(cardX, cardY, cardW, cardH, 22);
        g.setColor(new Color(0, 0, 0, 110));
        g.fill(Theme.round(cardX, cardY + 10, cardW, cardH, 22));
        g.setPaint(new GradientPaint(
                (float) cardX, (float) cardY, new Color(20, 30, 44, 248),
                (float) cardX, (float) (cardY + cardH), new Color(11, 18, 29, 248)));
        g.fill(card);
        g.setColor(Theme.alpha(accent, 135));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(card);
        double cx = FX + FW / 2.0;

        switch (state) {
            case READY -> {
                title(g, "像素小鸟", cx, cardY + 62, Theme.YELLOW);
                g.setFont(Theme.regular(14));
                g.setColor(Theme.alpha(Theme.MUTED, 240));
                Theme.drawCentered(g, "点击或按空格，穿过管道", cx, cardY + 92);
                g.setFont(Theme.bold(17));
                g.setColor(Theme.YELLOW);
                Theme.drawCentered(g, "点击 / 空格 开始", cx, cardY + 145);
                g.setFont(Theme.regular(11));
                g.setColor(Theme.alpha(Theme.DIM, 255));
                Theme.drawCentered(g, "P 暂停  ·  R 重开  ·  Esc 返回菜单", cx, cardY + 200);
            }
            case PAUSED -> {
                title(g, "已暂停", cx, cardY + 72, Theme.CYAN);
                g.setFont(Theme.bold(17));
                g.setColor(Theme.CYAN);
                Theme.drawCentered(g, "按 P 继续", cx, cardY + 145);
                g.setFont(Theme.regular(11));
                g.setColor(Theme.alpha(Theme.DIM, 255));
                Theme.drawCentered(g, "R 重开  ·  Esc 返回菜单", cx, cardY + 200);
            }
            case GAME_OVER -> {
                title(g, "撞到管道了", cx, cardY + 58, accent);
                int medal = score >= 50 ? 3 : score >= 25 ? 2 : score >= 10 ? 1 : 0;
                if (medal > 0) {
                    drawMedal(g, cx, cardY + 96, medal);
                }
                g.setFont(Theme.bold(38));
                g.setColor(Theme.TEXT);
                Theme.drawCentered(g, String.valueOf(score), cx, cardY + 144);
                g.setFont(Theme.regular(12));
                g.setColor(Theme.alpha(Theme.MUTED, 235));
                Theme.drawCentered(g,
                        (newRecord ? "新纪录！最高分 " : "最高分 ") + best,
                        cx, cardY + 170);
                if (medal > 0) {
                    g.setFont(Theme.regular(11));
                    g.setColor(medal == 3 ? Theme.YELLOW : Theme.MUTED);
                    Theme.drawCentered(g,
                            medal == 3 ? "金牌" : medal == 2 ? "银牌" : "铜牌",
                            cx, cardY + 192);
                }
                g.setFont(Theme.bold(16));
                g.setColor(accent);
                Theme.drawCentered(g, "按 R / 空格 再来一次", cx, cardY + 222);
                g.setFont(Theme.regular(11));
                g.setColor(Theme.alpha(Theme.DIM, 255));
                Theme.drawCentered(g, "Esc 返回菜单", cx, cardY + 254);
            }
            default -> {
            }
        }
    }

    private void drawMedal(Graphics2D g, double cx, double cy, int level) {
        Color outer = level == 3 ? Theme.YELLOW : level == 2 ? new Color(203, 213, 225) : new Color(217, 119, 6);
        g.setColor(Theme.alpha(outer, 50));
        g.fill(Theme.circle(cx, cy, 34));
        g.setPaint(new GradientPaint(
                (float) (cx - 22), (float) (cy - 22), outer.brighter(),
                (float) (cx + 22), (float) (cy + 22), outer.darker()));
        g.fill(Theme.circle(cx, cy, 22));
        g.setColor(Theme.alpha(Color.WHITE, 75));
        g.setStroke(new BasicStroke(2f));
        g.draw(Theme.circle(cx, cy, 22));
        g.setFont(Theme.bold(14));
        g.setColor(new Color(15, 23, 42, 210));
        Theme.drawCentered(g, String.valueOf(level), cx, cy + 5);
    }

    private void title(Graphics2D g, String text, double cx, double baseline, Color color) {
        g.setFont(Theme.bold(31));
        g.setColor(Theme.alpha(Color.BLACK, 110));
        Theme.drawCentered(g, text, cx + 1.5, baseline + 2.5);
        g.setColor(color);
        Theme.drawCentered(g, text, cx, baseline);
    }

    private void drawFooter(Graphics2D g) {
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.MUTED, 190));
        Theme.drawCentered(g,
                "点击 / 空格 / ↑  拍翅膀     P  暂停     R  重开     Esc  返回菜单",
                W / 2.0, 780);
    }
}
