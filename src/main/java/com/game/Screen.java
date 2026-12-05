package com.game;

import com.game.ui.Theme;

import javax.swing.JPanel;

/**
 * Base class for every full-window view. A screen owns its timers and must stop
 * them in {@link #deactivate()} so hidden card views do not keep animating.
 */
public abstract class Screen extends JPanel {

    protected Screen() {
        setOpaque(true);
        setBackground(Theme.BG_TOP);
        setFocusable(true);
    }

    /** Called when the view becomes visible. */
    public abstract void activate();

    /** Called when the view is about to be hidden. */
    public abstract void deactivate();
}
