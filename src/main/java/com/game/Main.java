package com.game;

import com.game.ui.Theme;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Entry point of the packaged jar.
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
                // The custom-painted views do not depend on the look and feel.
            }
            AppFrame frame = new AppFrame();
            frame.setIconImage(Theme.appIcon());
            frame.setVisible(true);
        });
    }
}
