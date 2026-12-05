package com.game.ai;

import javax.swing.SwingUtilities;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** Runs a potentially slow AI computation off the Swing event thread. */
public final class AiTask {

    private AiTask() {
    }

    public static <T> void run(Callable<T> task, Consumer<T> onSuccess,
                               Consumer<Throwable> onFailure) {
        Thread thread = new Thread(() -> {
            try {
                T value = task.call();
                SwingUtilities.invokeLater(() -> onSuccess.accept(value));
            } catch (Throwable error) {
                SwingUtilities.invokeLater(() -> onFailure.accept(error));
            }
        }, "casual-games-ai");
        thread.setDaemon(true);
        thread.start();
    }
}
