package com.game.space;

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
 * Neon space shooter: move with mouse or arrows, auto-fire, dodge bullets,
 * collect power-ups and chain kills for a combo multiplier.
 */
public final class SpaceShooterScreen extends ScaledScreen {

    private static final int W = 960;
    private static final int H = 800;
    private static final int FX = 100;
    private static final int FY = 104;
    private static final int FW = 760;
    private static final int FH = 626;
    private static final int INNER_L = FX + 14;
    private static final int INNER_R = FX + FW - 14;
    private static final int INNER_T = FY + 14;
    private static final int INNER_B = FY + FH - 14;
    private static final String SCORE_KEY = "space";

    private enum State { READY, RUNNING, PAUSED, GAME_OVER }

    private enum EnemyType {
        DRONE(1, 16, 95, 10, Theme.PINK),
        SHOOTER(2, 17, 62, 25, Theme.PURPLE),
        TANK(4, 23, 42, 55, Theme.ORANGE);

        final int hp;
        final double radius;
        final double speed;
        final int points;
        final Color color;

        EnemyType(int hp, double radius, double speed, int points, Color color) {
            this.hp = hp;
            this.radius = radius;
            this.speed = speed;
            this.points = points;
            this.color = color;
        }
    }

    private enum PowerType {
        RAPID("速", Theme.CYAN),
        TRIPLE("散", Theme.PURPLE),
        SHIELD("盾", Theme.GREEN),
        LIFE("命", Theme.RED);

        final String label;
        final Color color;

        PowerType(String label, Color color) {
            this.label = label;
            this.color = color;
        }
    }

    private static final class Enemy {
        EnemyType type;
        double x;
        double baseX;
        double y;
        double phase;
        double age;
        int hp;
        double shootTimer;
    }

    private static final class PlayerBullet {
        double x;
        double y;
        double vx;
        double vy;
        double angle;
        double radius = 3.2;
    }

    private static final class EnemyBullet {
        double x;
        double y;
        double vx;
        double vy;
        double radius = 4.5;
    }

    private static final class PowerUp {
        PowerType type;
        double x;
        double y;
        double phase;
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

    private static final class Star {
        double x;
        double y;
        double speed;
        double size;
        int alpha;
    }

    private final Runnable exitToMenu;
    private final List<Enemy> enemies = new ArrayList<>();
    private final List<PlayerBullet> playerBullets = new ArrayList<>();
    private final List<EnemyBullet> enemyBullets = new ArrayList<>();
    private final List<PowerUp> powerUps = new ArrayList<>();
    private final List<Particle> particles = new ArrayList<>();
    private final List<FloatText> floatTexts = new ArrayList<>();
    private final List<Star> stars = new ArrayList<>();
    private final Random random = new Random();
    private final Random fxRandom = new Random();
    private final Timer frameTimer;

    private State state = State.READY;
    private double playerX = W / 2.0;
    private double playerY = INNER_B - 60;
    private double targetX = playerX;
    private double targetY = playerY;
    private boolean leftHeld;
    private boolean rightHeld;
    private boolean upHeld;
    private boolean downHeld;
    private double fireTimer;
    private double spawnTimer;
    private double gameTime;
    private int score;
    private int best;
    private int lives;
    private int wave;
    private int combo = 1;
    private long comboUntil;
    private boolean newRecord;
    private long rapidUntil;
    private long tripleUntil;
    private int shieldHits;
    private long invulnerableUntil;
    private long shakeUntil;
    private long lastFrame;

    public SpaceShooterScreen(Runnable exitToMenu) {
        super(W, H);
        this.exitToMenu = exitToMenu;
        this.best = HighScores.best(SCORE_KEY);
        this.frameTimer = new Timer(16, event -> frame());
        this.frameTimer.setCoalesce(true);
        installKeys();
        installMouse();
        createStars();
        newGame();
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

    private void installMouse() {
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent event) {
                updateTarget(event);
            }

            @Override
            public void mouseDragged(MouseEvent event) {
                updateTarget(event);
            }

            @Override
            public void mousePressed(MouseEvent event) {
                requestFocusInWindow();
                if (state == State.READY) {
                    startGame();
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private void updateTarget(MouseEvent event) {
        if (!isShowing() || (state != State.READY && state != State.RUNNING)) {
            return;
        }
        Point2D point = toDesign(event.getPoint());
        targetX = Theme.clamp(point.getX(), INNER_L + 25, INNER_R - 25);
        targetY = Theme.clamp(point.getY(), INNER_T + 70, INNER_B - 30);
    }

    private void installKeys() {
        hold(KeyEvent.VK_LEFT, "left-on", "left-off", () -> leftHeld = true, () -> leftHeld = false);
        hold(KeyEvent.VK_A, "a-on", "a-off", () -> leftHeld = true, () -> leftHeld = false);
        hold(KeyEvent.VK_RIGHT, "right-on", "right-off", () -> rightHeld = true, () -> rightHeld = false);
        hold(KeyEvent.VK_D, "d-on", "d-off", () -> rightHeld = true, () -> rightHeld = false);
        hold(KeyEvent.VK_UP, "up-on", "up-off", () -> upHeld = true, () -> upHeld = false);
        hold(KeyEvent.VK_W, "w-on", "w-off", () -> upHeld = true, () -> upHeld = false);
        hold(KeyEvent.VK_DOWN, "down-on", "down-off", () -> downHeld = true, () -> downHeld = false);
        hold(KeyEvent.VK_S, "s-on", "s-off", () -> downHeld = true, () -> downHeld = false);
        bind(KeyEvent.VK_SPACE, "pause", this::togglePause);
        bind(KeyEvent.VK_P, "pause-p", this::togglePause);
        bind(KeyEvent.VK_ENTER, "enter", this::togglePause);
        bind(KeyEvent.VK_R, "restart", this::newGame);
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

    private void createStars() {
        for (int i = 0; i < 120; i++) {
            Star star = new Star();
            star.x = INNER_L + random.nextDouble() * (INNER_R - INNER_L);
            star.y = INNER_T + random.nextDouble() * (INNER_B - INNER_T);
            star.speed = 15 + random.nextDouble() * 85;
            star.size = 0.8 + random.nextDouble() * 2.2;
            star.alpha = 25 + random.nextInt(90);
            stars.add(star);
        }
    }

    private void newGame() {
        saveBest();
        state = State.READY;
        enemies.clear();
        playerBullets.clear();
        enemyBullets.clear();
        powerUps.clear();
        particles.clear();
        floatTexts.clear();
        playerX = W / 2.0;
        playerY = INNER_B - 60;
        targetX = playerX;
        targetY = playerY;
        fireTimer = 0;
        spawnTimer = 0.8;
        gameTime = 0;
        score = 0;
        lives = 3;
        wave = 1;
        combo = 1;
        comboUntil = 0;
        rapidUntil = 0;
        tripleUntil = 0;
        shieldHits = 0;
        invulnerableUntil = 0;
        newRecord = false;
        shakeUntil = 0;
        lastFrame = 0;
        repaint();
    }

    private void startGame() {
        if (state != State.READY) {
            return;
        }
        state = State.RUNNING;
        spawnTimer = 0.6;
        SoundFx.play("start");
    }

    private void togglePause() {
        if (state == State.READY) {
            startGame();
        } else if (state == State.RUNNING) {
            state = State.PAUSED;
        } else if (state == State.PAUSED) {
            state = State.RUNNING;
            lastFrame = 0;
        } else if (state == State.GAME_OVER) {
            newGame();
        }
    }

    private void frame() {
        long now = System.nanoTime();
        double dt = lastFrame == 0
                ? 1.0 / 60.0
                : Math.min(0.033, (now - lastFrame) / 1_000_000_000.0);
        lastFrame = now;

        updateStars(dt);
        updateParticles(dt);
        updateFloats();

        if (state == State.READY) {
            updatePlayer(dt);
        } else if (state == State.RUNNING) {
            updatePlayer(dt);
            gameTime += dt;
            int newWave = 1 + (int) (gameTime / 20.0);
            if (newWave != wave) {
                wave = newWave;
                addFloat("第 " + wave + " 波", Theme.CYAN);
            }
            long millis = now / 1_000_000;
            updateCombo(millis);
            updateFiring(dt, millis);
            updateSpawning(dt);
            updatePlayerBullets(dt, now);
            updateEnemies(dt, now);
            updateEnemyBullets(dt, now);
            updatePowerUps(dt, now);
        }
        repaint();
    }

    private void updateStars(double dt) {
        for (Star star : stars) {
            star.y += star.speed * dt;
            if (star.y > INNER_B) {
                star.y = INNER_T;
                star.x = INNER_L + random.nextDouble() * (INNER_R - INNER_L);
            }
        }
    }

    private void updatePlayer(double dt) {
        double dx = 0;
        double dy = 0;
        if (leftHeld) {
            dx -= 1;
        }
        if (rightHeld) {
            dx += 1;
        }
        if (upHeld) {
            dy -= 1;
        }
        if (downHeld) {
            dy += 1;
        }
        if (dx != 0 || dy != 0) {
            double length = Math.hypot(dx, dy);
            playerX += dx / length * 440 * dt;
            playerY += dy / length * 440 * dt;
            targetX = playerX;
            targetY = playerY;
        } else {
            playerX = moveToward(playerX, targetX, 900 * dt);
            playerY = moveToward(playerY, targetY, 900 * dt);
        }
        playerX = Theme.clamp(playerX, INNER_L + 25, INNER_R - 25);
        playerY = Theme.clamp(playerY, INNER_T + 70, INNER_B - 30);
    }

    private double moveToward(double value, double target, double maxDelta) {
        if (Math.abs(target - value) <= maxDelta) {
            return target;
        }
        return value + Math.signum(target - value) * maxDelta;
    }

    private void updateCombo(long nowMillis) {
        if (nowMillis >= comboUntil) {
            combo = 1;
        }
    }

    private void updateFiring(double dt, long nowMillis) {
        fireTimer -= dt;
        if (fireTimer > 0) {
            return;
        }
        boolean rapid = nowMillis < rapidUntil;
        fireTimer = rapid ? 0.085 : 0.19;
        double speed = 660;
        if (nowMillis < tripleUntil) {
            shoot(playerX - 10, playerY - 15, 0, speed);
            shoot(playerX + 10, playerY - 15, 0, speed);
            shoot(playerX - 8, playerY - 8, -0.28, speed);
            shoot(playerX + 8, playerY - 8, 0.28, speed);
        } else {
            shoot(playerX - 8, playerY - 15, 0, speed);
            shoot(playerX + 8, playerY - 15, 0, speed);
        }
        SoundFx.play("shoot");
    }

    private void shoot(double x, double y, double angle, double speed) {
        PlayerBullet bullet = new PlayerBullet();
        bullet.x = x;
        bullet.y = y;
        bullet.vx = Math.sin(angle) * speed;
        bullet.vy = -Math.cos(angle) * speed;
        bullet.angle = angle;
        playerBullets.add(bullet);
    }

    private void updateSpawning(double dt) {
        spawnTimer -= dt;
        if (spawnTimer > 0) {
            return;
        }
        spawnTimer = Math.max(0.30, 1.05 - gameTime * 0.012);
        Enemy enemy = new Enemy();
        double roll = random.nextDouble();
        if (gameTime > 35 && roll < 0.13) {
            enemy.type = EnemyType.TANK;
        } else if (gameTime > 10 && roll < 0.42) {
            enemy.type = EnemyType.SHOOTER;
        } else {
            enemy.type = EnemyType.DRONE;
        }
        enemy.hp = enemy.type.hp;
        enemy.baseX = INNER_L + 45 + random.nextDouble() * (INNER_R - INNER_L - 90);
        enemy.x = enemy.baseX;
        enemy.y = INNER_T - enemy.type.radius;
        enemy.phase = random.nextDouble() * Math.PI * 2;
        enemy.age = 0;
        enemy.shootTimer = 0.9 + random.nextDouble() * 0.8;
        enemies.add(enemy);
    }

    private void updatePlayerBullets(double dt, long now) {
        Iterator<PlayerBullet> bullets = playerBullets.iterator();
        while (bullets.hasNext()) {
            PlayerBullet bullet = bullets.next();
            bullet.x += bullet.vx * dt;
            bullet.y += bullet.vy * dt;
            if (bullet.x < INNER_L || bullet.x > INNER_R || bullet.y < INNER_T) {
                bullets.remove();
                continue;
            }
            Enemy hit = null;
            for (Enemy enemy : enemies) {
                if (Math.hypot(bullet.x - enemy.x, bullet.y - enemy.y)
                        < enemy.type.radius + bullet.radius) {
                    hit = enemy;
                    break;
                }
            }
            if (hit != null) {
                bullets.remove();
                hit.hp--;
                spawnHitParticles(bullet.x, bullet.y, hit.type.color, 4);
                if (hit.hp <= 0) {
                    destroyEnemy(hit, now);
                    enemies.remove(hit);
                }
            }
        }
    }

    private void updateEnemies(double dt, long now) {
        Iterator<Enemy> iterator = enemies.iterator();
        while (iterator.hasNext()) {
            Enemy enemy = iterator.next();
            enemy.age += dt;
            enemy.y += enemy.type.speed * dt * (1 + wave * 0.055);
            double sway = switch (enemy.type) {
                case DRONE -> Math.sin(enemy.age * 2.2 + enemy.phase) * 28;
                case SHOOTER -> Math.sin(enemy.age * 1.3 + enemy.phase) * 18;
                case TANK -> 0;
            };
            enemy.x = enemy.baseX + sway;

            if (enemy.type == EnemyType.SHOOTER || enemy.type == EnemyType.TANK) {
                enemy.shootTimer -= dt;
                if (enemy.shootTimer <= 0 && enemy.y < playerY - 80) {
                    enemy.shootTimer = enemy.type == EnemyType.TANK
                            ? 1.3
                            : 1.7;
                    fireEnemyBullet(enemy);
                }
            }

            if (Math.hypot(playerX - enemy.x, playerY - enemy.y)
                    < enemy.type.radius + 14) {
                destroyEnemy(enemy, now);
                iterator.remove();
                damagePlayer(now);
                continue;
            }
            if (enemy.y - enemy.type.radius > INNER_B) {
                iterator.remove();
                combo = 1;
            }
        }
    }

    private void fireEnemyBullet(Enemy enemy) {
        double angle = Math.atan2(playerY - enemy.y, playerX - enemy.x);
        double speed = 250 + wave * 8;
        EnemyBullet bullet = new EnemyBullet();
        bullet.x = enemy.x;
        bullet.y = enemy.y + enemy.type.radius;
        bullet.vx = Math.cos(angle) * speed;
        bullet.vy = Math.sin(angle) * speed;
        enemyBullets.add(bullet);
        SoundFx.play("laser");
    }

    private void updateEnemyBullets(double dt, long now) {
        Iterator<EnemyBullet> iterator = enemyBullets.iterator();
        while (iterator.hasNext()) {
            EnemyBullet bullet = iterator.next();
            bullet.x += bullet.vx * dt;
            bullet.y += bullet.vy * dt;
            if (bullet.x < INNER_L - 10 || bullet.x > INNER_R + 10
                    || bullet.y > INNER_B + 10 || bullet.y < INNER_T - 10) {
                iterator.remove();
                continue;
            }
            if (Math.hypot(bullet.x - playerX, bullet.y - playerY) < 15) {
                iterator.remove();
                damagePlayer(now);
            }
        }
    }

    private void updatePowerUps(double dt, long now) {
        Iterator<PowerUp> iterator = powerUps.iterator();
        while (iterator.hasNext()) {
            PowerUp powerUp = iterator.next();
            powerUp.y += 120 * dt;
            powerUp.phase += dt;
            if (powerUp.y > INNER_B + 20) {
                iterator.remove();
                continue;
            }
            if (Math.hypot(powerUp.x - playerX, powerUp.y - playerY) < 30) {
                applyPowerUp(powerUp.type, now);
                iterator.remove();
            }
        }
    }

    private void applyPowerUp(PowerType type, long now) {
        switch (type) {
            case RAPID -> {
                rapidUntil = now / 1_000_000 + 8_000;
                addFloat("射速提升 8s", Theme.CYAN);
            }
            case TRIPLE -> {
                tripleUntil = now / 1_000_000 + 10_000;
                addFloat("散弹 10s", Theme.PURPLE);
            }
            case SHIELD -> {
                shieldHits = Math.min(2, shieldHits + 1);
                addFloat("护盾 +1", Theme.GREEN);
            }
            case LIFE -> {
                lives = Math.min(5, lives + 1);
                addFloat("生命 +1", Theme.RED);
            }
        }
        spawnBurst(playerX, playerY, 16, type.color);
        SoundFx.play("power");
    }

    private void destroyEnemy(Enemy enemy, long now) {
        long nowMillis = now / 1_000_000;
        if (comboUntil > 0 && nowMillis < comboUntil) {
            combo = Math.min(9, combo + 1);
        } else {
            combo = 1;
        }
        comboUntil = nowMillis + 2300;
        int gained = enemy.type.points * Math.min(5, combo);
        score += gained;
        addFloatAt("+" + gained, enemy.type.color, enemy.x, enemy.y);
        spawnBurst(enemy.x, enemy.y, 20, enemy.type.color);
        shakeUntil = Math.max(shakeUntil, now + 70_000_000L);
        SoundFx.play("explode");
        if (random.nextDouble() < 0.13) {
            PowerUp powerUp = new PowerUp();
            PowerType[] types = PowerType.values();
            powerUp.type = types[random.nextInt(types.length)];
            powerUp.x = enemy.x;
            powerUp.y = enemy.y;
            powerUp.phase = random.nextDouble() * Math.PI * 2;
            powerUps.add(powerUp);
        }
    }

    private void damagePlayer(long now) {
        long millis = now / 1_000_000;
        if (millis < invulnerableUntil) {
            return;
        }
        if (shieldHits > 0) {
            shieldHits--;
            invulnerableUntil = millis + 800;
            spawnBurst(playerX, playerY, 18, Theme.GREEN);
            SoundFx.play("hit");
            return;
        }
        lives--;
        combo = 1;
        comboUntil = 0;
        invulnerableUntil = millis + 1600;
        shakeUntil = Math.max(shakeUntil, now + 320_000_000L);
        spawnBurst(playerX, playerY, 30, Theme.RED);
        SoundFx.play("hit");
        if (lives <= 0) {
            gameOver(now);
        }
    }

    private void gameOver(long now) {
        state = State.GAME_OVER;
        int previousBest = best;
        saveBest();
        newRecord = score > 0 && score > previousBest;
        shakeUntil = now + 400_000_000L;
        SoundFx.play(newRecord ? "record" : "lose");
    }

    private void spawnHitParticles(double x, double y, Color color, int count) {
        for (int i = 0; i < count; i++) {
            Particle particle = new Particle();
            double angle = random.nextDouble() * Math.PI * 2;
            double speed = 20 + random.nextDouble() * 90;
            particle.x = x;
            particle.y = y;
            particle.vx = Math.cos(angle) * speed;
            particle.vy = Math.sin(angle) * speed;
            particle.gravity = 90;
            particle.size = 2 + random.nextDouble() * 2.5;
            particle.maxLife = 0.2 + random.nextDouble() * 0.25;
            particle.life = particle.maxLife;
            particle.color = random.nextBoolean() ? color : Theme.mix(color, Color.WHITE, 0.6);
            particles.add(particle);
        }
    }

    private void spawnBurst(double x, double y, int count, Color base) {
        for (int i = 0; i < count; i++) {
            Particle particle = new Particle();
            double angle = random.nextDouble() * Math.PI * 2;
            double speed = 35 + random.nextDouble() * 180;
            particle.x = x;
            particle.y = y;
            particle.vx = Math.cos(angle) * speed;
            particle.vy = Math.sin(angle) * speed;
            particle.gravity = 80;
            particle.size = 2 + random.nextDouble() * 3.5;
            particle.maxLife = 0.3 + random.nextDouble() * 0.4;
            particle.life = particle.maxLife;
            particle.color = random.nextBoolean() ? base : Theme.mix(base, Color.WHITE, 0.55);
            particles.add(particle);
        }
    }

    private void addFloat(String text, Color color) {
        addFloatAt(text, color, playerX, playerY - 34);
    }

    private void addFloatAt(String text, Color color, double x, double y) {
        FloatText floatText = new FloatText();
        floatText.x = x;
        floatText.y = y;
        floatText.text = text;
        floatText.color = color;
        floatText.start = System.nanoTime();
        floatText.end = floatText.start + 1_100_000_000L;
        floatTexts.add(floatText);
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
            particle.vx *= 1 - 0.7 * dt;
        }
    }

    private void updateFloats() {
        long now = System.nanoTime();
        floatTexts.removeIf(text -> now >= text.end);
    }

    @Override
    protected void paintScreen(Graphics2D g, int width, int height, long now) {
        Theme.background(g, width, height);
        Graphics2D content = (Graphics2D) g.create();
        try {
            if (now < shakeUntil) {
                double remaining = (shakeUntil - now) / 1_000_000_000.0;
                double amplitude = 4.5 * Math.min(1.0, remaining / 0.4);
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
        g.drawString("太空射击", 48, 52);
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.CYAN, 215));
        g.drawString("SPACE RAID  ·  AUTO FIRE", 50, 74);
        g.setColor(Theme.alpha(Theme.CYAN, 170));
        g.fill(Theme.round(48, 84, 42, 3, 1.5));

        pill(g, 540, 22, 140, 54, "得分", String.valueOf(score), Theme.CYAN);
        pill(g, 692, 22, 140, 54, "最高分", String.valueOf(Math.max(best, score)), Theme.TEXT);

        for (int i = 0; i < lives; i++) {
            drawHeart(g, 904 - i * 18, 35, 12.5, Theme.PINK);
        }
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.MUTED, 210));
        Theme.drawRight(g, "第 " + wave + " 波  ·  连击 x" + combo, 912, 84);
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

    private void drawHeart(Graphics2D g, double x, double y, double size, Color color) {
        Path2D.Double heart = new Path2D.Double();
        heart.moveTo(x, y + size * 0.28);
        heart.curveTo(x - size * 0.52, y - size * 0.12,
                x - size * 0.48, y + size * 0.42, x, y + size * 0.88);
        heart.curveTo(x + size * 0.48, y + size * 0.42,
                x + size * 0.52, y - size * 0.12, x, y + size * 0.28);
        g.setColor(Theme.alpha(color, 235));
        g.fill(heart);
    }

    private void drawField(Graphics2D g, long now) {
        Shape outer = Theme.round(FX - 7, FY - 7, FW + 14, FH + 14, 26);
        g.setColor(new Color(0, 0, 0, 100));
        g.fill(Theme.round(FX - 7, FY + 4, FW + 14, FH + 14, 26));
        g.setColor(new Color(20, 27, 42));
        g.fill(outer);
        Shape inner = Theme.round(FX, FY, FW, FH, 21);
        Graphics2D field = (Graphics2D) g.create();
        try {
            field.clip(inner);
            field.setPaint(new GradientPaint(
                    (float) FX, (float) FY, new Color(5, 10, 24),
                    (float) FX, (float) (FY + FH), new Color(10, 6, 22)));
            field.fill(inner);
            field.setPaint(new RadialGradientPaint(
                    new Point2D.Double(FX + FW * 0.66, FY + FH * 0.28),
                    390f,
                    new float[]{0f, 1f},
                    new Color[]{Theme.alpha(Theme.PURPLE, 28), Theme.alpha(Theme.PURPLE, 0)}));
            field.fill(inner);
            field.setPaint(new RadialGradientPaint(
                    new Point2D.Double(FX + FW * 0.22, FY + FH * 0.75),
                    330f,
                    new float[]{0f, 1f},
                    new Color[]{Theme.alpha(Theme.CYAN, 20), Theme.alpha(Theme.CYAN, 0)}));
            field.fill(inner);

            for (Star star : stars) {
                field.setColor(new Color(220, 240, 255, star.alpha));
                field.fill(Theme.circle(star.x, star.y, star.size));
            }

            drawPowerUps(field, now);
            drawEnemies(field, now);
            drawBullets(field);
            drawPlayer(field, now);
            drawParticles(field);
            drawFloats(field, now);
            if (combo > 1 && now / 1_000_000 < comboUntil) {
                drawCombo(field, now);
            }
        } finally {
            field.dispose();
        }
        g.setColor(Theme.alpha(Theme.CYAN, 55));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(inner);
    }

    private void drawEnemies(Graphics2D g, long now) {
        for (Enemy enemy : enemies) {
            Color color = enemy.type.color;
            g.setPaint(new RadialGradientPaint(
                    new Point2D.Double(enemy.x, enemy.y),
                    (float) (enemy.type.radius * 2.4),
                    new float[]{0f, 1f},
                    new Color[]{Theme.alpha(color, 65), Theme.alpha(color, 0)}));
            g.fill(Theme.circle(enemy.x, enemy.y, enemy.type.radius * 2.4));
            Graphics2D e = (Graphics2D) g.create();
            try {
                e.translate(enemy.x, enemy.y);
                if (enemy.type == EnemyType.DRONE) {
                    Path2D.Double ship = new Path2D.Double();
                    ship.moveTo(0, enemy.type.radius);
                    ship.lineTo(-enemy.type.radius * 0.9, -enemy.type.radius * 0.7);
                    ship.lineTo(0, -enemy.type.radius * 0.25);
                    ship.lineTo(enemy.type.radius * 0.9, -enemy.type.radius * 0.7);
                    ship.closePath();
                    e.setColor(color);
                    e.fill(ship);
                    e.setColor(Theme.alpha(color, 170));
                    e.setStroke(new BasicStroke(1.2f));
                    e.draw(ship);
                } else if (enemy.type == EnemyType.SHOOTER) {
                    Path2D.Double ship = new Path2D.Double();
                    ship.moveTo(0, enemy.type.radius);
                    ship.lineTo(enemy.type.radius, 0);
                    ship.lineTo(0, -enemy.type.radius);
                    ship.lineTo(-enemy.type.radius, 0);
                    ship.closePath();
                    e.setColor(color);
                    e.fill(ship);
                    e.setColor(new Color(255, 255, 255, 140));
                    e.fill(Theme.circle(0, 0, 3.2));
                } else {
                    Shape body = Theme.round(-enemy.type.radius, -enemy.type.radius * 0.8,
                            enemy.type.radius * 2, enemy.type.radius * 1.6, 8);
                    e.setColor(color);
                    e.fill(body);
                    e.setColor(new Color(255, 255, 255, 75));
                    e.setStroke(new BasicStroke(1.4f));
                    e.draw(body);
                    e.setColor(new Color(8, 12, 22, 180));
                    e.fill(Theme.round(-enemy.type.radius * 0.55, -enemy.type.radius * 0.42,
                            enemy.type.radius * 1.1, enemy.type.radius * 0.84, 5));
                    e.setColor(Theme.CYAN);
                    e.fill(Theme.circle(0, 0, 2.4));
                }
            } finally {
                e.dispose();
            }
            double ratio = enemy.hp / (double) enemy.type.hp;
            if (ratio < 1 && ratio > 0) {
                g.setColor(new Color(255, 255, 255, 25));
                g.fill(Theme.round(enemy.x - 16, enemy.y + enemy.type.radius + 6, 32, 3, 1.5));
                g.setColor(color);
                g.fill(Theme.round(enemy.x - 16, enemy.y + enemy.type.radius + 6, 32 * ratio, 3, 1.5));
            }
        }
    }

    private void drawBullets(Graphics2D g) {
        for (PlayerBullet bullet : playerBullets) {
            Graphics2D shot = (Graphics2D) g.create();
            try {
                shot.translate(bullet.x, bullet.y);
                shot.rotate(bullet.angle);
                shot.setColor(Theme.alpha(Theme.CYAN, 55));
                shot.fill(Theme.round(-4, -14, 8, 18, 4));
                shot.setColor(new Color(220, 250, 255));
                shot.fill(Theme.round(-1.5, -10, 3, 13, 1.5));
            } finally {
                shot.dispose();
            }
        }
        for (EnemyBullet bullet : enemyBullets) {
            g.setPaint(new RadialGradientPaint(
                    new Point2D.Double(bullet.x, bullet.y),
                    12f,
                    new float[]{0f, 1f},
                    new Color[]{Theme.alpha(Theme.PINK, 90), Theme.alpha(Theme.PINK, 0)}));
            g.fill(Theme.circle(bullet.x, bullet.y, 12));
            g.setColor(Theme.PINK);
            g.fill(Theme.circle(bullet.x, bullet.y, 4.5));
            g.setColor(new Color(255, 255, 255, 160));
            g.fill(Theme.circle(bullet.x - 1.2, bullet.y - 1.2, 1.3));
        }
    }

    private void drawPlayer(Graphics2D g, long now) {
        long millis = now / 1_000_000;
        if (millis < invulnerableUntil && (millis / 110) % 2 == 0) {
            return;
        }
        Graphics2D p = (Graphics2D) g.create();
        try {
            p.translate(playerX, playerY);
            double flame = 10 + Math.sin(now / 60_000_000.0) * 4;
            p.setPaint(new GradientPaint(0, 12, new Color(255, 196, 60, 220),
                    0, 12 + (float) flame, new Color(255, 80, 30, 0)));
            p.fill(new Ellipse2D.Double(-5, 12, 10, flame));

            Path2D.Double ship = new Path2D.Double();
            ship.moveTo(0, 22);
            ship.lineTo(9, 12);
            ship.lineTo(18, 4);
            ship.lineTo(11, -8);
            ship.lineTo(0, -15);
            ship.lineTo(-11, -8);
            ship.lineTo(-18, 4);
            ship.lineTo(-9, 12);
            ship.closePath();
            p.setPaint(new GradientPaint(
                    0, -15, new Color(190, 245, 255),
                    0, 22, new Color(14, 116, 144)));
            p.fill(ship);
            p.setColor(new Color(255, 255, 255, 120));
            p.setStroke(new BasicStroke(1.3f));
            p.draw(ship);
            p.setColor(Theme.CYAN);
            p.fill(Theme.circle(0, -1, 4.5));
            p.setColor(new Color(255, 255, 255, 180));
            p.fill(Theme.circle(-1.5, -2.5, 1.6));

            if (shieldHits > 0) {
                p.setColor(Theme.alpha(Theme.GREEN, 100 + shieldHits * 35));
                p.setStroke(new BasicStroke(2f));
                p.draw(Theme.circle(0, 0, 29));
                p.setColor(Theme.alpha(Theme.GREEN, 25));
                p.fill(Theme.circle(0, 0, 29));
            }
        } finally {
            p.dispose();
        }
    }

    private void drawPowerUps(Graphics2D g, long now) {
        for (PowerUp powerUp : powerUps) {
            double sway = Math.sin(now / 260.0 + powerUp.phase) * 2;
            double x = powerUp.x + sway;
            double y = powerUp.y;
            Color color = powerUp.type.color;
            g.setPaint(new RadialGradientPaint(
                    new Point2D.Double(x, y),
                    30f,
                    new float[]{0f, 1f},
                    new Color[]{Theme.alpha(color, 60), Theme.alpha(color, 0)}));
            g.fill(Theme.circle(x, y, 30));
            Shape capsule = Theme.round(x - 22, y - 11, 44, 22, 11);
            g.setPaint(new GradientPaint(
                    (float) (x - 22), (float) (y - 11), color.brighter(),
                    (float) (x - 22), (float) (y + 11), color.darker()));
            g.fill(capsule);
            g.setColor(new Color(255, 255, 255, 80));
            g.setStroke(new BasicStroke(1f));
            g.draw(capsule);
            g.setFont(Theme.bold(11));
            g.setColor(new Color(10, 16, 25, 220));
            Theme.drawCentered(g, powerUp.type.label, x, y + 4);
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

    private void drawFloats(Graphics2D g, long now) {
        for (FloatText text : floatTexts) {
            double progress = (now - text.start) / (double) Math.max(1, text.end - text.start);
            progress = Theme.clamp(progress, 0, 1);
            int alpha = (int) ((1 - progress) * 230);
            g.setFont(Theme.bold(14));
            g.setColor(Theme.alpha(text.color, alpha));
            Theme.drawCentered(g, text.text, text.x, text.y - progress * 32);
        }
    }

    private void drawCombo(Graphics2D g, long now) {
        String text = "COMBO  x" + combo;
        g.setFont(Theme.bold(12));
        FontMetrics metrics = g.getFontMetrics();
        double width = metrics.stringWidth(text) + 28;
        double x = FX + FW / 2.0 - width / 2;
        Shape pill = Theme.round(x, FY + 18, width, 26, 13);
        g.setColor(new Color(10, 17, 30, 170));
        g.fill(pill);
        g.setColor(Theme.alpha(Theme.PINK, 90));
        g.setStroke(new BasicStroke(1f));
        g.draw(pill);
        double pulse = 0.7 + 0.3 * Math.sin(now / 120_000_000.0);
        g.setColor(Theme.alpha(Theme.PINK, (int) (170 + pulse * 65)));
        Theme.drawCentered(g, text, FX + FW / 2.0, FY + 36);
    }

    private void drawOverlay(Graphics2D g, long now) {
        if (state == State.RUNNING) {
            return;
        }
        Shape inner = Theme.round(FX, FY, FW, FH, 21);
        g.setColor(new Color(4, 7, 12, state == State.READY ? 130 : 178));
        g.fill(inner);
        Color accent = switch (state) {
            case READY -> Theme.CYAN;
            case PAUSED -> Theme.CYAN;
            case GAME_OVER -> newRecord ? Theme.GREEN : Theme.RED;
            default -> Theme.CYAN;
        };
        double cardW = 460;
        double cardH = 252;
        double cardX = FX + (FW - cardW) / 2.0;
        double cardY = FY + (FH - cardH) / 2.0;
        Shape card = Theme.round(cardX, cardY, cardW, cardH, 22);
        g.setColor(new Color(0, 0, 0, 110));
        g.fill(Theme.round(cardX, cardY + 10, cardW, cardH, 22));
        g.setPaint(new GradientPaint(
                (float) cardX, (float) cardY, new Color(18, 27, 43, 248),
                (float) cardX, (float) (cardY + cardH), new Color(10, 16, 27, 248)));
        g.fill(card);
        g.setColor(Theme.alpha(accent, 135));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(card);
        double cx = FX + FW / 2.0;

        switch (state) {
            case READY -> {
                title(g, "太空射击", cx, cardY + 66, Theme.CYAN);
                g.setFont(Theme.regular(14));
                g.setColor(Theme.alpha(Theme.MUTED, 240));
                Theme.drawCentered(g, "自动开火 · 收集强化 · 连击得分", cx, cardY + 96);
                g.setFont(Theme.bold(17));
                g.setColor(Theme.CYAN);
                Theme.drawCentered(g, "点击 / 空格 开始", cx, cardY + 146);
                g.setFont(Theme.regular(11));
                g.setColor(Theme.alpha(Theme.DIM, 255));
                Theme.drawCentered(g, "鼠标或方向键移动  ·  P 暂停  ·  R 重开  ·  Esc 菜单",
                        cx, cardY + 205);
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
                title(g, "战机坠毁", cx, cardY + 60, accent);
                g.setFont(Theme.bold(38));
                g.setColor(Theme.TEXT);
                Theme.drawCentered(g, String.valueOf(score), cx, cardY + 110);
                g.setFont(Theme.regular(13));
                g.setColor(Theme.alpha(Theme.MUTED, 235));
                Theme.drawCentered(g, "坚持到第 " + wave + " 波  ·  " +
                        (newRecord ? "新纪录！最高分 " : "最高分 ") + best,
                        cx, cardY + 138);
                g.setFont(Theme.bold(16));
                g.setColor(accent);
                Theme.drawCentered(g, "按 R 再来一局", cx, cardY + 188);
                g.setFont(Theme.regular(11));
                g.setColor(Theme.alpha(Theme.DIM, 255));
                Theme.drawCentered(g, "Enter / R 重开  ·  Esc 返回菜单", cx, cardY + 216);
            }
            default -> {
            }
        }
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
                "鼠标 / ← → ↑ ↓ 移动     自动开火     空格 / P 暂停     R 重开     Esc 菜单",
                W / 2.0, 780);
    }
}
