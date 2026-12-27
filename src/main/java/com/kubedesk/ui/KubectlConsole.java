package com.kubedesk.ui;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * An embedded kubectl console — the bottom "terminal" drawer.
 *
 * <p>It runs the user's <em>own</em> {@code kubectl} as a subprocess and streams its output. The binary
 * is resolved by {@link #findBundledKubectl()} — an override env/property, then one shipped next to the
 * app, then the system PATH — so the console still works when kubectl isn't on PATH (common on VDIs).
 * The active <b>context</b> and <b>namespace</b> selected in the main window are
 * auto-injected on every command (along with KubeDesk's active {@code --kubeconfig}), so what you run
 * here always matches what you see in the UI — change the namespace dropdown and the console follows.
 *
 * <p>Output is shown in a read-only {@link TerminalView} (the same terminal component as the pod Shell
 * tab), so colour codes render and text can be selected and copied.
 *
 * <p>Two modes:
 * <ul>
 *   <li><b>Command</b> (default) — a command-runner, not a TTY: you type kubectl arguments in the input
 *       line and the output streams above. Commands run through the system shell ({@code cmd /c} /
 *       {@code sh -c}) so pipes and redirects work. Interactive commands ({@code edit}, {@code exec -it},
 *       TUIs) don't work here.</li>
 *   <li><b>Terminal</b> — a real shell on this machine in a pseudo-terminal ({@link LocalShell}), so
 *       interactive commands do work. Its {@code KUBECONFIG} goes through a {@link KubeconfigOverlay}, so
 *       plain {@code kubectl} still follows KubeDesk's context and namespace, live.</li>
 * </ul>
 *
 * <p>All of this uses the user's kubectl and their own credentials — no more privileged than the
 * terminal they'd otherwise alt-tab to. The value is purely that it's context-aware and in-app.
 */
public class KubectlConsole extends VBox {

    private static final boolean WINDOWS =
            System.getProperty("os.name", "").toLowerCase().contains("win");

    /** The kubectl executable's filename for this platform. */
    private static final String KUBECTL_EXE = WINDOWS ? "kubectl.exe" : "kubectl";

    /** The active kube.conf KubeDesk is using (may be {@code null} to defer to kubectl's own discovery). */
    private final Supplier<File> kubeConfig;
    /** The active context name, or {@code null} for the kubeconfig's current-context. */
    private final Supplier<String> context;
    /** The active namespace, or {@code null}/blank to not inject one. */
    private final Supplier<String> namespace;

    private final Label header = new Label();
    private final TerminalView output = new TerminalView();
    private final TextField input = new TextField();
    private final Button runBtn = new Button("Run");
    private final Button stopBtn = new Button("Stop");
    private final Button copyBtn = new Button("Copy");
    private final Button clearBtn = new Button("Clear");
    private final Button closeBtn = new Button("✕");
    // A one-click tip shown in the header row while a (Windows) command pipes into `grep`, which cmd.exe
    // doesn't have. Clicking it rewrites `grep [-i]` → `findstr /i` in the input.
    private final Button grepHint = new Button("💡 grep → findstr /i");
    private Runnable onClose = () -> { };

    // --- Terminal mode -------------------------------------------------------------------------
    private final javafx.scene.control.ToggleGroup modeGroup = new javafx.scene.control.ToggleGroup();
    private final javafx.scene.control.RadioButton commandRadio = new javafx.scene.control.RadioButton("Command");
    private final javafx.scene.control.RadioButton terminalRadio = new javafx.scene.control.RadioButton("Terminal");
    private final TerminalView terminal = new TerminalView();
    private final Button restartBtn = new Button("↻ Restart");
    private HBox inputBar;
    private LocalShell localShell;
    private KubeconfigOverlay overlay;
    /** The kubeconfig the running shell's KUBECONFIG was built from (it can't change under a live shell). */
    private File shellKubeconfig;
    /** Re-targets the overlay when the UI's context/namespace changes, while a shell is running. */
    private javafx.animation.Timeline targetWatch;
    private final ConcurrentLinkedQueue<String> termPending = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean termFlushScheduled = new AtomicBoolean(false);
    /** A kubectl found next to the app (or via override), put first on the shell's PATH; may be null. */
    private final File bundledKubectl;

    // SGR colour codes for the console's own lines (echoed command, notices, errors), so they stand out
    // from kubectl's output.
    private static final String ESC = "\u001b[";
    private static final String CMD = ESC + "1;36m";  // bold cyan
    private static final String DIM = ESC + "90m";    // grey
    private static final String ERR = ESC + "33m";    // yellow
    private static final String RESET = ESC + "0m";

    /** Matches a standalone `grep` token (not `pgrep`, not `grepped`), case-insensitively. */
    private static final java.util.regex.Pattern GREP =
            java.util.regex.Pattern.compile("(?i)(?<![\\w-])grep(?![\\w-])");

    // Command history, navigated with ↑/↓ from the input field.
    private final List<String> history = new ArrayList<>();
    private int historyIndex = 0;

    // Output batching: streamed lines are queued off the FX thread and flushed in coalesced bursts, so a
    // chatty `logs -f`/`get -w` can't flood the FX event queue (one flush in flight at most). The terminal's
    // own scrollback limit keeps an endless follow from growing without bound.
    private final ConcurrentLinkedQueue<String> pending = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean flushScheduled = new AtomicBoolean(false);

    private final ExecutorService pool = Executors.newCachedThreadPool(daemon());
    private volatile Process current;

    // kubectl-detection state (resolved once, in the background, on construction).
    private volatile boolean checked = false;
    private volatile boolean ready = false;
    private volatile String kubectlVersion = "";

    /**
     * The kubectl command token spliced into every shell line: either a quoted absolute path to a
     * binary shipped alongside the app, or the bare word {@code kubectl} to resolve via the system
     * PATH. Resolved once, on construction — see {@link #findBundledKubectl()}.
     */
    private final String kubectlCmd;
    /** Human-readable origin of {@link #kubectlCmd}, for the "ready" line (e.g. a bundled path, or "PATH"). */
    private final String kubectlSource;

    public KubectlConsole(Supplier<File> kubeConfig, Supplier<String> context, Supplier<String> namespace) {
        this.kubeConfig = kubeConfig;
        this.context = context;
        this.namespace = namespace;
        File bundled = findBundledKubectl();
        this.bundledKubectl = bundled;
        this.kubectlCmd = bundled != null ? quote(bundled.getAbsolutePath()) : "kubectl";
        this.kubectlSource = bundled != null ? bundled.getAbsolutePath() : "PATH";
        build();
        detectKubectl();
    }

    /**
     * Locate a kubectl binary to prefer over the system PATH, so the console works even when kubectl
     * isn't on PATH (a common headache under VDIs and packaged installs). Checked in order, first hit wins:
     * <ol>
     *   <li>an explicit override — the {@code kubedesk.kubectl} system property or {@code KUBEDESK_KUBECTL}
     *       env var, pointing at the binary itself;</li>
     *   <li>the app/jar directory and a sibling {@code bin/} — i.e. a {@code kubectl}/{@code kubectl.exe}
     *       dropped next to the jar;</li>
     *   <li>one directory up and its {@code bin/}, to cover jpackage's {@code app/} nesting.</li>
     * </ol>
     * Returns {@code null} to fall back to the bare {@code kubectl} on PATH. Platform-independent: the
     * filename ({@link #KUBECTL_EXE}) carries the {@code .exe} suffix only on Windows.
     */
    private static File findBundledKubectl() {
        String override = System.getProperty("kubedesk.kubectl");
        if (override == null || override.isBlank()) {
            override = System.getenv("KUBEDESK_KUBECTL");
        }
        if (override != null && !override.isBlank()) {
            File f = new File(override.trim());
            if (f.isFile()) {
                return f;
            }
        }
        File dir = appDir();
        if (dir != null) {
            for (File base : new File[]{ dir, dir.getParentFile() }) {
                if (base == null) {
                    continue;
                }
                for (File cand : new File[]{ new File(base, KUBECTL_EXE), new File(new File(base, "bin"), KUBECTL_EXE) }) {
                    if (cand.isFile()) {
                        return cand;
                    }
                }
            }
        }
        return null;
    }

    /** The directory the app runs from: the jar's folder in production, or the classes dir in dev. */
    static File appDir() {
        try {
            java.security.CodeSource cs = KubectlConsole.class.getProtectionDomain().getCodeSource();
            if (cs == null || cs.getLocation() == null) {
                return null;
            }
            File src = new File(cs.getLocation().toURI());
            return src.isFile() ? src.getParentFile() : src;
        } catch (Exception e) {
            return null; // opaque classloader / security manager — just use PATH
        }
    }

    private void build() {
        getStyleClass().add("kubectl-console");

        header.getStyleClass().add("console-header-text");
        Region hspacer = new Region();
        HBox.setHgrow(hspacer, Priority.ALWAYS);
        clearBtn.getStyleClass().add("icon-button");
        clearBtn.setOnAction(e -> clearActive());
        copyBtn.getStyleClass().add("icon-button");
        copyBtn.setTooltip(new javafx.scene.control.Tooltip("Copy all console output to the clipboard "
                + "(or select text with the mouse and press Ctrl+C)"));
        copyBtn.setOnAction(e -> copyAll());
        closeBtn.getStyleClass().add("icon-button");
        closeBtn.setTooltip(new javafx.scene.control.Tooltip("Close the console"));
        closeBtn.setOnAction(e -> onClose.run());

        grepHint.getStyleClass().add("accent-button");
        grepHint.setTooltip(new javafx.scene.control.Tooltip("grep isn't available in Windows cmd — "
                + "click to replace it with findstr /i (which filters case-insensitively)"));
        grepHint.setOnAction(e -> applyFindstr());
        grepHint.setVisible(false);
        grepHint.setManaged(false);

        commandRadio.setToggleGroup(modeGroup);
        terminalRadio.setToggleGroup(modeGroup);
        commandRadio.setSelected(true);
        commandRadio.setTooltip(new javafx.scene.control.Tooltip("Type kubectl arguments in the line below. "
                + "Context & namespace are added for you. Interactive commands (edit, exec -it) don't work here."));
        terminalRadio.setTooltip(new javafx.scene.control.Tooltip("A real shell on this machine: edit, exec -it, "
                + "tab completion and TUIs work. Plain kubectl follows KubeDesk's context & namespace."));
        modeGroup.selectedToggleProperty().addListener((o, a, b) -> {
            if (b != null) {
                setTerminalMode(b == terminalRadio);
            } else if (a != null) {
                a.setSelected(true); // keep one mode selected
            }
        });
        HBox modeBox = new HBox(8, commandRadio, terminalRadio);
        modeBox.setAlignment(Pos.CENTER_LEFT);

        restartBtn.getStyleClass().add("icon-button");
        restartBtn.setTooltip(new javafx.scene.control.Tooltip("End this shell and start a fresh one"));
        restartBtn.setOnAction(e -> restartShell());
        restartBtn.setVisible(false);
        restartBtn.setManaged(false);

        HBox headerBar = new HBox(10, modeBox, header, hspacer, grepHint, restartBtn, copyBtn, clearBtn, closeBtn);
        headerBar.setAlignment(Pos.CENTER_LEFT);
        headerBar.setPadding(new Insets(6, 12, 6, 12));
        headerBar.getStyleClass().add("console-header");

        // Read-only terminal (no backend): renders ANSI colours, mouse selection + copy, scrollback.
        VBox.setVgrow(output, Priority.ALWAYS);

        Label prompt = new Label("kubectl ▸");
        prompt.getStyleClass().add("kubectl-prompt");
        input.setPromptText("get pods -o wide       (Enter to run · ↑/↓ history · pipes & redirects work)");
        input.getStyleClass().add("shell-input");
        HBox.setHgrow(input, Priority.ALWAYS);
        input.setOnAction(e -> run());
        input.textProperty().addListener((o, a, b) -> updateGrepHint(b));
        input.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.UP) {
                recallHistory(-1);
                e.consume();
            } else if (e.getCode() == KeyCode.DOWN) {
                recallHistory(1);
                e.consume();
            }
        });

        runBtn.getStyleClass().add("accent-button");
        runBtn.setOnAction(e -> run());
        stopBtn.setOnAction(e -> stop());
        stopBtn.setDisable(true);

        inputBar = new HBox(8, prompt, input, runBtn, stopBtn);
        inputBar.setAlignment(Pos.CENTER_LEFT);
        inputBar.setPadding(new Insets(8, 12, 8, 12));

        VBox.setVgrow(terminal, Priority.ALWAYS);
        terminal.setVisible(false);
        terminal.setManaged(false);

        getChildren().addAll(headerBar, output, terminal, inputBar);
        applyEnablement(false);
    }

    // --- Terminal mode ------------------------------------------------------------------------

    private boolean terminalMode() {
        return terminalRadio.isSelected();
    }

    /** Swap between the Command view (output + input line) and the Terminal view. The shell keeps running. */
    private void setTerminalMode(boolean term) {
        output.setVisible(!term);
        output.setManaged(!term);
        inputBar.setVisible(!term);
        inputBar.setManaged(!term);
        terminal.setVisible(term);
        terminal.setManaged(term);
        restartBtn.setVisible(term);
        restartBtn.setManaged(term);
        if (term) {
            grepHint.setVisible(false);
            grepHint.setManaged(false);
            if (localShell == null) {
                startShell();
            }
            terminal.requestFocus();
        } else {
            updateGrepHint(input.getText());
            if (ready) {
                input.requestFocus();
            }
        }
        refreshHeader();
    }

    private void startShell() {
        terminal.reset();
        try {
            if (overlay == null) {
                overlay = new KubeconfigOverlay();
            }
            shellKubeconfig = kubeConfig.get();
            overlay.write(shellKubeconfig, context.get(), namespace.get());

            java.util.Map<String, String> env = new java.util.HashMap<>();
            env.put("KUBECONFIG", shellKubeconfigPath());
            if (bundledKubectl != null) {
                env.put("PATH", bundledKubectl.getAbsoluteFile().getParent()); // prepended by LocalShell
            }
            LocalShell[] self = new LocalShell[1];
            self[0] = LocalShell.start(env, terminal.getCols(), terminal.getRows(), this::termEnqueue,
                    code -> Platform.runLater(() -> onShellExit(self[0], code)));
            localShell = self[0];
            terminal.setBackend(localShell);
            startTargetWatch();
        } catch (Throwable t) { // IOException, or UnsatisfiedLinkError if the native library can't load
            localShell = null;
            terminal.writeLines(ERR + "Couldn't start a local terminal: " + t + RESET + "\n"
                    + DIM + "Command mode still works. On Windows, Terminal mode needs Windows 10 (1809) or later."
                    + RESET + "\n");
        }
        refreshHeader();
    }

    /**
     * The shell's KUBECONFIG: the overlay first (it wins for current-context/namespace), then the user's
     * kubeconfig. If KubeDesk's file is the first of the user's own $KUBECONFIG list, keep the whole list.
     */
    private String shellKubeconfigPath() {
        StringBuilder sb = new StringBuilder(overlay.path().toString());
        String envList = System.getenv("KUBECONFIG");
        if (shellKubeconfig != null) {
            String active = shellKubeconfig.getAbsolutePath();
            String first = envList == null ? "" : envList.split(java.util.regex.Pattern.quote(File.pathSeparator))[0].trim();
            boolean sameAsEnv = !first.isEmpty() && new File(first).getAbsolutePath().equals(active);
            sb.append(File.pathSeparator).append(sameAsEnv ? envList : active);
        } else if (envList != null && !envList.isBlank()) {
            sb.append(File.pathSeparator).append(envList);
        }
        return sb.toString();
    }

    private void onShellExit(LocalShell shell, int code) {
        if (shell != localShell) {
            return; // an older shell we already replaced (Restart)
        }
        localShell = null;
        terminal.setBackend(null);
        stopTargetWatch();
        terminal.write("\r\n" + DIM + "[shell exited" + (code != 0 ? " with code " + code : "")
                + " — click ↻ Restart for a new one]" + RESET + "\r\n");
        refreshHeader();
    }

    private void restartShell() {
        LocalShell old = localShell;
        localShell = null; // so its exit callback is ignored
        terminal.setBackend(null);
        if (old != null) {
            old.close();
        }
        startShell();
        terminal.requestFocus();
    }

    /** Queue shell output and flush it to the terminal in coalesced bursts (as Command mode does). */
    private void termEnqueue(String text) {
        termPending.add(text);
        if (termFlushScheduled.compareAndSet(false, true)) {
            Platform.runLater(() -> {
                termFlushScheduled.set(false);
                StringBuilder sb = new StringBuilder();
                String s;
                while ((s = termPending.poll()) != null) {
                    sb.append(s);
                }
                if (sb.length() > 0) {
                    terminal.write(sb.toString());
                }
            });
        }
    }

    /** While a shell runs, poll the UI's selection (cheap) and re-point the overlay when it changes. */
    private void startTargetWatch() {
        if (targetWatch == null) {
            targetWatch = new javafx.animation.Timeline(new javafx.animation.KeyFrame(
                    javafx.util.Duration.seconds(1), e -> retarget()));
            targetWatch.setCycleCount(javafx.animation.Animation.INDEFINITE);
        }
        targetWatch.play();
    }

    private void stopTargetWatch() {
        if (targetWatch != null) {
            targetWatch.stop();
        }
    }

    private void retarget() {
        if (overlay != null && localShell != null) {
            overlay.write(shellKubeconfig, context.get(), namespace.get()); // no-op when unchanged
            refreshHeader();
        }
    }

    private void clearActive() {
        if (terminalMode()) {
            terminal.reset();
            if (localShell != null) {
                localShell.sendRaw(new byte[]{0x0c}); // Ctrl+L: the shell (or vim/less) redraws its screen
            }
        } else {
            output.reset();
        }
    }

    /** Show the grep→findstr tip only on Windows, and only while the input actually contains `grep`. */
    private void updateGrepHint(String text) {
        boolean show = WINDOWS && text != null && GREP.matcher(text).find();
        grepHint.setVisible(show);
        grepHint.setManaged(show);
    }

    /** Rewrite {@code grep} / {@code grep -i} in the input to {@code findstr /i}, then hide the tip. */
    private void applyFindstr() {
        // `grep` (optionally immediately followed by `-i`) → `findstr /i`. Other grep flags (-v, -E, -A…)
        // have no clean findstr equivalent, so we leave them in place for the user to adjust, rather than
        // silently translate them wrong.
        String rewritten = input.getText().replaceAll(
                "(?i)(?<![\\w-])grep(?![\\w-])(\\s+-i(?![\\w-]))?", "findstr /i");
        input.setText(rewritten);
        input.positionCaret(rewritten.length());
        input.requestFocus();
        updateGrepHint(rewritten);
    }

    // --- kubectl detection ------------------------------------------------------------------

    private void detectKubectl() {
        header.setText("Checking for kubectl…");
        pool.submit(() -> {
            String version = probeVersion();
            Platform.runLater(() -> {
                checked = true;
                ready = version != null;
                kubectlVersion = version != null ? version : "";
                refreshHeader();
                applyEnablement(false);
                if (ready) {
                    String origin = "PATH".equals(kubectlSource) ? "" : " [" + kubectlSource + "]";
                    print(DIM + "kubectl " + kubectlVersion + " ready" + origin + ". "
                            + "Type a kubectl command below (the context & namespace are applied for you)."
                            + RESET + "\n\n");
                }
            });
        });
    }

    /** Detect kubectl on PATH; return its client version (or "ready" if unparsable), or null if absent. */
    private String probeVersion() {
        // Preferred: parse the client version out of the YAML output.
        try {
            Process p = shell(kubectlCmd + " version --client -o yaml").start();
            String out = readAll(p.getInputStream());
            if (p.waitFor() == 0) {
                for (String line : out.split("\\R")) {
                    String t = line.trim();
                    if (t.startsWith("gitVersion:")) {
                        return t.substring("gitVersion:".length()).trim().replace("\"", "");
                    }
                }
                return "ready";
            }
        } catch (Exception ignored) {
            // fall through to the plain probe below
        }
        // Fallback: older kubectl (or a shim on PATH) may reject `-o yaml`. Just confirm the binary runs
        // so we don't wrongly declare kubectl missing and disable the console.
        try {
            Process p = shell(kubectlCmd + " version --client").start();
            readAll(p.getInputStream()); // drain so it can't block on a full pipe
            if (p.waitFor() == 0) {
                return "ready";
            }
        } catch (Exception ignored) {
            // not found
        }
        return null;
    }

    // --- running commands -------------------------------------------------------------------

    private void run() {
        if (current != null || !ready) {
            return; // a command is already running, or kubectl isn't available
        }
        String args = stripKubectlPrefix(input.getText().trim());
        if (args.isEmpty()) {
            return;
        }
        history.add(args);
        historyIndex = history.size();
        input.clear();

        print(CMD + "$ kubectl " + args + RESET + "\n");

        Process p;
        try {
            p = shell(buildCommand(args)).start();
        } catch (Exception e) {
            print(ERR + "[failed to launch kubectl: " + e.getMessage() + "]" + RESET + "\n\n");
            return;
        }
        current = p;
        applyEnablement(true);
        pool.submit(() -> stream(p));
    }

    /**
     * Drop a leading {@code kubectl}/{@code kubectl.exe} the user typed out of habit. We prepend our own
     * kubectl (plus {@code --kubeconfig}/{@code --context}/{@code --namespace}), so a user-typed prefix
     * would otherwise land <em>after</em> those flags and be read as a plugin name — kubectl then aborts
     * with "flags can not be placed before plugin name: --kubeconfig".
     */
    private static String stripKubectlPrefix(String args) {
        return args.replaceFirst("(?i)^kubectl(\\.exe)?(\\s+|$)", "");
    }

    /**
     * Compose the full shell command line: {@code kubectl} + KubeDesk's kubeconfig/context/namespace +
     * the user's arguments. Context/namespace injection is skipped when the user already typed the flag,
     * so an explicit {@code -n other} or {@code --all-namespaces} still wins.
     */
    private String buildCommand(String args) {
        // Only the first pipeline segment is kubectl's own; flags after a pipe belong to grep/jq/etc.
        // (grep -n / -A / --context would otherwise be misread as kubectl flags and suppress injection).
        String kubectlArgs = args.split("\\|", 2)[0];
        StringBuilder sb = new StringBuilder(kubectlCmd);
        File kc = kubeConfig.get();
        if (kc != null) {
            sb.append(" --kubeconfig ").append(quote(kc.getAbsolutePath()));
        }
        String ctx = context.get();
        if (ctx != null && !ctx.isBlank() && !mentions(kubectlArgs, "--context")) {
            sb.append(" --context ").append(quote(ctx));
        }
        String ns = namespace.get();
        if (ns != null && !ns.isBlank() && !mentionsNamespace(kubectlArgs)) {
            sb.append(" --namespace ").append(quote(ns));
        }
        return sb.append(' ').append(args).toString();
    }

    private void stream(Process p) {
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                enqueue(line + "\n");
            }
        } catch (Exception ignored) {
            // stream closed (usually because the process was stopped) — the finally block reports exit
        } finally {
            int code = -1;
            try {
                code = p.waitFor();
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            if (code != 0) {
                pending.add(ERR + "[exit " + code + "]" + RESET + "\n");
            }
            pending.add("\n");
            Platform.runLater(() -> {
                flush();
                current = null;
                applyEnablement(false);
            });
        }
    }

    /** Queue streamed text and ensure a single coalesced flush is scheduled on the FX thread. */
    private void enqueue(String text) {
        pending.add(text);
        if (flushScheduled.compareAndSet(false, true)) {
            Platform.runLater(this::flush);
        }
    }

    /** Drain all queued output into the view in one write, then scroll to it. FX thread only. */
    private void flush() {
        flushScheduled.set(false);
        StringBuilder batch = new StringBuilder();
        String s;
        while ((s = pending.poll()) != null) {
            batch.append(s);
        }
        if (batch.length() == 0) {
            return;
        }
        print(batch.toString());
    }

    /** Write pipe output (bare-LF lines, possibly with colour codes) to the terminal and follow it. */
    private void print(String text) {
        output.writeLines(text);
        output.scrollToBottom();
    }

    private void copyAll() {
        String text = (terminalMode() ? terminal : output).toText();
        if (text == null || text.isBlank()) {
            return;
        }
        javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
        cc.putString(text);
        javafx.scene.input.Clipboard.getSystemClipboard().setContent(cc);
        copyBtn.setText("✓");
        javafx.animation.PauseTransition pt = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(1.2));
        pt.setOnFinished(ev -> copyBtn.setText("Copy"));
        pt.play();
    }

    /** Stop a running command (e.g. a {@code logs -f} / {@code get -w} that never ends). */
    private void stop() {
        Process p = current;
        if (p == null) {
            return;
        }
        // Through the shell, kubectl is a child of cmd/sh — kill the descendants too, not just the shell.
        p.descendants().forEach(ProcessHandle::destroy);
        p.destroy();
        print(ERR + "[stopped]" + RESET + "\n");
    }

    // --- helpers ----------------------------------------------------------------------------

    /** Set the action for the drawer's ✕ close button (the host hides the drawer). */
    public void setOnClose(Runnable r) {
        this.onClose = r != null ? r : () -> { };
    }

    /** Called by the host when the drawer becomes visible: refresh the target line and focus the input. */
    public void onShown() {
        refreshHeader();
        if (terminalMode()) {
            terminal.requestFocus();
        } else if (ready) {
            input.requestFocus();
        }
    }

    /** Destroy any running command and the local shell, and shut the pool down (called on app exit). */
    public void shutdown() {
        Process p = current;
        if (p != null) {
            p.descendants().forEach(ProcessHandle::destroy);
            p.destroy();
        }
        stopTargetWatch();
        LocalShell shell = localShell;
        localShell = null;
        if (shell != null) {
            shell.close();
        }
        if (overlay != null) {
            overlay.close();
        }
        pool.shutdownNow();
    }

    private void refreshHeader() {
        if (terminalMode()) {
            String what = localShell != null ? "⌨ " + localShell.shellName() : "⌨ no shell running";
            File active = kubeConfig.get();
            boolean kubeconfigChanged = localShell != null && active != null && !active.equals(shellKubeconfig);
            header.setText(what + "     ·     " + targetLabel()
                    + (kubeconfigChanged ? "     ⚠ kubeconfig changed — ↻ Restart to use it" : ""));
        } else if (!checked) {
            header.setText("Checking for kubectl…");
        } else if (ready) {
            header.setText("⎈ kubectl " + kubectlVersion + "     ·     " + targetLabel());
        } else {
            header.setText("⚠ kubectl not found — put it on your PATH or drop the binary next to KubeDesk "
                    + "(KubeDesk's own actions don't need it).");
        }
    }

    private String targetLabel() {
        String ctx = context.get();
        String ns = namespace.get();
        return "context: " + (ctx == null || ctx.isBlank() ? "(current)" : ctx)
                + "      namespace: " + (ns == null || ns.isBlank() ? "(default)" : ns);
    }

    /** Enable/disable the controls for the running (or ready) state. */
    private void applyEnablement(boolean running) {
        runBtn.setDisable(running || !ready);
        input.setDisable(running || !ready);
        stopBtn.setDisable(!running);
    }

    private void recallHistory(int dir) {
        if (history.isEmpty()) {
            return;
        }
        historyIndex = Math.max(0, Math.min(history.size(), historyIndex + dir));
        if (historyIndex >= history.size()) {
            input.clear();
        } else {
            input.setText(history.get(historyIndex));
            input.positionCaret(input.getText().length());
        }
    }

    private ProcessBuilder shell(String command) {
        ProcessBuilder pb = WINDOWS
                ? new ProcessBuilder("cmd", "/c", command)
                : new ProcessBuilder("sh", "-c", command);
        pb.redirectErrorStream(true); // merge stderr into stdout so errors show inline, in order
        return pb;
    }

    private static boolean mentionsNamespace(String args) {
        return mentions(args, "--namespace") || mentions(args, "--all-namespaces")
                || mentions(args, "-n ") || args.endsWith("-n")
                || mentions(args, "-A ") || args.endsWith("-A");
    }

    private static boolean mentions(String args, String flag) {
        return (" " + args + " ").contains(" " + flag);
    }

    /** Quote a value for the shell so paths/names with spaces survive. Works for both cmd and sh. */
    private static String quote(String s) {
        return "\"" + s.replace("\"", "") + "\"";
    }

    private static String readAll(InputStream in) throws Exception {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) {
                sb.append(line).append('\n');
            }
            return sb.toString();
        }
    }

    private static ThreadFactory daemon() {
        return r -> {
            Thread t = new Thread(r, "kubedesk-kubectl");
            t.setDaemon(true);
            return t;
        };
    }
}
