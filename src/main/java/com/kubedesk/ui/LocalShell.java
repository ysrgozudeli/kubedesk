package com.kubedesk.ui;

import com.pty4j.PtyProcess;
import com.pty4j.PtyProcessBuilder;
import com.pty4j.WinSize;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * A shell on <em>this</em> machine, running in a real pseudo-terminal (pty4j: Windows ConPTY, or
 * {@code openpty} on macOS/Linux), so interactive programs — {@code kubectl edit}, {@code exec -it},
 * k9s, tab completion — work. It is the {@link TerminalView.TerminalBackend} for the kubectl console's
 * Terminal mode.
 *
 * <p><b>Native files.</b> Release builds don't carry pty4j's natives inside the jar; the build copies
 * only the current platform's into {@code native/pty4j/} next to the jar (see pom.xml), and
 * {@link #configureNatives()} points pty4j there. In dev ({@code mvn javafx:run}) that folder doesn't
 * exist and pty4j extracts its natives from its own jar as usual. On Windows the shell uses the OS's
 * built-in ConPTY (Windows 10 1809 or later) rather than pty4j's bundled copy, which isn't shipped.
 */
final class LocalShell implements TerminalView.TerminalBackend, AutoCloseable {

    private static final boolean WINDOWS =
            System.getProperty("os.name", "").toLowerCase().contains("win");

    private final PtyProcess process;
    private final OutputStream stdin;
    private final String shellName;

    private LocalShell(PtyProcess process, String shellName) {
        this.process = process;
        this.stdin = process.getOutputStream();
        this.shellName = shellName;
    }

    /**
     * Start the user's shell.
     *
     * @param extraEnv  variables to add/override (e.g. {@code KUBECONFIG}); a {@code PATH} entry here is
     *                  <em>prepended</em> to the inherited PATH rather than replacing it
     * @param onOutput  decoded terminal output, called on a background thread
     * @param onExit    the shell's exit code, called on a background thread when it ends
     */
    static LocalShell start(Map<String, String> extraEnv, int cols, int rows,
                            Consumer<String> onOutput, IntConsumer onExit) throws IOException {
        configureNatives();
        String[] cmd = shellCommand();
        Map<String, String> env = buildEnv(extraEnv);

        PtyProcess p = new PtyProcessBuilder(cmd)
                .setEnvironment(env)
                .setDirectory(System.getProperty("user.home"))
                .setInitialColumns(Math.max(cols, 20))
                .setInitialRows(Math.max(rows, 5))
                .setUseWinConPty(true)
                .setConsole(false)
                .setRedirectErrorStream(true)
                .start();

        LocalShell shell = new LocalShell(p, new File(cmd[0]).getName());
        Thread reader = new Thread(() -> shell.pump(onOutput, onExit), "kubedesk-local-shell");
        reader.setDaemon(true);
        reader.start();
        return shell;
    }

    /** Read the PTY until it closes; an InputStreamReader keeps multi-byte characters split across reads intact. */
    private void pump(Consumer<String> onOutput, IntConsumer onExit) {
        char[] buf = new char[8192];
        try (Reader r = new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8)) {
            int n;
            while ((n = r.read(buf)) != -1) {
                if (n > 0) {
                    onOutput.accept(new String(buf, 0, n));
                }
            }
        } catch (IOException ignored) {
            // the PTY closed (shell exited or was destroyed)
        }
        int code;
        try {
            code = process.waitFor();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            code = -1;
        }
        onExit.accept(code);
    }

    /** The shell's executable name, e.g. {@code powershell.exe} or {@code zsh}. */
    String shellName() {
        return shellName;
    }

    @Override
    public void sendRaw(byte[] data) {
        try {
            stdin.write(data);
            stdin.flush();
        } catch (IOException ignored) {
            // shell already gone; the exit callback reports it
        }
    }

    @Override
    public void resize(int columns, int rows) {
        if (columns > 0 && rows > 0 && process.isAlive()) {
            try {
                process.setWinSize(new WinSize(columns, rows));
            } catch (RuntimeException ignored) {
                // racing with exit
            }
        }
    }

    @Override
    public void close() {
        if (process.isAlive()) {
            process.descendants().forEach(ProcessHandle::destroy);
            process.destroy();
        }
    }

    // ------------------------------------------------------------------ setup

    private static volatile boolean nativesConfigured;

    /** Point pty4j at the trimmed native folder shipped next to the jar, when there is one. */
    static synchronized void configureNatives() {
        if (nativesConfigured) {
            return;
        }
        nativesConfigured = true;
        if (System.getProperty("pty4j.preferred.native.folder") == null) {
            File dir = KubectlConsole.appDir();
            File natives = dir == null ? null : new File(dir, "native" + File.separator + "pty4j");
            if (natives != null && natives.isDirectory()) {
                System.setProperty("pty4j.preferred.native.folder", natives.getAbsolutePath());
            }
        }
        // Use Windows' own ConPTY rather than pty4j's bundled conpty.dll/OpenConsole.exe (not shipped).
        if (System.getProperty("com.pty4j.windows.disable.bundled.conpty") == null) {
            System.setProperty("com.pty4j.windows.disable.bundled.conpty", "true");
        }
    }

    /** The user's interactive shell: PowerShell on Windows, the login shell on macOS/Linux. */
    private static String[] shellCommand() {
        if (WINDOWS) {
            String pwsh = onPath("pwsh.exe");
            if (pwsh != null) {
                return new String[]{pwsh, "-NoLogo"};
            }
            String root = System.getenv().getOrDefault("SystemRoot", "C:\\Windows");
            File ps = new File(root, "System32\\WindowsPowerShell\\v1.0\\powershell.exe");
            if (ps.isFile()) {
                return new String[]{ps.getAbsolutePath(), "-NoLogo"};
            }
            return new String[]{new File(root, "System32\\cmd.exe").getAbsolutePath()};
        }
        String sh = System.getenv("SHELL");
        if (sh == null || sh.isBlank() || !new File(sh).canExecute()) {
            sh = new File("/bin/zsh").canExecute() ? "/bin/zsh"
                    : new File("/bin/bash").canExecute() ? "/bin/bash" : "/bin/sh";
        }
        // A login shell reads the user's profile, so PATH includes e.g. Homebrew's kubectl — an app
        // launched from the Dock/desktop doesn't inherit the terminal's PATH otherwise.
        return new String[]{sh, "-l"};
    }

    private static Map<String, String> buildEnv(Map<String, String> extra) {
        Map<String, String> env = new HashMap<>(System.getenv());
        // On Windows the variable is usually "Path"; find it whatever its case.
        String pathKey = env.keySet().stream().filter(k -> k.equalsIgnoreCase("PATH")).findFirst().orElse("PATH");
        for (Map.Entry<String, String> e : extra.entrySet()) {
            if (e.getKey().equalsIgnoreCase("PATH")) {
                String cur = env.getOrDefault(pathKey, "");
                env.put(pathKey, cur.isEmpty() ? e.getValue() : e.getValue() + File.pathSeparator + cur);
            } else {
                env.put(e.getKey(), e.getValue());
            }
        }
        if (!WINDOWS) {
            env.put("TERM", "xterm-256color");
        }
        return env;
    }

    private static String onPath(String exe) {
        String path = System.getenv().entrySet().stream()
                .filter(e -> e.getKey().equalsIgnoreCase("PATH"))
                .map(Map.Entry::getValue).findFirst().orElse("");
        for (String dir : path.split(File.pathSeparator)) {
            if (!dir.isBlank()) {
                File f = new File(dir.trim(), exe);
                if (f.isFile()) {
                    return f.getAbsolutePath();
                }
            }
        }
        return null;
    }
}
