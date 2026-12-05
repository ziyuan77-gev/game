package com.game.memory;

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
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * 4x4 memory match game with flip feedback, matched-card shine, confetti and a
 * persistent best score.
 */
public final class MemoryScreen extends ScaledScreen {

    private static final int W = 960;
    private static final int H = 800;
    private static final double BOARD = 620;
    private static final double BOARD_X = (W - BOARD) / 2.0;
    private static final double BOARD_Y = 132;
    private static final double PAD = 18;
    private static final double GAP = 14;

    private static final Color[] SYMBOL_COLORS = {
            new Color(250, 204, 21),
            new Color(248, 113, 113),
            new Color(56, 189, 248),
            new Color(167, 139, 250),
            new Color(226, 232, 240),
            new Color(244, 114, 182),
            new Color(74, 222, 128),
            new Color(45, 212, 191),
            new Color(251, 146, 60),
            new Color(96, 165, 250),
            new Color(232, 121, 249),
            new Color(163, 230, 53)
    };

    private enum State { READY, RUNNING, WON }

    private static final class Card {
        final int symbol;
        boolean faceUp;
        boolean matched;
        long flippedAt;

        Card(int symbol) {
            this.symbol = symbol;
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
    private final List<Card> cards = new ArrayList<>();
    private final List<Particle> particles = new ArrayList<>();
    private final Random random = new Random();
    private final Timer frameTimer;
    private final Timer hideTimer;

    private State state = State.READY;
    private Card first;
    private Card second;
    private boolean resolving;
    private int difficulty = 1;
    private int cols = 4;
    private int rows = 4;
    private int pairs = 8;
    private int matchedPairs;
    private int comboStreak;
    private int maxCombo;
    private int moves;
    private int best;
    private int score;
    private boolean newRecord;
    private long startNanos;
    private long endNanos;
    private long hiddenAt;
    private long hoverIndex = -1;

    public MemoryScreen(Runnable exitToMenu) {
        super(W, H);
        this.exitToMenu = exitToMenu;
        this.frameTimer = new Timer(33, event -> {
            updateParticles();
            repaint();
        });
        this.frameTimer.setCoalesce(true);
        this.hideTimer = new Timer(800, event -> hideMismatch());
        this.hideTimer.setRepeats(false);
        installKeys();
        installMouse();
        reset();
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
        hideTimer.stop();
        hiddenAt = System.nanoTime();
        if (resolving) {
            if (first != null) {
                first.faceUp = false;
            }
            if (second != null) {
                second.faceUp = false;
            }
            first = null;
            second = null;
            resolving = false;
        }
    }

    private void installKeys() {
        bind(KeyEvent.VK_R, "restart", this::reset);
        bind(KeyEvent.VK_1, "size-4", () -> setDifficulty(1));
        bind(KeyEvent.VK_2, "size-5", () -> setDifficulty(2));
        bind(KeyEvent.VK_3, "size-6", () -> setDifficulty(3));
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
            public void mouseMoved(MouseEvent event) {
                updateHover(event);
            }

            @Override
            public void mouseExited(MouseEvent event) {
                hoverIndex = -1;
                setCursor(Cursor.getDefaultCursor());
                repaint();
            }

            @Override
            public void mousePressed(MouseEvent event) {
                requestFocusInWindow();
                if (!SwingUtilities.isLeftMouseButton(event)) {
                    return;
                }
                Point2D point = toDesign(event.getPoint());
                int tab = tabAt(point);
                if (tab > 0) {
                    setDifficulty(tab);
                    return;
                }
                int index = cardIndexAt(point);
                if (index >= 0) {
                    flip(index);
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private void updateHover(MouseEvent event) {
        Point2D point = toDesign(event.getPoint());
        int index = cardIndexAt(point);
        if (index != hoverIndex) {
            hoverIndex = index;
            boolean clickable = state != State.WON && index >= 0
                    && !cards.get(index).matched && !cards.get(index).faceUp && !resolving;
            setCursor(clickable || tabAt(point) > 0
                    ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                    : Cursor.getDefaultCursor());
            repaint();
        }
    }

    private int tabAt(Point2D point) {
        double y = point.getY();
        if (y < 92 || y > 118) {
            return 0;
        }
        for (int i = 1; i <= 3; i++) {
            double x = 48 + (i - 1) * 88;
            if (point.getX() >= x && point.getX() <= x + 80) {
                return i;
            }
        }
        return 0;
    }

    private void setDifficulty(int level) {
        if (difficulty == level) {
            return;
        }
        difficulty = level;
        reset();
        SoundFx.play("click");
    }

    private String scoreKey() {
        return "memory_" + cols + "x" + rows;
    }

    private int cardIndexAt(Point2D point) {
        double cell = cellSize();
        double gridW = cols * cell + GAP * (cols - 1);
        double gridH = rows * cell + GAP * (rows - 1);
        double originX = BOARD_X + (BOARD - gridW) / 2.0;
        double originY = BOARD_Y + (BOARD - gridH) / 2.0;
        double x = point.getX() - originX;
        double y = point.getY() - originY;
        if (x < 0 || y < 0) {
            return -1;
        }
        int col = (int) (x / (cell + GAP));
        int row = (int) (y / (cell + GAP));
        if (col < 0 || row < 0 || col >= cols || row >= rows) {
            return -1;
        }
        double localX = x - col * (cell + GAP);
        double localY = y - row * (cell + GAP);
        if (localX > cell || localY > cell) {
            return -1;
        }
        return row * cols + col;
    }

    private void reset() {
        hideTimer.stop();
        if (difficulty == 1) {
            cols = 4;
            rows = 4;
            pairs = 8;
        } else if (difficulty == 2) {
            cols = 5;
            rows = 4;
            pairs = 10;
        } else {
            cols = 6;
            rows = 4;
            pairs = 12;
        }
        cards.clear();
        List<Integer> symbols = new ArrayList<>();
        for (int i = 0; i < pairs; i++) {
            symbols.add(i);
            symbols.add(i);
        }
        Collections.shuffle(symbols, random);
        for (int symbol : symbols) {
            cards.add(new Card(symbol));
        }
        particles.clear();
        state = State.READY;
        first = null;
        second = null;
        resolving = false;
        matchedPairs = 0;
        comboStreak = 0;
        maxCombo = 0;
        moves = 0;
        score = 0;
        newRecord = false;
        startNanos = 0;
        endNanos = 0;
        hiddenAt = 0;
        hoverIndex = -1;
        best = HighScores.best(scoreKey());
        repaint();
    }

    private void flip(int index) {
        if (state == State.WON || resolving) {
            return;
        }
        Card card = cards.get(index);
        if (card.faceUp || card.matched) {
            return;
        }
        if (state == State.READY) {
            state = State.RUNNING;
            startNanos = System.nanoTime();
        }
        card.faceUp = true;
        card.flippedAt = System.nanoTime();
        SoundFx.play("flip");

        if (first == null) {
            first = card;
            return;
        }
        second = card;
        moves++;

        if (first.symbol == second.symbol) {
            first.matched = true;
            second.matched = true;
            spawnMatchParticles(first, second);
            matchedPairs++;
            comboStreak++;
            maxCombo = Math.max(maxCombo, comboStreak);
            first = null;
            second = null;
            SoundFx.play("match");
            if (matchedPairs == pairs) {
                win();
            }
        } else {
            comboStreak = 0;
            resolving = true;
            hideTimer.restart();
        }
    }

    private void hideMismatch() {
        if (first != null) {
            first.faceUp = false;
        }
        if (second != null) {
            second.faceUp = false;
        }
        first = null;
        second = null;
        resolving = false;
        SoundFx.play("click");
        repaint();
    }

    private void win() {
        state = State.WON;
        endNanos = System.nanoTime();
        int seconds = elapsedSeconds();
        score = Math.max(100, pairs * 300 - moves * 30 - seconds * 5 + maxCombo * 40);
        int previousBest = best;
        best = Math.max(best, HighScores.submit(scoreKey(), score));
        newRecord = score > previousBest;
        SoundFx.play(newRecord ? "record" : "win");
        spawnConfetti();
    }

    private void spawnMatchParticles(Card a, Card b) {
        int indexA = cards.indexOf(a);
        int indexB = cards.indexOf(b);
        for (int index : new int[]{indexA, indexB}) {
            double cx = cellX(index % cols) + cellSize() / 2;
            double cy = cellY(index / cols) + cellSize() / 2;
            Color color = SYMBOL_COLORS[a.symbol];
            for (int i = 0; i < 8; i++) {
                Particle particle = new Particle();
                double angle = random.nextDouble() * Math.PI * 2;
                double speed = 30 + random.nextDouble() * 110;
                particle.x = cx;
                particle.y = cy;
                particle.vx = Math.cos(angle) * speed;
                particle.vy = Math.sin(angle) * speed;
                particle.gravity = 150;
                particle.size = 2 + random.nextDouble() * 3.4;
                particle.maxLife = 0.3 + random.nextDouble() * 0.35;
                particle.life = particle.maxLife;
                particle.color = random.nextBoolean() ? color : Theme.mix(color, Color.WHITE, 0.6);
                particles.add(particle);
            }
        }
    }

    private void spawnConfetti() {
        for (int i = 0; i < 90; i++) {
            Particle particle = new Particle();
            particle.x = BOARD_X + random.nextDouble() * BOARD;
            particle.y = BOARD_Y + random.nextDouble() * 110;
            particle.vx = (random.nextDouble() - 0.5) * 160;
            particle.vy = 30 + random.nextDouble() * 120;
            particle.gravity = 160;
            particle.size = 3 + random.nextDouble() * 4;
            particle.maxLife = 1.1 + random.nextDouble() * 1.2;
            particle.life = particle.maxLife;
            particle.color = SYMBOL_COLORS[random.nextInt(SYMBOL_COLORS.length)];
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
        drawHeader(g);
        drawBoard(g, now);
        drawOverlay(g);
        drawFooter(g);
    }

    private void drawHeader(Graphics2D g) {
        g.setFont(Theme.bold(32));
        g.setColor(Theme.TEXT);
        g.drawString("记忆翻牌", 48, 52);

        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(new Color(45, 212, 191), 220));
        g.drawString("MEMORY  ·  " + cols + "×" + rows + "  ·  " + pairs + " 组配对", 50, 74);

        g.setColor(Theme.alpha(new Color(45, 212, 191), 170));
        g.fill(Theme.round(48, 84, 42, 3, 1.5));

        for (int i = 1; i <= 3; i++) {
            boolean active = i == difficulty;
            double x = 48 + (i - 1) * 88;
            Shape tab = Theme.round(x, 92, 80, 26, 9);
            g.setColor(Theme.alpha(active ? new Color(45, 212, 191) : Theme.PANEL,
                    active ? 42 : 170));
            g.fill(tab);
            g.setColor(Theme.alpha(active ? new Color(45, 212, 191) : Theme.TEXT,
                    active ? 150 : 30));
            g.draw(tab);
            g.setFont(active ? Theme.bold(11) : Theme.regular(11));
            g.setColor(active ? new Color(45, 212, 191) : Theme.alpha(Theme.MUTED, 220));
            int c = i == 1 ? 4 : i == 2 ? 5 : 6;
            Theme.drawCentered(g, c + "×4", x + 40, 109);
        }
        if (comboStreak > 1) {
            g.setFont(Theme.bold(10));
            g.setColor(Theme.PINK);
            g.drawString("连击 x" + comboStreak, 330, 109);
        }

        hudPill(g, 528, 22, 118, 54, "步数", String.valueOf(moves), Theme.TEXT);
        hudPill(g, 656, 22, 118, 54, "用时", formatTime(elapsedSeconds()),
                new Color(45, 212, 191));
        hudPill(g, 784, 22, 118, 54, "最高分", String.valueOf(best), Theme.YELLOW);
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
        Shape shadow = Theme.round(BOARD_X, BOARD_Y + 10, BOARD, BOARD, 26);
        g.setColor(new Color(0, 0, 0, 90));
        g.fill(shadow);

        Shape board = Theme.round(BOARD_X, BOARD_Y, BOARD, BOARD, 26);
        g.setPaint(new GradientPaint(
                (float) BOARD_X, (float) BOARD_Y, new Color(26, 35, 47),
                (float) BOARD_X, (float) (BOARD_Y + BOARD), new Color(17, 24, 35)));
        g.fill(board);
        g.setColor(Theme.alpha(new Color(45, 212, 191), 60));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(board);

        for (int i = 0; i < cards.size(); i++) {
            drawCard(g, i, now);
        }

        for (Particle particle : particles) {
            double ratio = Math.max(0, particle.life / particle.maxLife);
            g.setColor(Theme.alpha(particle.color, (int) (ratio * 215)));
            double size = particle.size * (0.55 + ratio * 0.45);
            g.fill(new Ellipse2D.Double(
                    particle.x - size / 2, particle.y - size / 2, size, size));
        }
    }

    private void drawCard(Graphics2D g, int index, long now) {
        Card card = cards.get(index);
        int col = index % cols;
        int row = index / cols;
        double cell = cellSize();
        double x = cellX(col);
        double y = cellY(row);
        boolean hovered = index == hoverIndex && !card.matched && !card.faceUp;
        double scale = 1.0;
        if (card.faceUp && card.flippedAt > 0) {
            double t = (now - card.flippedAt) / 180_000_000.0;
            if (t >= 0 && t < 1) {
                scale = 1.04 + 0.06 * Math.sin(Math.PI * t);
            }
        }
        if (hovered) {
            scale *= 1.012;
        }
        double w = cell * scale;
        double h = cell * scale;
        double left = x + (cell - w) / 2;
        double top = y + (cell - h) / 2;
        Shape cardShape = Theme.round(left, top, w, h, 14);

        if (card.faceUp || card.matched) {
            Color symbolColor = SYMBOL_COLORS[card.symbol];
            if (card.matched) {
                g.setColor(Theme.alpha(symbolColor, 25));
                g.fill(Theme.round(left - 5, top - 5, w + 10, h + 10, 18));
            }
            g.setPaint(new GradientPaint(
                    (float) left, (float) top, new Color(30, 39, 54),
                    (float) left, (float) (top + h), new Color(18, 25, 37)));
            g.fill(cardShape);
            g.setColor(Theme.alpha(symbolColor, card.matched ? 195 : 120));
            g.setStroke(new BasicStroke(card.matched ? 1.8f : 1.2f));
            g.draw(cardShape);
            g.setColor(Theme.alpha(Color.WHITE, 25));
            g.fill(Theme.round(left + 8, top + 7, w - 16, 3, 1.5));

            g.setPaint(new RadialGradientPaint(
                    new Point2D.Double(left + w / 2, top + h / 2),
                    (float) (cell * 0.52),
                    new float[]{0f, 1f},
                    new Color[]{Theme.alpha(symbolColor, card.matched ? 50 : 32), Theme.alpha(symbolColor, 0)}));
            g.fill(Theme.circle(left + w / 2, top + h / 2, cell * 0.52));

            drawSymbol(g, card.symbol, left + w / 2, top + h / 2, cell * 0.46,
                    card.matched ? Theme.alpha(symbolColor, 170) : symbolColor);

            if (card.matched) {
                g.setColor(new Color(6, 20, 16, 200));
                g.fill(Theme.circle(left + w - 20, top + 20, 11));
                g.setColor(Theme.GREEN);
                g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawLine((int) (left + w - 25), (int) (top + 20),
                        (int) (left + w - 21), (int) (top + 24));
                g.drawLine((int) (left + w - 21), (int) (top + 24),
                        (int) (left + w - 14), (int) (top + 15));
            }
        } else {
            Color accent = new Color(45, 212, 191);
            g.setPaint(new GradientPaint(
                    (float) left, (float) top,
                    hovered ? new Color(42, 58, 76) : new Color(31, 43, 59),
                    (float) left, (float) (top + h),
                    hovered ? new Color(26, 38, 54) : new Color(18, 27, 41)));
            g.fill(cardShape);
            g.setColor(Theme.alpha(accent, hovered ? 150 : 55));
            g.setStroke(new BasicStroke(hovered ? 1.5f : 1.1f));
            g.draw(cardShape);
            g.setColor(new Color(255, 255, 255, 22));
            g.fill(Theme.round(left + 8, top + 7, w - 16, 3, 1.5));

            Graphics2D pattern = (Graphics2D) g.create();
            try {
                pattern.clip(cardShape);
                pattern.setColor(new Color(255, 255, 255, 12));
                pattern.setStroke(new BasicStroke(1f));
                for (int i = -2; i < 8; i++) {
                    double offset = i * 22;
                    pattern.drawLine((int) (left + offset), (int) top,
                            (int) (left + offset + h), (int) (top + h));
                }
            } finally {
                pattern.dispose();
            }

            g.setColor(Theme.alpha(accent, 55));
            g.setStroke(new BasicStroke(1.2f));
            Path2D.Double diamond = new Path2D.Double();
            double cx = left + w / 2;
            double cy = top + h / 2;
            double r = cell * 0.16;
            diamond.moveTo(cx, cy - r);
            diamond.lineTo(cx + r, cy);
            diamond.lineTo(cx, cy + r);
            diamond.lineTo(cx - r, cy);
            diamond.closePath();
            g.draw(diamond);
            g.setColor(Theme.alpha(accent, 40));
            g.setFont(Theme.bold((float) (cell * 0.28)));
            Theme.drawCentered(g, "?", cx, cy + cell * 0.09);
        }
    }

    private void drawSymbol(Graphics2D g, int symbol, double cx, double cy, double size, Color color) {
        g.setColor(color);
        switch (symbol) {
            case 0 -> { // star
                Path2D.Double star = new Path2D.Double();
                for (int i = 0; i < 10; i++) {
                    double angle = -Math.PI / 2 + i * Math.PI / 5;
                    double radius = i % 2 == 0 ? size * 0.5 : size * 0.22;
                    double px = cx + Math.cos(angle) * radius;
                    double py = cy + Math.sin(angle) * radius;
                    if (i == 0) {
                        star.moveTo(px, py);
                    } else {
                        star.lineTo(px, py);
                    }
                }
                star.closePath();
                g.fill(star);
            }
            case 1 -> { // heart
                Path2D.Double heart = new Path2D.Double();
                double s = size * 0.52;
                heart.moveTo(cx, cy + s * 0.65);
                heart.curveTo(cx - s * 1.1, cy - s * 0.05,
                        cx - s * 0.85, cy - s * 0.9,
                        cx, cy - s * 0.3);
                heart.curveTo(cx + s * 0.85, cy - s * 0.9,
                        cx + s * 1.1, cy - s * 0.05,
                        cx, cy + s * 0.65);
                g.fill(heart);
            }
            case 2 -> { // diamond
                Path2D.Double diamond = new Path2D.Double();
                double s = size * 0.5;
                diamond.moveTo(cx, cy - s);
                diamond.lineTo(cx + s * 0.72, cy);
                diamond.lineTo(cx, cy + s);
                diamond.lineTo(cx - s * 0.72, cy);
                diamond.closePath();
                g.fill(diamond);
            }
            case 3 -> { // bolt
                Path2D.Double bolt = new Path2D.Double();
                double s = size * 0.55;
                bolt.moveTo(cx + s * 0.15, cy - s);
                bolt.lineTo(cx - s * 0.5, cy + s * 0.1);
                bolt.lineTo(cx - s * 0.02, cy + s * 0.1);
                bolt.lineTo(cx - s * 0.18, cy + s);
                bolt.lineTo(cx + s * 0.5, cy - s * 0.15);
                bolt.lineTo(cx + s * 0.02, cy - s * 0.15);
                bolt.closePath();
                g.fill(bolt);
            }
            case 4 -> { // moon
                Area moon = new Area(Theme.circle(cx, cy, size * 0.48));
                moon.subtract(new Area(Theme.circle(cx + size * 0.4, cy - size * 0.1, size * 0.4)));
                g.fill(moon);
            }
            case 5 -> { // flower
                for (int i = 0; i < 6; i++) {
                    double angle = Math.PI * i / 3;
                    double px = cx + Math.cos(angle) * size * 0.24;
                    double py = cy + Math.sin(angle) * size * 0.24;
                    g.fill(Theme.circle(px, py, size * 0.19));
                }
                g.setColor(Theme.mix(color, Color.WHITE, 0.55));
                g.fill(Theme.circle(cx, cy, size * 0.15));
            }
            case 6 -> { // triangle
                Path2D.Double triangle = new Path2D.Double();
                double s = size * 0.5;
                triangle.moveTo(cx, cy - s);
                triangle.lineTo(cx + s * 0.9, cy + s * 0.75);
                triangle.lineTo(cx - s * 0.9, cy + s * 0.75);
                triangle.closePath();
                g.fill(triangle);
            }
            case 7 -> { // ring
                g.setStroke(new BasicStroke((float) (size * 0.16),
                        BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(Theme.circle(cx, cy, size * 0.34));
            }
            case 8 -> { // rounded square
                g.fill(Theme.round(cx - size * 0.34, cy - size * 0.34,
                        size * 0.68, size * 0.68, size * 0.14));
            }
            case 9 -> { // plus
                g.fill(Theme.round(cx - size * 0.12, cy - size * 0.45,
                        size * 0.24, size * 0.9, size * 0.1));
                g.fill(Theme.round(cx - size * 0.45, cy - size * 0.12,
                        size * 0.9, size * 0.24, size * 0.1));
            }
            case 10 -> { // hexagon
                Path2D.Double hex = new Path2D.Double();
                for (int i = 0; i < 6; i++) {
                    double angle = -Math.PI / 2 + i * Math.PI / 3;
                    double px = cx + Math.cos(angle) * size * 0.46;
                    double py = cy + Math.sin(angle) * size * 0.46;
                    if (i == 0) {
                        hex.moveTo(px, py);
                    } else {
                        hex.lineTo(px, py);
                    }
                }
                hex.closePath();
                g.fill(hex);
            }
            default -> { // hourglass
                Path2D.Double glass = new Path2D.Double();
                double s = size * 0.43;
                glass.moveTo(cx - s, cy - s);
                glass.lineTo(cx + s, cy - s);
                glass.lineTo(cx - s, cy + s);
                glass.lineTo(cx + s, cy + s);
                glass.closePath();
                g.fill(glass);
            }
        }
    }

    private void drawOverlay(Graphics2D g) {
        if (state != State.WON) {
            return;
        }
        Shape board = Theme.round(BOARD_X, BOARD_Y, BOARD, BOARD, 26);
        g.setColor(new Color(4, 7, 12, 170));
        g.fill(board);

        double cardW = 430;
        double cardH = 252;
        double cardX = BOARD_X + (BOARD - cardW) / 2.0;
        double cardY = BOARD_Y + (BOARD - cardH) / 2.0;
        Shape card = Theme.round(cardX, cardY, cardW, cardH, 22);
        g.setColor(new Color(0, 0, 0, 110));
        g.fill(Theme.round(cardX, cardY + 10, cardW, cardH, 22));
        g.setPaint(new GradientPaint(
                (float) cardX, (float) cardY, new Color(20, 27, 41, 248),
                (float) cardX, (float) (cardY + cardH), new Color(12, 17, 27, 248)));
        g.fill(card);
        g.setColor(Theme.alpha(Theme.GREEN, 135));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(card);

        double cx = BOARD_X + BOARD / 2.0;
        g.setFont(Theme.bold(32));
        g.setColor(Theme.GREEN);
        Theme.drawCentered(g, "全部配对成功！", cx, cardY + 62);
        g.setFont(Theme.regular(13));
        g.setColor(Theme.alpha(Theme.MUTED, 235));
        Theme.drawCentered(g, moves + " 步  ·  用时 " + formatTime(elapsedSeconds()),
                cx, cardY + 92);
        g.setFont(Theme.bold(36));
        g.setColor(Theme.TEXT);
        Theme.drawCentered(g, String.valueOf(score), cx, cardY + 136);
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.MUTED, 235));
        Theme.drawCentered(g,
                (newRecord ? "新纪录！最高分 " : "最高分 ") + best,
                cx, cardY + 162);
        if (newRecord) {
            g.setFont(Theme.bold(11));
            String label = "NEW RECORD";
            FontMetrics metrics = g.getFontMetrics();
            double badgeW = metrics.stringWidth(label) + 26;
            Shape badge = Theme.round(cx - badgeW / 2, cardY + 173, badgeW, 22, 11);
            g.setColor(Theme.alpha(Theme.YELLOW, 30));
            g.fill(badge);
            g.setColor(Theme.alpha(Theme.YELLOW, 130));
            g.draw(badge);
            g.setColor(Theme.YELLOW);
            Theme.drawCentered(g, label, cx, cardY + 188);
        }
        g.setFont(Theme.bold(15));
        g.setColor(Theme.GREEN);
        Theme.drawCentered(g, "按 R 再来一局", cx, cardY + 222);
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.DIM, 255));
        Theme.drawCentered(g, "Esc 返回菜单", cx, cardY + 241);
    }

    private void drawFooter(Graphics2D g) {
        g.setFont(Theme.regular(12));
        g.setColor(Theme.alpha(Theme.MUTED, 190));
        Theme.drawCentered(g,
                "点击翻开卡牌   ·   找出所有配对   ·   1/2/3 难度   ·   R 重新开始   ·   Esc 返回菜单",
                W / 2.0, 778);
    }

    private double cellSize() {
        double fitW = (BOARD - PAD * 2 - GAP * (cols - 1)) / cols;
        double fitH = (BOARD - PAD * 2 - GAP * (rows - 1)) / rows;
        return Math.min(fitW, fitH);
    }

    private double cellX(int col) {
        double cell = cellSize();
        double gridW = cols * cell + GAP * (cols - 1);
        return BOARD_X + (BOARD - gridW) / 2.0 + col * (cell + GAP);
    }

    private double cellY(int row) {
        double cell = cellSize();
        double gridH = rows * cell + GAP * (rows - 1);
        return BOARD_Y + (BOARD - gridH) / 2.0 + row * (cell + GAP);
    }
}
