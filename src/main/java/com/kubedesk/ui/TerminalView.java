package com.kubedesk.ui;

import com.kubedesk.service.ExecSession;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;

import java.nio.charset.StandardCharsets;

/**
 * The one terminal component every KubeDesk terminal uses: a {@link TerminalGrid} plus the wiring
 * around it — keyboard capture, paste, resize forwarding and focus — so the pod Shell tab, the detached
 * {@link ShellWindow} and the {@link KubectlConsole} don't each re-implement it.
 *
 * <p>With a {@link TerminalBackend} attached (a live TTY session), keystrokes, pastes and grid-size
 * changes are sent to it. Without one, the view is <b>read-only output</b>: you can still select with
 * the mouse and copy (Ctrl+C / Ctrl+Shift+C / Ctrl+Insert / right-click), but nothing is sent anywhere.
 *
 * <p>Keys are captured with scene-level <em>filters</em> (installed while the view is in a scene, and only
 * acting while it holds focus), so Tab, arrows and Ctrl combos reach the terminal before focus traversal
 * or accelerators can swallow them.
 */
public final class TerminalView extends StackPane {

    /** Where terminal input goes: a PTY session. */
    public interface TerminalBackend {
        /** Send raw bytes — a keystroke, an escape sequence or pasted text. */
        void sendRaw(byte[] data);

        /** The grid changed size; tell the remote terminal so full-screen programs redraw. */
        default void resize(int columns, int rows) {
        }

        /** Adapt an exec session (only meaningful for a TTY one). */
        static TerminalBackend of(ExecSession session) {
            return new TerminalBackend() {
                @Override public void sendRaw(byte[] data) {
                    session.sendRaw(data);
                }

                @Override public void resize(int columns, int rows) {
                    session.resize(columns, rows);
                }
            };
        }
    }

    private final TerminalGrid grid = new TerminalGrid();
    private TerminalBackend backend;

    private Scene keyScene;
    private final EventHandler<KeyEvent> pressedFilter = this::onKeyPressed;
    private final EventHandler<KeyEvent> typedFilter = this::onKeyTyped;

    public TerminalView() {
        getChildren().add(grid);
        setMinSize(0, 0);
        grid.setOnGridResize((c, r) -> {
            TerminalBackend b = backend;
            if (b != null) {
                b.resize(c, r);
            }
        });
        grid.setOnPaste(txt -> {
            TerminalBackend b = backend;
            if (b != null) {
                b.sendRaw(txt.getBytes(StandardCharsets.UTF_8));
            }
        });
        sceneProperty().addListener((o, oldScene, newScene) -> attachKeys(newScene));
    }

    // ------------------------------------------------------------------ backend

    /**
     * Attach a live session (keys, paste and resizes go to it) or {@code null} to make the view read-only.
     * Attaching immediately reports the current grid size so the remote side starts at the right size.
     */
    public void setBackend(TerminalBackend backend) {
        this.backend = backend;
        if (backend != null) {
            backend.resize(grid.getCols(), grid.getRows());
        }
    }

    public boolean hasBackend() {
        return backend != null;
    }

    // ------------------------------------------------------------------ output

    /** Feed raw terminal output (may contain escape sequences). FX thread only. */
    public void write(String text) {
        grid.write(text);
    }

    /**
     * Feed plain text where lines end in a bare {@code \n} (pipe output from a process). A terminal treats
     * a bare line feed as "move down" without returning to column 0, so it's normalised to CR LF here.
     */
    public void writeLines(String text) {
        grid.write(text.replace("\r\n", "\n").replace("\n", "\r\n"));
    }

    /** Wipe the screen and the scrollback, and reset colours/modes (a fresh terminal). */
    public void reset() {
        grid.write("\u001bc\u001b[3J");
    }

    public void scrollToBottom() {
        grid.scrollToBottom();
    }

    /** Whole buffer (scrollback + screen) as plain text, for Copy-all / Save. */
    public String toText() {
        return grid.toText();
    }

    public int getCols() {
        return grid.getCols();
    }

    public int getRows() {
        return grid.getRows();
    }

    @Override
    public void requestFocus() {
        grid.requestFocus();
    }

    // ------------------------------------------------------------------ keyboard

    private void attachKeys(Scene scene) {
        if (keyScene != null) {
            keyScene.removeEventFilter(KeyEvent.KEY_PRESSED, pressedFilter);
            keyScene.removeEventFilter(KeyEvent.KEY_TYPED, typedFilter);
        }
        keyScene = scene;
        if (scene != null) {
            scene.addEventFilter(KeyEvent.KEY_PRESSED, pressedFilter);
            scene.addEventFilter(KeyEvent.KEY_TYPED, typedFilter);
        }
    }

    private void onKeyPressed(KeyEvent e) {
        if (!isVisible() || !focused()) {
            return;
        }
        TerminalBackend b = backend;
        if (b != null) {
            grid.handleKeyPressed(e, b::sendRaw);
        } else if (isCopyShortcut(e) && grid.copySelection()) {
            grid.clearSelection();
            e.consume();
        }
    }

    private void onKeyTyped(KeyEvent e) {
        TerminalBackend b = backend;
        if (b != null && isVisible() && focused()) {
            grid.handleKeyTyped(e, b::sendRaw);
        }
    }

    private static boolean isCopyShortcut(KeyEvent e) {
        return e.isShortcutDown() && (e.getCode() == KeyCode.C || e.getCode() == KeyCode.INSERT);
    }

    /** True when the grid (or anything inside this view) holds keyboard focus. */
    private boolean focused() {
        Scene scene = getScene();
        Node n = scene != null ? scene.getFocusOwner() : null;
        while (n != null) {
            if (n == this) {
                return true;
            }
            n = n.getParent();
        }
        return false;
    }
}
