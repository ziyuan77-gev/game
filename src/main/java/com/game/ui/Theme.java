package com.game.ui;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.Paint;
import java.awt.RenderingHints;
import java.awt.BasicStroke;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Point2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Shared palette, fonts and small painting helpers for both games.
 */
public final class Theme {

    public static final Color BG_TOP = new Color(13, 17, 27);
    public static final Color BG_BOTTOM = new Color(7, 9, 15);
    public static final Color PANEL = new Color(22, 27, 40);
    public static final Color PANEL_ALT = new Color(16, 21, 32);
    public static final Color FIELD = new Color(9, 13, 22);
    public static final Color TEXT = new Color(236, 241, 248);
    public static final Color MUTED = new Color(148, 160, 181);
    public static final Color DIM = new Color(90, 100, 118);
    public static final Color GREEN = new Color(74, 222, 128);
    public static final Color CYAN = new Color(56, 189, 248);
    public static final Color ORANGE = new Color(251, 146, 60);
    public static final Color RED = new Color(248, 113, 113);
    public static final Color PURPLE = new Color(167, 139, 250);
    public static final Color YELLOW = new Color(250, 204, 21);
    public static final Color PINK = new Color(244, 114, 182);

    private static final String FAMILY = findFamily();

    private Theme() {
    }

    private static String findFamily() {
        try {
            Set<String> names = new HashSet<>(Arrays.asList(
                    GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
            String[] preferred = {
                    "Microsoft YaHei UI", "Microsoft YaHei", "PingFang SC",
                    "Hiragino Sans GB", "Noto Sans CJK SC", "Source Han Sans SC",
                    "WenQuanYi Micro Hei", "SimHei"
            };
            for (String name : preferred) {
                if (names.contains(name)) {
                    return name;
                }
            }
        } catch (Throwable ignored) {
            // Fall through to the logical font.
        }
        return Font.SANS_SERIF;
    }

    public static Font regular(float size) {
        return new Font(FAMILY, Font.PLAIN, 12).deriveFont(size);
    }

    public static Font bold(float size) {
        return new Font(FAMILY, Font.BOLD, 12).deriveFont(size);
    }

    public static void quality(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    public static Color alpha(Color color, int alpha) {
        return new Color(color.getRed(), color.getGreen(), color.getBlue(), clamp(alpha, 0, 255));
    }

    public static Color mix(Color a, Color b, double t) {
        double f = clamp(t, 0.0, 1.0);
        int r = (int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * f);
        int gr = (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * f);
        int bl = (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * f);
        return new Color(clamp(r, 0, 255), clamp(gr, 0, 255), clamp(bl, 0, 255));
    }

    public static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    public static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    public static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    public static RoundRectangle2D.Double round(double x, double y, double w, double h, double radius) {
        return new RoundRectangle2D.Double(x, y, w, h, radius * 2, radius * 2);
    }

    public static Ellipse2D.Double circle(double centerX, double centerY, double radius) {
        return new Ellipse2D.Double(centerX - radius, centerY - radius, radius * 2, radius * 2);
    }

    /**
     * Draws the shared atmospheric background: vertical gradient, two coloured
     * glows and a very subtle dot grid.
     */
    public static void background(Graphics2D g, int w, int h) {
        g.setPaint(new java.awt.GradientPaint(0, 0, BG_TOP, w, h, BG_BOTTOM));
        g.fillRect(0, 0, w, h);

        Paint glow = new java.awt.RadialGradientPaint(
                new Point2D.Float(w * 0.13f, h * 0.05f),
                w * 0.68f,
                new float[]{0f, 1f},
                new Color[]{alpha(CYAN, 24), alpha(CYAN, 0)});
        g.setPaint(glow);
        g.fillRect(0, 0, w, h);

        glow = new java.awt.RadialGradientPaint(
                new Point2D.Float(w * 0.92f, h * 0.92f),
                w * 0.62f,
                new float[]{0f, 1f},
                new Color[]{alpha(GREEN, 19), alpha(GREEN, 0)});
        g.setPaint(glow);
        g.fillRect(0, 0, w, h);

        g.setColor(new Color(255, 255, 255, 6));
        for (int y = 42; y < h; y += 42) {
            for (int x = 42; x < w; x += 42) {
                g.fillOval(x, y, 2, 2);
            }
        }
    }

    public static void drawCentered(Graphics2D g, String text, double centerX, double baselineY) {
        int width = g.getFontMetrics().stringWidth(text);
        g.drawString(text, (float) (centerX - width / 2.0), (float) baselineY);
    }

    public static void drawRight(Graphics2D g, String text, double rightX, double baselineY) {
        int width = g.getFontMetrics().stringWidth(text);
        g.drawString(text, (float) (rightX - width), (float) baselineY);
    }

    public static void hLine(Graphics2D g, double x1, double x2, double y, Color color, float width) {
        g.setColor(color);
        g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawLine((int) Math.round(x1), (int) Math.round(y), (int) Math.round(x2), (int) Math.round(y));
    }

    /** Simple application icon drawn programmatically, so the jar stays asset-free. */
    public static Image appIcon() {
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        quality(g);
        g.setPaint(new java.awt.GradientPaint(0, 0, new Color(25, 34, 50), 64, 64, new Color(8, 11, 18)));
        g.fillRoundRect(0, 0, 64, 64, 18, 18);
        g.setColor(alpha(GREEN, 235));
        g.setStroke(new BasicStroke(7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawPolyline(new int[]{13, 22, 30, 38}, new int[]{45, 31, 31, 20}, 4);
        g.setColor(CYAN);
        g.fillOval(40, 36, 15, 15);
        g.dispose();
        return image;
    }
}
