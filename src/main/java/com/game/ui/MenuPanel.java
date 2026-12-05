package com.game.ui;

import com.game.ScaledScreen;
import com.game.ai.AiSettings;
import com.game.ai.AiSettingsDialog;
import com.game.common.SoundFx;

import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Font;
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
import java.util.ArrayList;
import java.util.List;

/**
 * Category-based landing page for 19 games. The board-game category exposes the
 * AI settings dialog and the shared thought/token window.
 */
public final class MenuPanel extends ScaledScreen {

    public static final int DESIGN_WIDTH = 960;
    public static final int DESIGN_HEIGHT = 800;

    private static final int CARD_W = 216;
    private static final int CARD_H = 246;
    private static final int GAP = 16;
    private static final int CONTENT_TOP = 190;
    private static final int CONTENT_BOTTOM = 698;

    private static final String[] CATEGORY_NAMES = {"街机", "益智", "棋类", "记忆"};
    private static final Color[] CATEGORY_COLORS = {
            Theme.CYAN, Theme.PURPLE, Theme.PINK, Theme.YELLOW
    };
    private static final int[][] CATEGORY_GAMES = {
            {0, 1, 2, 8, 9, 10, 11},
            {3, 4, 7, 12, 13, 14},
            {5, 16, 17, 18},
            {6, 15}
    };

    private static final String[] TITLES = {
            "贪吃蛇", "弹球", "俄罗斯方块", "2048",
            "扫雷", "五子棋", "记忆翻牌", "推箱子",
            "太空射击", "像素小鸟", "乒乓对决", "打地鼠",
            "点灯游戏", "数字华容道", "迷宫探险", "西蒙记忆",
            "中国象棋", "国际象棋", "围棋"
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
            "记住闪烁，复现顺序",
            "楚河汉界，将死对方",
            "王车易位，将死对手",
            "落子围地，提子争胜"
    };
    private static final String[] FEATURES = {
            "经典 · 金果 · 穿墙",
            "打砖块 · 激光 · 连击",
            "7-BAG · 暂存 · 连击",
            "滑动 · 撤销 · 2048",
            "三难度 · 插旗 · 计时",
            "三档 AI · 提示 · 悔棋",
            "三尺寸 · 连击 · 配对",
            "8 关 · 撤销 · 三星",
            "自动开火 · 强化道具",
            "一键拍翼 · 管道奖牌",
            "AI / 双人 · 先到 7 分",
            "60 秒 · 金鼠 · 连击",
            "3 尺寸 · 提示 · 撤销",
            "3 尺寸 · 可解 · 计步",
            "随机迷宫 · 金币 · 提示",
            "四色序列 · 逐渐加速",
            "完整规则 · 红方先行",
            "完整规则 · 白方先行",
            "9×9 · 贴目 6.5"
    };
    private static final Color[] ACCENTS = {
            Theme.GREEN, Theme.ORANGE, Theme.PURPLE, Theme.YELLOW,
            Theme.CYAN, Theme.PINK, new Color(45, 212, 191), Theme.RED,
            new Color(56, 189, 248), new Color(251, 191, 36),
            new Color(232, 121, 249), new Color(163, 230, 53),
            new Color(253, 224, 71), new Color(96, 165, 250),
            new Color(52, 211, 153), new Color(192, 132, 252),
            new Color(248, 113, 113), new Color(96, 165, 250),
            new Color(74, 222, 128)
    };

    private static final class Slot {
        final int gameIndex;
        final int number;
        final Rectangle2D.Double rect;

        Slot(int gameIndex, int number, Rectangle2D.Double rect) {
            this.gameIndex = gameIndex;
            this.number = number;
            this.rect = rect;
        }
    }

    private final Runnable[] actions;
    private final Timer animation;
    private final List<Slot> slots = new ArrayList<>();
    private int category = 2;
    private int hoverCategory = -1;
    private int hoverCard = -1;
    private int pressedCard = -1;
    private boolean hoverSettings;

    public MenuPanel(Runnable... actions) {
        super(DESIGN_WIDTH, DESIGN_HEIGHT);
        if (actions.length < TITLES.length) {
            throw new IllegalArgumentException("MenuPanel needs " + TITLES.length + " actions");
        }
        this.actions = actions;
        this.animation = new Timer(33, event -> repaint());
        this.animation.setCoalesce(true);
        rebuildSlots();
        installMouse();
        for (int i = 0; i < 8; i++) {
            final int slot = i;
            bind(KeyEvent.VK_1 + i, "menu-slot-" + i, () -> launchSlot(slot));
        }
        bind(KeyEvent.VK_LEFT, "prev-category", () -> setCategory(category - 1));
        bind(KeyEvent.VK_RIGHT, "next-category", () -> setCategory(category + 1));
        bind(KeyEvent.VK_A, "ai-settings", this::openAiSettings);
    }

    @Override
    public void activate() {
        animation.start();
        hoverCategory = -1;
        hoverCard = -1;
        pressedCard = -1;
        hoverSettings = false;
        setCursor(Cursor.getDefaultCursor());
        SwingUtilities.invokeLater(this::requestFocusInWindow);
        rebuildSlots();
        repaint();
    }

    @Override
    public void deactivate() {
        animation.stop();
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
                hoverCard = -1;
                hoverCategory = -1;
                hoverSettings = false;
                setCursor(Cursor.getDefaultCursor());
                repaint();
            }

            @Override
            public void mousePressed(MouseEvent event) {
                requestFocusInWindow();
                Point2D point = toDesign(event.getPoint());
                if (settingsRect().contains(point)) {
                    openAiSettings();
                    return;
                }
                int tab = categoryAt(point);
                if (tab >= 0) {
                    setCategory(tab);
                    return;
                }
                pressedCard = cardAt(point);
                hoverCard = pressedCard;
                repaint();
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                Point2D point = toDesign(event.getPoint());
                int released = cardAt(point);
                int clicked = pressedCard;
                pressedCard = -1;
                if (clicked >= 0 && clicked == released) {
                    launchSlot(clicked);
                }
                updateHover(event);
                repaint();
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private void updateHover(MouseEvent event) {
        Point2D point = toDesign(event.getPoint());
        boolean settings = settingsRect().contains(point);
        int tab = settings ? -1 : categoryAt(point);
        int card = settings || tab >= 0 ? -1 : cardAt(point);
        if (settings != hoverSettings || tab != hoverCategory || card != hoverCard) {
            hoverSettings = settings;
            hoverCategory = tab;
            hoverCard = card;
            setCursor(settings || tab >= 0 || card >= 0
                    ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                    : Cursor.getDefaultCursor());
            repaint();
        }
    }

    private Rectangle2D.Double settingsRect() {
        return new Rectangle2D.Double(814, 22, 116, 36);
    }

    private int categoryAt(Point2D point) {
        if (point.getY() < 128 || point.getY() > 160) {
            return -1;
        }
        double total = CATEGORY_NAMES.length * 104.0 + (CATEGORY_NAMES.length - 1) * 10;
        double start = (DESIGN_WIDTH - total) / 2;
        for (int i = 0; i < CATEGORY_NAMES.length; i++) {
            double x = start + i * 114;
            if (point.getX() >= x && point.getX() <= x + 104) {
                return i;
            }
        }
        return -1;
    }

    private int cardAt(Point2D point) {
        for (int i = 0; i < slots.size(); i++) {
            if (slots.get(i).rect.contains(point)) {
                return i;
            }
        }
        return -1;
    }

    private void setCategory(int newCategory) {
        int count = CATEGORY_NAMES.length;
        category = ((newCategory % count) + count) % count;
        hoverCard = -1;
        pressedCard = -1;
        rebuildSlots();
        SoundFx.play("click");
        repaint();
    }

    private void rebuildSlots() {
        slots.clear();
        int[] games = CATEGORY_GAMES[category];
        int count = games.length;
        int rows = (count + 3) / 4;
        double rowGap = GAP;
        double firstY = rows == 1
                ? CONTENT_TOP + (CONTENT_BOTTOM - CONTENT_TOP - CARD_H) / 2.0
                : CONTENT_TOP;
        for (int row = 0; row < rows; row++) {
            int inRow = Math.min(4, count - row * 4);
            double total = inRow * CARD_W + (inRow - 1) * GAP;
            double startX = (DESIGN_WIDTH - total) / 2.0;
            double y = firstY + row * (CARD_H + rowGap);
            for (int i = 0; i < inRow; i++) {
                int game = games[row * 4 + i];
                slots.add(new Slot(game, row * 4 + i + 1,
                        new Rectangle2D.Double(startX + i * (CARD_W + GAP), y, CARD_W, CARD_H)));
            }
        }
    }

    private void launchSlot(int slotIndex) {
        if (!isShowing() || slotIndex < 0 || slotIndex >= slots.size()) {
            return;
        }
        actions[slots.get(slotIndex).gameIndex].run();
    }

    private void openAiSettings() {
        AiSettingsDialog.show(this);
        repaint();
    }

    @Override
    protected void paintScreen(Graphics2D g, int width, int height, long now) {
        Theme.background(g, width, height);
        drawAmbient(g, now);
        drawHeader(g);
        drawCategoryTabs(g);
        for (int i = 0; i < slots.size(); i++) {
            drawCard(g, now, i, slots.get(i));
        }
        drawFooter(g);
    }

    private void drawAmbient(Graphics2D g, long now) {
        double s = now / 1_000_000_000.0;
        glow(g, 130 + Math.sin(s * 0.2) * 20, 160 + Math.cos(s * 0.17) * 15,
                210, Theme.GREEN, 18);
        glow(g, 830 + Math.cos(s * 0.16) * 20, 200 + Math.sin(s * 0.22) * 15,
                220, Theme.CYAN, 16);
        glow(g, 180 + Math.sin(s * 0.13) * 30, 690 + Math.cos(s * 0.19) * 12,
                230, Theme.PURPLE, 12);
        glow(g, 780 + Math.sin(s * 0.18) * 25, 660 + Math.sin(s * 0.14) * 20,
                240, Theme.ORANGE, 11);
        g.setColor(Theme.alpha(Theme.CYAN, 10));
        g.setStroke(new BasicStroke(1f));
        g.draw(new Ellipse2D.Double(80, 110, 800, 620));
        for (int i = 0; i < 18; i++) {
            double phase = i * 1.37 + s * (0.08 + (i % 4) * 0.02);
            double x = 40 + ((i * 149) % 880) + Math.sin(phase) * 14;
            double y = 50 + ((i * 89) % 700) + Math.cos(phase * 0.8) * 12;
            int alpha = 18 + (i % 3) * 10;
            g.setColor(i % 2 == 0 ? Theme.alpha(Theme.GREEN, alpha)
                    : Theme.alpha(Theme.CYAN, alpha));
            g.fill(Theme.circle(x, y, 1.3 + (i % 3) * 0.4));
        }
    }

    private void glow(Graphics2D g, double x, double y, double radius, Color color, int alpha) {
        Paint paint = new RadialGradientPaint(new Point2D.Double(x, y), (float) radius,
                new float[]{0f, 1f},
                new Color[]{Theme.alpha(color, alpha), Theme.alpha(color, 0)});
        g.setPaint(paint);
        g.fill(new Ellipse2D.Double(x - radius, y - radius, radius * 2, radius * 2));
    }

    private void drawHeader(Graphics2D g) {
        String tag = "JAVA  ·  SWING  ·  19 款小游戏合集";
        g.setFont(Theme.regular(11));
        FontMetrics tagMetrics = g.getFontMetrics();
        double tagWidth = tagMetrics.stringWidth(tag) + 34;
        double tagX = (DESIGN_WIDTH - tagWidth) / 2.0;
        Shape tagShape = Theme.round(tagX, 18, tagWidth, 25, 12.5);
        g.setColor(Theme.alpha(Theme.PANEL, 170));
        g.fill(tagShape);
        g.setColor(Theme.alpha(Theme.TEXT, 28));
        g.draw(tagShape);
        g.setColor(Theme.alpha(Theme.MUTED, 225));
        Theme.drawCentered(g, tag, DESIGN_WIDTH / 2.0, 35.5);

        String title = "休闲小游戏";
        g.setFont(Theme.bold(40));
        FontMetrics metrics = g.getFontMetrics();
        double tw = metrics.stringWidth(title);
        double tx = (DESIGN_WIDTH - tw) / 2.0;
        g.setColor(Theme.alpha(Color.BLACK, 125));
        g.drawString(title, (float) tx + 2, 92 + 3);
        g.setPaint(new GradientPaint((float) tx, 58, Theme.GREEN,
                (float) (tx + tw), 94, Theme.CYAN));
        g.drawString(title, (float) tx, 92);

        g.setFont(Theme.regular(13));
        g.setColor(Theme.alpha(Theme.MUTED, 235));
        Theme.drawCentered(g, "街机 · 益智 · 棋类 · 记忆  |  十九款游戏随时开玩",
                DESIGN_WIDTH / 2.0, 116);

        Shape settings = settingsRect();
        g.setColor(Theme.alpha(hoverSettings ? Theme.CYAN : Theme.PANEL,
                hoverSettings ? 45 : 175));
        g.fill(settings);
        g.setColor(Theme.alpha(Theme.CYAN, hoverSettings ? 150 : 55));
        g.setStroke(new BasicStroke(1f));
        g.draw(settings);
        g.setFont(Theme.bold(11));
        g.setColor(Theme.CYAN);
        Theme.drawCentered(g, "AI 设置", 872, 44);
        g.setFont(Theme.regular(8));
        g.setColor(Theme.alpha(Theme.MUTED, 190));
        Theme.drawRight(g, AiSettings.statusLabel(), 928, 74);
    }

    private void drawCategoryTabs(Graphics2D g) {
        double total = CATEGORY_NAMES.length * 104.0 + (CATEGORY_NAMES.length - 1) * 10;
        double start = (DESIGN_WIDTH - total) / 2;
        for (int i = 0; i < CATEGORY_NAMES.length; i++) {
            Color color = CATEGORY_COLORS[i];
            boolean active = i == category;
            boolean hover = i == hoverCategory;
            double x = start + i * 114;
            Shape tab = Theme.round(x, 128, 104, 32, 11);
            g.setColor(Theme.alpha(active ? color : Theme.PANEL,
                    active ? 45 : hover ? 210 : 160));
            g.fill(tab);
            g.setColor(Theme.alpha(color, active ? 160 : hover ? 105 : 35));
            g.setStroke(new BasicStroke(active ? 1.5f : 1f));
            g.draw(tab);
            g.setFont(active ? Theme.bold(12) : Theme.regular(11));
            g.setColor(active ? color : hover ? Theme.TEXT
                    : Theme.alpha(Theme.MUTED, 225));
            int count = CATEGORY_GAMES[i].length;
            Theme.drawCentered(g, CATEGORY_NAMES[i] + " " + count, x + 52, 149);
            if (active) {
                g.setColor(color);
                g.fill(Theme.round(x + 30, 162, 44, 2, 1));
            }
        }
    }

    private void drawCard(Graphics2D g, long now, int slotIndex, Slot slot) {
        int game = slot.gameIndex;
        Color accent = ACCENTS[game];
        boolean hover = hoverCard == slotIndex;
        boolean down = pressedCard == slotIndex;
        Rectangle2D.Double base = slot.rect;
        double lift = hover ? -4 : 0;
        if (down) lift = 2;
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
            g.fill(new Ellipse2D.Double(x - w * 0.25, y - h * 0.4, w * 1.5, h * 1.8));
        }
        g.setColor(new Color(0, 0, 0, 88));
        g.fill(Theme.round(x, y + 8, w, h, 20));
        Shape card = Theme.round(x, y, w, h, 20);
        g.setPaint(new GradientPaint((float) x, (float) y,
                Theme.mix(Theme.PANEL, accent, 0.025),
                (float) x, (float) (y + h), Theme.PANEL_ALT));
        g.fill(card);
        g.setColor(Theme.alpha(accent, hover ? 165 : 48));
        g.setStroke(new BasicStroke(hover ? 1.6f : 1.1f));
        g.draw(card);
        g.setColor(new Color(255, 255, 255, hover ? 20 : 10));
        g.draw(Theme.round(x + 1, y + 1, w - 2, h - 2, 19));

        double iconX = x + 14;
        double iconY = y + 14;
        double iconSize = 72;
        drawIconBase(g, iconX, iconY, iconSize, accent, hover);
        drawIcon(g, game, iconX, iconY, iconSize, accent, now);

        g.setFont(Theme.bold(17));
        g.setColor(Theme.TEXT);
        g.drawString(TITLES[game], (float) (x + 100), (float) (y + 42));

        g.setFont(Theme.regular(9.5f));
        g.setColor(Theme.alpha(Theme.MUTED, 230));
        g.drawString(DESCRIPTIONS[game], (float) (x + 100), (float) (y + 64));

        if (game >= 16) {
            g.setFont(Theme.bold(8));
            g.setColor(Theme.alpha(accent, 220));
            Theme.drawRight(g, "NEW", x + w - 12, y + 16);
        }

        Theme.hLine(g, x + 14, x + w - 14, y + 84, Theme.alpha(Theme.TEXT, 20), 1f);
        g.setFont(Theme.regular(10));
        g.setColor(Theme.alpha(accent, 205));
        g.drawString(FEATURES[game], (float) (x + 14), (float) (y + 110));
        g.setFont(Theme.regular(9));
        g.setColor(Theme.alpha(Theme.DIM, 230));
        g.drawString("键盘 " + slot.number + " 快速开始  ·  点击进入",
                (float) (x + 14), (float) (y + 130));

        Shape button = Theme.round(x + 14, y + 180, w - 28, 42, 12);
        g.setColor(Theme.alpha(accent, hover ? 55 : 25));
        g.fill(button);
        g.setColor(Theme.alpha(accent, hover ? 150 : 70));
        g.setStroke(new BasicStroke(1.1f));
        g.draw(button);
        Shape keycap = Theme.round(x + 22, y + 188, 24, 26, 7);
        g.setColor(Theme.alpha(accent, hover ? 50 : 28));
        g.fill(keycap);
        g.setColor(Theme.alpha(accent, hover ? 170 : 95));
        g.draw(keycap);
        g.setFont(Theme.bold(11));
        g.setColor(accent);
        Theme.drawCentered(g, String.valueOf(slot.number), x + 34, y + 206);
        g.setFont(Theme.bold(13));
        g.setColor(accent);
        Theme.drawCentered(g, "开始游戏", x + w / 2.0 + 4, y + 207);
        g.drawString("→", (float) (x + w - 34 + (hover ? 2 : 0)), (float) (y + 207));
    }

    private void drawIconBase(Graphics2D g, double x, double y, double size,
                              Color accent, boolean hover) {
        Shape tile = Theme.round(x, y, size, size, 15);
        g.setPaint(new GradientPaint((float) x, (float) y, new Color(12, 18, 28),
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
                case 15 -> { // simon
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
                case 16 -> { // xiangqi
                    p.setColor(new Color(255, 255, 255, 14));
                    p.fill(Theme.round(x + 12, y + 10, 48, 52, 5));
                    p.setColor(new Color(251, 191, 36, 80));
                    p.setStroke(new BasicStroke(1f));
                    for (int i = 0; i < 5; i++) {
                        p.drawLine((int) x + 14, (int) y + 16 + i * 10,
                                (int) x + 58, (int) y + 16 + i * 10);
                        p.drawLine((int) x + 14 + i * 11, (int) y + 16,
                                (int) x + 14 + i * 11, (int) y + 56);
                    }
                    p.setColor(new Color(238, 222, 184));
                    p.fill(Theme.circle(x + 27, y + 30, 10));
                    p.fill(Theme.circle(x + 47, y + 44, 10));
                    p.setFont(Theme.bold(10));
                    p.setColor(new Color(160, 24, 24));
                    Theme.drawCentered(p, "帅", x + 27, y + 34);
                    p.setColor(new Color(24, 24, 24));
                    Theme.drawCentered(p, "将", x + 47, y + 48);
                }
                case 17 -> { // chess
                    for (int row = 0; row < 4; row++) {
                        for (int col = 0; col < 4; col++) {
                            p.setColor((row + col) % 2 == 0
                                    ? new Color(207, 193, 166) : new Color(73, 94, 89));
                            p.fillRect((int) x + 12 + col * 12, (int) y + 12 + row * 12, 12, 12);
                        }
                    }
                    p.setFont(new Font("Segoe UI Symbol", Font.PLAIN, 22));
                    p.setColor(new Color(250, 247, 238));
                    Theme.drawCentered(p, "♔", x + 28, y + 40);
                    p.setColor(new Color(22, 28, 37));
                    Theme.drawCentered(p, "♞", x + 47, y + 50);
                }
                default -> { // go
                    p.setColor(new Color(251, 191, 36, 80));
                    p.setStroke(new BasicStroke(1f));
                    for (int i = 0; i < 5; i++) {
                        p.drawLine((int) x + 14, (int) y + 14 + i * 11,
                                (int) x + 58, (int) y + 14 + i * 11);
                        p.drawLine((int) x + 14 + i * 11, (int) y + 14,
                                (int) x + 14 + i * 11, (int) y + 58);
                    }
                    p.setColor(new Color(20, 24, 30));
                    p.fill(Theme.circle(x + 25, y + 36, 8));
                    p.fill(Theme.circle(x + 47, y + 25, 8));
                    p.setColor(new Color(240, 244, 248));
                    p.fill(Theme.circle(x + 36, y + 47, 8));
                    p.setColor(new Color(90, 100, 115));
                    p.setStroke(new BasicStroke(1f));
                    p.draw(Theme.circle(x + 25, y + 36, 8));
                    p.draw(Theme.circle(x + 47, y + 25, 8));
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
                "← → 切换分类  ·  键盘 1-8 进入游戏  ·  棋类游戏支持 DeepSeek / 内置 AI  ·  最高分自动保存",
                DESIGN_WIDTH / 2.0, 752);
        g.setFont(Theme.regular(10));
        g.setColor(Theme.alpha(Theme.DIM, 205));
        Theme.drawCentered(g,
                "JAVA SWING  ·  OFFLINE  ·  19 GAMES  ·  v3.2",
                DESIGN_WIDTH / 2.0, 776);
    }
}
