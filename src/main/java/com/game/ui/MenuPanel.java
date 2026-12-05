package com.game.ui;

import com.game.ScaledScreen;

import javax.swing.AbstractAction;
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
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;

/**
 * Sixteen-game landing page. A compact four-by-four grid keeps every game one
 * click or one keyboard shortcut away.
 */
public final class MenuPanel extends ScaledScreen {

    public static final int DESIGN_WIDTH = 960;
    public static final int DESIGN_HEIGHT = 800;

    private static final int CARD_W = 216;
    private static final int CARD_H = 126;
    private static final int GAP_X = 14;
    private static final int GAP_Y = 12;
    private static final int START_X = 27;
    private static final int START_Y = 170;

    private static final String[] TITLES = {
            "贪吃蛇", "弹球", "俄罗斯方块", "2048",
            "扫雷", "五子棋", "记忆翻牌", "推箱子",
            "太空射击", "像素小鸟", "乒乓对决", "打地鼠",
            "点灯游戏", "数字华容道", "迷宫探险", "西蒙记忆"
    };
    private static final String[] DESCRIPTIONS = {
            "吃掉果实，别撞自己",
            "反弹小球，击碎砖块",
            "堆叠方块，消除整行",
            "滑动合并，冲击 2048",
            "推理排雷，步步惊心",
            "与 AI 对弈，连成五子",
            "翻牌配对，考验记忆",
            "推动箱子，送到目标",
            "自动开火，连击敌机",
            "点击拍翼，穿过管道",
            "反弹小球，对战 AI",
            "敲中地鼠，小心炸弹",
            "翻转灯格，全部熄灭",
            "滑动数字，拼回顺序",
            "寻找出口，收集金币",
            "记住闪烁，复现顺序"
    };
    private static final Color[] ACCENTS = {
            Theme.GREEN,
            Theme.ORANGE,
            Theme.PURPLE,
            Theme.YELLOW,
            Theme.CYAN,
            Theme.PINK,
            new Color(45, 212, 191),
            Theme.RED,
            new Color(56, 189, 248),
            new Color(251, 191, 36),
            new Color(232, 121, 249),
            new Color(163, 230, 53),
            new Color(253, 224, 71),
            new Color(96, 165, 250),
            new Color(52, 211, 153),
            new Color(192, 132, 252)
    };
    private static final String[] SHORTCUTS = {
            "1", "2", "3", "4", "5", "6", "7", "8",
            "9", "0", "Q", "W", "E", "R", "T", "Y"
    };
    private static final int[] SHORTCUT_KEYS = {
            KeyEvent.VK_1, KeyEvent.VK_2, KeyEvent.VK_3, KeyEvent.VK_4,
            KeyEvent.VK_5, KeyEvent.VK_6, KeyEvent.VK_7, KeyEvent.VK_8,
            KeyEvent.VK_9, KeyEvent.VK_0, KeyEvent.VK_Q, KeyEvent.VK_W,
            KeyEvent.VK_E, KeyEvent.VK_R, KeyEvent.VK_T, KeyEvent.VK_Y
    };
    private static final RoundRectangle2D.Double[] CARDS = new RoundRectangle2D.Double[16];

    static {
        for (int i = 0; i < CARDS.length; i++) {
            int col = i % 4;
            int row = i / 4;
            CARDS[i] = Theme.round(
                    START_X + col * (CARD_W + GAP_X),
                    START_Y + row * (CARD_H + GAP_Y),
                    CARD_W, CARD_H, 18);
        }
    }

    private final Runnable[] actions;
    private final Timer animation;
    private int hovered = -1;
    private int pressed = -1;

    public MenuPanel(Runnable... actions) {
        super(DESIGN_WIDTH, DESIGN_HEIGHT);
        if (actions.length < CARDS.length) {
            throw new IllegalArgumentException("MenuPanel needs " + CARDS.length + " actions");
        }
        this.actions = actions;
        this.animation = new Timer(33, event -> repaint());
        this.animation.setCoalesce(true);

        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent event) {
                updateHover(event);
            }

            @Override
            public void mouseDragged(MouseEvent event) {
                updateHover(event);
            }

            @Override
            public void mouseExited(MouseEvent event) {
                if (hovered != -1) {
                    hovered = -1;
                    setCursor(Cursor.getDefaultCursor());
                    repaint();
                }
            }

            @Override
            public void mousePressed(MouseEvent event) {
                requestFocusInWindow();
                pressed = cardAt(toDesign(event.getPoint()));
                hovered = pressed;
                repaint();
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                int releasedOver = cardAt(toDesign(event.getPoint()));
                int clicked = pressed;
                pressed = -1;
                if (clicked >= 0 && clicked == releasedOver) {
                    launch(clicked);
                }
                updateHover(event);
                repaint();
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);

        for (int i = 0; i < CARDS.length; i++) {
            final int index = i;
            installShortcut(shortcutKey(i), "menu-" + i, () -> launch(index));
        }
    }

    private int shortcutKey(int index) {
        return SHORTCUT_KEYS[index];
    }

    @Override
    public void activate() {
        animation.start();
        hovered = -1;
        pressed = -1;
        setCursor(Cursor.getDefaultCursor());
        SwingUtilities.invokeLater(this::requestFocusInWindow);
        repaint();
    }

    @Override
    public void deactivate() {
        animation.stop();
    }

    private void installShortcut(int keyCode, String name, Runnable action) {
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

    private void updateHover(MouseEvent event) {
        int card = cardAt(toDesign(event.getPoint()));
        if (card != hovered) {
            hovered = card;
            setCursor(card >= 0
                    ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                    : Cursor.getDefaultCursor());
            repaint();
        }
    }

    private int cardAt(Point2D point) {
        for (int i = 0; i < CARDS.length; i++) {
            if (CARDS[i].contains(point)) {
                return i;
            }
        }
        return -1;
    }

    private void launch(int index) {
        if (!isShowing() || index < 0 || index >= CARDS.length) {
            return;
        }
        actions[index].run();
    }

    @Override
    protected void paintScreen(Graphics2D g, int width, int height, long now) {
        Theme.background(g, width, height);
        drawAmbient(g, now);
        drawHeader(g);
        for (int i = 0; i < CARDS.length; i++) {
            drawCard(g, now, i);
        }
        drawFooter(g);
    }

    private void drawAmbient(Graphics2D g, long now) {
        double seconds = now / 1_000_000_000.0;
        glow(g, 130 + Math.sin(seconds * 0.2) * 20,
                160 + Math.cos(seconds * 0.17) * 15, 210, Theme.GREEN, 18);
        glow(g, 830 + Math.cos(seconds * 0.16) * 20,
                200 + Math.sin(seconds * 0.22) * 15, 220, Theme.CYAN, 16);
        glow(g, 180 + Math.sin(seconds * 0.13) * 30,
                690 + Math.cos(seconds * 0.19) * 12, 230, Theme.PURPLE, 12);
        glow(g, 780 + Math.sin(seconds * 0.18) * 25,
                660 + Math.sin(seconds * 0.14) * 20, 240, Theme.ORANGE, 11);

        g.setColor(Theme.alpha(Theme.CYAN, 11));
        g.setStroke(new BasicStroke(1f));
        g.draw(new Ellipse2D.Double(70, 104, 820, 640));

        for (int i = 0; i < 20; i++) {
            double phase = i * 1.37 + seconds * (0.08 + (i % 4) * 0.02);
            double x = 40 + ((i * 149) % 880) + Math.sin(phase) * 14;
            double y = 50 + ((i * 89) % 700) + Math.cos(phase * 0.8) * 12;
            int alpha = 18 + (i % 3) * 10;
            g.setColor(i % 2 == 0 ? Theme.alpha(Theme.GREEN, alpha) : Theme.alpha(Theme.CYAN, alpha));
            g.fill(Theme.circle(x, y, 1.3 + (i % 3) * 0.4));
        }
    }

    private void glow(Graphics2D g, double x, double y, double radius, Color color, int alpha) {
        Paint paint = new RadialGradientPaint(
                new Point2D.Double(x, y),
                (float) radius,
                new float[]{0f, 1f},
                new Color[]{Theme.alpha(color, alpha), Theme.alpha(color, 0)});
        g.setPaint(paint);
        g.fill(new Ellipse2D.Double(x - radius, y - radius, radius * 2, radius * 2));
    }

    private void drawHeader(Graphics2D g) {
        String tag = "JAVA  ·  SWING  ·  16 款小游戏合集";
        g.setFont(Theme.regular(11));
        FontMetrics tagMetrics = g.getFontMetrics();
        double tagWidth = tagMetrics.stringWidth(tag) + 34;
        double tagX = (DESIGN_WIDTH - tagWidth) / 2.0;
        Shape tagShape = Theme.round(tagX, 28, tagWidth, 25, 12.5);
        g.setColor(Theme.alpha(Theme.PANEL, 170));
        g.fill(tagShape);
        g.setColor(Theme.alpha(Theme.TEXT, 28));
        g.setStroke(new BasicStroke(1f));
        g.draw(tagShape);
        g.setColor(Theme.alpha(Theme.MUTED, 225));
        Theme.drawCentered(g, tag, DESIGN_WIDTH / 2.0, 45.5);

        String title = "休闲小游戏";
        g.setFont(Theme.bold(42));
        FontMetrics titleMetrics = g.getFontMetrics();
        double titleWidth = titleMetrics.stringWidth(title);
        double titleX = (DESIGN_WIDTH - titleWidth) / 2.0;
        g.setColor(Theme.alpha(Color.BLACK, 125));
        g.drawString(title, (float) titleX + 2, 105 + 3);
        g.setPaint(new GradientPaint(
                (float) titleX, 66, Theme.GREEN,
                (float) (titleX + titleWidth), 108, Theme.CYAN));
        g.drawString(title, (float) titleX, 105);

        g.setFont(Theme.regular(14));
        g.setColor(Theme.alpha(Theme.MUTED, 235));
        Theme.drawCentered(g, "十六款经典小游戏  ·  总有一款适合你", DESIGN_WIDTH / 2.0, 132);

        g.setColor(Theme.alpha(Theme.GREEN, 170));
        g.fill(Theme.round(DESIGN_WIDTH / 2.0 - 28, 144, 56, 3, 1.5));
    }

    private void drawCard(Graphics2D g, long now, int index) {
        RoundRectangle2D.Double base = CARDS[index];
        Color accent = ACCENTS[index];
        boolean hover = hovered == index;
        boolean down = pressed == index;
        double lift = hover ? -4 : 0;
        if (down) {
            lift = 2;
        }
        double x = base.x;
        double y = base.y + lift;
        double w = base.width;
        double h = base.height;

        if (hover) {
            g.setPaint(new RadialGradientPaint(
                    new Point2D.Double(x + w / 2, y + h / 2),
                    (float) (w * 0.8),
                    new float[]{0f, 1f},
                    new Color[]{Theme.alpha(accent, 34), Theme.alpha(accent, 0)}));
            g.fill(new Ellipse2D.Double(x - w * 0.25, y - h * 0.4, w * 1.5, h * 1.8));
        }

        g.setColor(new Color(0, 0, 0, 88));
        g.fill(Theme.round(x, y + 7, w, h, 18));
        Shape card = Theme.round(x, y, w, h, 18);
        g.setPaint(new GradientPaint(
                (float) x, (float) y, Theme.mix(Theme.PANEL, accent, 0.025),
                (float) x, (float) (y + h), Theme.PANEL_ALT));
        g.fill(card);
        g.setColor(Theme.alpha(accent, hover ? 165 : 48));
        g.setStroke(new BasicStroke(hover ? 1.6f : 1.1f));
        g.draw(card);
        g.setColor(new Color(255, 255, 255, hover ? 20 : 10));
        g.draw(Theme.round(x + 1, y + 1, w - 2, h - 2, 17));

        double iconX = x + 10;
        double iconY = y + 10;
        double iconSize = 72;
        drawIconBase(g, iconX, iconY, iconSize, accent, hover);
        drawIcon(g, index, iconX, iconY, iconSize, accent, now);

        g.setFont(Theme.bold(15.5f));
        g.setColor(Theme.TEXT);
        g.drawString(TITLES[index], (float) (x + 92), (float) (y + 34));

        g.setFont(Theme.regular(9.5f));
        g.setColor(Theme.alpha(Theme.MUTED, 230));
        g.drawString(DESCRIPTIONS[index], (float) (x + 92), (float) (y + 53));

        Shape keycap = Theme.round(x + 10, y + 91, 24, 22, 6);
        g.setColor(Theme.alpha(accent, hover ? 48 : 25));
        g.fill(keycap);
        g.setColor(Theme.alpha(accent, hover ? 160 : 85));
        g.setStroke(new BasicStroke(1f));
        g.draw(keycap);
        g.setFont(Theme.bold(10));
        g.setColor(accent);
        Theme.drawCentered(g, SHORTCUTS[index], x + 22, y + 106);

        g.setFont(Theme.bold(11));
        g.setColor(accent);
        g.drawString("开始 →", (float) (x + 43), (float) (y + 107));

        if (index >= 8) {
            g.setFont(Theme.bold(8));
            g.setColor(Theme.alpha(accent, 140));
            Theme.drawRight(g, "NEW", x + w - 12, y + 24);
        }
    }

    private void drawIconBase(Graphics2D g, double x, double y, double size,
                              Color accent, boolean hover) {
        Shape tile = Theme.round(x, y, size, size, 15);
        g.setPaint(new GradientPaint(
                (float) x, (float) y, new Color(12, 18, 28),
                (float) x, (float) (y + size), new Color(18, 27, 37)));
        g.fill(tile);
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(x + size * 0.65, y + size * 0.3),
                (float) (size * 0.8),
                new float[]{0f, 1f},
                new Color[]{Theme.alpha(accent, hover ? 45 : 28), Theme.alpha(accent, 0)}));
        g.fill(tile);
        g.setColor(Theme.alpha(accent, hover ? 110 : 55));
        g.setStroke(new BasicStroke(1f));
        g.draw(tile);
    }

    private void drawIcon(Graphics2D g, int index, double x, double y,
                          double size, Color accent, long now) {
        Graphics2D p = (Graphics2D) g.create();
        try {
            p.clip(Theme.round(x, y, size, size, 15));
            double cx = x + size / 2;
            double cy = y + size / 2;
            switch (index) {
                case 0 -> { // snake
                    p.setColor(new Color(255, 255, 255, 10));
                    p.setStroke(new BasicStroke(1f));
                    for (int i = 1; i < 5; i++) {
                        p.drawLine((int) (x + i * size / 5), (int) (y + 8),
                                (int) (x + i * size / 5), (int) (y + size - 8));
                        p.drawLine((int) (x + 8), (int) (y + i * size / 5),
                                (int) (x + size - 8), (int) (y + i * size / 5));
                    }
                    p.setStroke(new BasicStroke(9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    int[][] path = {{1, 3}, {2, 3}, {3, 3}, {3, 2}, {4, 2}, {5, 2}};
                    double ox = x + size * 0.08;
                    double oy = y + size * 0.12;
                    double cell = size * 0.14;
                    for (int i = path.length - 1; i > 0; i--) {
                        float t = 1f - (i - 1) / (float) (path.length - 1);
                        p.setColor(Theme.mix(new Color(22, 78, 46), accent, t));
                        p.drawLine((int) (ox + path[i][0] * cell), (int) (oy + path[i][1] * cell),
                                (int) (ox + path[i - 1][0] * cell), (int) (oy + path[i - 1][1] * cell));
                    }
                    p.setColor(accent);
                    p.fill(Theme.circle(ox + 5 * cell + 3, oy + 2 * cell + 3, 5));
                    p.setColor(Theme.RED);
                    double pulse = 1 + 0.08 * Math.sin(now / 160_000_000.0);
                    p.fill(Theme.circle(x + size * 0.75, y + size * 0.26, 5.5 * pulse));
                    p.setColor(Theme.GREEN);
                    p.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    p.drawLine((int) (x + size * 0.76), (int) (y + size * 0.16),
                            (int) (x + size * 0.8), (int) (y + size * 0.12));
                }
                case 1 -> { // breakout
                    Color[] colors = {Theme.PINK, Theme.ORANGE, Theme.YELLOW};
                    for (int row = 0; row < 3; row++) {
                        for (int col = 0; col < 4; col++) {
                            p.setColor(colors[row]);
                            p.fill(Theme.round(x + 9 + col * 14, y + 10 + row * 10, 11, 7, 2));
                        }
                    }
                    p.setColor(Theme.CYAN);
                    p.fill(Theme.circle(x + size * 0.66, y + size * 0.63, 5));
                    p.setColor(new Color(186, 230, 253));
                    p.fill(Theme.round(x + 14, y + size - 18, size - 28, 7, 3.5));
                }
                case 2 -> { // tetris
                    drawMiniBlock(p, x + 18, y + 12, 14, Theme.PURPLE);
                    drawMiniBlock(p, x + 32, y + 12, 14, Theme.PURPLE);
                    drawMiniBlock(p, x + 46, y + 12, 14, Theme.PURPLE);
                    drawMiniBlock(p, x + 32, y + 26, 14, Theme.PURPLE);
                    drawMiniBlock(p, x + 30, y + 44, 14, Theme.CYAN);
                    drawMiniBlock(p, x + 16, y + 58, 14, Theme.CYAN);
                    drawMiniBlock(p, x + 30, y + 58, 14, Theme.CYAN);
                    drawMiniBlock(p, x + 44, y + 58, 14, Theme.CYAN);
                }
                case 3 -> { // 2048
                    int[][] values = {{2, 4}, {8, 16}};
                    Color[] colors = {new Color(238, 228, 218), new Color(237, 224, 200),
                            new Color(242, 177, 121), new Color(245, 149, 99)};
                    for (int row = 0; row < 2; row++) {
                        for (int col = 0; col < 2; col++) {
                            double tx = x + 16 + col * 25;
                            double ty = y + 16 + row * 25;
                            p.setColor(colors[row * 2 + col]);
                            p.fill(Theme.round(tx, ty, 21, 21, 4));
                            p.setFont(Theme.bold(9));
                            p.setColor(row == 0 ? new Color(70, 55, 43) : Color.WHITE);
                            Theme.drawCentered(p, String.valueOf(values[row][col]), tx + 10.5, ty + 14);
                        }
                    }
                }
                case 4 -> { // mines
                    for (int row = 0; row < 3; row++) {
                        for (int col = 0; col < 3; col++) {
                            double tx = x + 12 + col * 17;
                            double ty = y + 12 + row * 17;
                            boolean revealed = row == 0 && col < 2;
                            p.setColor(revealed ? new Color(8, 13, 21) : new Color(38, 52, 70));
                            p.fill(Theme.round(tx, ty, 14, 14, 3));
                            p.setColor(new Color(255, 255, 255, 20));
                            p.setStroke(new BasicStroke(0.7f));
                            p.draw(Theme.round(tx, ty, 14, 14, 3));
                        }
                    }
                    p.setFont(Theme.bold(9));
                    p.setColor(new Color(96, 165, 250));
                    p.drawString("1", (float) x + 16, (float) y + 24);
                    p.setColor(Theme.GREEN);
                    p.drawString("2", (float) x + 33, (float) y + 24);
                    p.setColor(Theme.RED);
                    p.fill(Theme.circle(x + 52, y + 55, 5));
                    p.setColor(Theme.RED);
                    Path2D.Double flag = new Path2D.Double();
                    flag.moveTo(x + 24, y + 49);
                    flag.lineTo(x + 32, y + 53);
                    flag.lineTo(x + 24, y + 57);
                    flag.closePath();
                    p.fill(flag);
                    p.setColor(new Color(203, 213, 225));
                    p.drawLine((int) (x + 24), (int) (y + 49), (int) (x + 24), (int) (y + 61));
                }
                case 5 -> { // gomoku
                    p.setColor(new Color(251, 191, 36, 55));
                    p.setStroke(new BasicStroke(1f));
                    for (int i = 0; i < 5; i++) {
                        p.drawLine((int) (x + 12), (int) (y + 12 + i * 12),
                                (int) (x + size - 12), (int) (y + 12 + i * 12));
                        p.drawLine((int) (x + 12 + i * 12), (int) (y + 12),
                                (int) (x + 12 + i * 12), (int) (y + size - 12));
                    }
                    for (int i = 0; i < 4; i++) {
                        p.setColor(new Color(15, 23, 42));
                        p.fill(Theme.circle(x + 18 + i * 11, y + 24 + i * 5, 4.5));
                        p.setColor(Color.WHITE);
                        p.fill(Theme.circle(x + 23 + i * 11, y + 30 + i * 5, 4.5));
                    }
                }
                case 6 -> { // memory
                    p.setColor(new Color(34, 48, 64));
                    p.fill(Theme.round(x + 12, y + 14, 22, 30, 5));
                    p.setColor(Theme.alpha(accent, 100));
                    p.draw(Theme.round(x + 12, y + 14, 22, 30, 5));
                    p.fill(Theme.round(x + 38, y + 28, 22, 30, 5));
                    p.setColor(Theme.YELLOW);
                    drawStar(p, x + 23, y + 29, 8);
                    p.setColor(Theme.PINK);
                    drawHeart(p, x + 49, y + 43, 7);
                }
                case 7 -> { // sokoban
                    p.setColor(new Color(255, 255, 255, 10));
                    p.fillRect((int) x + 12, (int) y + 12, 48, 48);
                    p.setColor(Theme.GREEN);
                    p.setStroke(new BasicStroke(1.4f));
                    p.draw(Theme.circle(x + 50, y + 22, 5));
                    p.setColor(Theme.ORANGE);
                    p.fill(Theme.round(x + 22, y + 24, 22, 22, 4));
                    p.setColor(new Color(80, 35, 12, 160));
                    p.setStroke(new BasicStroke(1.4f));
                    p.drawLine((int) x + 27, (int) y + 29, (int) x + 39, (int) y + 41);
                    p.drawLine((int) x + 39, (int) y + 29, (int) x + 27, (int) y + 41);
                    p.setColor(Theme.CYAN);
                    p.fill(Theme.circle(x + 24, y + 56, 8));
                    p.setColor(new Color(8, 47, 73));
                    p.fill(Theme.circle(x + 21, y + 54, 1.4));
                    p.fill(Theme.circle(x + 27, y + 54, 1.4));
                }
                case 8 -> { // space
                    p.setColor(new Color(255, 255, 255, 80));
                    for (int i = 0; i < 12; i++) {
                        p.fill(Theme.circle(x + 8 + (i * 13) % 56, y + 8 + (i * 23) % 56, 1));
                    }
                    p.setColor(Theme.PINK);
                    p.fill(Theme.circle(x + 50, y + 22, 6));
                    p.setColor(Theme.CYAN);
                    Path2D.Double ship = new Path2D.Double();
                    ship.moveTo(x + 36, y + 18);
                    ship.lineTo(x + 47, y + 44);
                    ship.lineTo(x + 36, y + 38);
                    ship.lineTo(x + 25, y + 44);
                    ship.closePath();
                    p.fill(ship);
                    p.setColor(Theme.YELLOW);
                    p.fill(Theme.circle(x + 36, y + 32, 2.5));
                    p.setColor(Theme.alpha(Theme.YELLOW, 150));
                    p.setStroke(new BasicStroke(1.5f));
                    p.drawLine((int) x + 36, (int) y + 48, (int) x + 36, (int) y + 56);
                }
                case 9 -> { // flappy
                    p.setColor(new Color(56, 189, 248, 65));
                    p.fill(Theme.circle(x + 48, y + 18, 10));
                    p.setColor(Theme.GREEN);
                    p.fill(Theme.round(x + 46, y + 6, 11, 26, 4));
                    p.fill(Theme.round(x + 46, y + 44, 11, 24, 4));
                    p.setColor(Theme.YELLOW);
                    p.fill(Theme.circle(x + 27, y + 34, 10));
                    p.setColor(Theme.ORANGE);
                    Path2D.Double beak = new Path2D.Double();
                    beak.moveTo(x + 37, y + 32);
                    beak.lineTo(x + 45, y + 36);
                    beak.lineTo(x + 37, y + 39);
                    beak.closePath();
                    p.fill(beak);
                    p.setColor(Color.WHITE);
                    p.fill(Theme.circle(x + 30, y + 30, 3.5));
                    p.setColor(new Color(15, 23, 42));
                    p.fill(Theme.circle(x + 31.5, y + 30, 1.5));
                }
                case 10 -> { // pong
                    p.setColor(new Color(255, 255, 255, 25));
                    p.setStroke(new BasicStroke(1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
                            1f, new float[]{3f, 4f}, 0f));
                    p.drawLine((int) cx, (int) y + 12, (int) cx, (int) (y + size - 12));
                    p.setColor(Theme.CYAN);
                    p.fill(Theme.round(x + 10, y + 20, 6, 28, 3));
                    p.setColor(Theme.PINK);
                    p.fill(Theme.round(x + size - 16, y + 34, 6, 28, 3));
                    p.setPaint(new RadialGradientPaint(
                            new Point2D.Double(cx, cy),
                            12f,
                            new float[]{0f, 1f},
                            new Color[]{Color.WHITE, Theme.CYAN}));
                    p.fill(Theme.circle(cx, cy, 5.5));
                }
                case 11 -> { // whack
                    p.setColor(new Color(20, 70, 48));
                    p.fill(new Ellipse2D.Double(x + 12, y + 44, 50, 18));
                    p.setColor(new Color(8, 27, 20));
                    p.fill(new Ellipse2D.Double(x + 17, y + 46, 40, 12));
                    p.setColor(new Color(180, 124, 82));
                    p.fill(Theme.circle(cx, y + 34, 15));
                    p.setColor(new Color(120, 72, 48));
                    p.fill(Theme.circle(cx - 11, y + 22, 5));
                    p.fill(Theme.circle(cx + 11, y + 22, 5));
                    p.setColor(Color.WHITE);
                    p.fill(Theme.circle(cx - 5, y + 30, 3));
                    p.fill(Theme.circle(cx + 5, y + 30, 3));
                    p.setColor(new Color(15, 23, 42));
                    p.fill(Theme.circle(cx - 5, y + 30, 1.4));
                    p.fill(Theme.circle(cx + 5, y + 30, 1.4));
                    p.setColor(new Color(253, 186, 116));
                    p.fill(Theme.circle(cx, y + 38, 2.5));
                }
                case 12 -> { // lights
                    for (int row = 0; row < 3; row++) {
                        for (int col = 0; col < 3; col++) {
                            boolean on = (row + col) % 2 == 0;
                            double lx = x + 18 + col * 14;
                            double ly = y + 18 + row * 14;
                            if (on) {
                                p.setPaint(new RadialGradientPaint(
                                        new Point2D.Double(lx, ly), 10f,
                                        new float[]{0f, 1f},
                                        new Color[]{Theme.alpha(Theme.YELLOW, 70), Theme.alpha(Theme.YELLOW, 0)}));
                                p.fill(Theme.circle(lx, ly, 10));
                            }
                            p.setColor(on ? Theme.YELLOW : new Color(255, 255, 255, 18));
                            p.fill(Theme.round(lx - 4.5, ly - 4.5, 9, 9, 3));
                        }
                    }
                }
                case 13 -> { // sliding puzzle
                    p.setColor(new Color(255, 255, 255, 8));
                    p.fill(Theme.round(x + 14, y + 14, 44, 44, 7));
                    int[][] values = {{1, 2}, {3, 0}};
                    for (int row = 0; row < 2; row++) {
                        for (int col = 0; col < 2; col++) {
                            if (values[row][col] == 0) {
                                continue;
                            }
                            double tx = x + 17 + col * 21;
                            double ty = y + 17 + row * 21;
                            Color tile = Theme.mix(Theme.CYAN, Theme.PURPLE,
                                    values[row][col] / 4.0);
                            p.setColor(tile);
                            p.fill(Theme.round(tx, ty, 18, 18, 4));
                            p.setFont(Theme.bold(10));
                            p.setColor(Color.WHITE);
                            Theme.drawCentered(p, String.valueOf(values[row][col]), tx + 9, ty + 13);
                        }
                    }
                }
                case 14 -> { // maze
                    p.setColor(new Color(74, 222, 128, 55));
                    p.setStroke(new BasicStroke(2f));
                    for (int i = 0; i < 4; i++) {
                        p.drawLine((int) x + 12, (int) y + 14 + i * 12,
                                (int) x + 28 + (i % 2) * 12, (int) y + 14 + i * 12);
                        p.drawLine((int) x + 52, (int) y + 26 + i * 12,
                                (int) x + 38 - (i % 2) * 12, (int) y + 26 + i * 12);
                    }
                    p.setColor(Theme.CYAN);
                    p.fill(Theme.circle(x + 18, y + 56, 4));
                    p.setColor(Theme.GREEN);
                    p.setStroke(new BasicStroke(1.6f));
                    p.draw(Theme.circle(x + 55, y + 17, 5));
                    p.setColor(Theme.YELLOW);
                    p.fill(Theme.circle(x + 38, y + 34, 2));
                }
                default -> { // simon
                    p.setColor(Theme.GREEN);
                    p.fill(Theme.round(x + 12, y + 12, 23, 23, 6));
                    p.setColor(Theme.RED);
                    p.fill(Theme.round(x + 37, y + 12, 23, 23, 6));
                    p.setColor(Theme.YELLOW);
                    p.fill(Theme.round(x + 12, y + 37, 23, 23, 6));
                    p.setColor(Theme.CYAN);
                    p.fill(Theme.round(x + 37, y + 37, 23, 23, 6));
                    p.setColor(new Color(9, 14, 23));
                    p.fill(Theme.circle(cx, cy, 10));
                    p.setColor(Theme.TEXT);
                    p.setFont(Theme.bold(8));
                    Theme.drawCentered(p, "SIMON", cx, cy + 3);
                }
            }
        } finally {
            p.dispose();
        }
    }

    private void drawMiniBlock(Graphics2D g, double x, double y, double size, Color color) {
        g.setPaint(new GradientPaint(
                (float) x, (float) y, color.brighter(),
                (float) x, (float) (y + size), color.darker()));
        Shape shape = Theme.round(x + 1, y + 1, size - 2, size - 2, 3);
        g.fill(shape);
        g.setColor(new Color(255, 255, 255, 55));
        g.draw(shape);
    }

    private void drawStar(Graphics2D g, double cx, double cy, double radius) {
        Path2D.Double star = new Path2D.Double();
        for (int i = 0; i < 10; i++) {
            double angle = -Math.PI / 2 + i * Math.PI / 5;
            double r = i % 2 == 0 ? radius : radius * 0.45;
            double px = cx + Math.cos(angle) * r;
            double py = cy + Math.sin(angle) * r;
            if (i == 0) {
                star.moveTo(px, py);
            } else {
                star.lineTo(px, py);
            }
        }
        star.closePath();
        g.fill(star);
    }

    private void drawHeart(Graphics2D g, double cx, double cy, double size) {
        Path2D.Double heart = new Path2D.Double();
        heart.moveTo(cx, cy + size * 0.65);
        heart.curveTo(cx - size * 1.05, cy - size * 0.05,
                cx - size * 0.8, cy - size * 0.85,
                cx, cy - size * 0.25);
        heart.curveTo(cx + size * 0.8, cy - size * 0.85,
                cx + size * 1.05, cy - size * 0.05,
                cx, cy + size * 0.65);
        g.fill(heart);
    }

    private void drawFooter(Graphics2D g) {
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.MUTED, 190));
        Theme.drawCentered(g,
                "最高分自动保存  ·  键盘 1-9 / 0 / QWERTY 快速开始  ·  游戏中按 Esc 返回菜单",
                DESIGN_WIDTH / 2.0, 750);

        g.setFont(Theme.regular(10));
        g.setColor(Theme.alpha(Theme.DIM, 205));
        Theme.drawCentered(g,
                "JAVA SWING  ·  OFFLINE  ·  SIXTEEN MINI GAMES  ·  v3.0",
                DESIGN_WIDTH / 2.0, 774);
    }
}
