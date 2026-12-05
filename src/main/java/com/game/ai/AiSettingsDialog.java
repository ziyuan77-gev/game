package com.game.ai;

import com.game.ui.Theme;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.KeyEvent;

/**
 * Local AI configuration dialog shared by every board game.
 */
public final class AiSettingsDialog {

    private static final String[] MODEL_VALUES = {"deepseek-chat", "deepseek-reasoner"};
    private static final String[] MODEL_LABELS = {
            "deepseek-chat  (V3 通用)", "deepseek-reasoner  (R1 推理)"
    };
    private static final String[] THINKING_VALUES = {"fast", "balanced", "deep"};
    private static final String[] THINKING_LABELS = {
            "快速 · 低延迟", "均衡 · 推荐", "深度 · 更慢更强"
    };

    private AiSettingsDialog() {
    }

    public static void show(Component parent) {
        Window owner = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        JDialog dialog = new JDialog(owner, "AI 设置", JDialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);

        Color bg = new Color(15, 20, 30);
        Color panelBg = new Color(22, 29, 42);
        Color fieldBg = new Color(13, 19, 29);
        JPanel root = new JPanel(new BorderLayout(0, 14));
        root.setBackground(bg);
        root.setBorder(BorderFactory.createEmptyBorder(20, 24, 18, 24));

        JLabel title = new JLabel("AI 对弈设置");
        title.setFont(Theme.bold(22));
        title.setForeground(Theme.TEXT);
        JLabel subtitle = new JLabel("选择内置 AI，或配置 DeepSeek API 获得更强的棋力");
        subtitle.setFont(Theme.regular(12));
        subtitle.setForeground(Theme.MUTED);
        JPanel header = new JPanel();
        header.setOpaque(false);
        header.setLayout(new javax.swing.BoxLayout(header, javax.swing.BoxLayout.Y_AXIS));
        header.add(title);
        header.add(Box.createVerticalStrut(5));
        header.add(subtitle);
        root.add(header, BorderLayout.NORTH);

        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(true);
        form.setBackground(panelBg);
        form.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(5, 4, 5, 8);
        gc.anchor = GridBagConstraints.WEST;
        gc.fill = GridBagConstraints.HORIZONTAL;

        JComboBox<AiSettings.Engine> engineBox = new JComboBox<>(AiSettings.Engine.values());
        engineBox.setSelectedItem(AiSettings.getEngine());
        styleCombo(engineBox, fieldBg);

        JPasswordField keyField = new JPasswordField(AiSettings.getApiKey(), 34);
        styleField(keyField, fieldBg);
        JCheckBox showKey = new JCheckBox("显示密钥");
        showKey.setOpaque(false);
        showKey.setForeground(Theme.MUTED);
        showKey.setFont(Theme.regular(11));
        showKey.addActionListener(e -> keyField.setEchoChar(
                showKey.isSelected() ? (char) 0 : '\u2022'));

        JComboBox<String> modelBox = new JComboBox<>(MODEL_LABELS);
        modelBox.setSelectedIndex(indexOf(AiSettings.getModel(), MODEL_VALUES));
        styleCombo(modelBox, fieldBg);

        JComboBox<String> thinkingBox = new JComboBox<>(THINKING_LABELS);
        thinkingBox.setSelectedIndex(indexOf(AiSettings.getThinking(), THINKING_VALUES));
        styleCombo(thinkingBox, fieldBg);

        addRow(form, gc, 0, "AI 引擎", engineBox, "");
        addRow(form, gc, 1, "API Key", keyField, "");
        gc.gridx = 2;
        gc.gridy = 1;
        form.add(showKey, gc);
        addRow(form, gc, 2, "模型", modelBox, "");
        addRow(form, gc, 3, "思考强度", thinkingBox, "");

        JLabel note = new JLabel("<html>API Key 创建后通常只显示一次；粘贴到上方后点击"
                + "“保存到本地 JSON”即可持久化。"
                + "<br>文件：<b>~/.casual-games/ai.json</b>，仅用于请求 api.deepseek.com。"
                + "<br>未配置密钥或请求失败时，会自动使用内置简易 AI。</html>");
        note.setFont(Theme.regular(10));
        note.setForeground(Theme.alpha(Theme.MUTED, 220));
        gc.gridx = 0;
        gc.gridy = 4;
        gc.gridwidth = 3;
        gc.insets = new Insets(12, 4, 2, 4);
        form.add(note, gc);
        root.add(form, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new BorderLayout());
        buttons.setOpaque(false);
        JButton clear = new JButton("清除密钥");
        clear.addActionListener(e -> {
            keyField.setText("");
            engineBox.setSelectedItem(AiSettings.Engine.BUILTIN);
        });
        JButton paste = new JButton("从剪贴板粘贴 Key");
        paste.addActionListener(e -> {
            try {
                Object data = Toolkit.getDefaultToolkit().getSystemClipboard()
                        .getData(DataFlavor.stringFlavor);
                if (data instanceof String text && !text.isBlank()) {
                    keyField.setText(text.trim());
                    engineBox.setSelectedItem(AiSettings.Engine.DEEPSEEK);
                }
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(dialog, "剪贴板中没有可用的文本。",
                        "无法粘贴", JOptionPane.WARNING_MESSAGE);
            }
        });
        JButton thought = new JButton("思考窗 / Token");
        thought.addActionListener(e -> AiThoughtWindow.showWindow(dialog));
        JPanel leftButtons = new JPanel();
        leftButtons.setOpaque(false);
        leftButtons.add(paste);
        leftButtons.add(clear);
        leftButtons.add(thought);
        buttons.add(leftButtons, BorderLayout.WEST);

        JPanel rightButtons = new JPanel();
        rightButtons.setOpaque(false);
        JButton save = new JButton("保存到本地 JSON");
        JButton cancel = new JButton("取消");
        rightButtons.add(save);
        rightButtons.add(cancel);
        buttons.add(rightButtons, BorderLayout.EAST);
        root.add(buttons, BorderLayout.SOUTH);

        save.addActionListener(e -> {
            AiSettings.Engine engine =
                    (AiSettings.Engine) engineBox.getSelectedItem();
            String key = new String(keyField.getPassword()).trim();
            if (engine == AiSettings.Engine.DEEPSEEK && key.isBlank()) {
                JOptionPane.showMessageDialog(dialog,
                        "使用 DeepSeek 需要填写 API Key；\n也可以选择“内置简易 AI”。",
                        "缺少 API Key", JOptionPane.WARNING_MESSAGE);
                return;
            }
            String model = MODEL_VALUES[modelBox.getSelectedIndex()];
            String thinking = THINKING_VALUES[thinkingBox.getSelectedIndex()];
            boolean saved = AiSettings.set(engine, key, model, thinking);
            if (!saved) {
                JOptionPane.showMessageDialog(dialog,
                        "无法写入本地 JSON：\n" + AiSettings.configPath()
                                + "\n请检查用户目录权限。",
                        "保存失败", JOptionPane.ERROR_MESSAGE);
                return;
            }
            dialog.dispose();
        });
        cancel.addActionListener(e -> dialog.dispose());
        dialog.getRootPane().registerKeyboardAction(
                e -> dialog.dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.getRootPane().setDefaultButton(save);

        dialog.setContentPane(root);
        dialog.setMinimumSize(new Dimension(560, 350));
        dialog.pack();
        dialog.setLocationRelativeTo(parent);
        dialog.setVisible(true);
    }

    private static void addRow(JPanel form, GridBagConstraints gc, int row,
                               String label, Component field, String hint) {
        gc.gridx = 0;
        gc.gridy = row;
        gc.gridwidth = 1;
        gc.weightx = 0;
        gc.insets = new Insets(5, 4, 5, 8);
        JLabel text = new JLabel(label);
        text.setFont(Theme.regular(12));
        text.setForeground(Theme.alpha(Theme.TEXT, 230));
        form.add(text, gc);
        gc.gridx = 1;
        gc.weightx = 1;
        form.add(field, gc);
        if (hint != null && !hint.isEmpty()) {
            gc.gridx = 2;
            gc.weightx = 0;
            JLabel hintLabel = new JLabel(hint);
            hintLabel.setFont(Theme.regular(10));
            hintLabel.setForeground(Theme.DIM);
            form.add(hintLabel, gc);
        }
    }

    private static void styleField(JPasswordField field, Color background) {
        field.setBackground(Color.WHITE);
        field.setForeground(new Color(20, 27, 40));
        field.setCaretColor(new Color(20, 27, 40));
        field.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        field.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(90, 100, 120)),
                BorderFactory.createEmptyBorder(7, 9, 7, 9)));
    }

    private static void styleCombo(JComboBox<?> combo, Color background) {
        combo.setBackground(Color.WHITE);
        combo.setForeground(new Color(20, 27, 40));
        combo.setFont(Theme.regular(12));
        combo.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(
                    javax.swing.JList<?> list, Object value, int index,
                    boolean selected, boolean focus) {
                java.awt.Component c = super.getListCellRendererComponent(
                        list, value, index, selected, focus);
                if (!selected) {
                    c.setBackground(Color.WHITE);
                    c.setForeground(new Color(20, 27, 40));
                }
                return c;
            }
        });
    }

    private static int indexOf(String value, String[] values) {
        for (int i = 0; i < values.length; i++) {
            if (values[i].equalsIgnoreCase(value)) {
                return i;
            }
        }
        return 0;
    }
}
