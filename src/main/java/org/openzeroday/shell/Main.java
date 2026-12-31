package org.openzeroday.shell;

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** Entry point for the B04 buildable shell. */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        String mode = "gui";
        Path dataDir = defaultDataDir();
        for (int i = 0; i < args.length; i++) {
            if ("--self-test".equals(args[i])) {
                mode = "selftest";
            } else if ("--smoke".equals(args[i])) {
                mode = "smoke";
            } else if ("--data-dir".equals(args[i]) && i + 1 < args.length) {
                dataDir = Paths.get(args[++i]);
            } else if ("--help".equals(args[i])) {
                System.out.println("OpenZeroDay B04 shell: [--data-dir DIR] [--self-test] [--smoke]");
                return;
            } else {
                System.err.println("unknown argument: " + args[i]);
                System.exit(3);
            }
        }
        try {
            if ("selftest".equals(mode)) {
                System.exit(selfTest(dataDir));
            }
            ShellConfig config = new ShellConfig(dataDir);
            if ("smoke".equals(mode)) {
                System.exit(smoke(config));
            }
            if (GraphicsEnvironment.isHeadless()) {
                System.err.println("ERROR: graphical environment is unavailable (headless)");
                System.exit(2);
            }
            final ShellConfig cfg = config;
            javax.swing.SwingUtilities.invokeLater(new Runnable() {
                @Override
                public void run() {
                    new ShellFrame(cfg).setVisible(true);
                }
            });
        } catch (Exception e) {
            System.err.println("OpenZeroDay shell failed: " + e);
            e.printStackTrace(System.err);
            System.exit(1);
        }
    }

    private static Path defaultDataDir() {
        String home = System.getProperty("user.home");
        if (home == null || home.trim().isEmpty()) {
            home = ".";
        }
        return Paths.get(home, ".openzeroday");
    }

    private static int selfTest(Path dataDir) {
        try {
            Path dir = dataDir.resolve("selftest");
            Files.createDirectories(dir);
            ShellConfig c = new ShellConfig(dir);
            check("ZeroDay B22.2".equals(c.get("window.title")), "default title");
            check("854".equals(c.get("window.width")) && "480".equals(c.get("window.height")), "default window size");
            check(c.getBoolean("shell.showFps"), "default showFps");
            c.setBoolean("shell.showFps", false);
            check(c.isDirty(), "set dirty");
            c.save();
            ShellConfig reloaded = new ShellConfig(dir);
            check(!reloaded.getBoolean("shell.showFps"), "roundtrip boolean");
            check(reloaded.file().equals(dir.resolve("ZeroDay").resolve("shell.properties")), "file path");
            check(Files.isRegularFile(reloaded.file()), "file exists");
            reloaded.set("window.title", "ZeroDay B22.2");
            reloaded.save();
            System.out.println("B04 SHELL SELFTEST PASS: " + dir);
            return 0;
        } catch (Throwable t) {
            System.err.println("B04 SHELL SELFTEST FAIL: " + t);
            t.printStackTrace(System.err);
            return 1;
        }
    }

    private static int smoke(final ShellConfig config) {
        try {
            final ShellFrame[] holder = new ShellFrame[1];
            javax.swing.SwingUtilities.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    ShellFrame f = new ShellFrame(config);
                    holder[0] = f;
                    f.setVisible(true);
                }
            });
            Thread.sleep(700L);
            final ShellFrame frame = holder[0];
            final String title = frame.getTitle();
            final int count;
            final java.util.List<String> labels = frame.buttonLabels();
            count = labels.size();
            javax.swing.SwingUtilities.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    frame.dispose();
                }
            });
            boolean ok = "ZeroDay B22.2".equals(title) && count >= 4
                    && labels.contains("Single Player") && labels.contains("Multiplayer")
                    && labels.contains("Settings...") && labels.contains("Quit Game");
            System.out.println("B04 SHELL SMOKE " + (ok ? "PASS" : "FAIL") + ": title=" + title
                    + " buttons=" + count + " labels=" + labels);
            return ok ? 0 : 1;
        } catch (Throwable t) {
            System.err.println("B04 SHELL SMOKE FAIL: " + t);
            t.printStackTrace(System.err);
            return 1;
        }
    }

    private static void check(boolean ok, String name) {
        if (!ok) {
            throw new AssertionError("check failed: " + name);
        }
    }
}
