# Changelog

All notable changes to KubeDesk are documented here.
This project adheres to [Semantic Versioning](https://semver.org/).

## [1.32.0] - 2026-12-27

### Added
- **Terminal mode in the kubectl console.** A **Command / Terminal** switch in the console header. Terminal
  mode is a real shell on your machine (PowerShell on Windows, your login shell on macOS/Linux), so
  `kubectl edit`, `exec -it`, tab completion and TUIs like k9s work. Plain `kubectl` there still follows
  the context and namespace selected in KubeDesk, live, without changing your kubeconfig. **↻ Restart**
  starts a fresh shell. On Windows it needs Windows 10 1809 or later; Command mode works everywhere.

### Changed
- **The kubectl console's output uses the same terminal as the pod Shell tab**: colours render, text can
  be selected with the mouse and copied with Ctrl+C, and a new **Copy** button copies everything. Long lines
  now wrap instead of scrolling sideways.
- The pod Shell tab, the detached shell window and the console now share one terminal component.
- Installers are about 4 MB larger (the terminal library), with only each platform's native files included.

### Fixed
- **Copy in the pod Shell tab** now copies the terminal's final screen after the session has closed, instead
  of an empty text.

## [1.31.5] - 2026-12-11

### Fixed
- **Update prompt never went away after installing 1.31.4.** The 1.31.4 build still reported itself as
  1.31.3, so the update check kept offering 1.31.4. The release build now fails if the app version and the
  release tag disagree.

## [1.31.4] - 2026-12-09

### Fixed
- **Linux taskbar icon**: the desktop entry now sets `StartupWMClass`, so the running window groups under
  the KubeDesk icon.
- **Unreachable clusters no longer hang**: explicit connect (60s) and request (30s) timeouts, with a single
  retry.

## [1.31.3] - 2026-12-08

### Fixed
- **Clusters using EC client keys** (k3s/k3d, some kind and Rancher Desktop setups) failed to connect with
  "JcaPEMKeyConverter is provided by BouncyCastle". BouncyCastle is now bundled.

## [1.31.2] - 2026-12-05

### Security
- **Bundled Java runtime updated** to address Java4Shell (CVE-2026-114938), an OpenJDK Base64 decoder flaw
  affecting Java 17.0.6 and later. Installers now bundle Temurin 21.0.13.1 or newer, and the release build
  fails if the JDK is older.

## [1.31.1] - 2026-12-04

### Changed
- **About dialog.** Now links to maislog.dev and the release notes, shows the Java, JavaFX and OS versions
  (handy for bug reports), and credits KubeDesk as a MaisLog developer tool.

## [1.31.0] - 2026-12-01

### Added
- **Multi-namespace view.** The new ☰ button next to the Namespace box lets you tick several namespaces and see
  them combined (like All namespaces, restricted to your pick). Works for the lists and Helm releases.
- **Richer Overview tab.** Kind-specific details (replicas, strategy, ports, node/IPs), condition chips,
  per-container cards (image, resources, probes, restarts, state), labels, annotations, owner, the pods of a
  workload as links, and recent events — each section with a copy button. A namespace chip in the details header.

### Changed
- **Actions are bound to the row's own namespace.** Delete, restart, scale, port-forward, seal, YAML, logs,
  shell and rollback now use a resource reference captured at click time, so in the combined views (and after
  changing the selector) they can never act on a different namespace than the row you chose. All-namespaces
  rows now have the full action menu instead of a read-only one.

## [1.30.3] - 2026-12-01

### Added
- **CronJob actions: Run now, Suspend, Resume.** On a CronJob's row menu and details Actions menu. **Run now**
  creates a Job from the CronJob's template (like `kubectl create job --from=cronjob/NAME`, owned by the CronJob and
  marked as a manual run) and works even while it is suspended. **Suspend / Resume** toggle `spec.suspend`
  (Suspend asks for confirmation; only the applicable one shows in the row menu). RBAC-aware.

### Fixed
- **Seal dialog: the Seal button could be off-screen.** On shorter displays the button was pushed below the
  visible area until the dialog was maximized. It now also sits next to **Attach a file…** / **Insert example**
  and is pinned in the dialog's button bar, and the dialog sizes itself to the screen.

## [1.30.2] - 2026-11-30

### Added
- **Delete a SealedSecret.** SealedSecrets now have Delete in the row, details and right-click menus (still
  RBAC-aware). The confirmation notes that the Secret the controller unsealed from it is normally removed too.
  The other CRD-backed kinds stay read-only.
- **"Managed by" column on Secrets.** Secrets created by the Sealed Secrets controller (they carry an owner
  reference to their SealedSecret) are marked `🔒 SealedSecret`, so the pair is easy to tell apart.

## [1.30.1] - 2026-11-27

### Added
- **Health scan covers cert-manager and External Secrets.** Certificates that are not Ready (or can never be,
  because their Issuer is missing), already expired, or expire within 14 days; Issuers / ClusterIssuers that
  aren't Ready; ExternalSecrets that fail to sync; and SecretStores / ClusterSecretStores that aren't Ready.
  Only runs when the CRDs are installed.
- **"not found" on dead references.** In the Status tab, a Certificate / CertRequest whose Issuer doesn't exist,
  or an ExternalSecret whose store doesn't exist, now says so (and isn't a clickable link) instead of leaving you
  to guess why it isn't Ready.

## [1.30.0] - 2026-11-27

### Added
- **cert-manager support (read-only).** Certificates, CertRequests, Issuers and ClusterIssuers appear under
  **Config**, only on clusters that have the cert-manager CRDs. Certificates list with Ready, Secret, Issuer and
  time to expiry. The **Status** tab shows every condition with its reason and message (e.g. "Issuing
  certificate as Secret does not exist"), the issuer and the Secret holding the key pair (with its key count),
  not-before / expires / renews-at, revision and DNS names.
- **External Secrets Operator support (read-only).** ExternalSecrets, SecretStores and ClusterSecretStores
  appear under **Config**, only when `external-secrets.io` is served (both `v1` and `v1beta1`). ExternalSecrets
  list with Ready, store, target Secret, refresh interval and last sync. The **Status** tab shows the sync
  condition and message, the store it reads from, the Secret it creates (key count, or "not created yet"),
  last refresh and the key mappings. Secret values are never read.
- Delete and editing are off for these kinds, like the other CRD-backed views. Both modules are built on the
  shared CRD layer, so further families plug in the same way.

## [1.29.3] - 2026-11-24

### Fixed
- **Pods that are Running but not Ready no longer look healthy.** A pod whose containers fail their readiness
  probe (e.g. `0/1 Running`) was shown with a green "Running" chip. The **Ready** column is now a coloured chip
  (green all ready, amber partly ready, red none ready; finished Completed/Succeeded pods stay neutral), and the
  **Status** chip of a Running pod takes that colour when it isn't fully ready. Ready chips also apply to
  Deployments, StatefulSets and other kinds with an `n/m` Ready column.
- The Overview's pod-health donut and **Pods** tile counted such pods as running. They now get their own orange
  **Not ready** slice, and the tile reports e.g. "2 not ready".

## [1.29.2] - 2026-11-24

### Changed
- **Faster, lighter Overview.** Kubernetes connections are now reused per context instead of being rebuilt
  (kubeconfig parse, TLS handshake, exec-auth plugin) on every call; the cluster-wide pod list used for
  resource requests is cached for a minute; the Overview no longer fetches nodes and capacity twice on load;
  the live CPU/memory charts update incrementally instead of rebuilding every sample; and metrics sampling
  pauses while the window is minimised.

## [1.29.1] - 2026-11-23

### Changed
- Release downloads now have self-describing names: `KubeDesk-<version>-<os>[-<arch>].<ext>`, e.g.
  `KubeDesk-1.29.1-windows.msi`, `KubeDesk-1.29.1-macos-arm64.dmg`, `KubeDesk-1.29.1-linux-amd64.deb`,
  `KubeDesk-1.29.1-linux-x86_64.rpm` (the portable zip is `…-windows-portable.zip`).

## [1.29.0] - 2026-11-23

### Added
- **➕ New Secret…** in the Secrets pane: create a Secret from a form instead of YAML. Name, namespace
  (pre-filled), type, and key/value rows with masked values (**Show values** toggle), **📎 Attach file…** for
  binary/multi-line values and **📋 Paste .env…** to add many entries at once. Live validation keeps
  **Create Secret** disabled until the form is valid and shows the reason inline. Applying an existing name
  updates that Secret.

## [1.28.0] - 2026-11-22

### Added
- **SealedSecrets pane tools.** The SealedSecrets list now has **🔒 Seal…** (create a new SealedSecret) and
  **⇄ Base64…** in the top bar, like the Secrets pane.
- **Re-seal / edit…** row action on a SealedSecret: pre-fills the Seal dialog from the controller-unsealed
  Secret of the same name (falls back to an empty dialog if it can't be read).
- **🔑 Seal cert…** — fetch the controller's public sealing certificate (like `kubeseal --fetch-cert`) with
  its expiry and SHA-256 fingerprint; copy it or save it as a `.pem` for offline / CI sealing.

## [1.27.0] - 2026-11-22

### Added
- **Open-windows bar.** Detached log and shell windows now appear as chips in a bar above the status bar of
  the main window: kind icon, pod name and a state dot (green live / grey idle / red ended). Click a chip to
  bring that window to the front (restoring it if minimised); ✕ or middle-click closes it; **Close all**
  appears when two or more are open. The bar is hidden when nothing is detached, scrolls horizontally when
  there are many, Detaching a pod's logs (or shell) that is already detached just focuses the existing window — one per view per pod — and closing the main window now releases every detached stream and shell cleanly.

## [1.26.0] - 2026-11-22

### Added
- **SealedSecrets view (read-only).** Under **Config**, next to Secrets, whenever the Bitnami Sealed Secrets
  controller is installed in the cluster. The list shows name, type, number of keys, scope (strict /
  namespace-wide / cluster-wide), **Synced** and age. The **Status** tab shows the controller's conditions with
  their reason and message (so you can see *why* a SealedSecret didn't decrypt, for example "Resource already
  exists and is not managed by SealedSecret"), the Secret it creates (and whether it exists yet), and the
  names of the encrypted keys. Encrypted values are never displayed. Built on the same CRD layer as the
  Gateway API kinds, so the entry only appears on clusters that have the CRD.
## [1.25.0] - 2026-11-21

### Added
- **Log severity filter.** A **Level** menu in the Logs toolbar (and the detached log window) detects each
  line's severity (ERROR / WARN / INFO / DEBUG / TRACE) from common formats: Spring/logback, JSON
  (`level` / `severity`), logfmt, nginx `[error]`, glog, uvicorn. Tick levels to show, or use the quick picks
  **Errors only** and **Warnings and above**. Each level shows a live count. Stack-trace lines stay attached
  to the error above them. The "showing X of Y" counter reflects the level choice too.
- **Heavy-log protection.** When a followed log floods (about 500+ lines/s, or 20,000+ lines held), KubeDesk
  keeps only the latest 5,000 lines, drops the oldest, and updates the screen a few times a second so the
  app stays responsive. An amber banner explains this and offers **Errors only**, **Pause / Resume** and
  **Raw view** (all filtering off). While heavy, a level or text filter is applied as lines arrive, so an
  errors-only view reaches much further back than the last few seconds of the flood.

### Fixed
- Following with a filter on no longer yanks you back to the bottom or drops your text selection on every new
  chunk: the view only redraws when something visible changed, and keeps your scroll position when you've
  scrolled up.
## [1.24.0] - 2026-11-21

### Added
- **Gateway API support (read-only).** GatewayClasses, Gateways, HTTPRoutes and GRPCRoutes appear under
  **Network**, only on clusters that have the Gateway API CRDs. They list with the columns you'd expect
  (controller, class, address, listeners, hostnames, gateways, backends, Accepted / Programmed) and have YAML
  and Events like any other kind. Delete and editing are off for these kinds.
- **Status tab** for them: every condition with a ✓ / ✗ / ? mark, reason and message (so you can see *why* a
  route isn't accepted or a backend didn't resolve), and clickable relations: a Gateway's class, listeners
  (with attached-route counts), attached routes and TLS secrets; a route's parent gateways (and whether each
  accepted it) and backends.
- **Topology** now includes Gateway → HTTPRoute → Service edges. The Gateway column only appears when the
  namespace has Gateways.

### Changed
- Internally, CRD-backed kinds go through a small reusable layer (`service/crd`), so more CRD families can
  be added without touching the core switches.
## [1.23.2] - 2026-11-21

### Fixed
- **Logs → Previous** on a container that has never restarted showed a raw `400 previous terminated container ... not found` error. It now shows the friendly "has not restarted yet" message (Logs tab and detached log window).

## [1.23.1] - 2026-11-21

### Changed
- The Shell mode toggle is now **Terminal / Simple** (was TTY / Console), with Terminal the default.
- The Detach tooltip says what it does: it opens a separate shell session in its own window.

### Fixed
- CSS warnings at startup from the Shell mode toggle's styling.

## [1.23.0] - 2026-11-21

### Added
- **Real terminal in the pod Shell tab.** Terminal (TTY) is now the default: a live prompt, bash history and arrow
  keys, Tab completion, Ctrl+C / Ctrl+L, and full-screen programs (`vim`, `top`, `less`) with colours,
  256-colour and true-colour output. The terminal fits itself to the window and tells the pod its size,
  so it redraws correctly on resize.
- **Select and copy.** Drag to select (double-click for a word), Ctrl+C copies when text is selected
  (otherwise it still sends ^C), Ctrl+Shift+C also copies, Ctrl+V / Shift+Insert / right-click pastes.
  Mouse-wheel scrollback of up to 5000 lines.
- **Detach the shell** into its own window (**⧉ Detach**), keeping its own session. A **Simple** mode
  (whole lines, no TTY) is still one click away.

### Changed
- The Shell toolbar wraps onto a second row on narrow windows; the long mode note moved into tooltips.
- TTY sessions try `bash` first (history and line editing), then `sh`.
- When a shell session ends, its last screen stays visible with a "[session closed]" line.

### Fixed
- Typing didn't register in the first TTY builds (letters arrive as typed-character events, not key presses).
- Multi-byte characters split across network chunks no longer turn into `�`.
- Keystrokes and pastes are sent off the UI thread, so a large paste can't freeze the window.
- The detached shell window now fills the window, and no longer leaves a background thread running after
  it closes.

## [1.22.0] - 2026-11-21

### Changed
- **Pod Logs tab, clearer toolbar.** Controls are grouped (what / how / actions) with dividers;
  Follow, Clear and Detach are now labeled buttons instead of bare icons.
- A **● live / ● ended** indicator shows whether the Follow stream is really connected, and Follow
  un-ticks itself when the stream dies.
- The line filter has a ✕ clear button and a "showing X of Y" count.
- An empty pod shows "No log lines for …" instead of a blank view.
- Same improvements in the detached log window.

## [1.21.1] - 2026-11-17

Re-release of 1.21.0. Its macOS (`.dmg`) and Windows portable (`.zip`) builds didn't publish, so
this one ships all five packages. Everything in 1.21.0 is included: Deployment rollout history and
rollback, Helm rollback, ReplicaSets, the Pod Shell connect fixes, the ⚙ Settings button, and the
details pane following the selection.

### Fixed
- Release build: the macOS job failed on a release-notes step.
- Release notes: the unsigned-app notice is now at the end.

## [1.21.0] - 2026-11-17

### Added
- **Deployment rollout history + rollback.** Deployments get a **History** tab, the
  `kubectl rollout history` view: every revision with its change-cause, images, pod count and age, the
  running one marked ●. Select a revision to see a color-coded diff of its pod template against what's
  running, then **↶ Roll back to revision N** (`kubectl rollout undo --to-revision=N`). It's also on the
  Deployment right-click menu as **Rollout history / rollback…**.
- **Helm rollback, no CLI.** In a Helm release's **History** tab, **↶ Roll back to revision N** (or
  right-click a revision) does what `helm rollback` does. First it **dry-runs on the server** and shows
  the plan (which objects it will create, update and delete, and which it keeps because of
  `helm.sh/resource-policy: keep`). On confirm it writes the new revision, applies the target manifest
  as a 3-way merge (fields added by others, such as an HPA, survive), and marks the previous revision
  superseded. Chart hooks aren't run; the confirmation warns when a chart has them.
- **ReplicaSets** as a resource kind (Workloads), with owner and rollout revision columns.
- **⚙ Settings button** in the toolbar, and **Settings…** in the command palette. It used to be only
  under ☰, where people missed it.

### Fixed
- **Details pane follows the selection.** With the details pane open, clicking another row (or moving
  with ↑/↓) used to leave the pane on the old resource until you double-clicked. It now switches to the
  newly selected resource and stays on the tab you were on (e.g. History, Logs).
- **Pod Shell: no more "is it connected?"** The shell runs without a TTY, so there's no prompt, and the
  tab used to sit on "Connecting…" with no feedback. It now waits until the shell actually answers and
  then says **✓ Connected (/bin/sh)** with a hint to type a command. Connecting no longer freezes the UI.
- **Shell works on more images.** If `/bin/sh` isn't there, it tries `/bin/bash` and then `/busybox/sh`
  (distroless `:debug`). When there's no shell at all, it says so and suggests `kubectl debug`.
- **Shell errors you can act on.** Missing `pods/exec` RBAC (with the `kubectl auth can-i` command to
  check it), a container that isn't running, a pod that's gone, or a proxy/VPN blocking the WebSocket
  upgrade now each get a plain explanation. The raw error is still shown underneath.

## [1.20.1] - 2026-11-17

### Fixed
- **Search box now filters the Health and Events views.** The top search box only ever filtered the
  resource table and the Helm releases list; on the **Health** and **Events** screens, typing in it did
  nothing (it was filtering the hidden resource table). It now filters whichever list view is active —
  resource table, Helm, Health, or Events — and is correctly a no-op on the Topology graph and Overview
  charts.

### Added
- **Filter banner above the grid.** Whenever a filter is narrowing the list — a text search and/or a
  "Show pods" workload filter — a banner now appears above the grid naming the active filter, showing the
  **shown-of-total** count, and offering a **✕ Clear filter** button that drops all filters at once. It
  hides automatically when nothing is filtering.

## [1.20.0] - 2026-11-16

### Added
- **Three new local "paste-and-go" tools**, each a contextual toolbar button (also in the command
  palette), in the spirit of the Base64 tool — everything runs on your machine, nothing is sent anywhere:
  - **`🎫 JWT…` (Secrets toolbar)** — decode a JWT (service-account / bearer token): header, claims, and a
    human read of `exp` / `iat` / `nbf` with a valid / expired badge. Signature isn't verified (that needs
    the signing key); this is for seeing what a token says without pasting it into jwt.io.
  - **`🔐 Cert…` (Secrets toolbar)** — inspect an X.509 certificate from PEM (or a Secret's base64
    `tls.crt` / `ca.crt`): subject, issuer, SANs, serial, signature algorithm, and **days until expiry**
    with a warning under 30 days.
  - **`⏰ Schedule…` (CronJobs toolbar, and right-click a CronJob → *Explain schedule…*)** — explain a cron
    expression in plain English and list the **next 5 run times**. Shown in UTC *and* your local zone,
    since Kubernetes runs CronJobs in UTC unless `spec.timeZone` is set. Supports ranges, steps, lists,
    month/day names, and the `@hourly` / `@daily` / `@weekly` / `@monthly` / `@yearly` macros.

## [1.19.1] - 2026-11-16

### Added
- **kubectl console: one-click `grep` → `findstr /i` on Windows.** The console runs commands through
  `cmd /c`, which has no `grep`, so `… | grep foo` fails with "'grep' is not recognized". When the
  input contains a `grep` token (Windows only), a `💡 grep → findstr /i` chip now appears in the header
  row; clicking it rewrites `grep` / `grep -i` to `findstr /i` in place. Other grep flags (`-v`, `-E`,
  `-A/-B/-C`) are left untouched rather than mistranslated, so you stay in control.

## [1.19.0] - 2026-11-16

### Added
- **Base64 encode / decode tool.** A new `⇄ Base64…` button on the **Config → Secrets** toolbar (and a
  "Base64 encode / decode…" command-palette entry) opens a small local converter: encode text to Base64,
  or decode a Secret's Base64 value back to plaintext. Everything runs on your machine — it's the safe
  place to read a secret value instead of pasting it into an online decoder. Decoding tolerates pasted
  whitespace/newlines, flags invalid Base64, and notes when the bytes are binary rather than text. The
  Secret view itself still shows values Base64-encoded, exactly as Kubernetes stores them.

## [1.18.3] - 2026-11-16

### Fixed
- **Sealed Secrets: the "find the controller" hint now matches your OS.** When the controller Service
  can't be auto-discovered (e.g. listing Services is RBAC-denied), the suggested command was always the
  Unix `kubectl get svc -A | grep -i sealed`, which fails in Windows `cmd`/PowerShell ("grep is not
  recognized"). On Windows the hint now shows `kubectl get svc -A | findstr /i sealed`.

## [1.18.2] - 2026-11-16

### Fixed
- **"Seal as SealedSecret…" now shows when right-clicking a Secret in the main Secrets list.** The
  context-menu item was only wired into the Health-findings table, so right-clicking a Secret in the
  normal **Config → Secrets** list never offered it (despite the 1.18.0 notes saying it would). It is
  now in the row menu for Secrets, alongside the existing toolbar button and command-palette entry.

## [1.18.1] - 2026-11-16

### Added
- **Hover crosshair tooltip on Overview charts.** Hover over the live cluster CPU or memory chart to
  see a crosshair (vertical + horizontal lines) with a dot that smoothly tracks the graph line. The
  tooltip shows the exact time (HH:mm:ss) and the interpolated metric value at the hovered position.

## [1.18.0] - 2026-11-15

Adds a **Sealed Secrets** generator — encrypt secret values into a commit-safe `SealedSecret` without the `kubeseal` CLI.

### Added
- **Seal a Secret (Bitnami Sealed Secrets), no `kubeseal` needed.** From **Config → Secrets** (a `🔒 Seal…`
  toolbar button, the command palette, or right-click a Secret → **Seal as SealedSecret…**), turn plaintext
  values into an encrypted `SealedSecret` manifest that's safe to commit to Git. Encryption happens locally
  against the controller's public certificate — the plaintext never leaves the machine. Copy, save to a
  `.yaml`, or apply it in-app.
- **kubeseal-style by default.** Paste a plain `Secret` manifest into one box and get the `SealedSecret` in
  the other (with a draggable divider between them); or switch to a simple form. Right-clicking an existing
  Secret pre-fills the form from its current keys/values (binary values kept as-is).
- **Auto cert discovery.** The controller is found automatically (common names across `kube-system` /
  `sealed-secrets` / `sealed-secrets-system`, the standard controller labels, or any `*sealed*` Service),
  with editable controller name/namespace and a paste/load-PEM fallback for clusters where the API proxy is
  denied. Scope (strict / namespace-wide / cluster-wide) and Secret type are selectable under **Advanced**.

### Notes
- Crypto is byte-compatible with `kubeseal` (AES-256-GCM session key + RSA-OAEP-SHA256, scope as the OAEP
  label). The controller's self-signed cert carries an empty DN, which Java's `CertificateFactory` rejects,
  so — like `kubeseal` — KubeDesk reads the public key out of the certificate without validating it.

## [1.17.0] - 2026-11-08

Adds a **Run script** action to the pod Shell tab for running multi-line scripts reliably.

### Added
- **Run multi-line scripts on a pod without them breaking.** The Shell tab's single-line input mangles a
  pasted multi-line script (a `TextField` drops the newlines, and feeding code line by line into an
  interactive `/bin/sh` wrecks indentation, blank lines and quoting). The new **Run script…** button opens
  a paste box plus a **Pipe into:** field where you name the interpreter (`python3 -`, `sh`, `node`, …).
  The script is base64-encoded locally and piped straight into that command on the pod
  (`… | base64 -d | python3 -`), so its bytes never touch the shell parser — indentation, quotes, `$` and
  backticks all survive intact. The dialog is pre-filled with an example so the shape is clear.

### Notes
- Requires `base64` on the pod (present on busybox and most images; absent on strict distroless) — a guard
  reports this clearly instead of hanging. Still non-TTY: scripts that prompt for interactive input won't work.

## [1.16.1] - 2026-11-07

Fixes the namespace dropdown in the Helm view.

### Fixed
- **The namespace dropdown now reloads the Helm releases list.** Changing the namespace (or switching to
  **All namespaces**) while viewing Helm releases quietly refreshed the resource table instead of
  re-querying releases, so the list never updated. It now reloads the releases for the chosen namespace.

## [1.16.0] - 2026-11-07

Adds live cluster metrics charts to the Overview, plus a Settings dialog to configure them.

### Added
- **Live infrastructure metrics on the Overview.** Two live line charts — **Cluster CPU demand** and
  **Memory allocation** — poll the Metrics API while the Overview is open and build a rolling window
  client-side (metrics-server keeps no history). Honest empty-state when metrics-server isn't present.
- **Settings dialog** (**☰ → Settings…**). A home for app-wide preferences, starting with the metrics
  charts: enable/disable, sample interval (5s/10s/30s), rolling window (5m/15m/1h), and an optional
  **keep history across restarts** that persists samples to `~/.kubedesk` so the chart refills on
  relaunch. Changes apply live.

### Fixed
- **High CPU / fan spin from the new charts.** Plotting epoch timestamps directly on a JavaFX
  `NumberAxis` made it thrash tick/layout every frame; the charts now plot relative time (wall-clock
  labels reconstructed in the formatter) with minor ticks disabled.

## [1.15.0] - 2026-11-07

Adds a read-only **Helm** view, plus two cross-cutting UX fixes.

### Added
- **Helm releases (read-only).** A new **Helm** section lists Helm 3 releases (latest revision each),
  read straight from Helm's release Secrets in the cluster — no `helm` CLI required. The global search
  box filters the list, and the detail pane (closable) has tabs: **Overview / Changes / History /
  Values / Manifest / Notes**.
- **Helm "Changes" tab — see what changed between revisions.** Pick two revisions (defaults to
  *previous → latest*) and get both a **plain-English settings diff** (added / removed / changed values,
  color-coded) and a **color-coded, copyable unified diff of the rendered manifest** (Copy-all button or
  Ctrl+C). Only the default Secret storage backend is covered.

### Changed
- **Age/date columns sort by real elapsed time** in every view (resource tables, Events, Helm) — so
  `2d` now sorts before `24d` instead of lexicographically. Applies to Age, Updated, Last Seen, and
  Last Schedule.
- **More compact left sidebar** so the new Helm section is visible without scrolling (tighter nav-row
  padding, section spacing, and logo gap; no change to font sizes).

## [1.13.2] - 2026-10-31

A fix release, with the MCP diagnostic changes made alongside it.

### Fixed
- **Quieted benign fabric8 watch log noise.** Closing a client with an active watch (context switch, or a
  reconnect during an API-server blip) could log a `RejectedExecutionException` at ERROR from fabric8's
  own thread. A new `simplelogger.properties` silences the watch managers responsible; re-enable them
  when debugging watch/reconnect issues.
- **MCP `health_scan` all-namespaces no longer hangs on one slow namespace.** Each namespace gets its own
  timeout and the scan honors an overall deadline, so a forbidden/unreachable/slow namespace is recorded
  in `namespacesFailed` and the rest still return as partial results.

### Added
- **MCP: whole-cluster health scan.** `health_scan` gains `allNamespaces: true` — one call scans every
  visible namespace, each finding tagged with its namespace.
- **MCP: `cluster_overview` tool.** The Overview dashboard's capacity — node count and CPU/memory as
  requested · used · allocatable with a utilization % — returned as data for an agent.
- **MCP: `events` tool.** Recent namespace Events (FailedScheduling, OOMKilled, probe failures,
  back-off, evictions), newest first, with a `nameContains` filter — the primary "why" signal.
- **MCP: `pod_logs` gains `previous`, `timestamps`, and `grep`.** `previous` returns the prior crashed
  container instance (the key to a CrashLoopBackOff); `grep` filters lines server-side.

### Changed
- **MCP: richer "High restarts" finding.** Now reports the restart count plus the pod's age, the average
  rate, and the previous instance's exit code/reason and when — and rises to CRITICAL for a frequent,
  recent crashloop while occasional restarts stay a warning (so "16 in 2h" reads differently from
  "16 over 51d").
- **MCP: `describe_yaml` strips `metadata.managedFields`** from its output (the UI YAML tab is
  unchanged) — large, non-actionable server-side-apply bookkeeping an agent never needs.

## [1.13.1] - 2026-10-31

### Changed
- **Toolbar: search + actions pinned right.** The top bar now keeps cluster identity and the
  Context/Namespace selectors on the left (still wrapping on a narrow window) and right-aligns Search,
  refresh, the live toggle, port-forwards, and the ☰ menu.
- **Overview lists are clickable deep-links.** Clicking an **Unhealthy pod** — or a **Warning event**'s
  object — jumps to that resource's list with the row selected and its details open (Events tab). A
  warning event whose object isn't a browsable kind falls back to the full Events view.
- **Overview row accents.** Each Overview row gets a colored left bar so the lists are distinct at a
  glance: red for unhealthy pods, amber for warning events, neutral for nodes.

### Fixed
- Warning-event rows showed a clickable (hand) cursor but did nothing — they now deep-link.

## [1.13.0] - 2026-10-31

### Added
- **Cluster capacity on the Overview.** A new **Capacity** panel shows CPU and memory as *requested*
  and *used* against the cluster's total allocatable — each a labeled meter (`2.10 / 24  (9%)`) with a
  fill bar. Requests come from the running pods' container specs; live usage comes from the Metrics API
  (metrics-server), with a clear note when it isn't installed (requested still works without it).
- **Per-node usage on the Overview.** A **Nodes** panel beside Capacity lists each node with its status
  and live **CPU% / Mem%** of allocatable; click a row to open the node's details. The full **Nodes**
  resource list also gains **CPU** and **Mem** columns.
- **Traffic-light utilization.** Capacity bars/values and node CPU/Mem percentages are colored by load —
  **green** under 75%, **orange** 75–90%, **red** at 90%+ — a consistent at-a-glance health cue.

### Changed
- **Overview layout.** Capacity and Nodes sit side by side (half width each) above the Unhealthy-pods
  and Warning-events lists.
- **Registering/switching a cluster lands on its Overview.** Loading a kube.conf, or hitting **Switch**
  in the cluster editor, now opens the Overview and populates it — previously it could stay on the old
  view, so the summary (and its unhealthy-pods list) didn't appear until you clicked Overview yourself.

## [1.12.0] - 2026-10-31

### Added
- **Cluster rail + multi-kubeconfig.** A colored avatar per cluster runs down the left edge, with the
  active one highlighted. **Left-click** switches the whole UI to that cluster and opens its Overview;
  **right-click** opens a per-cluster editor (label, color, environment, Hide, Forget). The **＋** at the
  bottom *adds* a kube.conf (instead of replacing), so clusters from several config files are aggregated
  in the rail — one active at a time; each remembers its source file. The rail collapses, and clusters
  can be hidden (reversibly) or a loaded file forgotten (KubeDesk only — your kube.conf is never edited).
- **Per-cluster environment + colors.** Tag a cluster `DEV` / `DEMO` / `STAGING` / `PROD` (auto-inferred
  from the context name when not set, matched on whole words), which colors its avatar — **green / orange
  / amber / red** — plus a thin **accent strip across the top of the window** in the active cluster's
  color, an at-a-glance "which cluster am I on" (and a red "you're in PROD") cue.
- **Overview dashboard.** A new **Overview** view (top of the sidebar) with a cluster header, stat tiles
  (Pods, Warnings, Deployments, Nodes, Namespaces — each clickable to jump), and compact Unhealthy-pods
  and Warning-events lists, all from data KubeDesk already computes.
- **Command palette covers clusters.** `Ctrl`/`Cmd`+`P` now lists every cluster (across all loaded
  configs), searchable by context name, custom label, and environment, plus the Overview view.

### Changed
- **Layout: no more full-width top bar.** The brand moves into the sidebar and the context/namespace/
  search/live/menu controls become a wrapping toolbar above the content — more vertical room, and the
  controls share a consistent height.
- **Status-bar errors no longer linger.** An error now auto-clears back to "Ready." after ~15s (and is
  replaced the moment any new status arrives), instead of staying red indefinitely.
- **Logs: the Detach button moved** to the end of the toolbar.

## [1.11.0] - 2026-10-31

### Added
- **Filter log lines.** A case-insensitive "Filter lines" box on the Logs tab (and detached log
  windows) shows only matching lines. The full log is kept in the background, so Copy and Save still
  capture everything, not just the filtered view.
- **Previous container logs.** A **Previous** toggle shows the prior, terminated container's logs
  (`kubectl logs --previous`) — the way to see why a crashed/restarted pod died. It disables Follow
  while on, since a dead container can't stream.
- **Timestamps toggle.** Prefix each log line with the server's timestamp; works both one-shot and
  while following.
- **Clear and Wrap controls.** A **⌫ Clear** button empties the view (the stream keeps appending after),
  and a **⤶ Wrap** toggle wraps long lines.
- **Pod-status dot in the log header.** A colored dot (green Running / amber Pending / red failing)
  reflects the pod's phase, mirroring the table's status chips.

## [1.10.1] - 2026-10-30

### Changed
- **Log follow stays put when you scroll up.** While following, the view now only auto-scrolls when
  you're already at the bottom — scroll up to read and new lines append silently below instead of
  yanking you down. A **↓ Jump to latest** pill appears while you're scrolled up (click it, or scroll
  back to the bottom, to re-pin). Applies to both the Logs tab and detached log windows.
- **Tidier Logs toolbar.** The refresh, follow, detach, copy and save buttons now share a consistent
  height, and the toolbar wraps onto a second line on a narrow window instead of clipping.

## [1.10.0] - 2026-10-30

### Added
- **Live log follow (`kubectl logs -f`).** The Logs tab gains a **▶ / ⏸** Follow button: instead of
  re-pulling a fixed tail with refresh, it streams new lines live as the container emits them, with
  auto-scroll. Following persists as you switch between pods, so you can leave it running through a
  rollout. Backed by a new `ClusterService.followLogs(...)` over the same API (no `kubectl`).
- **Detachable log window.** A **⧉ Detach** button pops the current pod's logs into a standalone
  window that keeps streaming on its own while you work in the main window — ideal for watching a
  deploy on a second monitor. It carries over the current container, tail size and follow state, you
  can open several at once (one per pod/container), and each frees its connection when closed.

### Changed
- **Internal: one shared cluster connection.** The `ClusterService` is now created once by the app
  and injected into the UI (rather than constructed inside it), and the kube.conf file controls moved
  onto the `ClusterService` interface. This is what lets the detached log windows share a single
  connection; no user-visible change.

## [1.9.0] - 2026-10-30

### Added
- **Command palette (`Ctrl`/`Cmd`+`P`).** A keyboard-driven quick-switcher: press `Ctrl`/`Cmd`+`P`,
  type to fuzzily filter across **contexts, namespaces, resource kinds, and views** (Health / Topology
  / Events), then ↑/↓ and `Enter` to jump there. It removes the app's most repeated gesture — hunting
  the context/namespace boxes and the sidebar with the mouse. Navigation-only for now; it reuses the
  existing selection handlers.

### Changed
- **MCP `describe_yaml` redacts Secret values.** Fetching a Secret over the MCP server previously
  returned the full manifest including the base64-encoded `data`/`stringData` values — the secret
  material itself. Those values are now replaced with `<redacted>` for agents (keys, type and
  structure are kept); KubeDesk's own YAML view is unchanged. Secret *listings* already showed only a
  key count, so they were never affected.

## [1.8.0] - 2026-10-30

### Added
- **Live mirror of the MCP agent's activity.** When an AI agent calls a read tool, KubeDesk now
  reflects it in the running window: a `🤖 agent · …` line in the status bar, and — with **Follow
  agent** on (default) — the UI reveals what the agent read, switching namespace/kind and opening the
  resource's **YAML** or **Logs** tab so you watch the agent work. The **☰ → MCP server…** panel gains
  a live **Recent activity** list of recent calls.
- **Apply handoff for agents.** The server's `initialize` response now tells the agent it is read-only
  and how a change actually reaches the cluster — by producing ready-to-apply YAML and pointing the
  user at the blue **+ Create** button (or a resource's **YAML → Apply**). The server stays strictly
  read-only; this just lets an agent be useful about writes without pretending it applied them.

### Changed
- **The MCP panel states its access level.** A `READ-ONLY` badge sits beside the power toggle, and a
  locked **Read-only ⇄ Read & write** switch makes the scope explicit — the write side is disabled
  until write tools (with their in-UI confirmation gate) exist.

## [1.7.0] - 2026-10-29

### Added
- **Experimental MCP server for AI agents.** KubeDesk can expose an embedded, **read-only**
  [Model Context Protocol](https://modelcontextprotocol.io) server (**☰ → MCP server…**) so an AI agent
  such as Claude can inspect your cluster over the same API the UI uses — **no `kubectl` required**. It
  speaks Streamable HTTP, binds **loopback only** (`127.0.0.1`, default port `7865`), and is **off by
  default**. Five read-only tools reuse the existing `ClusterService`: `health_scan`, `list_namespaces`,
  `list_resource`, `describe_yaml`, and `pod_logs` — context and namespace default to the current UI
  selection, and results are kept compact (server-side filters, capped log tails) to save the agent's
  tokens. A small panel with a power toggle shows the endpoint to paste into `claude mcp add`.
  Dev/testing use only; write actions (behind an in-UI confirmation) and a live in-UI mirror of the
  agent's view are planned.

## [1.6.1] - 2026-09-28

### Added
- **Copy buttons on Logs and Events.** The details panel's **Logs** and **Events** tabs get a **Copy**
  button in their toolbar (like Overview's **Copy all**) that puts the whole current text on the clipboard
  and confirms the line count in the status bar. The Events tab also gains a **refresh** button, so you
  can re-pull events without reopening the resource.

## [1.6.0] - 2026-09-06

### Added
- **Restart a pod.** Pods gain a **Restart (recreate)** action — in the table row menu, the topology /
  health context menus, and the details **Actions** menu. Kubernetes has no restart verb for pods, so this
  deletes the pod and lets its controller (ReplicaSet, StatefulSet, DaemonSet, Job) create a fresh
  replacement; the confirmation says so, and points to **Restart (rollout)** on the Deployment for a
  no-downtime restart of every replica. The action is hidden for *bare* pods (no controller — nothing would
  recreate them) and refused server-side as a second guard, and it follows the same RBAC gating as Delete.

## [1.5.1] - 2026-07-17

### Fixed
- **kubectl console now finds a kubectl next to the app.** The console previously ran a bare `kubectl`,
  so it only worked when kubectl was on the system `PATH` — a frequent miss on VDIs and packaged installs,
  where a `PATH` edit doesn't reach the already-running launcher. KubeDesk now resolves the binary in
  order: a `KUBEDESK_KUBECTL` env var (or `-Dkubedesk.kubectl=…` property) override, then a
  `kubectl`/`kubectl.exe` shipped next to the app (or a sibling/parent `bin/`), then the system `PATH` as
  before. Drop your own kubectl next to KubeDesk and the console works without touching `PATH`. No binary
  is bundled with the distribution.

## [1.5.0] - 2026-07-12

### Added
- **Embedded kubectl console.** A new **kubectl console** (☰ menu, or **Ctrl/Cmd+K**) opens a terminal
  drawer at the bottom of the window that runs *your own* `kubectl`. The active **context**, **namespace**,
  and **kubeconfig** are auto-injected on every command, so what you run always matches what's selected in
  the UI — type just the args (e.g. `get pods -o wide`). Output streams live with a **Stop** button for
  `-f`/`-w` commands, **↑/↓** command history, and selectable/copyable text. Commands run through the
  system shell, so pipes and redirects (`| grep`, `| jq`, `> file`) work. It defers to you when you type an
  explicit `-n`/`--all-namespaces`/`--context`. This is a command-runner, not a full TTY — interactive
  commands (`kubectl edit`, `exec -it`) still belong in the pod **Shell** tab; if `kubectl` isn't on your
  PATH the drawer says so (KubeDesk's own actions don't need it).

## [1.4.0] - 2026-07-06

### Added
- **Events view.** A new **Events** entry in the sidebar shows the namespace's event stream — the
  practical "namespace log" — as a table (Type, Reason, Object, Count, Last Seen, Message), most-recent
  first. **Warning** rows are tinted so problems stand out. This is where the reason for a failing pod,
  a scheduling issue, or an image-pull error usually shows up, all in one place.
- **Live pod metrics charts.** The pod details panel gains a **Metrics** tab with live **CPU** and
  **Memory** line charts that poll the Metrics API (every 10s, summed across containers) and plot usage
  over time — a quick read on whether a pod is climbing toward its limits. Requires metrics-server in
  the cluster; the tab notes when metrics aren't available.

## [1.3.1] - 2026-07-05

### Added
- **Proactive RBAC awareness.** On each namespace change, KubeDesk runs a `SelfSubjectRulesReview`
  (like `kubectl auth can-i --list`) and adapts the UI to your permissions: resource kinds you can't
  **list** are hidden from the sidebar (with their section header), **Delete / Scale / Restart** are
  disabled when you lack the verb, and **+ Create** is greyed out when you can't create. It **fails
  open** — if permissions can't be determined (or in all-namespaces mode), everything is shown and
  enabled, so nothing you can actually use is ever hidden. Broad/admin tokens see no change.

## [1.3.0] - 2026-07-05

### Added
- **Search across all listed namespaces.** The namespace dropdown gains an **"✿ All namespaces"**
  entry (when more than one namespace is listed). It lists the current kind in each listed namespace
  and merges them into one table with a leading **Namespace** column, so the search box spans them
  all. It queries each namespace individually rather than a single cluster-wide list, so it works
  even with namespace-scoped tokens. This mode is read-only (double-click / right-click → View YAML,
  Copy name, or "Go to this namespace"); pick a single namespace to act on a resource.

### Changed
- **Per-context namespace memory.** The last-used namespace is remembered per context and restored
  when you switch back — juggling multiple contexts no longer loses your namespace.
- **Copyable text.** The status message and the details Overview are now selectable and copyable
  (select + Ctrl+C, right-click Copy, or a "Copy all" button on the Overview) — handy for pasting an
  error or a resource's details into a ticket or chat.

## [1.2.8] - 2026-07-05

### Fixed
- **Never list resources cluster-wide by accident.** When the Namespace box is blank (e.g. a
  kubeconfig context that sets no default namespace), KubeDesk now falls back to the context's
  namespace and never issues a cluster-wide list — which a namespace-scoped token is forbidden from
  and which produced a confusing "pods is forbidden" error. If a request is still denied, the status
  bar now hints: *type your namespace in the Namespace box and press Enter.* (The Namespace box is
  editable, and your choice is remembered across restarts.)

## [1.2.7] - 2026-07-04

### Changed
- The bulk **"Clean up"** action now lives only in the **Health scan** (removed from the Pods
  toolbar) — the Health view is where terminal pods surface, so it's the natural home for clearing them.

## [1.2.6] - 2026-07-04

### Added
- **Auto-update.** On startup KubeDesk checks GitHub for a newer release and, if one exists, shows a
  dismissible banner under the toolbar. **Update now** downloads the installer for your OS (with a
  progress dialog) and launches it — a one-click upgrade. The check is async (never blocks startup),
  fails silently when offline, remembers a version you dismiss, and can be turned off with
  `updateCheckEnabled: false` in `~/.kubedesk/prefs.json`.
  (Note: the installers aren't code-signed yet, so Windows may still show an "unknown publisher"
  prompt during the update — that's expected.)
- **App menu (☰) + About dialog.** A new menu at the right of the toolbar with **Check for updates…**
  (manual re-check with feedback) and **About KubeDesk** (version, links, license).

## [1.2.5] - 2026-07-04

### Added
- **Bulk "Clean up" for terminal pods** — remove evicted/failed pods (and optionally completed ones)
  in one click instead of deleting them one by one. A **🧹 Clean up** menu on the Pods toolbar (shown
  only for Pods) and in the Health scan offers *"evicted / failed"* (`Phase=Failed`) or *"failed +
  completed"* (`Failed` + `Succeeded`). It counts matches first and confirms the exact number before
  deleting, and only ever targets terminal pods — Running/Pending pods are never touched, so live
  workloads are unaffected.

## [1.2.4] - 2026-07-03

### Fixed
- **Status bar stays visible on small screens.** The sidebar's nav list is now scrollable, so a short
  window (e.g. a small VDI display) shrinks/scrolls the list instead of forcing the whole layout taller
  than the screen and pushing the bottom status bar off-screen. "+ Create" stays pinned at the bottom.

## [1.2.3] - 2026-07-03

### Fixed
- **Works with namespace-scoped tokens** (common on AKS and other managed clusters). Listing
  namespaces cluster-wide is often forbidden for such tokens; KubeDesk no longer fails the whole load
  when that happens — it falls back to the namespace declared in your kubeconfig context so resources
  still load. The **namespace box is now editable**, so you can type a namespace even when they can't
  be enumerated.
- **Window fits the screen.** On smaller displays (e.g. a 1366×768 VDI) the window could open taller
  than the screen, hiding the bottom status bar until you maximized. It now sizes itself to the
  screen's work area and centers on-screen.
- **Status bar stays visible** when the window is short (the content area shrinks instead of pushing
  it off-screen), and **errors now render in red/bold** so a failed load can't be silently missed.

## [1.2.2] - 2026-07-03

### Added
- **Portable Windows build (no installer)** — a `KubeDesk-<version>-windows-portable.zip` is now
  published with each release. Unzip it and run `KubeDesk.exe`: no installer, no admin rights, and no
  Java needed (it bundles its own runtime). Ideal for locked-down environments such as a VDI where you
  can't run an `.msi`. The packaging script gained a `-Zip` switch (`./scripts/package.ps1 -Zip`) to
  produce the same zip locally.

## [1.2.1] - 2026-07-02

### Added
- **Health scan: not-ready pods** — flags a `Running` pod whose container is up but not `Ready`
  (e.g. a failing readiness probe): the pod is "up" but takes no traffic. Previously invisible to the
  phase and restart checks.
- **Health scan: suspended CronJobs** — flags CronJobs with `spec.suspend: true` (no new jobs will
  be scheduled).

### Changed
- **Health scan explains *why* a pod crashed** — CrashLoop / image-pull findings now include the
  container's last termination (exit code + reason, e.g. `last exit 137 (SIGKILL — often OOMKilled …)`),
  reusing the same diagnostic the pod details panel shows, so the reason survives even after the
  cluster's events have expired.

## [1.2.0] - 2026-07-02

### Added
- **Health scan** (sidebar → VIEWS → Health): a one-screen "what's wrong right now" — scans the
  current namespace (plus cluster Nodes) for resources failing common checks: CrashLoop /
  ImagePull / OOM / Evicted / unschedulable / high-restart pods, BestEffort (eviction-prone) pods,
  Deployments/StatefulSets/DaemonSets with replicas unavailable, failed Jobs, unbound PVCs,
  orphaned Services (selector matches no ready pods), and unhealthy / cordoned / pressured Nodes.
  Findings are ranked most-severe first with a plain-English reason; double-click a finding to
  inspect it, right-click to act (restart/scale/delete). One "Rescan" button, all over the API.

## [1.1.0] - 2026-07-02

### Added
- **YAML linting on the Create / Apply screen**: a live client-side syntax check (with line/column)
  updates as you type, plus a **Validate (dry-run)** button that runs a server-side dry-run apply to
  check documents against the cluster's real schema and admission — over the API, no kubectl.
- **Preferences persisted across restarts** (`~/.kubedesk/prefs.json`): remembers your custom
  kube.conf path, last context and namespace, and hidden table columns.
- **Persisted port-forwards**: active tunnels are saved on exit, and KubeDesk offers to re-open them
  on the next launch.
- **More pod columns**: **IP**, **QoS class** (eviction-risk indicator), and **Controlled By**
  (owning controller) — hidden by default, toggleable via the column menu.
- **Namespace topology view** (sidebar → VIEWS → Topology): a native, dependency-free
  Ingress → Service → Workload → Pods map with the *real* edges (Service→Pod by label selector,
  Deployment→Pod by ownership via ReplicaSet). Click a node to focus it and open its details in
  place; click a line to trace a connection; drag to pan, Ctrl+scroll to zoom.
- **Actions in the details panel**: an "Actions" menu in the details header (Restart/Scale for
  Deployments, Port-forward for Pods, Copy name/YAML, Delete) — so you can act on a resource opened
  from the topology *or* a table double-click, not only from the table's right-click menu. Scale now
  reads the current replica count live, so it prefills correctly from anywhere.
- **Right-click on topology nodes**: the same view/act menu (details, YAML, events, logs, restart,
  scale, port-forward, copy, delete) is available directly on a diagram node — reusing the shared
  handlers, so the table, details panel, and topology behave identically.

## [1.0.1] - 2026-07-01

### Added
- **Pod port-forwarding**, entirely over the Kubernetes API (no kubectl). Right-click a pod →
  **Port forward…**, choose the pod port (pre-filled from the pod's declared ports) and a local
  port, and the tunnel opens at `localhost:<port>`.
- **Active port-forwards manager** in the toolbar: a live list of tunnels with status, plus
  **Copy** (the local address), **Open** (in your browser), and **Stop**. Tunnels auto-close when
  the app exits.

### Notes
- Port-forwards are kept in memory for now — persisting them across restarts is planned (with a
  general preferences store).

## [1.0.0] - 2026-07-01

First stable release.

### Added
- Browse **12 resource kinds**: Pods, Deployments, StatefulSets, DaemonSets, Jobs, CronJobs,
  Services, Ingresses, ConfigMaps, Secrets, PVCs, Nodes — grouped in the sidebar.
- **Live updates** via watches, with **pause/resume**.
- **Details panel** with per-kind tabs: Overview / YAML / Events / Logs / Shell.
- **Pod failure diagnostics** — container state, exit codes, and eviction reasons (surfaces *why*
  a pod is failing even after its events have expired).
- **Per-pod CPU / Memory** columns from the Metrics API (degrades gracefully without metrics-server).
- **Management actions**: delete, rollout restart, scale, and edit-YAML-and-apply — with
  confirmations and per-kind context menus.
- **"+ Create / Apply YAML"** — create or update any resource(s) via server-side apply
  (multi-document, open-from-file), all over the API.
- **Pod exec** command console, **log save-to-file**, and per-kind **column show/hide**.
- **App icon** (ship's-helm wheel + container cube) and **native installers** for
  Windows (`.msi`), macOS (`.dmg`), and Linux (`.deb`/`.rpm`) built by CI.

### Tech
- Java 21 + JavaFX + AtlantaFX, talking directly to the Kubernetes API via fabric8 — no kubectl
  binary required for any operation.
