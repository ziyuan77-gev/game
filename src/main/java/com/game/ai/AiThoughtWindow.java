package com.game.ai;

import com.game.ui.Theme;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

/**
 * Simple non-modal window that shows the model's reasoning_content, the final
 * answer, the request board and token accounting for the latest DeepSeek call.
 */
public final class AiThoughtWindow {

    private static JFrame frame;
    private static JLabel metaLabel;
    private static JLabel tokenLabel;
    private static JTextArea reasoningArea;
    private static JTextArea requestArea;
    private static JTextArea outputArea;
    private static long sessionPrompt;
    private static long sessionCompletion;
    private static long sessionTotal;

    private AiThoughtWindow() {
    }

    public static void showWindow(Component parent) {
        ensureWindow(parent);
        if (!frame.isVisible()) {
            frame.setLocationRelativeTo(parent);
            frame.setVisible(true);
        } else {
            frame.toFront();
        }
    }

    public static void begin(String game, String side, String boardText,
                             int legalMoveCount, String model, String thinking) {
        ensureWindow(null);
        metaLabel.setText(game + "  ·  " + side + "  ·  " + model
                + "  ·  思考强度：" + thinking);
        reasoningArea.setText("等待 DeepSeek 返回…\n\n"
                + "提示：deepseek-reasoner 会返回 reasoning_content；"
                + "deepseek-chat 通常只返回最终内容。");
        requestArea.setText("棋盘：\n" + boardText
                + "\n合法着法数量：" + legalMoveCount + "\n"
                + "\n收到响应后，最终选择的着法会显示在“最终输出”页。");
        outputArea.setText("思考中…");
        updateTokenLabel(-1, -1, -1);
        if (!frame.isVisible()) {
            frame.setVisible(true);
        }
        frame.toFront();
    }

    public static void finish(DeepSeekClient.Result result) {
        ensureWindow(null);
        sessionPrompt += result.promptTokens;
        sessionCompletion += result.completionTokens;
        sessionTotal += result.totalTokens;
        String reasoning = result.reasoning;
        if (reasoning == null || reasoning.isBlank()) {
            reasoning = "（该模型本次没有返回 reasoning_content，"
                    + "以下为最终回复内容）\n\n" + result.content;
        }
        reasoningArea.setText(reasoning);
        reasoningArea.setCaretPosition(0);
        outputArea.setText("最终着法：" + result.move
                + "\n\n模型回复：\n" + result.content);
        outputArea.setCaretPosition(0);
        updateTokenLabel(result.promptTokens, result.completionTokens, result.totalTokens);
        metaLabel.setText(result.game + "  ·  " + result.model
                + "  ·  用时 " + result.elapsedMillis + " ms  ·  Token 已计量");
    }

    public static void fail(String game, Throwable error) {
        ensureWindow(null);
        String message = error == null ? "未知错误"
                : (error.getMessage() == null ? error.getClass().getSimpleName()
                : error.getMessage());
        metaLabel.setText(game + "  ·  DeepSeek 请求失败");
        reasoningArea.setText("请求失败：\n" + message
                + "\n\n游戏会自动切换到内置 AI 继续。");
        outputArea.setText("无最终输出");
        updateTokenLabel(-1, -1, -1);
    }

    public static long sessionTotalTokens() {
        return sessionTotal;
    }

    private static void updateTokenLabel(int prompt, int completion, int total) {
        String current = prompt < 0
                ? "本次：等待计量"
                : "本次  prompt " + prompt + " · completion " + completion
                + " · total " + total;
        tokenLabel.setText(current + "     会话累计 tokens：" + sessionTotal);
    }

    private static void ensureWindow(Component parent) {
        if (frame != null && frame.isDisplayable()) {
            return;
        }
        frame = new JFrame("AI 思考过程 · Token 计量");
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        frame.setMinimumSize(new Dimension(720, 580));
        frame.setSize(780, 640);
        frame.setAutoRequestFocus(false);
        frame.getContentPane().setBackground(new Color(12, 17, 26));

        JPanel root = new JPanel(new BorderLayout(0, 10));
        root.setBackground(new Color(12, 17, 26));
        root.setBorder(BorderFactory.createEmptyBorder(14, 16, 12, 16));

        JPanel header = new JPanel();
        header.setOpaque(false);
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        JLabel title = new JLabel("DeepSeek 思考过程");
        title.setFont(Theme.bold(20));
        title.setForeground(Theme.TEXT);
        metaLabel = new JLabel("尚未进行 DeepSeek 请求");
        metaLabel.setFont(Theme.regular(11));
        metaLabel.setForeground(Theme.MUTED);
        tokenLabel = new JLabel("本次：等待计量     会话累计 tokens：0");
        tokenLabel.setFont(Theme.regular(11));
        tokenLabel.setForeground(Theme.YELLOW);
        header.add(title);
        header.add(Box.createVerticalStrut(4));
        header.add(metaLabel);
        header.add(Box.createVerticalStrut(3));
        header.add(tokenLabel);
        root.add(header, BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();
        reasoningArea = createArea();
        requestArea = createArea();
        outputArea = createArea();
        reasoningArea.setText("尚未进行 DeepSeek 请求。\n\n"
                + "在棋类游戏中使用 DeepSeek 引擎时，此窗口会自动打开。");
        requestArea.setText("请求棋盘和合法着法数量会显示在这里。");
        outputArea.setText("最终着法会显示在这里。");
        tabs.addTab("思考过程", new JScrollPane(reasoningArea));
        tabs.addTab("棋盘 / 请求", new JScrollPane(requestArea));
        tabs.addTab("最终输出", new JScrollPane(outputArea));
        root.add(tabs, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        JLabel note = new JLabel("Token 数来自 API 的 usage 字段；缺失时按文本长度估算。");
        note.setFont(Theme.regular(10));
        note.setForeground(Theme.DIM);
        footer.add(note, BorderLayout.WEST);
        root.add(footer, BorderLayout.SOUTH);

        frame.setContentPane(root);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent event) {
                frame = null;
            }
        });
        frame.setLocationRelativeTo(parent);
    }

    private static JTextArea createArea() {
        JTextArea area = new JTextArea();
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setBackground(new Color(8, 13, 21));
        area.setForeground(new Color(226, 232, 240));
        area.setCaretColor(Theme.TEXT);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        area.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        return area;
    }

    /** Utility for callers that need to refresh from a non-EDT thread. */
    public static void refreshLater() {
        SwingUtilities.invokeLater(() -> {
            if (frame != null) {
                frame.repaint();
            }
        });
    }
}
