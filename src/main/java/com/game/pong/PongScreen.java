package com.game.pong;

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
 * Neon pong with mouse/keyboard control, an adaptive AI, local two-player mode
 * and a first-to-seven match.
 */
public final class PongScreen extends ScaledScreen {

    private static final int W = 960;
    private static final int H = 800;
    private static final int CX = 140;
    private static final int CY = 104;
    private static final int CW = 680;
    private static final int CH = 626;
    private static final int INNER_L = CX + 14;
    private static final int INNER_R = CX + CW - 14;
    private static final int INNER_T = CY + 14;
    private static final int INNER_B = CY + CH - 14;
    private static final int PADDLE_W = 14;
    private static final int PADDLE_H = 96;
    private static final double BALL_R = 9;
    private static final int WIN_SCORE = 7;
    private static final String WINS_KEY = "pong_wins";

    private enum State { READY, PLAYING, PAUSED, MATCH_OVER }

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
    private final List<Point2D.Double> trail = new ArrayList<>();
    private final Random random = new Random();
    private final Random fxRandom = new Random();
    private final Timer frameTimer;

    private State state = State.READY;
    private boolean twoPlayer;
    private boolean serving;
    private long serveAt;
    private double leftY = (INNER_T + INNER_B - PADDLE_H) / 2.0;
    private double rightY = leftY;
    private double ballX = (INNER_L + INNER_R) / 2.0;
    private double ballY = (INNER_T + INNER_B) / 2.0;
    private double ballVx;
    private double ballVy;
    private int leftScore;
    private int rightScore;
    private int wins;
    private boolean upHeld;
    private boolean downHeld;
    private boolean wHeld;
    private boolean sHeld;
    private double aiError;
    private long shakeUntil;
    private long lastFrame;

    public PongScreen(Runnable exitToMenu) {
        super(W, H);
        this.exitToMenu = exitToMenu;
        this.wins = HighScores.best(WINS_KEY);
        this.frameTimer = new Timer(16, event -> frame());
        this.frameTimer.setCoalesce(true);
        installKeys();
        installMouse();
        newMatch();
        setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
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
        if (state == State.PLAYING) {
            state = State.PAUSED;
        }
    }

    private void installMouse() {
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent event) {
                moveLeftPaddle(event);
            }

            @Override
            public void mouseDragged(MouseEvent event) {
                moveLeftPaddle(event);
            }

            @Override
            public void mousePressed(MouseEvent event) {
                requestFocusInWindow();
                if (state == State.READY) {
                    startMatch();
                } else if (state == State.MATCH_OVER) {
                    newMatch();
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private void moveLeftPaddle(MouseEvent event) {
        if (twoPlayer || !isShowing()
                || (state != State.READY && state != State.PLAYING || state == State.PAUSED)) {
            return;
        }
        Point2D point = toDesign(event.getPoint());
        leftY = Theme.clamp(point.getY() - PADDLE_H / 2.0,
                INNER_T + 4, INNER_B - PADDLE_H - 4);
    }

    private void installKeys() {
        hold(KeyEvent.VK_W, "w-on", "w-off", () -> wHeld = true, () -> wHeld = false);
        hold(KeyEvent.VK_S, "s-on", "s-off", () -> sHeld = true, () -> sHeld = false);
        hold(KeyEvent.VK_UP, "up-on", "up-off", () -> upHeld = true, () -> upHeld = false);
        hold(KeyEvent.VK_DOWN, "down-on", "down-off", () -> downHeld = true, () -> downHeld = false);
        bind(KeyEvent.VK_SPACE, "start", this::handleSpace);
        bind(KeyEvent.VK_ENTER, "enter", this::handleSpace);
        bind(KeyEvent.VK_P, "pause", this::togglePause);
        bind(KeyEvent.VK_M, "mode", this::toggleMode);
        bind(KeyEvent.VK_R, "restart", this::newMatch);
        bind(KeyEvent.VK_ESCAPE, "menu", () -> {
            if (exitToMenu != null) {
                exitToMenu.run();
            }
        });
    }

    private void hold(int keyCode, String onName, String offName, Runnable on, Runnable off) {
        InputMap inputs = getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        ActionMap actions = getActionMap();
        inputs.put(KeyStroke.getKeyStroke(keyCode, 0, false), onName);
        inputs.put(KeyStroke.getKeyStroke(keyCode, 0, true), offName);
        actions.put(onName, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                if (isShowing()) {
                    on.run();
                }
            }
        });
        actions.put(offName, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                off.run();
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

    private void newMatch() {
        state = State.READY;
        leftScore = 0;
        rightScore = 0;
        serving = false;
        leftY = (INNER_T + INNER_B - PADDLE_H) / 2.0;
        rightY = leftY;
        centreBall();
        ballVx = 0;
        ballVy = 0;
        trail.clear();
        particles.clear();
        shakeUntil = 0;
        lastFrame = 0;
        repaint();
    }

    private void startMatch() {
        if (state != State.READY) {
            return;
        }
        state = State.PLAYING;
        serve();
        SoundFx.play("start");
    }

    private void handleSpace() {
        if (state == State.READY) {
            startMatch();
        } else if (state == State.MATCH_OVER) {
            newMatch();
        } else if (state == State.PAUSED) {
            state = State.PLAYING;
            lastFrame = 0;
        } else if (state == State.PLAYING) {
            state = State.PAUSED;
        }
    }

    private void togglePause() {
        if (state == State.PLAYING) {
            state = State.PAUSED;
        } else if (state == State.PAUSED) {
            state = State.PLAYING;
            lastFrame = 0;
        } else if (state == State.READY) {
            startMatch();
        }
    }

    private void toggleMode() {
        if (state != State.READY) {
            return;
        }
        twoPlayer = !twoPlayer;
        newMatch();
        SoundFx.play("click");
    }

    private void centreBall() {
        ballX = (INNER_L + INNER_R) / 2.0;
        ballY = (INNER_T + INNER_B) / 2.0;
    }

    private void serve() {
        serving = true;
        serveAt = System.currentTimeMillis() + 850;
        centreBall();
        ballVx = 0;
        ballVy = 0;
        trail.clear();
        aiError = (random.nextDouble() - 0.5) * 60;
    }

    private void launchBall() {
        serving = false;
        double direction = random.nextBoolean() ? -1 : 1;
        double angle = (random.nextDouble() - 0.5) * 0.9;
        double speed = 365;
        ballVx = Math.cos(angle) * speed * direction;
        ballVy = Math.sin(angle) * speed;
        if (Math.abs(ballVy) < 90) {
            ballVy = Math.signum(ballVy == 0 ? 1 : ballVy) * 90;
        }
        ballX = (INNER_L + INNER_R) / 2.0;
        ballY = (INNER_T + INNER_B) / 2.0;
    }

    private void frame() {
        long now = System.nanoTime();
        double dt = lastFrame == 0
                ? 1.0 / 60.0
                : Math.min(0.033, (now - lastFrame) / 1_000_000_000.0);
        lastFrame = now;
        updateParticles(dt);

        if (state == State.READY) {
            updatePaddles(dt, false);
        } else if (state == State.PLAYING) {
            updatePaddles(dt, true);
            if (serving) {
                if (System.currentTimeMillis() >= serveAt) {
                    launchBall();
                }
            } else {
                updateBall(dt, now);
            }
        }
        repaint();
    }

    private void updatePaddles(double dt, boolean playing) {
        double speed = 620;
        double leftDelta = 0;
        if (wHeld) {
            leftDelta -= 1;
        }
        if (sHeld) {
            leftDelta += 1;
        }
        if (!twoPlayer) {
            if (upHeld) {
                leftDelta -= 1;
            }
            if (downHeld) {
                leftDelta += 1;
            }
        }
        if (leftDelta != 0) {
            leftY += leftDelta * speed * dt;
        }

        if (twoPlayer) {
            double rightDelta = 0;
            if (upHeld) {
                rightDelta -= 1;
            }
            if (downHeld) {
                rightDelta += 1;
            }
            if (rightDelta != 0) {
                rightY += rightDelta * speed * dt;
            }
        } else if (playing) {
            double target = ballY - PADDLE_H / 2.0 + aiError;
            if (ballVx < 0) {
                target = (INNER_T + INNER_B - PADDLE_H) / 2.0;
            }
            double maxDelta = 380 * dt;
            rightY = moveToward(rightY, target, maxDelta);
        }
        leftY = Theme.clamp(leftY, INNER_T + 4, INNER_B - PADDLE_H - 4);
        rightY = Theme.clamp(rightY, INNER_T + 4, INNER_B - PADDLE_H - 4);
    }

    private double moveToward(double value, double target, double maxDelta) {
        if (Math.abs(target - value) <= maxDelta) {
            return target;
        }
        return value + Math.signum(target - value) * maxDelta;
    }

    private void updateBall(double dt, long now) {
        double previousX = ballX;
        ballX += ballVx * dt;
        ballY += ballVy * dt;

        if (ballY - BALL_R < INNER_T) {
            ballY = INNER_T + BALL_R;
            ballVy = Math.abs(ballVy);
            addParticles(ballX, ballY, 6, Theme.CYAN);
            SoundFx.play("wall");
        } else if (ballY + BALL_R > INNER_B) {
            ballY = INNER_B - BALL_R;
            ballVy = -Math.abs(ballVy);
            addParticles(ballX, ballY, 6, Theme.CYAN);
            SoundFx.play("wall");
        }

        double leftPaddleX = INNER_L + 24;
        double rightPaddleX = INNER_R - 24 - PADDLE_W;
        if (ballVx < 0
                && ballX - BALL_R <= leftPaddleX + PADDLE_W
                && ballX + BALL_R >= leftPaddleX
                && ballY + BALL_R >= leftY
                && ballY - BALL_R <= leftY + PADDLE_H
                && previousX - BALL_R > leftPaddleX) {
            bounceFromPaddle(leftY, leftPaddleX + PADDLE_W, true);
        } else if (ballVx > 0
                && ballX + BALL_R >= rightPaddleX
                && ballX - BALL_R <= rightPaddleX + PADDLE_W
                && ballY + BALL_R >= rightY
                && ballY - BALL_R <= rightY + PADDLE_H
                && previousX + BALL_R < rightPaddleX) {
            bounceFromPaddle(rightY, rightPaddleX, false);
        }

        trail.add(new Point2D.Double(ballX, ballY));
        while (trail.size() > 14) {
            trail.remove(0);
        }

        if (ballX + BALL_R < INNER_L) {
            pointTo(false, now);
        } else if (ballX - BALL_R > INNER_R) {
            pointTo(true, now);
        }
    }

    private void bounceFromPaddle(double paddleY, double paddleEdge, boolean leftPaddle) {
        double relative = Theme.clamp(
                (ballY - (paddleY + PADDLE_H / 2.0)) / (PADDLE_H / 2.0), -1, 1);
        double speed = Math.min(760, Math.hypot(ballVx, ballVy) + 24);
        double angle = relative * Math.toRadians(58);
        if (leftPaddle) {
            ballX = paddleEdge + BALL_R + 0.4;
            ballVx = Math.cos(angle) * speed;
        } else {
            ballX = paddleEdge - BALL_R - 0.4;
            ballVx = -Math.cos(angle) * speed;
        }
        ballVy = Math.sin(angle) * speed;
        if (Math.abs(ballVy) < 80) {
            ballVy = Math.signum(ballVy == 0 ? 1 : ballVy) * 80;
        }
        addParticles(ballX, ballY, 12, leftPaddle ? Theme.CYAN : Theme.PINK);
        shakeUntil = System.nanoTime() + 40_000_000L;
        SoundFx.play("paddle");
    }

    private void pointTo(boolean leftPlayer, long now) {
        if (leftPlayer) {
            leftScore++;
            SoundFx.play("point");
        } else {
            rightScore++;
            SoundFx.play("point");
        }
        addParticles(
                leftPlayer ? INNER_L + 8 : INNER_R - 8,
                ballY, 30, leftPlayer ? Theme.CYAN : Theme.PINK);
        shakeUntil = now + 260_000_000L;
        if (leftScore >= WIN_SCORE || rightScore >= WIN_SCORE) {
            matchOver();
        } else {
            serve();
        }
    }

    private void matchOver() {
        state = State.MATCH_OVER;
        if (!twoPlayer && leftScore > rightScore) {
            wins++;
            wins = HighScores.submit(WINS_KEY, wins);
        }
        SoundFx.play(leftScore > rightScore ? "record" : "lose");
    }

    private void addParticles(double x, double y, int count, Color base) {
        for (int i = 0; i < count; i++) {
            Particle particle = new Particle();
            double angle = random.nextDouble() * Math.PI * 2;
            double speed = 30 + random.nextDouble() * 160;
            particle.x = x;
            particle.y = y;
            particle.vx = Math.cos(angle) * speed;
            particle.vy = Math.sin(angle) * speed;
            particle.gravity = 90;
            particle.size = 2 + random.nextDouble() * 3.5;
            particle.maxLife = 0.3 + random.nextDouble() * 0.5;
            particle.life = particle.maxLife;
            particle.color = random.nextBoolean() ? base : Theme.mix(base, Color.WHITE, 0.55);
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
                double amplitude = 4.0 * Math.min(1.0, remaining / 0.26);
                content.translate(
                        (fxRandom.nextDouble() * 2 - 1) * amplitude,
                        (fxRandom.nextDouble() * 2 - 1) * amplitude);
            }
            drawHeader(content);
            drawCourt(content, now);
            drawOverlay(content, now);
            drawFooter(content);
        } finally {
            content.dispose();
        }
    }

    private void drawHeader(Graphics2D g) {
        g.setFont(Theme.bold(32));
        g.setColor(Theme.TEXT);
        g.drawString("乒乓对决", 48, 52);
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.PINK, 210));
        g.drawString("PONG  ·  FIRST TO 7", 50, 74);
        g.setColor(Theme.alpha(Theme.PINK, 170));
        g.fill(Theme.round(48, 84, 42, 3, 1.5));

        pill(g, 620, 22, 140, 54, "胜场", String.valueOf(wins), Theme.PINK);
        pill(g, 772, 22, 140, 54, "模式", twoPlayer ? "双人" : "AI", Theme.CYAN);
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

    private void drawCourt(Graphics2D g, long now) {
        Shape outer = Theme.round(CX - 7, CY - 7, CW + 14, CH + 14, 26);
        g.setColor(new Color(0, 0, 0, 100));
        g.fill(Theme.round(CX - 7, CY + 4, CW + 14, CH + 14, 26));
        g.setColor(new Color(20, 27, 42));
        g.fill(outer);
        Shape inner = Theme.round(CX, CY, CW, CH, 21);
        Graphics2D court = (Graphics2D) g.create();
        try {
            court.clip(inner);
            court.setPaint(new GradientPaint(
                    (float) CX, (float) CY, new Color(10, 18, 31),
                    (float) CX, (float) (CY + CH), new Color(7, 10, 20)));
            court.fill(inner);
            court.setPaint(new RadialGradientPaint(
                    new Point2D.Double(CX + CW / 2.0, CY + CH / 2.0),
                    360f,
                    new float[]{0f, 1f},
                    new Color[]{Theme.alpha(Theme.PINK, 18), Theme.alpha(Theme.PINK, 0)}));
            court.fill(inner);

            court.setColor(new Color(255, 255, 255, 12));
            for (int i = 0; i < 40; i++) {
                double x = CX + 20 + ((i * 83) % (CW - 40));
                double y = CY + 30 + ((i * 57) % (CH - 90));
                court.fill(Theme.circle(x, y, 1));
            }

            court.setColor(new Color(255, 255, 255, 22));
            court.setStroke(new BasicStroke(
                    2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
                    1f, new float[]{12f, 14f}, 0f));
            court.drawLine(CX + CW / 2, CY + 24, CX + CW / 2, CY + CH - 24);

            court.setColor(new Color(255, 255, 255, 18));
            court.setStroke(new BasicStroke(2f));
            court.drawLine(INNER_L, CY + 46, INNER_R, CY + 46);

            g.setFont(Theme.bold(84));
            g.setColor(Theme.alpha(Theme.CYAN, 36));
            Theme.drawCentered(g, String.valueOf(leftScore), CX + CW * 0.25, CY + 148);
            g.setColor(Theme.alpha(Theme.PINK, 36));
            Theme.drawCentered(g, String.valueOf(rightScore), CX + CW * 0.75, CY + 148);

            drawPaddle(court, INNER_L + 24, leftY, true);
            drawPaddle(court, INNER_R - 24 - PADDLE_W, rightY, false);
            for (int i = 0; i < trail.size(); i++) {
                Point2D.Double p = trail.get(i);
                double ratio = (i + 1) / (double) trail.size();
                court.setColor(Theme.alpha(Theme.CYAN, (int) (10 + ratio * 50)));
                court.fill(Theme.circle(p.x, p.y, 2 + ratio * 5));
            }
            if (!serving || state != State.PLAYING) {
                court.setPaint(new RadialGradientPaint(
                        new Point2D.Double(ballX, ballY),
                        30f,
                        new float[]{0f, 1f},
                        new Color[]{Theme.alpha(Theme.CYAN, 80), Theme.alpha(Theme.CYAN, 0)}));
                court.fill(Theme.circle(ballX, ballY, 30));
                court.setPaint(new RadialGradientPaint(
                        new Point2D.Double(ballX - 2.5, ballY - 3),
                        12f,
                        new float[]{0f, 1f},
                        new Color[]{Color.WHITE, new Color(14, 165, 233)}));
                court.fill(Theme.circle(ballX, ballY, BALL_R));
            }

            for (Particle particle : particles) {
                double ratio = Math.max(0, particle.life / particle.maxLife);
                court.setColor(Theme.alpha(particle.color, (int) (ratio * 215)));
                double size = particle.size * (0.55 + ratio * 0.45);
                court.fill(new Ellipse2D.Double(
                        particle.x - size / 2, particle.y - size / 2, size, size));
            }

            if (state == State.PLAYING && serving) {
                court.setFont(Theme.bold(16));
                court.setColor(Theme.alpha(Theme.CYAN, 190));
                Theme.drawCentered(court, "准备发球…", CX + CW / 2.0, CY + CH / 2.0 + 70);
            }
        } finally {
            court.dispose();
        }
        g.setColor(Theme.alpha(Theme.PINK, 55));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(inner);
    }

    private void drawPaddle(Graphics2D g, double x, double y, boolean left) {
        Color color = left ? Theme.CYAN : Theme.PINK;
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(x + PADDLE_W / 2, y + PADDLE_H / 2),
                60f,
                new float[]{0f, 1f},
                new Color[]{Theme.alpha(color, 55), Theme.alpha(color, 0)}));
        g.fill(Theme.round(x - 12, y - 10, PADDLE_W + 24, PADDLE_H + 20, 18));
        g.setPaint(new GradientPaint(
                (float) x, (float) y, new Color(232, 252, 255),
                (float) (x + PADDLE_W), (float) y, color.darker()));
        g.fill(Theme.round(x, y, PADDLE_W, PADDLE_H, 7));
        g.setColor(new Color(255, 255, 255, 90));
        g.setStroke(new BasicStroke(1.2f));
        g.draw(Theme.round(x, y, PADDLE_W, PADDLE_H, 7));
        g.fill(Theme.round(x + 3, y + 12, 3, PADDLE_H - 24, 1.5));
    }

    private void drawOverlay(Graphics2D g, long now) {
        if (state == State.PLAYING) {
            return;
        }
        Shape inner = Theme.round(CX, CY, CW, CH, 21);
        g.setColor(new Color(4, 7, 12, state == State.READY ? 120 : 178));
        g.fill(inner);
        Color accent = state == State.MATCH_OVER
                ? (leftScore > rightScore ? (twoPlayer ? Theme.CYAN : Theme.GREEN) : Theme.PINK)
                : Theme.CYAN;
        double cardW = 460;
        double cardH = 252;
        double cardX = CX + (CW - cardW) / 2.0;
        double cardY = CY + (CH - cardH) / 2.0;
        Shape card = Theme.round(cardX, cardY, cardW, cardH, 22);
        g.setColor(new Color(0, 0, 0, 110));
        g.fill(Theme.round(cardX, cardY + 10, cardW, cardH, 22));
        g.setPaint(new GradientPaint(
                (float) cardX, (float) cardY, new Color(20, 27, 42, 248),
                (float) cardX, (float) (cardY + cardH), new Color(11, 17, 28, 248)));
        g.fill(card);
        g.setColor(Theme.alpha(accent, 135));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(card);
        double cx = CX + CW / 2.0;

        switch (state) {
            case READY -> {
                title(g, "乒乓对决", cx, cardY + 64, Theme.CYAN);
                g.setFont(Theme.regular(14));
                g.setColor(Theme.alpha(Theme.MUTED, 240));
                Theme.drawCentered(g, twoPlayer ? "双人模式 · 先得 7 分获胜" : "AI 对战 · 先得 7 分获胜",
                        cx, cardY + 94);
                g.setFont(Theme.bold(17));
                g.setColor(Theme.CYAN);
                Theme.drawCentered(g, "按 空格 / 点击 开始", cx, cardY + 144);
                g.setFont(Theme.regular(11));
                g.setColor(Theme.alpha(Theme.DIM, 255));
                Theme.drawCentered(g, "M 切换单人 / 双人  ·  P 暂停  ·  R 重开  ·  Esc 菜单",
                        cx, cardY + 202);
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
            case MATCH_OVER -> {
                boolean leftWon = leftScore > rightScore;
                title(g, leftWon ? (twoPlayer ? "左方获胜！" : "你赢了！") : (twoPlayer ? "右方获胜！" : "AI 获胜"),
                        cx, cardY + 66, accent);
                g.setFont(Theme.bold(44));
                g.setColor(Theme.TEXT);
                Theme.drawCentered(g, leftScore + " : " + rightScore, cx, cardY + 122);
                g.setFont(Theme.regular(12));
                g.setColor(Theme.alpha(Theme.MUTED, 235));
                Theme.drawCentered(g, twoPlayer ? "本地双人对战" : "胜场 " + wins,
                        cx, cardY + 150);
                g.setFont(Theme.bold(16));
                g.setColor(accent);
                Theme.drawCentered(g, "按 R 再来一局", cx, cardY + 196);
                g.setFont(Theme.regular(11));
                g.setColor(Theme.alpha(Theme.DIM, 255));
                Theme.drawCentered(g, "Esc 返回菜单", cx, cardY + 224);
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
                twoPlayer
                        ? "左侧 W / S   ·   右侧 ↑ / ↓   ·   空格 开始 / 暂停   ·   P 暂停   ·   R 重开   ·   Esc 菜单"
                        : "鼠标 / W S / ↑ ↓  控制左侧挡板   ·   空格 开始 / 暂停   ·   M 切换双人   ·   R 重开   ·   Esc 菜单",
                W / 2.0, 780);
    }
}
