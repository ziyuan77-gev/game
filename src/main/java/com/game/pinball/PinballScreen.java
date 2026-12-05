package com.game.pinball;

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
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Breakout-inspired "弹球" game with a glowing ball, power-ups, particle
 * effects, multiple levels and a persistent high score.
 */
public final class PinballScreen extends ScaledScreen {

    private static final int W = 960;
    private static final int H = 800;
    private static final int FIELD_X = 100;
    private static final int FIELD_Y = 100;
    private static final int FIELD_W = 760;
    private static final int FIELD_H = 650;
    private static final int WALL_L = FIELD_X + 14;
    private static final int WALL_R = FIELD_X + FIELD_W - 14;
    private static final int WALL_T = FIELD_Y + 14;
    private static final double LOSS_Y = FIELD_Y + FIELD_H;
    private static final int COLS = 11;
    private static final int BRICK_W = 62;
    private static final int BRICK_H = 26;
    private static final int GAP_X = 4;
    private static final int GAP_Y = 6;
    private static final int BRICK_LEFT = (W - (COLS * BRICK_W + (COLS - 1) * GAP_X)) / 2;
    private static final int BRICK_TOP = 160;
    private static final int PADDLE_Y = 706;
    private static final int PADDLE_H = 16;
    private static final int BASE_PADDLE = 130;
    private static final double BALL_R = 9;
    private static final double PADDLE_KEY_SPEED = 660;
    private static final String SCORE_KEY = "pinball";

    private static final Color[] ROW_COLORS = {
            new Color(244, 114, 182),
            new Color(251, 146, 60),
            new Color(250, 204, 21),
            new Color(74, 222, 128),
            new Color(56, 189, 248),
            new Color(167, 139, 250),
            new Color(232, 121, 249),
            new Color(94, 234, 212)
    };

    private enum State { READY, RUNNING, PAUSED, LEVEL_CLEAR, GAME_OVER }

    private enum PowerType {
        EXPAND("长", new Color(74, 222, 128)),
        MULTI("多", new Color(192, 132, 252)),
        SLOW("慢", new Color(56, 189, 248)),
        LASER("激", new Color(250, 204, 21)),
        LIFE("命", new Color(248, 113, 113));

        final String label;
        final Color color;

        PowerType(String label, Color color) {
            this.label = label;
            this.color = color;
        }
    }

    private static final class Brick {
        final double x;
        final double y;
        final double w;
        final double h;
        final Color color;
        final int points;
        int hp;
        boolean alive = true;
        long hitUntil;

        Brick(double x, double y, double w, double h, Color color, int hp, int points) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.color = color;
            this.hp = hp;
            this.points = points;
        }
    }

    private static final class Ball {
        double x;
        double y;
        double vx;
        double vy;
        boolean attached;
        final Deque<Point2D.Double> trail = new ArrayDeque<>();
    }

    private static final class PowerUp {
        final PowerType type;
        double x;
        double y;
        final double phase;

        PowerUp(PowerType type, double x, double y, double phase) {
            this.type = type;
            this.x = x;
            this.y = y;
            this.phase = phase;
        }
    }

    private static final class Laser {
        double x;
        double y;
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
        final String text;
        final Color color;
        final double x;
        final double startY;
        final long start;
        final long end;

        FloatText(String text, Color color, double x, double startY, long start, long end) {
            this.text = text;
            this.color = color;
            this.x = x;
            this.startY = startY;
            this.start = start;
            this.end = end;
        }
    }

    private final Runnable exitToMenu;
    private final List<Brick> bricks = new ArrayList<>();
    private final List<Ball> balls = new ArrayList<>();
    private final List<PowerUp> powerUps = new ArrayList<>();
    private final List<Particle> particles = new ArrayList<>();
    private final List<FloatText> floatTexts = new ArrayList<>();
    private final List<Laser> lasers = new ArrayList<>();
    private final Random random = new Random();
    private final Random fxRandom = new Random();
    private final Timer timer;

    private State state = State.READY;
    private int score;
    private int best;
    private int lives;
    private int level;
    private int lastBonus;
    private boolean newRecord;
    private double paddleX;
    private double paddleW = BASE_PADDLE;
    private boolean leftHeld;
    private boolean rightHeld;
    private long expandUntil;
    private long slowUntil;
    private long laserUntil;
    private long paddleFlashUntil;
    private int combo = 1;
    private long comboUntil;
    private double laserTimer;
    private long shakeUntil;
    private long levelClearAt;
    private long lastFrame;
    private long frameNow;

    public PinballScreen(Runnable exitToMenu) {
        super(W, H);
        this.exitToMenu = exitToMenu;
        this.best = HighScores.best(SCORE_KEY);
        this.timer = new Timer(16, event -> frame());
        this.timer.setCoalesce(true);
        installKeys();
        installMouse();
        setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
        startNewGame();
    }

    @Override
    public void activate() {
        lastFrame = 0;
        timer.start();
        SwingUtilities.invokeLater(this::requestFocusInWindow);
        repaint();
    }

    @Override
    public void deactivate() {
        timer.stop();
        leftHeld = false;
        rightHeld = false;
        if (state == State.RUNNING) {
            state = State.PAUSED;
        }
        if (score > 0) {
            best = Math.max(best, HighScores.submit(SCORE_KEY, score));
        }
    }

    private void installMouse() {
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent event) {
                movePaddleTo(event);
            }

            @Override
            public void mouseDragged(MouseEvent event) {
                movePaddleTo(event);
            }

            @Override
            public void mousePressed(MouseEvent event) {
                requestFocusInWindow();
                if (state == State.READY) {
                    launch();
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private void movePaddleTo(MouseEvent event) {
        if (!isShowing() || (state != State.READY && state != State.RUNNING)) {
            return;
        }
        Point2D point = toDesign(event.getPoint());
        paddleX = Theme.clamp(point.getX() - paddleW / 2.0, minPaddleX(), maxPaddleX());
        if (state == State.READY) {
            syncAttached();
        }
    }

    private void installKeys() {
        bindHeld(KeyEvent.VK_LEFT, "left-press", true, () -> leftHeld = true);
        bindHeld(KeyEvent.VK_LEFT, "left-release", false, () -> leftHeld = false);
        bindHeld(KeyEvent.VK_A, "a-press", true, () -> leftHeld = true);
        bindHeld(KeyEvent.VK_A, "a-release", false, () -> leftHeld = false);
        bindHeld(KeyEvent.VK_RIGHT, "right-press", true, () -> rightHeld = true);
        bindHeld(KeyEvent.VK_RIGHT, "right-release", false, () -> rightHeld = false);
        bindHeld(KeyEvent.VK_D, "d-press", true, () -> rightHeld = true);
        bindHeld(KeyEvent.VK_D, "d-release", false, () -> rightHeld = false);

        bind(KeyEvent.VK_SPACE, "space", this::handleSpace);
        bind(KeyEvent.VK_UP, "up", this::launch);
        bind(KeyEvent.VK_ENTER, "enter", this::handleEnter);
        bind(KeyEvent.VK_P, "pause", this::handlePause);
        bind(KeyEvent.VK_R, "restart", this::startNewGame);
        bind(KeyEvent.VK_ESCAPE, "menu", () -> {
            if (exitToMenu != null) {
                exitToMenu.run();
            }
        });
    }

    private void bindHeld(int keyCode, String name, boolean pressed, Runnable action) {
        InputMap inputs = getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        ActionMap actions = getActionMap();
        inputs.put(KeyStroke.getKeyStroke(keyCode, 0, !pressed), name);
        actions.put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                if (isShowing()) {
                    action.run();
                }
            }
        });
    }

    private void bind(int keyCode, String name, Runnable action) {
        bindHeld(keyCode, name, true, action);
    }

    private void handleSpace() {
        switch (state) {
            case READY -> launch();
            case RUNNING -> {
                state = State.PAUSED;
                SoundFx.play("start");
            }
            case PAUSED -> state = State.RUNNING;
            case GAME_OVER -> startNewGame();
            case LEVEL_CLEAR -> startLevel(level + 1);
        }
    }

    private void handleEnter() {
        switch (state) {
            case READY -> launch();
            case PAUSED -> state = State.RUNNING;
            case GAME_OVER -> startNewGame();
            case LEVEL_CLEAR -> startLevel(level + 1);
            case RUNNING -> {
            }
        }
    }

    private void handlePause() {
        if (state == State.RUNNING) {
            state = State.PAUSED;
            SoundFx.play("start");
        } else if (state == State.PAUSED) {
            state = State.RUNNING;
        }
    }

    private void startNewGame() {
        if (score > 0) {
            best = Math.max(best, HighScores.submit(SCORE_KEY, score));
        }
        score = 0;
        lives = 3;
        level = 1;
        lastBonus = 0;
        newRecord = false;
        expandUntil = 0;
        slowUntil = 0;
        paddleFlashUntil = 0;
        shakeUntil = 0;
        levelClearAt = 0;
        powerUps.clear();
        particles.clear();
        floatTexts.clear();
        startLevel(1);
    }

    private void startLevel(int nextLevel) {
        level = Math.max(1, nextLevel);
        bricks.clear();
        balls.clear();
        powerUps.clear();
        particles.clear();
        floatTexts.clear();
        expandUntil = 0;
        slowUntil = 0;
        laserUntil = 0;
        laserTimer = 0;
        combo = 1;
        comboUntil = 0;
        lasers.clear();
        paddleFlashUntil = 0;
        levelClearAt = 0;
        paddleW = BASE_PADDLE;
        paddleX = (W - paddleW) / 2.0;

        int rows = Math.min(4 + level, 8);
        for (int row = 0; row < rows; row++) {
            Color color = ROW_COLORS[(row + level - 1) % ROW_COLORS.length];
            for (int col = 0; col < COLS; col++) {
                int hp = 1;
                if (level >= 2 && random.nextDouble() < Math.min(0.10 + (level - 2) * 0.06, 0.35)) {
                    hp = 2;
                }
                int points = (rows - row) * 10 + 20;
                bricks.add(new Brick(
                        BRICK_LEFT + col * (BRICK_W + GAP_X),
                        BRICK_TOP + row * (BRICK_H + GAP_Y),
                        BRICK_W, BRICK_H, color, hp, points));
            }
        }

        Ball ball = new Ball();
        ball.attached = true;
        balls.add(ball);
        syncAttached();
        state = State.READY;
        frameNow = System.currentTimeMillis();
        repaint();
    }

    private void launch() {
        if (state != State.READY) {
            return;
        }
        double speed = ballSpeed(frameNow);
        boolean launched = false;
        for (Ball ball : balls) {
            if (!ball.attached) {
                continue;
            }
            ball.attached = false;
            double angle = Math.toRadians(-90 + (random.nextDouble() - 0.5) * 18);
            ball.vx = Math.cos(angle) * speed;
            ball.vy = Math.sin(angle) * speed;
            ball.trail.clear();
            launched = true;
        }
        if (launched) {
            state = State.RUNNING;
            SoundFx.play("launch");
        }
    }

    private void frame() {
        long now = System.currentTimeMillis();
        double dt = lastFrame == 0
                ? 1.0 / 60.0
                : Math.min(0.033, (now - lastFrame) / 1000.0);
        lastFrame = now;
        frameNow = now;

        updateParticles(dt);
        floatTexts.removeIf(text -> now >= text.end);
        if (state != State.PAUSED) {
            expireEffects(now);
        }

        switch (state) {
            case READY -> {
                movePaddle(dt);
                syncAttached();
            }
            case RUNNING -> {
                movePaddle(dt);
                updateLaserWeapon(dt, now);
                updateLasers(dt, now);
                updatePowerUps(dt, now);
                updateBalls(dt, now);
            }
            case LEVEL_CLEAR -> {
                if (now >= levelClearAt) {
                    startLevel(level + 1);
                }
            }
            case PAUSED, GAME_OVER -> {
            }
        }
        repaint();
    }

    private void expireEffects(long now) {
        if (expandUntil > 0 && now >= expandUntil) {
            expandUntil = 0;
            setPaddleWidth(BASE_PADDLE);
            if (state == State.READY) {
                syncAttached();
            }
        }
        if (slowUntil > 0 && now >= slowUntil) {
            slowUntil = 0;
        }
        if (laserUntil > 0 && now >= laserUntil) {
            laserUntil = 0;
        }
        if (comboUntil > 0 && now >= comboUntil) {
            combo = 1;
        }
    }

    private void updateLaserWeapon(double dt, long now) {
        if (now >= laserUntil) {
            return;
        }
        laserTimer -= dt;
        if (laserTimer > 0) {
            return;
        }
        laserTimer = 0.38;
        Laser left = new Laser();
        left.x = paddleX + 16;
        left.y = PADDLE_Y - 8;
        lasers.add(left);
        Laser right = new Laser();
        right.x = paddleX + paddleW - 16;
        right.y = PADDLE_Y - 8;
        lasers.add(right);
        SoundFx.play("laser");
    }

    private void updateLasers(double dt, long now) {
        Iterator<Laser> iterator = lasers.iterator();
        while (iterator.hasNext()) {
            Laser laser = iterator.next();
            laser.y -= 680 * dt;
            if (laser.y < WALL_T) {
                iterator.remove();
                continue;
            }
            boolean hit = false;
            for (Brick brick : bricks) {
                if (!brick.alive) {
                    continue;
                }
                if (laser.x >= brick.x && laser.x <= brick.x + brick.w
                        && laser.y >= brick.y && laser.y <= brick.y + brick.h) {
                    damageBrick(brick, now);
                    hit = true;
                    break;
                }
            }
            if (hit) {
                iterator.remove();
            }
        }
    }

    private void movePaddle(double dt) {
        double velocity = 0;
        if (leftHeld) {
            velocity -= PADDLE_KEY_SPEED;
        }
        if (rightHeld) {
            velocity += PADDLE_KEY_SPEED;
        }
        if (velocity != 0) {
            paddleX = Theme.clamp(paddleX + velocity * dt, minPaddleX(), maxPaddleX());
            if (state == State.READY) {
                syncAttached();
            }
        }
    }

    private double minPaddleX() {
        return WALL_L + 8;
    }

    private double maxPaddleX() {
        return WALL_R - 8 - paddleW;
    }

    private void setPaddleWidth(double width) {
        double center = paddleX + paddleW / 2.0;
        paddleW = width;
        paddleX = Theme.clamp(center - paddleW / 2.0, minPaddleX(), maxPaddleX());
    }

    private void syncAttached() {
        for (Ball ball : balls) {
            if (ball.attached) {
                ball.x = paddleX + paddleW / 2.0;
                ball.y = PADDLE_Y - BALL_R - 1;
                ball.vx = 0;
                ball.vy = 0;
                ball.trail.clear();
            }
        }
    }

    private double ballSpeed(long now) {
        double speed = 340 + (level - 1) * 28.0;
        speed = Math.min(speed, 560);
        if (now < slowUntil) {
            speed *= 0.68;
        }
        return speed;
    }

    private void updateBalls(double dt, long now) {
        double targetSpeed = ballSpeed(now);
        List<Ball> lost = new ArrayList<>();

        for (Ball ball : balls) {
            if (ball.attached) {
                continue;
            }

            double magnitude = Math.hypot(ball.vx, ball.vy);
            if (magnitude > 1e-6) {
                double factor = targetSpeed / magnitude;
                ball.vx *= factor;
                ball.vy *= factor;
            } else {
                ball.vx = 0;
                ball.vy = -targetSpeed;
            }

            double minVertical = targetSpeed * 0.27;
            if (Math.abs(ball.vy) < minVertical) {
                double horizontalSign = ball.vx >= 0 ? 1 : -1;
                ball.vy = (ball.vy >= 0 ? 1 : -1) * minVertical;
                ball.vx = horizontalSign
                        * Math.sqrt(Math.max(0, targetSpeed * targetSpeed - minVertical * minVertical));
            }

            int steps = Math.max(1, (int) Math.ceil(targetSpeed * dt / 6.0));
            double stepTime = dt / steps;
            boolean gone = false;
            for (int step = 0; step < steps; step++) {
                double previousX = ball.x;
                double previousY = ball.y;
                ball.x += ball.vx * stepTime;
                ball.y += ball.vy * stepTime;

                bounceWalls(ball, now);
                collideBricks(ball, previousX, previousY, now);
                collidePaddle(ball, now);

                if (ball.y - BALL_R > LOSS_Y) {
                    gone = true;
                    break;
                }
            }

            if (gone) {
                lost.add(ball);
            } else {
                ball.trail.addLast(new Point2D.Double(ball.x, ball.y));
                while (ball.trail.size() > 12) {
                    ball.trail.removeFirst();
                }
            }
        }

        if (!lost.isEmpty()) {
            balls.removeAll(lost);
            for (Ball ball : lost) {
                spawnBurst(ball.x, Math.min(LOSS_Y - 4, ball.y), 14, Theme.CYAN);
            }
            shakeUntil = Math.max(shakeUntil, now + 220);
        }

        if (bricks.stream().noneMatch(brick -> brick.alive)) {
            levelClear(now);
            return;
        }

        if (balls.isEmpty()) {
            loseLife(now);
        }
    }

    private void bounceWalls(Ball ball, long now) {
        if (ball.x - BALL_R < WALL_L) {
            ball.x = WALL_L + BALL_R;
            ball.vx = Math.abs(ball.vx);
            SoundFx.play("wall");
        } else if (ball.x + BALL_R > WALL_R) {
            ball.x = WALL_R - BALL_R;
            ball.vx = -Math.abs(ball.vx);
            SoundFx.play("wall");
        }
        if (ball.y - BALL_R < WALL_T) {
            ball.y = WALL_T + BALL_R;
            ball.vy = Math.abs(ball.vy);
            SoundFx.play("wall");
        }
    }

    private void collidePaddle(Ball ball, long now) {
        if (ball.vy <= 0 || ball.y > PADDLE_Y + 5) {
            return;
        }
        double nearestX = Theme.clamp(ball.x, paddleX, paddleX + paddleW);
        double nearestY = Theme.clamp(ball.y, PADDLE_Y, PADDLE_Y + PADDLE_H);
        double dx = ball.x - nearestX;
        double dy = ball.y - nearestY;
        if (dx * dx + dy * dy > BALL_R * BALL_R) {
            return;
        }

        double offset = Theme.clamp(
                (ball.x - (paddleX + paddleW / 2.0)) / (paddleW / 2.0), -1.0, 1.0);
        double angle = Math.toRadians(offset * 62);
        double speed = ballSpeed(now);
        ball.vx = Math.sin(angle) * speed;
        ball.vy = -Math.cos(angle) * speed;
        ball.y = PADDLE_Y - BALL_R - 0.5;
        paddleFlashUntil = now + 110;
        SoundFx.play("paddle");
        spawnBurst(ball.x, PADDLE_Y, 5, Theme.CYAN);
    }

    private void collideBricks(Ball ball, double previousX, double previousY, long now) {
        for (Brick brick : bricks) {
            if (!brick.alive) {
                continue;
            }
            double closestX = Theme.clamp(ball.x, brick.x, brick.x + brick.w);
            double closestY = Theme.clamp(ball.y, brick.y, brick.y + brick.h);
            double dx = ball.x - closestX;
            double dy = ball.y - closestY;
            if (dx * dx + dy * dy > BALL_R * BALL_R) {
                continue;
            }

            boolean fromTop = previousY + BALL_R <= brick.y + 1.5;
            boolean fromBottom = previousY - BALL_R >= brick.y + brick.h - 1.5;
            boolean fromLeft = previousX + BALL_R <= brick.x + 1.5;
            boolean fromRight = previousX - BALL_R >= brick.x + brick.w - 1.5;

            if (fromTop) {
                ball.y = brick.y - BALL_R - 0.1;
                ball.vy = -Math.abs(ball.vy);
            } else if (fromBottom) {
                ball.y = brick.y + brick.h + BALL_R + 0.1;
                ball.vy = Math.abs(ball.vy);
            } else if (fromLeft) {
                ball.x = brick.x - BALL_R - 0.1;
                ball.vx = -Math.abs(ball.vx);
            } else if (fromRight) {
                ball.x = brick.x + brick.w + BALL_R + 0.1;
                ball.vx = Math.abs(ball.vx);
            } else {
                // Corner entrance: pick the axis with the smallest penetration.
                double leftPen = Math.abs(ball.x + BALL_R - brick.x);
                double rightPen = Math.abs(brick.x + brick.w - (ball.x - BALL_R));
                double topPen = Math.abs(ball.y + BALL_R - brick.y);
                double bottomPen = Math.abs(brick.y + brick.h - (ball.y - BALL_R));
                double minimum = Math.min(Math.min(leftPen, rightPen), Math.min(topPen, bottomPen));
                if (minimum == topPen) {
                    ball.y = brick.y - BALL_R - 0.1;
                    ball.vy = -Math.abs(ball.vy);
                } else if (minimum == bottomPen) {
                    ball.y = brick.y + brick.h + BALL_R + 0.1;
                    ball.vy = Math.abs(ball.vy);
                } else if (minimum == leftPen) {
                    ball.x = brick.x - BALL_R - 0.1;
                    ball.vx = -Math.abs(ball.vx);
                } else {
                    ball.x = brick.x + brick.w + BALL_R + 0.1;
                    ball.vx = Math.abs(ball.vx);
                }
            }

            damageBrick(brick, now);
            break;
        }
    }

    private void damageBrick(Brick brick, long now) {
        brick.hp--;
        brick.hitUntil = now + 110;
        shakeUntil = Math.max(shakeUntil, now + 55);
        if (comboUntil > 0 && now < comboUntil) {
            combo = Math.min(9, combo + 1);
        } else {
            combo = 1;
        }
        comboUntil = now + 2_400;
        double cx = brick.x + brick.w / 2;
        double cy = brick.y + brick.h / 2;
        if (brick.hp <= 0) {
            brick.alive = false;
            int gained = brick.points * Math.min(5, combo);
            score += gained;
            addFloatAt("+" + gained, brick.color, cx, cy);
            spawnBrickParticles(brick);
            SoundFx.play("brick");
            if (powerUps.size() < 4 && random.nextDouble() < 0.16) {
                dropPowerUp(brick);
            }
        } else {
            int gained = 5 * Math.min(5, combo);
            score += gained;
            addFloatAt("+" + gained, brick.color, cx, cy);
            spawnBurst(cx, cy, 6, brick.color);
            SoundFx.play("strong");
        }
    }

    private void dropPowerUp(Brick brick) {
        double roll = random.nextDouble();
        PowerType type;
        if (roll < 0.27) {
            type = PowerType.EXPAND;
        } else if (roll < 0.49) {
            type = PowerType.MULTI;
        } else if (roll < 0.66) {
            type = PowerType.SLOW;
        } else if (roll < 0.84) {
            type = PowerType.LASER;
        } else {
            type = PowerType.LIFE;
        }
        powerUps.add(new PowerUp(
                type,
                brick.x + brick.w / 2 - 23,
                brick.y + brick.h / 2 - 10,
                random.nextDouble() * Math.PI * 2));
    }

    private void updatePowerUps(double dt, long now) {
        Iterator<PowerUp> iterator = powerUps.iterator();
        while (iterator.hasNext()) {
            PowerUp powerUp = iterator.next();
            powerUp.y += 145 * dt;
            if (powerUp.y > LOSS_Y + 20) {
                iterator.remove();
                continue;
            }
            boolean caught = powerUp.x + 46 >= paddleX
                    && powerUp.x <= paddleX + paddleW
                    && powerUp.y + 20 >= PADDLE_Y
                    && powerUp.y <= PADDLE_Y + PADDLE_H;
            if (caught) {
                applyPowerUp(powerUp.type, now);
                spawnBurst(powerUp.x + 23, powerUp.y + 10, 18, powerUp.type.color);
                iterator.remove();
            }
        }
    }

    private void applyPowerUp(PowerType type, long now) {
        switch (type) {
            case EXPAND -> {
                expandUntil = Math.max(expandUntil, now + 10_000);
                setPaddleWidth(BASE_PADDLE + 60);
                addFloat("挡板加长 +10s", Theme.GREEN);
            }
            case SLOW -> {
                slowUntil = Math.max(slowUntil, now + 8_000);
                addFloat("慢速球 8s", Theme.CYAN);
            }
            case LASER -> {
                laserUntil = Math.max(laserUntil, now + 10_000);
                laserTimer = 0;
                addFloat("激光炮 10s", Theme.YELLOW);
            }
            case MULTI -> {
                Ball source = null;
                for (Ball ball : balls) {
                    if (!ball.attached) {
                        source = ball;
                        break;
                    }
                }
                if (source != null) {
                    int add = Math.min(2, 8 - balls.size());
                    double baseAngle = Math.atan2(source.vy, source.vx);
                    double speed = ballSpeed(now);
                    for (int i = 0; i < add; i++) {
                        Ball extra = new Ball();
                        extra.x = source.x;
                        extra.y = source.y;
                        double angle = baseAngle + (i == 0 ? 0.42 : -0.42);
                        extra.vx = Math.cos(angle) * speed;
                        extra.vy = Math.sin(angle) * speed;
                        balls.add(extra);
                    }
                    addFloat(add > 0 ? "多重球 +" + add : "球数已满", Theme.PURPLE);
                }
            }
            case LIFE -> {
                if (lives < 5) {
                    lives++;
                    addFloat("生命 +1", Theme.RED);
                } else {
                    score += 100;
                    addFloat("生命已满 +100", Theme.RED);
                }
            }
        }
        paddleFlashUntil = now + 160;
        SoundFx.play("power");
    }

    private void addFloat(String text, Color color) {
        long now = System.currentTimeMillis();
        floatTexts.add(new FloatText(
                text, color, paddleX + paddleW / 2.0, PADDLE_Y - 36, now, now + 1200));
    }

    private void addFloatAt(String text, Color color, double x, double y) {
        long now = System.currentTimeMillis();
        floatTexts.add(new FloatText(text, color, x, y, now, now + 900));
    }

    private void loseLife(long now) {
        lives--;
        balls.clear();
        powerUps.clear();
        floatTexts.clear();
        expandUntil = 0;
        slowUntil = 0;
        shakeUntil = now + 420;
        spawnBurst(W / 2.0, LOSS_Y - 20, 28, Theme.RED);
        SoundFx.play("lose");

        if (lives <= 0) {
            gameOver(now);
            return;
        }

        double center = paddleX + paddleW / 2.0;
        paddleW = BASE_PADDLE;
        paddleX = Theme.clamp(center - paddleW / 2.0, minPaddleX(), maxPaddleX());
        Ball ball = new Ball();
        ball.attached = true;
        balls.add(ball);
        syncAttached();
        state = State.READY;
    }

    private void gameOver(long now) {
        state = State.GAME_OVER;
        int previousBest = best;
        best = Math.max(best, HighScores.submit(SCORE_KEY, score));
        newRecord = score > 0 && score > previousBest;
        shakeUntil = now + 380;
        SoundFx.play(newRecord ? "record" : "lose");
        spawnBurst(FIELD_X + FIELD_W / 2.0, FIELD_Y + FIELD_H / 2.0, 40, Theme.RED);
    }

    private void levelClear(long now) {
        if (state != State.RUNNING) {
            return;
        }
        state = State.LEVEL_CLEAR;
        lastBonus = 100 * level;
        score += lastBonus;
        levelClearAt = now + 2100;
        powerUps.clear();
        balls.clear();
        lasers.clear();
        combo = 1;
        comboUntil = 0;
        floatTexts.clear();
        shakeUntil = now + 220;
        SoundFx.play("level");

        for (int i = 0; i < 70; i++) {
            Particle particle = new Particle();
            particle.x = FIELD_X + 30 + random.nextDouble() * (FIELD_W - 60);
            particle.y = FIELD_Y + 30 + random.nextDouble() * 120;
            particle.vx = (random.nextDouble() - 0.5) * 110;
            particle.vy = 20 + random.nextDouble() * 90;
            particle.gravity = 120;
            particle.size = 3 + random.nextDouble() * 4;
            particle.maxLife = 1.2 + random.nextDouble() * 1.2;
            particle.life = particle.maxLife;
            particle.color = ROW_COLORS[random.nextInt(ROW_COLORS.length)];
            particles.add(particle);
        }
    }

    private void spawnBurst(double x, double y, int count, Color base) {
        for (int i = 0; i < count; i++) {
            Particle particle = new Particle();
            double angle = random.nextDouble() * Math.PI * 2;
            double speed = 30 + random.nextDouble() * 150;
            particle.x = x;
            particle.y = y;
            particle.vx = Math.cos(angle) * speed;
            particle.vy = Math.sin(angle) * speed - 20;
            particle.gravity = 160;
            particle.size = 2 + random.nextDouble() * 3.4;
            particle.maxLife = 0.35 + random.nextDouble() * 0.5;
            particle.life = particle.maxLife;
            particle.color = random.nextBoolean() ? base : Theme.mix(base, Color.WHITE, 0.55);
            particles.add(particle);
        }
    }

    private void spawnBrickParticles(Brick brick) {
        for (int i = 0; i < 12; i++) {
            Particle particle = new Particle();
            double angle = random.nextDouble() * Math.PI * 2;
            double speed = 30 + random.nextDouble() * 130;
            particle.x = brick.x + random.nextDouble() * brick.w;
            particle.y = brick.y + random.nextDouble() * brick.h;
            particle.vx = Math.cos(angle) * speed;
            particle.vy = Math.sin(angle) * speed - 25;
            particle.gravity = 210;
            particle.size = 2.5 + random.nextDouble() * 3.5;
            particle.maxLife = 0.4 + random.nextDouble() * 0.5;
            particle.life = particle.maxLife;
            particle.color = random.nextBoolean()
                    ? brick.color
                    : Theme.mix(brick.color, Color.WHITE, 0.5);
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
            particle.vx *= 1 - 0.9 * dt;
        }
    }

    @Override
    protected void paintScreen(Graphics2D g, int width, int height, long now) {
        Theme.background(g, width, height);

        Graphics2D content = (Graphics2D) g.create();
        try {
            long millis = System.currentTimeMillis();
            if (millis < shakeUntil) {
                double remaining = (shakeUntil - millis) / 1000.0;
                double amplitude = 5.0 * Math.min(1.0, remaining / 0.42);
                content.translate(
                        (fxRandom.nextDouble() * 2 - 1) * amplitude,
                        (fxRandom.nextDouble() * 2 - 1) * amplitude);
            }
            drawHeader(content, millis);
            drawField(content, millis);
            drawOverlay(content, millis);
            drawFooter(content);
        } finally {
            content.dispose();
        }
    }

    private void drawHeader(Graphics2D g, long now) {
        g.setFont(Theme.bold(32));
        g.setColor(Theme.TEXT);
        g.drawString("弹球", 48, 52);

        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.ORANGE, 215));
        g.drawString("BOUNCE  ·  BREAKOUT", 50, 74);

        g.setColor(Theme.alpha(Theme.ORANGE, 175));
        g.fill(Theme.round(48, 84, 42, 3, 1.5));

        statPill(g, 500, 22, 155, 54, "得分", score, Theme.ORANGE);
        statPill(g, 668, 22, 155, 54, "最高分", Math.max(best, score), Theme.TEXT);

        for (int i = 0; i < lives; i++) {
            drawHeart(g, 904 - i * 22, 34, 15.5, Theme.RED, true);
        }
        if (lives <= 0) {
            drawHeart(g, 904, 34, 15.5, Theme.DIM, false);
        }

        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.MUTED, 220));
        Theme.drawRight(g, "第 " + level + " 关  ·  " + aliveBricks() + " 块砖", 912, 84);
    }

    private void statPill(Graphics2D g, double x, double y, double w, double h,
                          String label, int value, Color color) {
        Shape pill = Theme.round(x, y, w, h, 14);
        g.setColor(Theme.alpha(Theme.PANEL, 205));
        g.fill(pill);
        g.setColor(Theme.alpha(color, 52));
        g.setStroke(new BasicStroke(1.1f));
        g.draw(pill);

        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.MUTED, 220));
        g.drawString(label, (float) (x + 16), (float) (y + 21));

        g.setFont(Theme.bold(21));
        g.setColor(color);
        g.drawString(String.valueOf(value), (float) (x + 16), (float) (y + 44));
    }

    private void drawHeart(Graphics2D g, double x, double y, double size, Color color, boolean filled) {
        Path2D.Double heart = new Path2D.Double();
        heart.moveTo(x, y + size * 0.28);
        heart.curveTo(x - size * 0.52, y - size * 0.12,
                x - size * 0.48, y + size * 0.42,
                x, y + size * 0.88);
        heart.curveTo(x + size * 0.48, y + size * 0.42,
                x + size * 0.52, y - size * 0.12,
                x, y + size * 0.28);
        if (filled) {
            g.setColor(Theme.alpha(color, 235));
            g.fill(heart);
        } else {
            g.setColor(Theme.alpha(color, 130));
            g.setStroke(new BasicStroke(1.2f));
            g.draw(heart);
        }
    }

    private int aliveBricks() {
        int alive = 0;
        for (Brick brick : bricks) {
            if (brick.alive) {
                alive++;
            }
        }
        return alive;
    }

    private void drawField(Graphics2D g, long now) {
        Shape outer = Theme.round(FIELD_X - 7, FIELD_Y - 7, FIELD_W + 14, FIELD_H + 14, 27);
        g.setColor(new Color(0, 0, 0, 100));
        g.fill(Theme.round(FIELD_X - 7, FIELD_Y + 4, FIELD_W + 14, FIELD_H + 14, 27));
        g.setColor(new Color(24, 29, 43));
        g.fill(outer);

        Shape inner = Theme.round(FIELD_X, FIELD_Y, FIELD_W, FIELD_H, 22);
        Graphics2D field = (Graphics2D) g.create();
        try {
            field.clip(inner);
            field.setPaint(new GradientPaint(
                    (float) FIELD_X, (float) FIELD_Y, new Color(12, 16, 28),
                    (float) FIELD_X, (float) (FIELD_Y + FIELD_H), new Color(8, 11, 19)));
            field.fill(inner);

            field.setPaint(new RadialGradientPaint(
                    new Point2D.Double(FIELD_X + FIELD_W * 0.5, FIELD_Y + FIELD_H * 0.25),
                    360f,
                    new float[]{0f, 1f},
                    new Color[]{Theme.alpha(Theme.CYAN, 15), Theme.alpha(Theme.CYAN, 0)}));
            field.fill(inner);

            // Faint star field inside the board.
            field.setColor(new Color(255, 255, 255, 12));
            for (int i = 0; i < 70; i++) {
                double sx = FIELD_X + 22 + ((i * 97) % (FIELD_W - 44));
                double sy = FIELD_Y + 60 + ((i * 53) % (FIELD_H - 130));
                field.fill(Theme.circle(sx, sy, i % 5 == 0 ? 1.5 : 0.9));
            }

            // Side rails.
            field.setColor(Theme.alpha(Theme.CYAN, 24));
            field.fillRect(WALL_L - 10, WALL_T - 20, 2, FIELD_H - 70);
            field.fillRect(WALL_R + 8, WALL_T - 20, 2, FIELD_H - 70);

            field.setPaint(new GradientPaint(
                    (float) 0, (float) (LOSS_Y - 70), Theme.alpha(Theme.RED, 0),
                    (float) 0, (float) LOSS_Y, Theme.alpha(Theme.RED, 24)));
            field.fillRect(FIELD_X, (int) (LOSS_Y - 70), FIELD_W, 70);

            drawBricks(field, now);
            drawPowerUps(field, now);
            drawLasers(field);
            drawParticles(field);
            drawPaddle(field, now);
            drawBalls(field, now);
            drawEffectChips(field, now);
            drawFloatTexts(field, now);
        } finally {
            field.dispose();
        }

        g.setColor(Theme.alpha(Theme.ORANGE, 65));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(inner);
        g.setColor(new Color(255, 255, 255, 10));
        g.draw(Theme.round(FIELD_X + 1, FIELD_Y + 1, FIELD_W - 2, FIELD_H - 2, 21));
    }

    private void drawBricks(Graphics2D g, long now) {
        for (Brick brick : bricks) {
            if (!brick.alive) {
                continue;
            }
            Color base = brick.color;
            if (now < brick.hitUntil) {
                base = Theme.mix(base, Color.WHITE, 0.65);
            }
            Shape shape = Theme.round(brick.x, brick.y, brick.w, brick.h, 8);
            g.setColor(new Color(0, 0, 0, 55));
            g.fill(Theme.round(brick.x, brick.y + 3, brick.w, brick.h, 8));
            g.setPaint(new GradientPaint(
                    (float) brick.x, (float) brick.y, base.brighter(),
                    (float) brick.x, (float) (brick.y + brick.h), base.darker()));
            g.fill(shape);
            g.setColor(new Color(255, 255, 255, 48));
            g.setStroke(new BasicStroke(1f));
            g.draw(shape);
            g.setColor(new Color(255, 255, 255, 50));
            g.fill(Theme.round(brick.x + 6, brick.y + 4, brick.w - 12, 4, 2));
            g.setColor(new Color(0, 0, 0, 36));
            g.fill(Theme.round(brick.x + 4, brick.y + brick.h - 6, brick.w - 8, 3, 1.5));

            if (brick.hp >= 2) {
                g.setColor(new Color(255, 255, 255, 130));
                g.setStroke(new BasicStroke(1.3f));
                g.draw(Theme.round(brick.x + 3, brick.y + 3, brick.w - 6, brick.h - 6, 6));
                g.setColor(new Color(255, 255, 255, 105));
                g.fill(Theme.circle(brick.x + brick.w / 2, brick.y + brick.h / 2, 2.6));
            }
        }
    }

    private void drawLasers(Graphics2D g) {
        for (Laser laser : lasers) {
            g.setColor(Theme.alpha(Theme.YELLOW, 55));
            g.fill(Theme.round(laser.x - 4, laser.y - 12, 8, 18, 4));
            g.setColor(new Color(255, 252, 210));
            g.fill(Theme.round(laser.x - 1.5, laser.y - 9, 3, 13, 1.5));
        }
    }

    private void drawEffectChips(Graphics2D g, long now) {
        double x = FIELD_X + 18;
        double y = FIELD_Y + 20;
        if (now < laserUntil) {
            x = drawChip(g, x, y, "激光 " + ((laserUntil - now + 999) / 1000) + "s", Theme.YELLOW);
        }
        if (now < expandUntil) {
            x = drawChip(g, x, y, "加长 " + ((expandUntil - now + 999) / 1000) + "s", Theme.GREEN);
        }
        if (now < slowUntil) {
            x = drawChip(g, x, y, "慢速 " + ((slowUntil - now + 999) / 1000) + "s", Theme.CYAN);
        }
        if (combo > 1 && now < comboUntil) {
            drawChip(g, x, y, "连击 x" + combo, Theme.PINK);
        }
    }

    private double drawChip(Graphics2D g, double x, double y, String text, Color color) {
        g.setFont(Theme.bold(10));
        FontMetrics metrics = g.getFontMetrics();
        double width = metrics.stringWidth(text) + 20;
        Shape chip = Theme.round(x, y, width, 22, 11);
        g.setColor(new Color(8, 14, 24, 190));
        g.fill(chip);
        g.setColor(Theme.alpha(color, 100));
        g.setStroke(new BasicStroke(1f));
        g.draw(chip);
        g.setColor(color);
        Theme.drawCentered(g, text, x + width / 2, y + 15);
        return x + width + 8;
    }

    private void drawPowerUps(Graphics2D g, long now) {
        for (PowerUp powerUp : powerUps) {
            double sway = Math.sin(now / 320.0 + powerUp.phase) * 2.2;
            double x = powerUp.x + sway;
            double y = powerUp.y;
            Color color = powerUp.type.color;

            g.setPaint(new RadialGradientPaint(
                    new Point2D.Double(x + 23, y + 10),
                    34f,
                    new float[]{0f, 1f},
                    new Color[]{Theme.alpha(color, 60), Theme.alpha(color, 0)}));
            g.fill(new Ellipse2D.Double(x - 11, y - 24, 68, 68));

            Shape capsule = Theme.round(x, y, 46, 20, 10);
            g.setPaint(new GradientPaint(
                    (float) x, (float) y, color.brighter(),
                    (float) x, (float) (y + 20), color.darker()));
            g.fill(capsule);
            g.setColor(new Color(255, 255, 255, 70));
            g.setStroke(new BasicStroke(1f));
            g.draw(capsule);
            g.setColor(new Color(255, 255, 255, 50));
            g.fill(Theme.round(x + 5, y + 3.5, 36, 3, 1.5));

            g.setFont(Theme.bold(11));
            g.setColor(new Color(9, 14, 22, 220));
            Theme.drawCentered(g, powerUp.type.label, x + 23, y + 14.5);
        }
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

    private void drawPaddle(Graphics2D g, long now) {
        Color color = now < slowUntil ? Theme.CYAN : now < expandUntil ? Theme.GREEN : Theme.CYAN;
        double x = paddleX;
        double y = PADDLE_Y;
        double w = paddleW;

        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(x + w / 2, y + PADDLE_H / 2),
                (float) (w * 0.72),
                new float[]{0f, 1f},
                new Color[]{Theme.alpha(color, 35), Theme.alpha(color, 0)}));
        g.fill(Theme.round(x - 16, y - 10, w + 32, 40, 20));

        g.setPaint(new GradientPaint(
                (float) x, (float) y, new Color(224, 245, 255),
                (float) x, (float) (y + PADDLE_H), color.darker().darker()));
        g.fill(Theme.round(x, y, w, PADDLE_H, 8));
        g.setColor(Theme.alpha(color, 180));
        g.setStroke(new BasicStroke(1.2f));
        g.draw(Theme.round(x, y, w, PADDLE_H, 8));
        g.setColor(new Color(255, 255, 255, 130));
        g.fill(Theme.round(x + 12, y + 3, w - 24, 3.5, 1.75));

        if (now < paddleFlashUntil) {
            g.setColor(new Color(255, 255, 255, 90));
            g.fill(Theme.round(x - 3, y - 2, w + 6, PADDLE_H + 4, 9));
        }
    }

    private void drawBalls(Graphics2D g, long now) {
        for (Ball ball : balls) {
            for (Point2D.Double point : ball.trail) {
                double distanceToHead = Math.hypot(point.x - ball.x, point.y - ball.y);
                double ratio = Theme.clamp(1.0 - distanceToHead / 90.0, 0.0, 1.0);
                double radius = 1.5 + ratio * 4.5;
                g.setColor(Theme.alpha(Theme.CYAN, (int) (12 + ratio * 45)));
                g.fill(Theme.circle(point.x, point.y, radius));
            }

            g.setPaint(new RadialGradientPaint(
                    new Point2D.Double(ball.x, ball.y),
                    24f,
                    new float[]{0f, 0.42f, 1f},
                    new Color[]{
                            Theme.alpha(Theme.CYAN, 84),
                            Theme.alpha(Theme.CYAN, 30),
                            Theme.alpha(Theme.CYAN, 0)}));
            g.fill(Theme.circle(ball.x, ball.y, 24));

            g.setPaint(new RadialGradientPaint(
                    new Point2D.Double(ball.x - 2.6, ball.y - 3.0),
                    10f,
                    new float[]{0f, 0.55f, 1f},
                    new Color[]{Color.WHITE, new Color(186, 230, 253), new Color(14, 165, 233)}));
            g.fill(Theme.circle(ball.x, ball.y, BALL_R));
            g.setColor(new Color(255, 255, 255, 150));
            g.setStroke(new BasicStroke(1f));
            g.draw(Theme.circle(ball.x, ball.y, BALL_R));

            if (ball.attached) {
                double pulse = 0.6 + 0.4 * Math.sin(now / 330.0);
                g.setColor(Theme.alpha(Theme.CYAN, 40));
                g.setStroke(new BasicStroke(
                        1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
                        1f, new float[]{6f, 7f}, 0f));
                g.drawLine((int) ball.x, (int) (ball.y - 16),
                        (int) ball.x, WALL_T + 20);

                g.setFont(Theme.bold(15));
                g.setColor(Theme.alpha(Theme.CYAN, (int) (160 + pulse * 80)));
                Theme.drawCentered(g, "点击 / 空格 发射", FIELD_X + FIELD_W / 2.0, PADDLE_Y - 60);
                g.setFont(Theme.regular(12));
                g.setColor(Theme.alpha(Theme.MUTED, 210));
                Theme.drawCentered(g, "移动鼠标或 ← → 控制挡板", FIELD_X + FIELD_W / 2.0, PADDLE_Y - 40);
            }
        }
    }

    private void drawFloatTexts(Graphics2D g, long now) {
        for (FloatText text : floatTexts) {
            double total = Math.max(1, text.end - text.start);
            double progress = Theme.clamp((now - text.start) / total, 0, 1);
            double y = text.startY - progress * 38;
            int alpha = (int) ((1 - progress) * 235);
            g.setFont(Theme.bold(16));
            g.setColor(Theme.alpha(Color.BLACK, Math.min(alpha, 120)));
            Theme.drawCentered(g, text.text, text.x + 1.5, y + 2);
            g.setColor(Theme.alpha(text.color, alpha));
            Theme.drawCentered(g, text.text, text.x, y);
        }
    }

    private void drawOverlay(Graphics2D g, long now) {
        if (state == State.READY || state == State.RUNNING) {
            return;
        }

        Shape field = Theme.round(FIELD_X, FIELD_Y, FIELD_W, FIELD_H, 22);
        g.setColor(new Color(4, 7, 12, state == State.PAUSED ? 160 : 180));
        g.fill(field);

        double cardW = 470;
        double cardH = 252;
        double cardX = FIELD_X + (FIELD_W - cardW) / 2.0;
        double cardY = FIELD_Y + (FIELD_H - cardH) / 2.0;
        Color accent = switch (state) {
            case PAUSED -> Theme.CYAN;
            case LEVEL_CLEAR -> Theme.YELLOW;
            case GAME_OVER -> newRecord ? Theme.GREEN : Theme.RED;
            default -> Theme.ORANGE;
        };

        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(cardX + cardW / 2, cardY + cardH / 2),
                (float) (cardW * 0.76),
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

        double centerX = FIELD_X + FIELD_W / 2.0;
        switch (state) {
            case PAUSED -> {
                title(g, "已暂停", centerX, cardY + 70, Theme.CYAN);
                g.setFont(Theme.regular(15));
                g.setColor(Theme.alpha(Theme.MUTED, 240));
                Theme.drawCentered(g, "休息一下，随时回来", centerX, cardY + 102);
                g.setFont(Theme.bold(18));
                g.setColor(Theme.CYAN);
                Theme.drawCentered(g, "按 空格 / P 继续游戏", centerX, cardY + 154);
                g.setFont(Theme.regular(12));
                g.setColor(Theme.alpha(Theme.DIM, 255));
                Theme.drawCentered(g, "R 重开  ·  Esc 返回菜单", centerX, cardY + 210);
            }
            case GAME_OVER -> {
                title(g, "游戏结束", centerX, cardY + 58, accent);
                g.setFont(Theme.bold(38));
                g.setColor(Theme.TEXT);
                Theme.drawCentered(g, String.valueOf(score), centerX, cardY + 108);
                g.setFont(Theme.regular(13));
                g.setColor(Theme.alpha(Theme.MUTED, 235));
                Theme.drawCentered(g,
                        (newRecord ? "新纪录！最高分 " : "最高分 ") + best,
                        centerX, cardY + 138);
                if (newRecord) {
                    g.setFont(Theme.bold(11));
                    String label = "NEW RECORD";
                    FontMetrics metrics = g.getFontMetrics();
                    double badgeW = metrics.stringWidth(label) + 26;
                    Shape badge = Theme.round(centerX - badgeW / 2, cardY + 150, badgeW, 22, 11);
                    g.setColor(Theme.alpha(Theme.YELLOW, 30));
                    g.fill(badge);
                    g.setColor(Theme.alpha(Theme.YELLOW, 130));
                    g.draw(badge);
                    g.setColor(Theme.YELLOW);
                    Theme.drawCentered(g, label, centerX, cardY + 165);
                }
                g.setFont(Theme.bold(17));
                g.setColor(accent);
                Theme.drawCentered(g, "按 R 再来一局", centerX, cardY + 204);
                g.setFont(Theme.regular(12));
                g.setColor(Theme.alpha(Theme.DIM, 255));
                Theme.drawCentered(g, "Enter 重开  ·  Esc 返回菜单", centerX, cardY + 231);
            }
            case LEVEL_CLEAR -> {
                title(g, "第 " + level + " 关完成", centerX, cardY + 62, Theme.YELLOW);
                g.setFont(Theme.regular(14));
                g.setColor(Theme.alpha(Theme.MUTED, 235));
                Theme.drawCentered(g, "关卡奖励", centerX, cardY + 92);
                g.setFont(Theme.bold(32));
                g.setColor(Theme.GREEN);
                Theme.drawCentered(g, "+" + lastBonus + " 分", centerX, cardY + 130);
                g.setFont(Theme.regular(13));
                g.setColor(Theme.alpha(Theme.MUTED, 235));
                Theme.drawCentered(g, "即将进入第 " + (level + 1) + " 关…", centerX, cardY + 162);

                double progress = Theme.clamp(
                        1.0 - (levelClearAt - now) / 2100.0, 0.0, 1.0);
                Shape track = Theme.round(centerX - 150, cardY + 186, 300, 8, 4);
                g.setColor(Theme.alpha(Theme.TEXT, 25));
                g.fill(track);
                g.setColor(Theme.YELLOW);
                g.fill(Theme.round(centerX - 150, cardY + 186, Math.max(8, 300 * progress), 8, 4));

                g.setFont(Theme.regular(12));
                g.setColor(Theme.alpha(Theme.DIM, 255));
                Theme.drawCentered(g, "空格 立即继续  ·  Esc 返回菜单", centerX, cardY + 228);
            }
            default -> {
            }
        }
    }

    private void title(Graphics2D g, String text, double centerX, double baseline, Color color) {
        g.setFont(Theme.bold(34));
        g.setColor(Theme.alpha(Color.BLACK, 110));
        Theme.drawCentered(g, text, centerX + 1.5, baseline + 2.5);
        g.setColor(color);
        Theme.drawCentered(g, text, centerX, baseline);
    }

    private void drawFooter(Graphics2D g) {
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.MUTED, 190));
        Theme.drawCentered(g,
                "鼠标 / ← →  控制挡板     空格 / 点击  发射     P  暂停     R  重开     Esc  菜单",
                W / 2.0, 786);

        g.setFont(Theme.regular(10));
        g.setColor(Theme.alpha(Theme.DIM, 110));
        Theme.drawRight(g, "BOUNCE", 912, 786);
    }
}
