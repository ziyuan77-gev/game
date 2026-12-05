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
 * Eight-game landing page. A compact four-by-two card grid keeps every game one
 * click or one number key away.
 */
public final class MenuPanel extends ScaledScreen {

    public static final int DESIGN_WIDTH = 960;
    public static final int DESIGN_HEIGHT = 800;

    private static final int CARD_W = 216;
    private static final int CARD_H = 258;
    private static final int GAP_X = 18;
    private static final int GAP_Y = 18;
    private static final int START_X = 21;
    private static final int START_Y = 178;

    private static final String[] TITLES = {
            "贪吃蛇", "弹球", "俄罗斯方块", "2048", "扫雷", "五子棋", "记忆翻牌", "推箱子"
    };
    private static final String[] ENGLISH = {
            "SNAKE", "BOUNCE", "TETRIS", "2048", "MINES", "GOMOKU", "MEMORY", "SOKOBAN"
    };
    private static final String[] DESCRIPTIONS = {
            "吃掉果实，别撞到自己",
            "反弹小球，击碎所有砖块",
            "堆叠方块，消除整行",
            "滑动合并，冲击 2048",
            "推理排雷，步步惊心",
            "与 AI 对弈，先连成五子",
            "翻牌配对，考验记忆力",
            "推动箱子，送到目标点"
    };
    private static final Color[] ACCENTS = {
            Theme.GREEN, Theme.ORANGE, Theme.PURPLE, Theme.YELLOW,
            Theme.CYAN, Theme.PINK, new Color(45, 212, 191), Theme.RED
    };
    private static final RoundRectangle2D.Double[] CARDS = new RoundRectangle2D.Double[8];

    static {
        for (int i = 0; i < CARDS.length; i++) {
            int col = i % 4;
            int row = i / 4;
            CARDS[i] = Theme.round(
                    START_X + col * (CARD_W + GAP_X),
                    START_Y + row * (CARD_H + GAP_Y),
                    CARD_W, CARD_H, 20);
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

        for (int i = 0; i < 8; i++) {
            final int index = i;
            installShortcut(KeyEvent.VK_1 + i, "menu-" + i, () -> launch(index));
            installShortcut(KeyEvent.VK_NUMPAD1 + i, "menu-pad-" + i, () -> launch(index));
        }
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
        getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(keyCode, 0), name);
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
                170 + Math.cos(seconds * 0.17) * 15, 210, Theme.GREEN, 20);
        glow(g, 830 + Math.cos(seconds * 0.16) * 20,
                200 + Math.sin(seconds * 0.22) * 15, 220, Theme.CYAN, 18);
        glow(g, 190 + Math.sin(seconds * 0.13) * 30,
                700 + Math.cos(seconds * 0.19) * 12, 230, Theme.PURPLE, 13);
        glow(g, 780 + Math.sin(seconds * 0.18) * 25,
                650 + Math.sin(seconds * 0.14) * 20, 240, Theme.ORANGE, 12);

        g.setColor(Theme.alpha(Theme.CYAN, 13));
        g.setStroke(new BasicStroke(1.1f));
        g.draw(new Ellipse2D.Double(70, 120, 820, 600));

        for (int i = 0; i < 18; i++) {
            double phase = i * 1.37 + seconds * (0.08 + (i % 4) * 0.02);
            double x = 50 + ((i * 149) % 860) + Math.sin(phase) * 14;
            double y = 60 + ((i * 89) % 690) + Math.cos(phase * 0.8) * 12;
            int alpha = 22 + (i % 3) * 12;
            g.setColor(i % 2 == 0 ? Theme.alpha(Theme.GREEN, alpha) : Theme.alpha(Theme.CYAN, alpha));
            g.fill(Theme.circle(x, y, 1.4 + (i % 3) * 0.45));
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
        String tag = "JAVA  ·  SWING  ·  8 款小游戏合集";
        g.setFont(Theme.regular(11));
        FontMetrics tagMetrics = g.getFontMetrics();
        double tagWidth = tagMetrics.stringWidth(tag) + 34;
        double tagX = (DESIGN_WIDTH - tagWidth) / 2.0;
        Shape tagShape = Theme.round(tagX, 32, tagWidth, 26, 13);
        g.setColor(Theme.alpha(Theme.PANEL, 170));
        g.fill(tagShape);
        g.setColor(Theme.alpha(Theme.TEXT, 28));
        g.setStroke(new BasicStroke(1f));
        g.draw(tagShape);
        g.setColor(Theme.alpha(Theme.MUTED, 225));
        Theme.drawCentered(g, tag, DESIGN_WIDTH / 2.0, 49.5);

        String title = "休闲小游戏";
        g.setFont(Theme.bold(46));
        FontMetrics titleMetrics = g.getFontMetrics();
        double titleWidth = titleMetrics.stringWidth(title);
        double titleX = (DESIGN_WIDTH - titleWidth) / 2.0;
        g.setColor(Theme.alpha(Color.BLACK, 125));
        g.drawString(title, (float) titleX + 2, 115 + 3);
        g.setPaint(new GradientPaint(
                (float) titleX, 72, Theme.GREEN,
                (float) (titleX + titleWidth), 118, Theme.CYAN));
        g.drawString(title, (float) titleX, 115);

        g.setFont(Theme.regular(14));
        g.setColor(Theme.alpha(Theme.MUTED, 235));
        Theme.drawCentered(g, "八款经典小游戏  ·  总有一款适合你", DESIGN_WIDTH / 2.0, 143);

        g.setColor(Theme.alpha(Theme.GREEN, 170));
        g.fill(Theme.round(DESIGN_WIDTH / 2.0 - 30, 155, 60, 3, 1.5));
    }

    private void drawCard(Graphics2D g, long now, int index) {
        RoundRectangle2D.Double base = CARDS[index];
        Color accent = ACCENTS[index];
        boolean hover = hovered == index;
        boolean down = pressed == index;
        double lift = hover ? -5 : 0;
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
                    (float) (w * 0.82),
                    new float[]{0f, 1f},
                    new Color[]{Theme.alpha(accent, 34), Theme.alpha(accent, 0)}));
            g.fill(new Ellipse2D.Double(x - w * 0.28, y - h * 0.22, w * 1.56, h * 1.44));
        }

        g.setColor(new Color(0, 0, 0, 90));
        g.fill(Theme.round(x, y + 9, w, h, 20));

        Shape card = Theme.round(x, y, w, h, 20);
        g.setPaint(new GradientPaint(
                (float) x, (float) y, Theme.mix(Theme.PANEL, accent, 0.025),
                (float) x, (float) (y + h), Theme.PANEL_ALT));
        g.fill(card);
        g.setColor(Theme.alpha(accent, hover ? 165 : 50));
        g.setStroke(new BasicStroke(hover ? 1.7f : 1.1f));
        g.draw(card);
        g.setColor(new Color(255, 255, 255, hover ? 22 : 12));
        g.draw(Theme.round(x + 1, y + 1, w - 2, h - 2, 19));

        double previewX = x + 12;
        double previewY = y + 12;
        double previewW = w - 24;
        double previewH = 104;
        drawPreview(g, index, previewX, previewY, previewW, previewH, accent, now);

        g.setFont(Theme.bold(19));
        g.setColor(Theme.TEXT);
        g.drawString(TITLES[index], (float) (x + 14), (float) (y + 145));

        g.setFont(Theme.regular(9));
        g.setColor(Theme.alpha(accent, 200));
        Theme.drawRight(g, ENGLISH[index], x + w - 14, y + 143);

        g.setFont(Theme.regular(10.5f));
        g.setColor(Theme.alpha(Theme.MUTED, 230));
        g.drawString(DESCRIPTIONS[index], (float) (x + 14), (float) (y + 166));

        Shape button = Theme.round(x + 14, y + 192, w - 28, 38, 11);
        g.setColor(Theme.alpha(accent, hover ? 52 : 24));
        g.fill(button);
        g.setColor(Theme.alpha(accent, hover ? 145 : 65));
        g.setStroke(new BasicStroke(1.1f));
        g.draw(button);

        Shape keycap = Theme.round(x + 22, y + 200, 22, 22, 6);
        g.setColor(Theme.alpha(accent, hover ? 50 : 30));
        g.fill(keycap);
        g.setColor(Theme.alpha(accent, hover ? 170 : 100));
        g.draw(keycap);
        g.setFont(Theme.bold(10));
        g.setColor(accent);
        Theme.drawCentered(g, String.valueOf(index + 1), x + 33, y + 215);

        g.setFont(Theme.bold(12));
        g.setColor(accent);
        Theme.drawCentered(g, "开始游戏", x + w / 2.0 + 4, y + 216);
        g.drawString("→", (float) (x + w - 35 + (hover ? 2 : 0)), (float) (y + 216));
    }

    private void drawPreview(Graphics2D g, int index, double x, double y, double w, double h,
                             Color accent, long now) {
        Graphics2D p = (Graphics2D) g.create();
        try {
            p.clip(Theme.round(x, y, w, h, 12));
            g.setPaint(new GradientPaint(
                    (float) x, (float) y, new Color(8, 13, 21),
                    (float) x, (float) (y + h), new Color(12, 18, 27)));
            g.fill(Theme.round(x, y, w, h, 12));
            p.setPaint(new RadialGradientPaint(
                    new Point2D.Double(x + w * 0.72, y + h * 0.24),
                    (float) (w * 0.65),
                    new float[]{0f, 1f},
                    new Color[]{Theme.alpha(accent, 25), Theme.alpha(accent, 0)}));
            p.fill(new Ellipse2D.Double(x, y - h * 0.7, w, h * 2.2));

            switch (index) {
                case 0 -> previewSnake(p, x, y, w, h, accent, now);
                case 1 -> previewPinball(p, x, y, w, h, accent);
                case 2 -> previewTetris(p, x, y, w, h, accent);
                case 3 -> preview2048(p, x, y, w, h, accent);
                case 4 -> previewMines(p, x, y, w, h, accent);
                case 5 -> previewGomoku(p, x, y, w, h, accent);
                case 6 -> previewMemory(p, x, y, w, h, accent);
                default -> previewSokoban(p, x, y, w, h, accent);
            }

            g.setColor(Theme.alpha(accent, 45));
            g.setStroke(new BasicStroke(1.2f));
            g.draw(Theme.round(x + 0.5, y + 0.5, w - 1, h - 1, 11.5));
        } finally {
            p.dispose();
        }
    }

    private void previewSnake(Graphics2D g, double x, double y, double w, double h,
                              Color accent, long now) {
        int cols = 12;
        int rows = 5;
        double cell = Math.min((w - 20) / cols, (h - 16) / rows);
        double ox = x + (w - cols * cell) / 2.0;
        double oy = y + (h - rows * cell) / 2.0;
        g.setColor(new Color(255, 255, 255, 10));
        g.setStroke(new BasicStroke(1f));
        for (int i = 1; i < cols; i++) {
            g.drawLine((int) Math.round(ox + i * cell), (int) Math.round(oy),
                    (int) Math.round(ox + i * cell), (int) Math.round(oy + rows * cell));
        }
        for (int i = 1; i < rows; i++) {
            g.drawLine((int) Math.round(ox), (int) Math.round(oy + i * cell),
                    (int) Math.round(ox + cols * cell), (int) Math.round(oy + i * cell));
        }

        int[][] path = {
                {1, 3}, {2, 3}, {3, 3}, {4, 3}, {4, 2}, {5, 2},
                {6, 2}, {7, 2}, {7, 3}, {8, 3}, {9, 3}
        };
        g.setStroke(new BasicStroke((float) (cell * 0.92), BasicStroke.CAP_ROUND,
                BasicStroke.JOIN_ROUND));
        g.setColor(Theme.alpha(accent, 22));
        for (int i = 1; i < path.length; i++) {
            g.drawLine((int) Math.round(ox + (path[i - 1][0] + 0.5) * cell),
                    (int) Math.round(oy + (path[i - 1][1] + 0.5) * cell),
                    (int) Math.round(ox + (path[i][0] + 0.5) * cell),
                    (int) Math.round(oy + (path[i][1] + 0.5) * cell));
        }
        g.setStroke(new BasicStroke((float) (cell * 0.7), BasicStroke.CAP_ROUND,
                BasicStroke.JOIN_ROUND));
        for (int i = path.length - 1; i > 0; i--) {
            float t = 1f - (i - 1) / (float) (path.length - 1);
            g.setColor(Theme.mix(new Color(22, 78, 46), accent, t));
            g.drawLine((int) Math.round(ox + (path[i][0] + 0.5) * cell),
                    (int) Math.round(oy + (path[i][1] + 0.5) * cell),
                    (int) Math.round(ox + (path[i - 1][0] + 0.5) * cell),
                    (int) Math.round(oy + (path[i - 1][1] + 0.5) * cell));
        }
        int[] head = path[path.length - 1];
        double hx = ox + (head[0] + 0.5) * cell;
        double hy = oy + (head[1] + 0.5) * cell;
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(hx - cell * 0.12, hy - cell * 0.12),
                (float) (cell * 0.62),
                new float[]{0f, 1f},
                new Color[]{new Color(134, 239, 172), accent}));
        g.fill(Theme.circle(hx, hy, cell * 0.44));
        g.setColor(new Color(8, 20, 14));
        g.fill(Theme.circle(hx + cell * 0.14, hy - cell * 0.18, cell * 0.09));
        g.fill(Theme.circle(hx + cell * 0.14, hy + cell * 0.18, cell * 0.09));

        double fx = ox + 10.5 * cell;
        double fy = oy + 1.5 * cell;
        double pulse = 1.0 + 0.06 * Math.sin(now / 160_000_000.0);
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(fx, fy),
                (float) (cell * 1.1),
                new float[]{0f, 1f},
                new Color[]{Theme.alpha(Theme.RED, 65), Theme.alpha(Theme.RED, 0)}));
        g.fill(Theme.circle(fx, fy, cell * 1.1));
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(fx - 1.5, fy - 1.5),
                (float) (cell * 0.48 * pulse),
                new float[]{0f, 1f},
                new Color[]{new Color(254, 202, 202), new Color(239, 68, 68)}));
        g.fill(Theme.circle(fx, fy, cell * 0.38 * pulse));
    }

    private void previewPinball(Graphics2D g, double x, double y, double w, double h, Color accent) {
        int cols = 6;
        int rows = 3;
        double bw = 22;
        double bh = 9;
        double gap = 4;
        double startX = x + (w - (cols * bw + (cols - 1) * gap)) / 2.0;
        double startY = y + 12;
        Color[] colors = {Theme.PINK, Theme.ORANGE, Theme.YELLOW};
        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < cols; col++) {
                double bx = startX + col * (bw + gap);
                double by = startY + row * (bh + 5);
                g.setPaint(new GradientPaint(
                        (float) bx, (float) by, colors[row].brighter(),
                        (float) bx, (float) (by + bh), colors[row].darker()));
                g.fill(Theme.round(bx, by, bw, bh, 3));
                g.setColor(new Color(255, 255, 255, 55));
                g.fill(Theme.round(bx + 3, by + 2.5, bw - 6, 2, 1));
            }
        }

        double bx = x + w * 0.66;
        double by = y + h * 0.68;
        for (int i = 5; i >= 1; i--) {
            g.setColor(Theme.alpha(Theme.CYAN, 10 + (6 - i) * 10));
            g.fill(Theme.circle(bx - i * 7, by + i * 4.5, 5.2 - i * 0.55));
        }
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(bx, by),
                17f,
                new float[]{0f, 1f},
                new Color[]{Theme.alpha(Theme.CYAN, 75), Theme.alpha(Theme.CYAN, 0)}));
        g.fill(Theme.circle(bx, by, 17));
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(bx - 2, by - 2.5),
                7f,
                new float[]{0f, 1f},
                new Color[]{Color.WHITE, new Color(14, 165, 233)}));
        g.fill(Theme.circle(bx, by, 6.5));

        double paddleW = 78;
        double paddleX = x + (w - paddleW) / 2.0;
        double paddleY = y + h - 22;
        g.setColor(Theme.alpha(Theme.CYAN, 35));
        g.fill(Theme.round(paddleX - 4, paddleY - 4, paddleW + 8, 16, 8));
        g.setPaint(new GradientPaint(
                (float) paddleX, (float) paddleY, new Color(186, 230, 253),
                (float) paddleX, (float) (paddleY + 10), new Color(2, 132, 199)));
        g.fill(Theme.round(paddleX, paddleY, paddleW, 10, 5));
    }

    private void previewTetris(Graphics2D g, double x, double y, double w, double h, Color accent) {
        int cols = 7;
        int rows = 5;
        double cell = 15;
        double ox = x + (w - cols * cell) / 2.0;
        double oy = y + (h - rows * cell) / 2.0;
        g.setColor(new Color(255, 255, 255, 8));
        g.setStroke(new BasicStroke(1f));
        for (int i = 0; i <= cols; i++) {
            g.drawLine((int) (ox + i * cell), (int) oy,
                    (int) (ox + i * cell), (int) (oy + rows * cell));
        }
        for (int i = 0; i <= rows; i++) {
            g.drawLine((int) ox, (int) (oy + i * cell),
                    (int) (ox + cols * cell), (int) (oy + i * cell));
        }

        Color[][] stack = {
                {null, Theme.PURPLE, null},
                {Theme.ORANGE, Theme.PURPLE, Theme.ORANGE}
        };
        int startRow = rows - 2;
        for (int r = 0; r < stack.length; r++) {
            for (int c = 0; c < stack[r].length; c++) {
                if (stack[r][c] != null) {
                    miniBlock(g, ox + (c + 2) * cell, oy + (startRow + r) * cell,
                            cell, stack[r][c]);
                }
            }
        }
        miniBlock(g, ox + 3.5 * cell, oy + 0.3 * cell, cell, Theme.CYAN);
        miniBlock(g, ox + 2.5 * cell, oy + 1.3 * cell, cell, Theme.CYAN);
        miniBlock(g, ox + 3.5 * cell, oy + 1.3 * cell, cell, Theme.CYAN);
        miniBlock(g, ox + 4.5 * cell, oy + 1.3 * cell, cell, Theme.CYAN);
    }

    private void miniBlock(Graphics2D g, double x, double y, double cell, Color color) {
        Shape shape = Theme.round(x + 1, y + 1, cell - 2, cell - 2, 3);
        g.setPaint(new GradientPaint(
                (float) x, (float) y, color.brighter(),
                (float) x, (float) (y + cell), color.darker()));
        g.fill(shape);
        g.setColor(new Color(255, 255, 255, 70));
        g.setStroke(new BasicStroke(0.8f));
        g.draw(shape);
        g.setColor(new Color(255, 255, 255, 60));
        g.fill(Theme.round(x + 3, y + 3, cell - 6, 2, 1));
    }

    private void preview2048(Graphics2D g, double x, double y, double w, double h, Color accent) {
        int[][] values = {
                {2, 4, 8, 16},
                {0, 2, 32, 64},
                {0, 0, 4, 128},
                {0, 0, 0, 2}
        };
        double cell = 18;
        double gap = 3;
        double total = 4 * cell + 3 * gap;
        double ox = x + (w - total) / 2.0;
        double oy = y + (h - total) / 2.0;
        for (int row = 0; row < 4; row++) {
            for (int col = 0; col < 4; col++) {
                double tx = ox + col * (cell + gap);
                double ty = oy + row * (cell + gap);
                Shape shape = Theme.round(tx, ty, cell, cell, 4);
                if (values[row][col] == 0) {
                    g.setColor(new Color(255, 255, 255, 10));
                    g.fill(shape);
                    continue;
                }
                Color tile = shift2048Color(values[row][col]);
                g.setPaint(new GradientPaint(
                        (float) tx, (float) ty, tile.brighter(),
                        (float) tx, (float) (ty + cell), tile.darker()));
                g.fill(shape);
                g.setColor(new Color(255, 255, 255, 45));
                g.setStroke(new BasicStroke(0.8f));
                g.draw(shape);
                g.setFont(Theme.bold(values[row][col] >= 100 ? 7f : 9f));
                g.setColor(values[row][col] <= 4 ? new Color(70, 55, 43) : Color.WHITE);
                Theme.drawCentered(g, String.valueOf(values[row][col]), tx + cell / 2.0, ty + cell / 2.0 + 3);
            }
        }
    }

    private Color shift2048Color(int value) {
        return switch (value) {
            case 2 -> new Color(238, 228, 218);
            case 4 -> new Color(237, 224, 200);
            case 8 -> new Color(242, 177, 121);
            case 16 -> new Color(245, 149, 99);
            case 32 -> new Color(246, 124, 95);
            case 64 -> new Color(246, 94, 59);
            case 128 -> new Color(237, 207, 114);
            default -> new Color(237, 197, 63);
        };
    }

    private void previewMines(Graphics2D g, double x, double y, double w, double h, Color accent) {
        int cols = 7;
        int rows = 3;
        double cell = 20;
        double gap = 2;
        double totalW = cols * cell + (cols - 1) * gap;
        double totalH = rows * cell + (rows - 1) * gap;
        double ox = x + (w - totalW) / 2.0;
        double oy = y + (h - totalH) / 2.0;
        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < cols; col++) {
                double cx = ox + col * (cell + gap);
                double cy = oy + row * (cell + gap);
                boolean revealed = (row == 0 && col < 3) || (row == 1 && col == 2);
                Shape shape = Theme.round(cx, cy, cell, cell, 3);
                if (revealed) {
                    g.setColor(new Color(10, 16, 26));
                    g.fill(shape);
                    g.setColor(new Color(255, 255, 255, 18));
                    g.draw(shape);
                } else {
                    g.setPaint(new GradientPaint(
                            (float) cx, (float) cy, new Color(38, 52, 70),
                            (float) cx, (float) (cy + cell), new Color(24, 34, 48)));
                    g.fill(shape);
                    g.setColor(Theme.alpha(accent, 40));
                    g.draw(shape);
                }
            }
        }
        g.setFont(Theme.bold(11));
        g.setColor(new Color(96, 165, 250));
        Theme.drawCentered(g, "1", ox + cell / 2.0 + 2, oy + cell / 2.0 + 4);
        g.setColor(new Color(74, 222, 128));
        Theme.drawCentered(g, "2", ox + (cell + gap) + cell / 2.0,
                oy + cell / 2.0 + 4);
        g.setColor(new Color(248, 113, 113));
        Theme.drawCentered(g, "3", ox + 2 * (cell + gap) + cell / 2.0,
                oy + cell / 2.0 + 4);

        double fx = ox + 5 * (cell + gap) + cell / 2.0;
        double fy = oy + cell / 2.0;
        g.setColor(new Color(203, 213, 225));
        g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawLine((int) fx, (int) (fy - 6), (int) fx, (int) (fy + 6));
        Path2D.Double flag = new Path2D.Double();
        flag.moveTo(fx, fy - 6);
        flag.lineTo(fx - 6, fy - 2);
        flag.lineTo(fx, fy + 2);
        flag.closePath();
        g.setColor(Theme.RED);
        g.fill(flag);

        double mx = ox + 2 * (cell + gap) + cell / 2.0;
        double my = oy + (cell + gap) + cell / 2.0;
        g.setColor(Theme.RED);
        g.fill(Theme.circle(mx, my, 5));
        g.setColor(Theme.alpha(Theme.RED, 160));
        g.setStroke(new BasicStroke(1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (int i = 0; i < 4; i++) {
            double angle = Math.PI * i / 2;
            g.drawLine((int) (mx + Math.cos(angle) * 4), (int) (my + Math.sin(angle) * 4),
                    (int) (mx + Math.cos(angle) * 7.5), (int) (my + Math.sin(angle) * 7.5));
        }
    }

    private void previewGomoku(Graphics2D g, double x, double y, double w, double h, Color accent) {
        int cols = 8;
        int rows = 5;
        double cell = 16;
        double ox = x + (w - (cols - 1) * cell) / 2.0;
        double oy = y + (h - (rows - 1) * cell) / 2.0;
        double boardW = (cols - 1) * cell;
        double boardH = (rows - 1) * cell;
        Shape board = Theme.round(ox - 10, oy - 10, boardW + 20, boardH + 20, 8);
        g.setPaint(new GradientPaint(
                (float) (ox - 10), (float) (oy - 10), new Color(64, 50, 34),
                (float) (ox - 10), (float) (oy + boardH + 10), new Color(39, 30, 21)));
        g.fill(board);
        g.setColor(new Color(251, 191, 36, 55));
        g.setStroke(new BasicStroke(0.9f));
        for (int i = 0; i < cols; i++) {
            g.drawLine((int) (ox + i * cell), (int) oy,
                    (int) (ox + i * cell), (int) (oy + boardH));
        }
        for (int i = 0; i < rows; i++) {
            g.drawLine((int) ox, (int) (oy + i * cell),
                    (int) (ox + boardW), (int) (oy + i * cell));
        }
        int[][] stones = {
                {1, 2, 1}, {2, 2, 2}, {3, 2, 1}, {4, 2, 2}, {5, 2, 1}, {6, 2, 2},
                {2, 3, 1}, {3, 1, 2}, {4, 3, 1}
        };
        for (int[] stone : stones) {
            double cx = ox + stone[0] * cell;
            double cy = oy + stone[1] * cell;
            g.setColor(new Color(0, 0, 0, 70));
            g.fill(Theme.circle(cx + 1.5, cy + 2, 6.2));
            if (stone[2] == 1) {
                g.setPaint(new RadialGradientPaint(
                        new Point2D.Double(cx - 2, cy - 2),
                        9f,
                        new float[]{0f, 1f},
                        new Color[]{new Color(100, 116, 139), new Color(5, 9, 17)}));
            } else {
                g.setPaint(new RadialGradientPaint(
                        new Point2D.Double(cx - 2, cy - 2),
                        9f,
                        new float[]{0f, 1f},
                        new Color[]{Color.WHITE, new Color(170, 185, 202)}));
            }
            g.fill(Theme.circle(cx, cy, 6.2));
        }
    }

    private void previewMemory(Graphics2D g, double x, double y, double w, double h, Color accent) {
        double cardW = 58;
        double cardH = 36;
        double gap = 8;
        double ox = x + (w - cardW * 2 - gap) / 2.0;
        double oy = y + (h - cardH * 2 - gap) / 2.0;
        for (int i = 0; i < 4; i++) {
            int col = i % 2;
            int row = i / 2;
            double cx = ox + col * (cardW + gap);
            double cy = oy + row * (cardH + gap);
            Shape card = Theme.round(cx, cy, cardW, cardH, 7);
            if (i == 0 || i == 3) {
                g.setPaint(new GradientPaint(
                        (float) cx, (float) cy, new Color(35, 48, 64),
                        (float) cx, (float) (cy + cardH), new Color(20, 30, 44)));
                g.fill(card);
                g.setColor(Theme.alpha(accent, 65));
                g.setStroke(new BasicStroke(1f));
                g.draw(card);
                g.setColor(Theme.alpha(accent, 65));
                g.setFont(Theme.bold(13));
                Theme.drawCentered(g, "?", cx + cardW / 2, cy + cardH / 2 + 5);
            } else {
                Color symbol = i == 1 ? Theme.YELLOW : Theme.PINK;
                g.setColor(new Color(13, 19, 29));
                g.fill(card);
                g.setColor(Theme.alpha(symbol, 95));
                g.draw(card);
                if (i == 1) {
                    drawStar(g, cx + cardW / 2, cy + cardH / 2, 12, symbol);
                } else {
                    drawHeart(g, cx + cardW / 2, cy + cardH / 2, 11, symbol);
                }
            }
        }
    }

    private void drawStar(Graphics2D g, double cx, double cy, double radius, Color color) {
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
        g.setColor(color);
        g.fill(star);
    }

    private void drawHeart(Graphics2D g, double cx, double cy, double size, Color color) {
        Path2D.Double heart = new Path2D.Double();
        heart.moveTo(cx, cy + size * 0.65);
        heart.curveTo(cx - size * 1.05, cy - size * 0.05,
                cx - size * 0.8, cy - size * 0.85,
                cx, cy - size * 0.25);
        heart.curveTo(cx + size * 0.8, cy - size * 0.85,
                cx + size * 1.05, cy - size * 0.05,
                cx, cy + size * 0.65);
        g.setColor(color);
        g.fill(heart);
    }

    private void previewSokoban(Graphics2D g, double x, double y, double w, double h, Color accent) {
        int cols = 6;
        int rows = 4;
        double cell = 17;
        double ox = x + (w - cols * cell) / 2.0;
        double oy = y + (h - rows * cell) / 2.0;
        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < cols; col++) {
                double cx = ox + col * cell;
                double cy = oy + row * cell;
                boolean edge = row == 0 || col == 0 || row == rows - 1 || col == cols - 1;
                if (edge) {
                    g.setPaint(new GradientPaint(
                            (float) cx, (float) cy, new Color(80, 75, 88),
                            (float) cx, (float) (cy + cell), new Color(43, 42, 52)));
                    g.fill(Theme.round(cx + 1, cy + 1, cell - 2, cell - 2, 3));
                } else {
                    g.setColor(new Color(255, 255, 255, 8));
                    g.fillRect((int) cx, (int) cy, (int) cell, (int) cell);
                    g.setColor(new Color(255, 255, 255, 7));
                    g.drawRect((int) cx, (int) cy, (int) cell, (int) cell);
                }
            }
        }
        double tx = ox + 3 * cell + cell / 2.0;
        double ty = oy + 1.5 * cell + cell / 2.0;
        g.setColor(Theme.alpha(Theme.GREEN, 100));
        g.setStroke(new BasicStroke(1.2f));
        g.draw(Theme.circle(tx, ty, 4));
        g.setColor(Theme.alpha(Theme.GREEN, 80));
        g.fill(Theme.circle(tx, ty, 1.5));

        double bx = ox + 2 * cell + 2;
        double by = oy + cell + 2;
        g.setPaint(new GradientPaint(
                (float) bx, (float) by, new Color(253, 186, 116),
                (float) bx, (float) (by + cell - 4), new Color(194, 65, 12)));
        g.fill(Theme.round(bx, by, cell - 4, cell - 4, 3));
        g.setColor(new Color(80, 35, 12, 150));
        g.setStroke(new BasicStroke(1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawLine((int) (bx + 3), (int) (by + 3),
                (int) (bx + cell - 7), (int) (by + cell - 7));
        g.drawLine((int) (bx + cell - 7), (int) (by + 3),
                (int) (bx + 3), (int) (by + cell - 7));

        double px = ox + 2.5 * cell;
        double py = oy + 2.2 * cell;
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(px + cell / 2 - 2, py + cell / 2 - 2),
                (float) (cell * 0.5),
                new float[]{0f, 1f},
                new Color[]{new Color(165, 243, 252), new Color(8, 145, 178)}));
        g.fill(Theme.circle(px + cell / 2, py + cell / 2, cell * 0.32));
        g.setColor(new Color(8, 47, 73));
        g.fill(Theme.circle(px + cell * 0.62, py + cell * 0.45, 1.2));
        g.fill(Theme.circle(px + cell * 0.62, py + cell * 0.65, 1.2));
    }

    private void drawFooter(Graphics2D g) {
        g.setFont(Theme.regular(11));
        g.setColor(Theme.alpha(Theme.MUTED, 190));
        Theme.drawCentered(g,
                "最高分自动保存  ·  键盘 1-8 快速开始  ·  游戏中按 Esc 返回菜单",
                DESIGN_WIDTH / 2.0, 752);

        g.setFont(Theme.regular(10));
        g.setColor(Theme.alpha(Theme.DIM, 205));
        Theme.drawCentered(g,
                "JAVA SWING  ·  OFFLINE  ·  EIGHT MINI GAMES  ·  v2.0",
                DESIGN_WIDTH / 2.0, 776);
    }
}
