package com.game;

import com.game.ui.Theme;

import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;

/**
 * Screen that paints in fixed design coordinates and is uniformly scaled into
 * whatever space the window provides. This keeps both games crisp at any window
 * size and adds letterbox bars instead of stretching.
 */
public abstract class ScaledScreen extends Screen {

    private final double designWidth;
    private final double designHeight;
    private double scale = 1.0;
    private double offsetX;
    private double offsetY;

    protected ScaledScreen(int designWidth, int designHeight) {
        this.designWidth = designWidth;
        this.designHeight = designHeight;
    }

    @Override
    protected final void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            Theme.quality(g);
            int width = getWidth();
            int height = getHeight();
            if (width <= 0 || height <= 0) {
                return;
            }
            scale = Math.min(width / designWidth, height / designHeight);
            offsetX = (width - designWidth * scale) / 2.0;
            offsetY = (height - designHeight * scale) / 2.0;
            g.translate(offsetX, offsetY);
            g.scale(scale, scale);
            g.clip(new Rectangle2D.Double(0, 0, designWidth, designHeight));
            paintScreen(g, (int) designWidth, (int) designHeight, System.nanoTime());
        } finally {
            g.dispose();
        }
    }

    protected abstract void paintScreen(Graphics2D g, int width, int height, long now);

    /** Converts a component-space mouse point into design-space coordinates. */
    protected Point2D toDesign(Point point) {
        if (scale <= 0) {
            return new Point2D.Double(point.x, point.y);
        }
        return new Point2D.Double(
                (point.x - offsetX) / scale,
                (point.y - offsetY) / scale);
    }
}
