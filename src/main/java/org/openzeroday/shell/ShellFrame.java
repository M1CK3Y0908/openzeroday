package org.openzeroday.shell;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;

/**
 * B04 shell window: main menu plus shallow navigation to shell-only screens.
 * It deliberately does not implement world creation, ClickGUI, modules, or
 * other business features (those belong to later batches).
 */
public final class ShellFrame extends JFrame {
    private static final long serialVersionUID = 1L;
    private static final Color BACKGROUND = new Color(18, 20, 27);
    private static final Color FOREGROUND = new Color(235, 238, 245);
    private static final Color BUTTON = new Color(42, 46, 62);
    private static final Color ACCENT = new Color(120, 200, 255);

    private final ShellConfig config;
    private final CardLayout cards = new CardLayout();
    private final JPanel deck = new JPanel(cards);
    private final JLabel status = new JLabel(" ");

    public ShellFrame(final ShellConfig config) {
        super(config.get("window.title"));
        this.config = config;
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                shutdown();
            }
        });
        buildUi(config);
        setMinimumSize(new Dimension(640, 360));
        setSize(config.getInt("window.width"), config.getInt("window.height"));
        setLocationRelativeTo(null);
    }

    private void buildUi(final ShellConfig config) {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(BACKGROUND);
        root.setBorder(BorderFactory.createEmptyBorder(18, 24, 12, 24));

        JLabel title = new JLabel("ZeroDay B22.2", SwingConstants.LEFT);
        title.setForeground(FOREGROUND);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 26f));
        root.add(title, BorderLayout.NORTH);

        deck.setBackground(BACKGROUND);
        deck.add(mainMenu(), "main");
        deck.add(subScreen("Single Player", "Select World",
                "Create New World", "Play Selected World", "Cancel"), "single");
        deck.add(subScreen("Multiplayer", "Play Multiplayer",
                "Scanning for games on your local network", "Direct Connect", "Add server", "Cancel"), "multi");
        deck.add(settingsScreen(), "settings");
        root.add(deck, BorderLayout.CENTER);

        status.setForeground(ACCENT);
        status.setBorder(BorderFactory.createEmptyBorder(8, 0, 0, 0));
        root.add(status, BorderLayout.SOUTH);
        setContentPane(root);
        updateStatus();
    }

    private JButton button(String text, final String card) {
        JButton b = new JButton(text);
        b.setForeground(FOREGROUND);
        b.setBackground(BUTTON);
        b.setFocusPainted(false);
        b.setFont(b.getFont().deriveFont(Font.PLAIN, 16f));
        b.setAlignmentX(Component.CENTER_ALIGNMENT);
        b.setMaximumSize(new Dimension(260, 42));
        b.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                config.set("shell.lastScreen", card);
                cards.show(deck, card);
                updateStatus();
            }
        });
        return b;
    }

    private JPanel mainMenu() {
        JPanel p = new JPanel();
        p.setBackground(BACKGROUND);
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.add(Box.createVerticalGlue());
        p.add(button("Single Player", "single"));
        p.add(Box.createVerticalStrut(12));
        p.add(button("Multiplayer", "multi"));
        p.add(Box.createVerticalStrut(12));
        p.add(button("Settings...", "settings"));
        p.add(Box.createVerticalStrut(12));
        JButton quit = button("Quit Game", "main");
        quit.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                shutdown();
            }
        });
        p.add(quit);
        p.add(Box.createVerticalGlue());
        return p;
    }

    private JPanel subScreen(String heading, String subtitle, String... labels) {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBackground(BACKGROUND);
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0;
        g.insets = new Insets(5, 8, 5, 8);
        JLabel h = new JLabel(heading, SwingConstants.CENTER);
        h.setForeground(FOREGROUND);
        h.setFont(h.getFont().deriveFont(Font.BOLD, 22f));
        p.add(h, g);
        g.gridy = 1;
        JLabel s = new JLabel(subtitle, SwingConstants.CENTER);
        s.setForeground(ACCENT);
        p.add(s, g);
        int y = 2;
        for (final String label : labels) {
            g.gridy = y++;
            JButton b = new JButton(label);
            b.setForeground(FOREGROUND);
            b.setBackground(BUTTON);
            b.setFocusPainted(false);
            if ("Cancel".equals(label)) {
                b.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        cards.show(deck, "main");
                        config.set("shell.lastScreen", "main");
                        updateStatus();
                    }
                });
            }
            p.add(b, g);
        }
        return p;
    }

    private JPanel settingsScreen() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBackground(BACKGROUND);
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0;
        g.insets = new Insets(6, 8, 6, 8);
        JLabel h = new JLabel("Options...", SwingConstants.CENTER);
        h.setForeground(FOREGROUND);
        h.setFont(h.getFont().deriveFont(Font.BOLD, 22f));
        p.add(h, g);
        g.gridy = 1;
        final JCheckBox fps = new JCheckBox("Show FPS", config.getBoolean("shell.showFps"));
        fps.setForeground(FOREGROUND);
        fps.setBackground(BACKGROUND);
        fps.setFocusPainted(false);
        fps.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                config.setBoolean("shell.showFps", fps.isSelected());
                updateStatus();
            }
        });
        p.add(fps, g);
        g.gridy = 2;
        JButton save = new JButton("Save Settings");
        save.setForeground(FOREGROUND);
        save.setBackground(BUTTON);
        save.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                try {
                    config.save();
                    status.setText("Settings saved: " + config.file());
                } catch (Exception ex) {
                    status.setText("Save failed: " + ex.getMessage());
                }
            }
        });
        p.add(save, g);
        g.gridy = 3;
        JButton back = new JButton("Cancel");
        back.setForeground(FOREGROUND);
        back.setBackground(BUTTON);
        back.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                cards.show(deck, "main");
                config.set("shell.lastScreen", "main");
                updateStatus();
            }
        });
        p.add(back, g);
        return p;
    }

    private void updateStatus() {
        if (!status.getText().startsWith("Save failed")) {
            status.setText("B04 shell | data: " + config.file() + " | last: " + config.get("shell.lastScreen"));
        }
    }

    public void shutdown() {
        try {
            config.save();
        } catch (Exception ex) {
            System.err.println("config save failed: " + ex.getMessage());
        }
        dispose();
        System.exit(0);
    }

    public List<String> buttonLabels() {
        List<String> labels = new ArrayList<String>();
        collectButtons(getContentPane(), labels);
        return labels;
    }

    private static void collectButtons(Component c, List<String> out) {
        if (c instanceof JButton) {
            out.add(((JButton) c).getText());
        } else if (c instanceof java.awt.Container) {
            for (Component child : ((java.awt.Container) c).getComponents()) {
                collectButtons(child, out);
            }
        }
    }
}
