# Open-windows dock (list of detached Log / Shell windows)

Status: proposal, not started. Written as a task brief for an AI coding agent (OpenCode etc.). If you get
stuck, stop and say which step failed rather than redesigning the approach.

## Goal

Detached `LogWindow` and `ShellWindow` are separate OS windows that the main window knows nothing about.
Add a **bottom "open windows" bar in the main window** (Headlamp-style activity bar) that:

1. Lists every currently open detached window as a chip: icon (📜 logs / ⌨ shell), pod name, live state dot.
2. Click a chip -> bring that window to front (restore it if minimised).
3. Chip "x" -> close that window (this frees its stream/session, as the window's own close does).
4. Is hidden entirely when no windows are open (no empty bar).
5. Chips appear/disappear automatically as windows open/close.

**Non-goals (do not build):** docking windows *inside* the main area, moving a live session between
windows, drag-to-split, persisting windows across restarts, per-window back/forward. Those need an
output-redirect layer and are parked (see the multi-window memory note / terminal-shell notes).

## Current state (verified in code)

- `com.kubedesk.App.start` creates one `Fabric8ClusterService`, passes it to `MainView`. Closing the main
  window calls `mainView.shutdown()`, `Platform.exit()`, `System.exit(0)`, which also kills detached windows.
- `ui/LogWindow.java` and `ui/ShellWindow.java`: each owns a private `Stage stage`, built in `build(...)`,
  with `public void show()` calling `stage.show()`. Cleanup is in `stage.setOnHidden(...)`
  (`stopStream()` for logs, `shutdown()` for shell). Both have fields `ctxName`, `namespace`, `pod`.
- Created and shown (and the instance then dropped, so nothing references them) in `MainView`:
  - `detachLogs()` (~line 3625): `new LogWindow(...).show();`
  - `detachShell()` (~line 2508): `new ShellWindow(...).show();`
- Main layout: `MainView extends BorderPane`; `setBottom(buildStatusBar())` (~line 448, builder ~line 1849),
  an `HBox` with style class `status-bar` holding the `statusBar` text field.
- Status dot CSS exists in `src/main/resources/styles/app.css` (`.status-dot`, `.dot-ok/.dot-warn/.dot-bad/.dot-neutral`, ~line 333).
- Live state today: `LogWindow` has `logStreamAlive` (private boolean) and the Follow toggle; `ShellWindow`
  has `execSession != null` (connected) and `statusLabel`.

## Design

### 1. A tiny model + registry: `ui/OpenWindows.java` (new)

```java
public final class OpenWindows {
    public enum Kind { LOGS, SHELL }
    public enum State { LIVE, IDLE, ENDED }   // LIVE = streaming / connected, IDLE = open but not streaming, ENDED = stream/session died

    /** What each detached window exposes to the registry. Implemented by LogWindow and ShellWindow. */
    public interface Handle {
        Kind kind();
        String title();                       // e.g. "my-pod-7f9c"
        String subtitle();                    // e.g. "ctx / namespace"  (tooltip)
        ReadOnlyObjectProperty<State> stateProperty();
        void focus();                         // show + toFront + un-iconify + requestFocus
        void close();                         // hide the stage (triggers the existing onHidden cleanup)
    }

    private final ObservableList<Handle> windows = FXCollections.observableArrayList();
    public ObservableList<Handle> windows() { return windows; }
    public void register(Handle h)   { windows.add(h); }
    public void unregister(Handle h) { windows.remove(h); }
}
```

All access is on the FX thread. Keep it plain, no singletons: `MainView` owns one instance
(`private final OpenWindows openWindows = new OpenWindows();`) and passes it to the windows it creates.

### 2. Make `LogWindow` and `ShellWindow` implement `OpenWindows.Handle`

For each window:
- Add `implements OpenWindows.Handle`.
- Add a `private final ObjectProperty<OpenWindows.State> state = new SimpleObjectProperty<>(State.IDLE);`
  and return it read-only from `stateProperty()`.
- `focus()`: `if (stage.isIconified()) stage.setIconified(false); stage.show(); stage.toFront(); stage.requestFocus();`
- `close()`: `stage.hide();` (existing `setOnHidden` does the real cleanup).
- Constructor gains an `OpenWindows registry` parameter. At the end of `show()`: `registry.register(this);`
  In the existing `stage.setOnHidden` lambda, add `registry.unregister(this);` *before* the existing cleanup call.
  Make sure unregister is idempotent (`windows.remove` already is).
- **LogWindow state updates** — set `state` wherever `logStreamAlive` changes: in `loadLogs()` when the follow
  stream starts -> `LIVE`; in the stream error/ended callback -> `ENDED`; in `stopStream()` and the one-shot
  (non-follow) path -> `IDLE`. All of those spots are already on the FX thread (callbacks use `Platform.runLater`).
- **ShellWindow state updates** — in `connect()` `task.setOnSucceeded` after `execSession = session` -> `LIVE`;
  in `closeSession()` -> `IDLE` (or `ENDED` when called from `onClosed()`, i.e. the remote side ended it);
  initial state `IDLE`.
- `title()`: pod name. `kind()`: constant. `subtitle()`: `ctxName + " / " + namespace`.

### 3. The bar: `ui/OpenWindowsBar.java` (new) — an `HBox`

- Constructor takes the `OpenWindows` registry. Style class `open-windows-bar`.
- Bind to `registry.windows()` with a list listener (ListChangeListener) that rebuilds chips via
  `getChildren().setAll(...)` (the list is tiny; no need for incremental diffing).
- Bar visibility: `visibleProperty` bound to `Bindings.isNotEmpty(registry.windows())`; `managedProperty` bound to
  `visibleProperty` so it takes zero height when empty.
- Put it in a `ScrollPane` (horizontal only, no vbar, `fitToHeight`) or just let it clip; with 10+ windows it must not widen the main
  window (main stage has a min width). Wrapping in a horizontal ScrollPane is the safe choice.
- A chip is an `HBox` (style class `ow-chip`):
  - kind glyph label (`📜` or `⌨`; if emoji render badly on the target fonts, use `≡` / `>_` — the app already uses glyph text like `⧉`, `↻`),
  - a `Label("●")` with classes `status-dot` + one of `dot-ok` (LIVE) / `dot-neutral` (IDLE) / `dot-bad` (ENDED).
    Add a listener on `h.stateProperty()` that swaps the dot class. **Remove that listener when the chip is rebuilt/removed**
    (hold the listener in a map or recreate chips and detach the old ones) to avoid leaks,
  - pod name label (ellipsis, max width ~160px), tooltip = `kind + " · " + subtitle`,
  - small `✕` button (style `icon-button`) -> `h.close()`.
  - Click on the chip body -> `h.focus()`. Middle-click -> `h.close()`.
- Right-aligned optional "Close all" button at the end of the bar when >= 2 windows.

### 4. Wire into `MainView`

- Field: `private final OpenWindows openWindows = new OpenWindows();`
- The bottom region is currently `setBottom(buildStatusBar())` (line ~448). Change it to a `VBox(new OpenWindowsBar(openWindows), buildStatusBar())`
  so the open-windows bar sits just above the status bar. Keep the `status-bar` style on the status bar itself.
- `detachLogs()` / `detachShell()`: pass `openWindows` into the constructors.
- In `shutdown()` (called on app exit): close every registered window (`new ArrayList<>(openWindows.windows()).forEach(Handle::close)`)
  *before* the existing cleanup, so streams/sessions are released cleanly instead of relying on `System.exit`.
- Also consider (small, optional): a chip click on a window whose pod no longer exists should still just focus it — no extra logic.

### 5. CSS (`src/main/resources/styles/app.css`)

Add, next to the existing `.status-bar` rules (~line 802). Match the existing palette (do not introduce a new
color scheme; reuse the same greys/borders as `.top-bar` / `.status-bar`):

```css
.open-windows-bar { -fx-background-color: #f6f8fa; -fx-border-color: #d0d7de transparent transparent transparent;
                    -fx-padding: 4 12 4 12; -fx-spacing: 6; -fx-alignment: center-left; }
.ow-chip { -fx-background-color: white; -fx-border-color: #d0d7de; -fx-background-radius: 12; -fx-border-radius: 12;
           -fx-padding: 2 6 2 8; -fx-spacing: 6; -fx-alignment: center-left; -fx-cursor: hand; }
.ow-chip:hover { -fx-background-color: #eaeef2; }
```

## Edge cases to handle

- **Main window closing** with detached windows open: handled by closing them in `shutdown()` (above).
- **Window closed by the user via the OS X button**: `setOnHidden` -> `unregister` -> chip disappears. Verify no duplicate unregister error.
- **Minimised window**: `focus()` must un-iconify first.
- **Same pod detached twice**: two chips with the same title is fine (separate sessions). Do *not* de-duplicate.
- **Stage not yet shown**: register in `show()`, not in the constructor, so a constructed-but-never-shown window never gets a chip.
- **Thread safety**: `OpenWindows` is FX-thread only. `state` updates in `LogWindow` come from callbacks that already go through
  `Platform.runLater` — keep it that way; do not set `state` from the stream thread.
- **Cluster/context switch in the main window**: detached windows keep their own `ctxName`; the chip tooltip shows it so users can tell them apart. No change needed.

## Acceptance checklist (manual, there is no UI test harness)

1. Open a pod's Logs, click Detach -> a chip appears in the bar above the status bar, dot green if following, grey if not.
2. Open a pod's Shell, Detach, Connect -> second chip, dot turns green on connect, grey on Disconnect, red if the remote closes it.
3. Click a chip while the window is behind/minimised -> window comes to front.
4. Click the chip's ✕ and middle-click -> window closes, chip disappears, log stream/exec connection is released (check `kubectl get` activity not needed; just confirm no exceptions in the console).
5. Close a window with its title-bar X -> chip disappears.
6. Close all windows -> the bar disappears completely (no empty strip).
7. Close the main window with 3 windows open -> app exits promptly, no stack traces.
8. Open ~12 windows -> the bar scrolls horizontally; the main window does not grow wider.
9. `mvn -q compile` passes; app launches.

## Suggested order of work

1. `OpenWindows` + `Handle` (compiles on its own).
2. Implement `Handle` in `LogWindow` and `ShellWindow` (state property + focus/close + register/unregister). Build.
3. `OpenWindowsBar` + CSS, then the `MainView` wiring and `shutdown()`.
4. Run through the checklist. Bump the version and the roadmap/readme as in previous releases (e.g. 1.27.0) only after the user confirms.

## Where this leaves the bigger idea

This registry is the foundation for a later "dock inside the main window": the same `Handle` could gain
`dockInto(Pane)` / `undock()` once the output-redirect layer exists (streams write into a node that can be
reparented between a `Stage` and a main-window tab). Do not start that now.
