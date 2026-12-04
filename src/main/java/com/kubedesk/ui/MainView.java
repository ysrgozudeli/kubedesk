package com.kubedesk.ui;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubedesk.service.ClusterService;
import com.kubedesk.service.CronSchedule;
import com.kubedesk.service.ExecSession;
import com.kubedesk.service.PortForward;
import com.kubedesk.service.Dtos.ClusterCapacity;
import com.kubedesk.service.Dtos.ContextInfo;
import com.kubedesk.service.Dtos.MetricSample;
import com.kubedesk.service.Dtos.Permissions;
import com.kubedesk.service.Dtos.SecretContent;
import com.kubedesk.service.Dtos.HealthFinding;
import com.kubedesk.service.Dtos.HealthSeverity;
import com.kubedesk.service.Dtos.HelmRelease;
import com.kubedesk.service.Dtos.TopoNode;
import com.kubedesk.prefs.Settings;
import com.kubedesk.prefs.SettingsStore;
import com.kubedesk.mcp.KubeDeskMcpServer;
import com.kubedesk.mcp.McpActivity;
import com.kubedesk.mcp.McpServerPanel;
import com.kubedesk.update.UpdateService;
import com.kubedesk.util.YamlLint;
import com.kubedesk.service.Dtos.HealthSummary;
import com.kubedesk.service.Dtos.ResourceData;
import com.kubedesk.service.Dtos.WorkloadRef;
import com.kubedesk.service.ResourceKind;
import com.kubedesk.service.ResourceRef;
import com.kubedesk.service.SealedSecrets;
import java.security.interfaces.RSAPublicKey;
import java.util.LinkedHashMap;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.css.PseudoClass;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.util.Duration;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Dialog;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.RadioButton;
import javafx.scene.control.Separator;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.CheckBox;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.layout.Pane;
import javafx.stage.FileChooser;
import javafx.stage.Modality;

import java.awt.Desktop;
import java.io.File;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The whole KubeDesk UI: a Kubernetes-Dashboard-style shell with a top bar (kube.conf picker +
 * context/namespace selectors), a sidebar of resource kinds, a pod-health ring, and a dynamic table.
 */
public class MainView extends BorderPane {

    private final ClusterService service;
    private final OpenWindows openWindows = new OpenWindows();

    // Persisted preferences
    private final SettingsStore settingsStore = new SettingsStore();
    private final Settings settings = settingsStore.load();
    private boolean forwardsRestored = false;

    // Top bar controls
    private final Label kubeConfigLabel = new Label("(default ~/.kube/config)");
    private final ComboBox<ContextInfo> contextBox = new ComboBox<>();
    private final ComboBox<String> namespaceBox = new ComboBox<>();
    // Left-edge quick-switch rail: one colored avatar per context (cluster).
    private final VBox clusterRail = new VBox(8);
    private Button railToggle;
    private VBox railBody;
    private VBox railWrap;
    private Button loadConfigBtn;            // top-bar "Load kube.conf…" — shown only in the empty state
    private final Region clusterAccent = new Region(); // thin top strip in the active cluster's color
    // Clusters aggregated across every loaded kube.conf file (one active at a time). clusterFiles maps a
    // context name to its source file (null value = default discovery); activeConfigFile is the current one.
    private final List<ContextInfo> allClusters = new ArrayList<>();
    private final Map<String, File> clusterFiles = new HashMap<>();
    private File activeConfigFile;
    private final TextField searchField = new TextField();

    // Content. The center is a vertical split: the resource area on top, the kubectl console drawer
    // (added only when toggled on) below it, so the drawer is resizable and never steals space until used.
    private final SplitPane verticalSplit = new SplitPane();
    private final SplitPane centerSplit = new SplitPane();
    private KubectlConsole console; // built lazily the first time the drawer is opened
    private CommandPalette palette; // Ctrl/Cmd+P quick-switcher, built lazily on first use
    private final CheckMenuItem consoleMenuItem = new CheckMenuItem("kubectl console");
    private final TableView<List<String>> table = new TableView<>();
    private final HBox healthRing = new HBox();
    private final Label contentTitle = new Label("Pods");
    // Read-only TextField (not a Label) so the status message is selectable and copyable.
    private final TextField statusBar = new TextField("Ready.");
    private static final PseudoClass ERROR_PSEUDO = PseudoClass.getPseudoClass("error");
    private static final PseudoClass ENDED_PSEUDO = PseudoClass.getPseudoClass("ended");
    // Auto-dismiss a lingering error from the status bar after a while (any new status cancels it).
    private final PauseTransition statusErrorClear = new PauseTransition(Duration.seconds(15));

    // Extra views (topology, health) live in the same center area as the resource table.
    private enum ViewMode { RESOURCE, TOPOLOGY, HEALTH, EVENTS, OVERVIEW, HELM }

    private ViewMode currentView = ViewMode.RESOURCE;
    private final Map<ResourceKind, ToggleButton> navButtons = new EnumMap<>(ResourceKind.class);

    private final TopologyView topologyView = new TopologyView();
    private final ToggleButton topologyToggle = new ToggleButton("›  Topology");

    private final ToggleButton healthToggle = new ToggleButton("›  Health");
    private final VBox healthView = new VBox(10);
    private final TableView<HealthFinding> healthTable = new TableView<>();
    private final Label healthSummary = new Label();
    // Full (unfiltered) backing lists for the Health and Events views, so the search box can re-filter them.
    private List<HealthFinding> healthAllFindings = List.of();
    private List<List<String>> nsEventsAllRows = List.of();

    private final ToggleButton eventsToggle = new ToggleButton("›  Events");
    private final VBox eventsView = new VBox(10);
    private final TableView<List<String>> nsEventsTable = new TableView<>();
    private final Label eventsSummary = new Label();

    // Helm releases view: a master table of releases (latest revision each) + a tabbed detail panel
    // (Overview / History / Values / Manifest / Notes), read straight from Helm's storage Secrets.
    private final ToggleButton helmToggle = new ToggleButton("›  Releases");
    private final VBox helmView = new VBox(10);
    private final TableView<HelmRelease> helmTable = new TableView<>();
    private final Label helmSummary = new Label();
    private final TabPane helmTabs = new TabPane();
    private final VBox helmOverviewBox = new VBox(6);
    private final TableView<HelmRelease> helmHistoryTable = new TableView<>();
    private final TextArea helmValuesArea = new TextArea();
    private final TextArea helmManifestArea = new TextArea();
    private final TextArea helmNotesArea = new TextArea();
    private final Label helmDetailTitle = new Label();
    // The full (unfiltered) release list backing the table, so the search box can re-filter in place.
    private List<HelmRelease> helmAllReleases = List.of();
    private SplitPane helmSplit;
    private VBox helmDetailPane;
    // Guards against a slow history fetch landing on the detail pane after the user picked another release.
    private int helmDetailGen;

    // "Changes" tab: diff two revisions. Plain-English settings diff on top (overview), raw manifest
    // diff below (detail). Pickers default to "previous → latest" so you see the most recent change.
    private final ComboBox<Integer> helmFromRev = new ComboBox<>();
    private final ComboBox<Integer> helmToRev = new ComboBox<>();
    private final VBox helmPlainDiffBox = new VBox(2);
    private final ListView<String> helmManifestDiffList = new ListView<>();
    private List<HelmRelease> helmHistoryList = List.of();
    private boolean helmDiffSuppress; // suppress diff recompute while repopulating the pickers

    // Overview dashboard: stat tiles + unhealthy pods + warning events for the selected namespace.
    private final ToggleButton overviewToggle = new ToggleButton("›  Overview");
    private final VBox overviewView = new VBox(14);
    private final StatTile tilePods = new StatTile("Pods", "◉", "badge-pods");
    private final StatTile tileWarnings = new StatTile("Warnings", "⚠", "badge-warnings");
    private final StatTile tileDeployments = new StatTile("Deployments", "⬢", "badge-deployments");
    private final StatTile tileNodes = new StatTile("Nodes", "▤", "badge-nodes");
    private final StatTile tileNamespaces = new StatTile("Namespaces", "▦", "badge-namespaces");
    // Cluster-wide capacity meters (requested/used vs allocatable) and a per-node usage table.
    private final VBox overviewCapacityBox = new VBox(12);
    private final VBox overviewNodesBox = new VBox(4);
    private final VBox overviewUnhealthyBox = new VBox(4);
    private final VBox overviewEventsBox = new VBox(4);
    // Overview header: cluster identity (color dot, name, environment chip, config file).
    private final Label ovDot = new Label("●");
    private final Label ovName = new Label();
    private final Label ovEnvChip = new Label();
    private final Label ovMeta = new Label();
    private int overviewGen;

    // Details panel (right side)
    private final VBox detailsPane = new VBox();
    private final Label detailsTitle = new Label();
    private final Label detailsSubtitle = new Label();
    private final MenuButton detailsActionsBtn = new MenuButton("Actions");
    private final VBox overviewBox = new VBox(6);
    /** Overview sections filled after the fetch: metadata (labels, owner, …) and recent events. */
    private final VBox overviewMeta = new VBox(10);
    private final VBox overviewEvents = new VBox(6);
    private final VBox overviewPods = new VBox(6);
    /** Namespace chip in the details header, so you always see where you are acting. */
    private final Label detailsNsChip = new Label();
    private final TextArea yamlArea = new TextArea();
    private final TabPane detailsTabs = new TabPane();
    private final TextArea eventsArea = new TextArea();
    private final Tab overviewTab = new Tab("Overview", overviewBox);
    private final Tab yamlTab = new Tab("YAML", yamlArea);
    private final Tab eventsTab = new Tab("Events", eventsArea);
    private final Tab logsTab = new Tab("Logs");
    private final Tab shellTab = new Tab("Shell");

    // Live metrics (pods): polls the Metrics API and accumulates a client-side time-series.
    private final Tab metricsTab = new Tab("Metrics");
    // Deployment rollout history (kubectl rollout history / undo).
    private final Tab historyTab = new Tab("History");
    /** CRD-backed kinds (Gateway API…): status conditions + how the object connects to others. */
    private final VBox statusBox = new VBox(10);
    private final Tab statusTab = new Tab("Status");
    private Button yamlApplyBtn;
    private final TableView<com.kubedesk.service.Dtos.DeploymentRevision> rolloutTable = new TableView<>();
    private final ListView<String> rolloutDiffList = new ListView<>();
    private final Label rolloutDiffHeader = new Label();
    private final Button rolloutRollbackBtn = new Button("↶ Roll back to this revision");
    private List<com.kubedesk.service.Dtos.DeploymentRevision> rolloutRevisions = List.of();
    private String rolloutDeployment;
    private int rolloutGen;
    /** Release (ns/name) to re-select after the Helm list reloads, e.g. after a rollback. */
    private String helmReselect;
    private final XYChart.Series<Number, Number> cpuSeries = new XYChart.Series<>();
    private final XYChart.Series<Number, Number> memSeries = new XYChart.Series<>();
    private Timeline metricsTimeline;
    private long metricsStartMillis;
    private String metricsPod;
    private String metricsNs;

    // Overview live cluster metrics (CPU demand + memory), polled from clusterCapacity while the
    // Overview is open. Sample model {epochSeconds, cpuMillicores, memMiB} is the source of truth for
    // both charts and the optional on-disk history.
    private final XYChart.Series<Number, Number> clusterCpuSeries = new XYChart.Series<>();
    private final XYChart.Series<Number, Number> clusterMemSeries = new XYChart.Series<>();
    private LineChart<Number, Number> clusterCpuChart;
    private LineChart<Number, Number> clusterMemChart;
    private final VBox overviewMetricsBox = new VBox(10);
    private final Label overviewMetricsHint = new Label();
    private final List<double[]> clusterSamples = new ArrayList<>();
    private Timeline overviewMetricsTimeline;
    private String overviewMetricsContext;
    private int overviewMetricsSaveTick;
    // Chart X values are plotted as seconds RELATIVE to this base epoch (kept small). Plotting raw
    // epoch seconds (~1.7e9) on a JavaFX NumberAxis makes its tick loop lose float precision and spin
    // the CPU. The tick formatter adds the base back to show wall-clock HH:mm.
    private long metricsBaseEpochSec;
    private final com.kubedesk.prefs.MetricsHistoryStore metricsHistoryStore =
            new com.kubedesk.prefs.MetricsHistoryStore();

    // Logs view controls
    private final ComboBox<String> containerBox = new ComboBox<>();
    private final ComboBox<Integer> tailBox = new ComboBox<>();
    private final TextArea logsArea = new TextArea();
    private final TailScroller logTail = new TailScroller(logsArea);
    private final LogBuffer logBuffer = new LogBuffer(logsArea, logTail);
    private final Label logStatusDot = new Label("●");
    private String currentLogPod;
    private String currentLogPodStatus;
    // Live log follow (kubectl logs -f): a toggle plus the handle to the running stream, if any.
    private final ToggleButton followToggle = new ToggleButton("Follow");
    private final CheckBox previousCheck = new CheckBox("Previous");
    private final CheckBox timestampsCheck = new CheckBox("Timestamps");
    private AutoCloseable logStream;
    /** True while a Follow stream is actively connected; flips to false on the "ended" notice so the
     *  Follow button can't claim it's following when the stream has actually died. */
    private boolean logStreamAlive = false;
    /** The "● live"/"● ended" pill in the log toolbar (null until the Logs tab is built). */
    private Label logLivePill;

    // Shell (exec) controls
    private final ComboBox<String> shellContainerBox = new ComboBox<>();
    private final TextArea shellArea = new TextArea();
    private final TextField shellInput = new TextField();
    private final Button shellConnectBtn = new Button("Connect");
    private final Button shellScriptBtn = new Button("Run script…");
    private final ToggleGroup shellModeGroup = new ToggleGroup();
    private final RadioButton shellTtyRadio = new RadioButton("Terminal");
    private final RadioButton shellConsoleRadio = new RadioButton("Simple");
    private TerminalGrid shellTerminal; // lazily created on first TTY connect
    private boolean ttyConnecting;      // route early PTY output (the first prompt) to the terminal
    private Button shellCopyBtn;
    private ExecSession execSession;
    private String shellPod;
    /** Remembered "pipe into" command for the Run-script dialog (pre-filled next time). */
    private String lastScriptCommand = "python3 -";
    /** Name + kind of the resource currently shown in the details panel (for YAML reload/logs). */
    private String currentDetailName;
    /** Identity (incl. namespace) of the resource shown in the details pane; null when none. */
    private ResourceRef detailRef;
    private ResourceKind detailKind = ResourceKind.PODS;

    private ResourceKind currentKind = ResourceKind.PODS;
    /** A resource name to select + open once the next resource-table load finishes (deep-link from Overview). */
    private String pendingSelectName;

    // "Show pods" workload filter: when set, the Pods table shows only these pod names (a snapshot
    // taken when the user picked "Show pods" on a workload). A dismissible bar above the table makes
    // it visible and clearable. Cleared whenever the user navigates to a kind or changes namespace.
    private Set<String> workloadPodFilter;
    private String workloadFilterLabel; // e.g. "Deployment web", for the filter bar
    private final HBox filterBar = new HBox(8);
    private final Label filterBarLabel = new Label();

    // "Search all listed namespaces" mode: a sentinel entry in the namespace dropdown. In this mode
    // the table gains a leading Namespace column and has no live watch; row actions use the row's own
    // namespace (see refOf).
    private static final String ALL_NAMESPACES = "✿ All namespaces";

    /** Editable sample pasted into the "Paste a Secret YAML" box by "Insert example". */
    private static final String SAMPLE_SECRET_YAML = """
            apiVersion: v1
            kind: Secret
            metadata:
              name: my-secret
              namespace: default
            type: Opaque
            stringData:
              username: admin
              password: s3cr3t
            """;
    private final BooleanProperty allNsMode = new SimpleBooleanProperty(false);
    /** A hand-picked subset of namespaces (2+), or null. Behaves like all-namespaces mode, restricted to these. */
    private List<String> nsSubset;

    // Proactive RBAC awareness: what the user can do in the current namespace (fail-open by default).
    private Permissions currentPermissions = Permissions.unknown();
    /** Which optional API groups (CRD families, e.g. Gateway API) each cluster serves: "ctx|group" → yes/no. */
    private final Map<String, Boolean> apiGroupAvailable = new HashMap<>();
    private String permKey; // context|namespace the current permissions were fetched for
    private final Map<String, Label> sectionLabels = new HashMap<>();
    private Button createBtn;
    private ResourceData currentData = new ResourceData(List.of(), List.of());

    /** Per-kind set of column names the user has hidden via the table's column menu. */
    private final Map<ResourceKind, Set<String>> hiddenColumns = new EnumMap<>(ResourceKind.class);

    // Port-forwards (global, long-lived)
    private final List<PortForward> portForwards = new ArrayList<>();
    private final Button pfButton = new Button("Port-forwards");

    // Contextual Secret tools — shown in the toolbar only while browsing the Secrets list.
    private final Button newSecretBtn = new Button("➕ New Secret…");
    private final Button sealSecretBtn = new Button("🔒 Seal…");
    private final Button base64Btn = new Button("⇄ Base64…");
    private final Button jwtBtn = new Button("🎫 JWT…");
    private final Button certBtn = new Button("🔐 Cert…");
    private final Button sealCertBtn = new Button("🔑 Seal cert…");
    // Contextual CronJob tool — shown only while browsing the CronJobs list.
    private final Button cronBtn = new Button("⏰ Schedule…");

    // Auto-update: checks GitHub on startup and offers a one-click installer download.
    private final UpdateService updateService = new UpdateService();
    private final HBox updateBanner = new HBox(12);

    // Embedded MCP server (experimental, read-only). Built lazily; reads the live context/namespace via
    // suppliers so a tool call always targets what's selected now.
    private KubeDeskMcpServer mcpServer;

    // Live updates
    private final Label liveLabel = new Label("● Live");
    private final Button pauseButton = new Button("⏸");
    private final HBox liveBox = new HBox(6);
    private boolean paused = false;
    private AutoCloseable currentWatch;
    /** Coalesces bursts of watch events into a single re-list. */
    private final PauseTransition autoRefreshPause = new PauseTransition(Duration.millis(400));

    private final java.util.concurrent.ExecutorService pool =
            Executors.newCachedThreadPool(daemonThreads());

    public MainView(ClusterService service) {
        this.service = service;
        getStyleClass().add("root-pane");
        restoreHiddenColumns();
        applyColumnDefaults();
        buildDetails(); // builds detailsPane (added to the split only when shown)
        centerSplit.getItems().setAll(buildContent());
        // Let the center collapse fully so the bottom status bar is never pushed off-screen when the
        // window is short — the table area shrinks instead of the status bar disappearing.
        centerSplit.setMinHeight(0);
        verticalSplit.setOrientation(Orientation.VERTICAL);
        verticalSplit.setMinHeight(0);
        verticalSplit.getItems().setAll(centerSplit);
        setLeft(new HBox(buildClusterRail(), buildSidebar()));
        // The controls toolbar sits above the content area (not a full-width top bar).
        VBox centerPane = new VBox(buildToolbar(), verticalSplit);
        VBox.setVgrow(verticalSplit, Priority.ALWAYS);
        centerPane.setMinHeight(0);
        setCenter(centerPane);
        VBox bottomBox = new VBox(new OpenWindowsBar(openWindows), buildStatusBar());
        setBottom(bottomBox);

        // Toolbar with the update banner stacked just under it (hidden until an update is found).
        configureUpdateBanner();
        // A thin strip at the very top, tinted with the active cluster's color (environment-aware) —
        // an always-visible "which cluster am I on" cue (red = PROD, etc.).
        clusterAccent.setPrefHeight(4);
        clusterAccent.setMinHeight(4);
        clusterAccent.setMaxHeight(4);
        clusterAccent.setStyle("-fx-background-color: transparent;");
        setTop(new VBox(clusterAccent, updateBanner));

        // Ctrl/Cmd+K toggles the kubectl console. Registered on the scene (not the menu item) because a
        // MenuButton item's accelerator only fires while its popup is open — useless as a global shortcut.
        sceneProperty().addListener((obs, old, scene) -> {
            if (scene != null) {
                scene.getAccelerators().put(
                        new KeyCodeCombination(KeyCode.K, KeyCombination.SHORTCUT_DOWN),
                        () -> toggleConsole(!consoleMenuItem.isSelected()));
                // Ctrl/Cmd+P — quick-switcher for contexts, namespaces, resources and views.
                scene.getAccelerators().put(
                        new KeyCodeCombination(KeyCode.P, KeyCombination.SHORTCUT_DOWN),
                        this::openPalette);
            }
        });
    }

    /** Kick off the first load once the scene is shown. */
    public void init() {
        // When a burst of watch events settles, re-list the current view once.
        autoRefreshPause.setOnFinished(e -> refreshContent());
        // Clear a stale error back to "Ready." once its pause elapses (no newer status arrived).
        statusErrorClear.setOnFinished(e -> {
            statusBar.setText("Ready.");
            statusBar.pseudoClassStateChanged(ERROR_PSEUDO, false);
        });
        applySavedKubeConfig();
        loadContexts();
        reloadClusters();
        checkForUpdates(false);
        maybeStartMcpServer();
    }

    /** If the user left the (experimental) MCP server enabled last session, start it again on launch. */
    private void maybeStartMcpServer() {
        if (!settings.mcpEnabled) {
            return;
        }
        try {
            mcpServer().start(settings.mcpPort);
            status("MCP server (experimental) listening on " + mcpServer().endpoint()
                    + " — dev/testing use only.");
        } catch (Exception e) {
            status("Couldn't start the MCP server on port " + settings.mcpPort + ": " + e.getMessage());
        }
    }

    // --- auto-update ------------------------------------------------------------------------

    private void configureUpdateBanner() {
        updateBanner.getStyleClass().add("update-banner");
        updateBanner.setAlignment(Pos.CENTER_LEFT);
        updateBanner.setPadding(new Insets(8, 16, 8, 16));
        updateBanner.setVisible(false);
        updateBanner.setManaged(false);
    }

    /**
     * Ask GitHub (async) whether a newer release exists; show the banner if so. When
     * {@code userInitiated} is true (the "Check for updates" menu), give feedback either way and
     * ignore a previously-skipped version; the silent startup check does neither.
     */
    private void checkForUpdates(boolean userInitiated) {
        if (!userInitiated && !settings.updateCheckEnabled) {
            return;
        }
        if (userInitiated) {
            status("Checking for updates…");
        }
        pool.submit(() -> {
            Optional<UpdateService.ReleaseInfo> latest = updateService.latestRelease();
            Platform.runLater(() -> {
                if (latest.isEmpty()) {
                    if (userInitiated) {
                        statusError("Couldn't check for updates (offline or rate-limited).");
                    }
                    return;
                }
                UpdateService.ReleaseInfo r = latest.get();
                boolean newer = UpdateService.isNewer(r.version(), UpdateService.currentVersion());
                if (newer && (userInitiated || !r.version().equals(settings.skippedVersion))) {
                    showUpdateBanner(r);
                } else if (userInitiated) {
                    status("You're on the latest version (" + UpdateService.currentVersion() + ").");
                }
            });
        });
    }

    private void showAboutDialog() {
        Dialog<Void> dlg = new Dialog<>();
        dlg.setTitle("About KubeDesk");
        dlg.setHeaderText("KubeDesk " + UpdateService.currentVersion());

        try (var in = getClass().getResourceAsStream("/icons/kubedesk.png")) {
            if (in != null) {
                ImageView icon = new ImageView(new Image(in));
                icon.setFitWidth(48);
                icon.setFitHeight(48);
                dlg.setGraphic(icon);
            }
        } catch (Exception ignore) {
            // no icon — not important
        }

        Label desc = new Label("A lightweight, cross-platform desktop client for managing "
                + "Kubernetes clusters — talks directly to the API server, no kubectl required.");
        desc.setWrapText(true);
        desc.setMaxWidth(360);

        Hyperlink site = new Hyperlink("maislog.dev");
        site.setOnAction(e -> openInBrowser("https://maislog.dev"));
        Hyperlink repo = new Hyperlink("github.com/ysrgozudeli/kubedesk");
        repo.setOnAction(e -> openInBrowser("https://github.com/ysrgozudeli/kubedesk"));
        Hyperlink notes = new Hyperlink("Release notes");
        notes.setOnAction(e -> openInBrowser("https://github.com/ysrgozudeli/kubedesk/releases"));
        HBox links = new HBox(4, site, new Label("·"), repo, new Label("·"), notes);
        links.setAlignment(Pos.CENTER_LEFT);

        Label runtime = new Label("Java " + System.getProperty("java.version")
                + "  ·  JavaFX " + System.getProperty("javafx.runtime.version", "?")
                + "  ·  " + System.getProperty("os.name") + " " + System.getProperty("os.arch"));
        runtime.getStyleClass().add("muted");

        Label license = new Label("A MaisLog developer tool  ·  MIT License © Yasar Gozudeli");
        license.getStyleClass().add("muted");

        VBox box = new VBox(8, desc, links, runtime, license);
        box.setPadding(new Insets(12, 4, 4, 4));
        dlg.getDialogPane().setContent(box);
        dlg.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        if (getScene() != null) {
            dlg.initOwner(getScene().getWindow());
        }
        dlg.showAndWait();
    }

    private void showUpdateBanner(UpdateService.ReleaseInfo release) {
        Label label = new Label("KubeDesk " + release.version() + " is available.");
        label.getStyleClass().add("update-banner-text");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button notes = new Button("What's new");
        notes.setOnAction(e -> openInBrowser(release.htmlUrl()));

        Button update = new Button("Update now");
        update.getStyleClass().add("accent-button");
        update.setOnAction(e -> updateNow(release));

        Button dismiss = new Button("Dismiss");
        dismiss.setTooltip(new Tooltip("Don't show this version again"));
        dismiss.setOnAction(e -> {
            settings.skippedVersion = release.version();
            saveSettings();
            hideUpdateBanner();
        });

        updateBanner.getChildren().setAll(new Label("⬆"), label, spacer, notes, update, dismiss);
        updateBanner.setVisible(true);
        updateBanner.setManaged(true);
    }

    private void hideUpdateBanner() {
        updateBanner.setVisible(false);
        updateBanner.setManaged(false);
    }

    /** Download the OS-appropriate installer and, once done, offer to install it. */
    private void updateNow(UpdateService.ReleaseInfo release) {
        Optional<UpdateService.Asset> asset = updateService.installerForCurrentOs(release);
        if (asset.isEmpty()) {
            // No installer for this OS/build (e.g. a portable copy) — just open the download page.
            openInBrowser(release.htmlUrl());
            return;
        }
        UpdateService.Asset a = asset.get();

        ProgressBar bar = new ProgressBar(0);
        bar.setPrefWidth(340);
        Label msg = new Label("Downloading " + a.name() + " …");
        VBox box = new VBox(10, msg, bar);
        box.setPadding(new Insets(16));

        Dialog<Void> dlg = new Dialog<>();
        dlg.setTitle("KubeDesk update");
        dlg.setHeaderText("Getting KubeDesk " + release.version());
        dlg.getDialogPane().setContent(box);
        dlg.getDialogPane().getButtonTypes().add(ButtonType.CANCEL);
        if (getScene() != null) {
            dlg.initOwner(getScene().getWindow());
        }
        dlg.initModality(Modality.APPLICATION_MODAL);

        final Future<?>[] holder = new Future<?>[1];
        // Closing the dialog (Cancel) aborts the download.
        dlg.setOnHidden(e -> {
            if (holder[0] != null) {
                holder[0].cancel(true);
            }
        });

        holder[0] = pool.submit(() -> {
            try {
                Path file = updateService.download(a, frac -> Platform.runLater(() ->
                        bar.setProgress(frac < 0 ? ProgressBar.INDETERMINATE_PROGRESS : frac)));
                Platform.runLater(() -> {
                    dlg.setResult(null);
                    dlg.close();
                    // Deferred so this runs after the dialog has fully closed (no nested modal loop).
                    Platform.runLater(() -> offerToInstall(release, file));
                });
            } catch (InterruptedException cancelled) {
                Platform.runLater(() -> status("Update download cancelled."));
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    dlg.setResult(null);
                    dlg.close();
                    statusError("Update download failed: " + ex.getMessage());
                });
            }
        });

        // show() (not showAndWait) — modal but non-blocking, so completing the download and then
        // opening the install confirmation doesn't nest two event loops and freeze the UI.
        dlg.show();
    }

    /** Confirm, then launch the installer and quit so it can replace the running app. */
    private void offerToInstall(UpdateService.ReleaseInfo release, Path installer) {
        boolean ok = confirm("Install KubeDesk " + release.version() + "?",
                "The installer was downloaded to:\n" + installer + "\n\n"
                        + "KubeDesk will close so the installer can replace it. "
                        + "(It is not code-signed, so Windows may show an \"unknown publisher\" prompt "
                        + "— that's expected; choose Run/Yes.)");
        if (!ok) {
            status("Update saved to " + installer + " — run it when you're ready.");
            return;
        }
        try {
            String os = System.getProperty("os.name", "").toLowerCase();
            String name = installer.getFileName().toString().toLowerCase();
            if (os.contains("win") && name.endsWith(".msi")) {
                new ProcessBuilder("msiexec", "/i", installer.toString()).start();
            } else if (Desktop.isDesktopSupported()
                    && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(installer.toFile());
            } else {
                new ProcessBuilder(os.contains("mac") ? "open" : "xdg-open",
                        installer.toString()).start();
            }
            // Quit so the installer isn't blocked by files in use.
            shutdown();
            Platform.exit();
            System.exit(0);
        } catch (Exception e) {
            statusError("Couldn't launch the installer: " + e.getMessage());
        }
    }

    // --- preferences ------------------------------------------------------------------------

    private void restoreHiddenColumns() {
        settings.hiddenColumns.forEach((kindName, cols) -> {
            try {
                hiddenColumns.put(ResourceKind.valueOf(kindName), new HashSet<>(cols));
            } catch (IllegalArgumentException ignore) {
                // unknown kind name in old prefs — skip
            }
        });
    }

    /** Seed first-run defaults once: hide the more verbose pod columns (user can re-enable them). */
    private void applyColumnDefaults() {
        if (settings.columnDefaultsApplied) {
            return;
        }
        hiddenColumns.computeIfAbsent(ResourceKind.PODS, k -> new HashSet<>())
                .addAll(List.of("IP", "QoS", "Controlled By"));
        settings.columnDefaultsApplied = true;
        persistHiddenColumns();
    }

    private void applySavedKubeConfig() {
        if (settings.kubeConfigPath != null && !settings.kubeConfigPath.isBlank()) {
            File f = new File(settings.kubeConfigPath);
            if (f.exists()) {
                service.setKubeConfigFile(f);
                activeConfigFile = f;
                kubeConfigLabel.setText(f.getName());
            }
        }
        if (activeConfigFile == null) {
            // No override: the active config is default discovery's file (so the rail can match it).
            activeConfigFile = defaultKubeConfigFile();
        }
        // Migrate older prefs: the single remembered kube.conf becomes part of the loaded-files list,
        // so a file loaded before multi-config support still appears in the rail and can be removed.
        if (settings.kubeConfigPath != null && !settings.kubeConfigPath.isBlank()
                && !settings.kubeConfigPaths.contains(settings.kubeConfigPath)) {
            settings.kubeConfigPaths.add(settings.kubeConfigPath);
            saveSettings();
        }
    }

    /** Persist settings off the FX thread (best-effort). */
    private void saveSettings() {
        pool.submit(() -> settingsStore.save(settings));
    }

    private void persistHiddenColumns() {
        Map<String, List<String>> map = new HashMap<>();
        hiddenColumns.forEach((k, set) -> {
            if (!set.isEmpty()) {
                map.put(k.name(), new ArrayList<>(set));
            }
        });
        settings.hiddenColumns = map;
        saveSettings();
    }

    private void persistPortForwards() {
        List<Settings.PortForwardPref> prefs = new ArrayList<>();
        for (PortForward pf : portForwards) {
            prefs.add(new Settings.PortForwardPref(pf.context(), pf.namespace(), pf.pod(),
                    pf.remotePort(), pf.localPort()));
        }
        settings.portForwards = prefs;
        saveSettings();
    }

    /** Offer to re-open the port-forwards that were active at last exit (once, on startup). */
    private void restoreForwardsOnce() {
        if (forwardsRestored) {
            return;
        }
        forwardsRestored = true;
        List<Settings.PortForwardPref> saved = new ArrayList<>(settings.portForwards);
        if (saved.isEmpty()) {
            return;
        }
        boolean yes = confirm("Restore port-forwards?",
                "Re-open " + saved.size() + " port-forward(s) from your last session?");
        if (!yes) {
            settings.portForwards = new ArrayList<>();
            saveSettings();
            return;
        }
        for (Settings.PortForwardPref p : saved) {
            runAsync(() -> service.startPortForward(p.context(), p.namespace(), p.pod(),
                    p.remotePort(), p.localPort()), pf -> {
                portForwards.add(pf);
                updatePfButton();
                persistPortForwards();
            });
        }
    }

    // --- top bar ----------------------------------------------------------------------------

    private Region buildToolbar() {
        loadConfigBtn = new Button("Load kube.conf…");
        loadConfigBtn.getStyleClass().add("accent-button");
        loadConfigBtn.setOnAction(e -> chooseKubeConfig());

        kubeConfigLabel.getStyleClass().add("muted");

        contextBox.setPromptText("Context");
        contextBox.setMinWidth(220);
        contextBox.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(ContextInfo c) {
                return c == null ? "" : (c.current() ? "● " : "") + c.name();
            }
            @Override public ContextInfo fromString(String s) { return null; }
        });
        contextBox.setOnAction(e -> onContextChosen());
        // Keep the cluster rail in sync with the current context (selection + list changes).
        contextBox.valueProperty().addListener((o, a, b) -> refreshClusterRail());

        namespaceBox.setPromptText("Namespace");
        namespaceBox.setMinWidth(180);
        // Editable so you can type a namespace even when the token can't enumerate them (e.g. a
        // namespace-scoped token on AKS, where listing namespaces cluster-wide is forbidden).
        namespaceBox.setEditable(true);
        namespaceBox.setOnAction(e -> onSelectionChanged());

        searchField.setPromptText("Search…");
        searchField.setMinWidth(180);
        searchField.textProperty().addListener((o, a, b) -> onSearchChanged());

        Button refresh = new Button("↻");
        refresh.getStyleClass().add("icon-button");
        refresh.setOnAction(e -> refreshContent());

        pfButton.getStyleClass().add("icon-button");
        pfButton.setOnAction(e -> openForwardsManager());
        pfButton.setVisible(false);
        pfButton.setManaged(false);

        newSecretBtn.getStyleClass().add("accent-button");
        newSecretBtn.setTooltip(new Tooltip("Create a Secret in the cluster from a simple form "
                + "(name, namespace, type, key=value lines)"));
        newSecretBtn.setOnAction(e -> openNewSecretDialog());
        newSecretBtn.setVisible(false);
        newSecretBtn.setManaged(false);

        sealSecretBtn.setTooltip(new Tooltip("Generate an encrypted SealedSecret (safe to commit to Git) "
                + "from plaintext values"));
        sealSecretBtn.setOnAction(e -> openSealSecretDialog());
        sealSecretBtn.setVisible(false);
        sealSecretBtn.setManaged(false);

        base64Btn.setTooltip(new Tooltip("Encode text to Base64, or decode a Secret's Base64 value to "
                + "plaintext — locally, so you never paste a secret into a website"));
        base64Btn.setOnAction(e -> openBase64Dialog());
        base64Btn.setVisible(false);
        base64Btn.setManaged(false);

        jwtBtn.setTooltip(new Tooltip("Decode a JWT (service-account / bearer token): header, claims and "
                + "expiry — locally, never sent to a website"));
        jwtBtn.setOnAction(e -> openJwtDialog(null));
        jwtBtn.setVisible(false);
        jwtBtn.setManaged(false);

        certBtn.setTooltip(new Tooltip("Inspect an X.509 certificate (PEM or a Secret's tls.crt): subject, "
                + "SANs, issuer and days until expiry — all locally"));
        certBtn.setOnAction(e -> openCertDialog(null));
        certBtn.setVisible(false);
        certBtn.setManaged(false);

        sealCertBtn.setTooltip(new Tooltip("Fetch the Sealed Secrets controller's PUBLIC sealing certificate "
                + "to copy or save (like kubeseal --fetch-cert). Safe to share — it can only encrypt."));
        sealCertBtn.setOnAction(e -> openSealCertDialog());
        sealCertBtn.setVisible(false);
        sealCertBtn.setManaged(false);

        cronBtn.setTooltip(new Tooltip("Explain a CronJob schedule in plain English and list the next "
                + "run times"));
        cronBtn.setOnAction(e -> openCronDialog(null));
        cronBtn.setVisible(false);
        cronBtn.setManaged(false);

        consoleMenuItem.setOnAction(e -> toggleConsole(consoleMenuItem.isSelected()));

        MenuButton appMenu = new MenuButton("☰");
        appMenu.getStyleClass().add("icon-button");
        appMenu.setTooltip(new Tooltip("Menu"));
        MenuItem mcpServerItem = new MenuItem("MCP server…");
        mcpServerItem.setOnAction(e -> McpServerPanel.show(getScene() == null ? null : getScene().getWindow(),
                mcpServer(), settings, () -> pool.submit(() -> settingsStore.save(settings))));
        MenuItem settingsItem = new MenuItem("Settings…");
        settingsItem.setOnAction(e -> openSettings());
        // A visible gear too: testers didn't think to look for Settings under ☰.
        Button settingsBtn = new Button("⚙");
        settingsBtn.getStyleClass().add("icon-button");
        settingsBtn.setTooltip(new Tooltip("Settings"));
        settingsBtn.setOnAction(e -> openSettings());
        MenuItem checkUpdates = new MenuItem("Check for updates…");
        checkUpdates.setOnAction(e -> checkForUpdates(true));
        MenuItem about = new MenuItem("About KubeDesk");
        about.setOnAction(e -> showAboutDialog());
        appMenu.getItems().setAll(consoleMenuItem, mcpServerItem, settingsItem,
                new SeparatorMenuItem(), checkUpdates, new SeparatorMenuItem(), about);

        liveLabel.getStyleClass().add("live-indicator");
        pauseButton.getStyleClass().add("live-toggle");
        pauseButton.setOnAction(e -> togglePause());
        pauseButton.setTooltip(new Tooltip("Pause live updates"));
        liveBox.setAlignment(Pos.CENTER_LEFT);
        liveBox.getChildren().setAll(liveLabel, pauseButton);
        liveBox.setVisible(false);
        liveBox.setManaged(false);

        // Label+combo pairs grouped so a wrap never splits a label from its control.
        HBox ctxGroup = new HBox(6, new Label("Context:"), contextBox);
        ctxGroup.setAlignment(Pos.CENTER_LEFT);
        Button nsMulti = new Button("☰");
        nsMulti.getStyleClass().add("icon-button");
        nsMulti.setTooltip(new Tooltip("Select several namespaces (combined view)"));
        nsMulti.setOnAction(e -> pickNamespaces());
        HBox nsGroup = new HBox(6, new Label("Namespace:"), namespaceBox, nsMulti);
        nsGroup.setAlignment(Pos.CENTER_LEFT);

        // Left: cluster identity + selectors (a FlowPane so they wrap on a narrow window instead of
        // clipping). Right: search + actions + menu, pinned to the right edge.
        FlowPane left = new FlowPane(10, 8, loadConfigBtn, kubeConfigLabel, ctxGroup, nsGroup);
        left.setAlignment(Pos.CENTER_LEFT);
        HBox right = new HBox(10, searchField, refresh, liveBox, newSecretBtn, sealSecretBtn, sealCertBtn, base64Btn, jwtBtn, certBtn,
                cronBtn, pfButton, settingsBtn, appMenu);
        right.setAlignment(Pos.CENTER_RIGHT);
        right.setMinWidth(Region.USE_PREF_SIZE); // never let the right cluster shrink below its controls

        BorderPane bar = new BorderPane();
        bar.setCenter(left);   // takes the remaining width and wraps within it
        bar.setRight(right);
        BorderPane.setAlignment(left, Pos.CENTER_LEFT);
        BorderPane.setAlignment(right, Pos.CENTER_RIGHT);
        BorderPane.setMargin(right, new Insets(0, 0, 0, 12));
        bar.setPadding(new Insets(10, 16, 10, 16));
        bar.getStyleClass().add("top-bar");
        return bar;
    }

    /**
     * Show or hide the kubectl console drawer at the bottom of the center area. Built lazily on first
     * open. It reads the live context/namespace via suppliers, so it always targets what's selected now.
     */
    private void toggleConsole(boolean show) {
        if (show) {
            if (console == null) {
                console = new KubectlConsole(
                        service::activeKubeConfigFile,
                        () -> {
                            ContextInfo c = contextBox.getValue();
                            return c == null ? null : c.name();
                        },
                        this::scopeNamespace);
                console.setOnClose(() -> toggleConsole(false));
            }
            if (!verticalSplit.getItems().contains(console)) {
                verticalSplit.getItems().add(console);
                verticalSplit.setDividerPositions(0.62);
            }
            console.onShown();
        } else if (console != null) {
            verticalSplit.getItems().remove(console);
        }
        consoleMenuItem.setSelected(show);
    }

    /**
     * The embedded MCP server, built on first use. It reads the live context/namespace via suppliers
     * (same pattern as the kubectl console), so a tool call defaults to what's selected now.
     */
    private KubeDeskMcpServer mcpServer() {
        if (mcpServer == null) {
            mcpServer = new KubeDeskMcpServer(
                    service,
                    UpdateService.currentVersion(),
                    () -> {
                        ContextInfo c = contextBox.getValue();
                        return c == null ? null : c.name();
                    },
                    this::scopeNamespace);
            mcpServer.activity().addListener(this::onMcpActivity);
        }
        return mcpServer;
    }

    /**
     * The live mirror: reflect one agent tool call in the running window. Always echoes the call to
     * the status bar; when "follow" is on (and the call succeeded), also reveals the resource the
     * agent read — switching namespace/kind and opening its details — so you watch the agent work.
     */
    private void onMcpActivity(McpActivity.Event e) {
        Platform.runLater(() -> {
            setStatus("🤖 agent · " + e.summary() + (e.ok() ? " → " : " ✗ ") + e.outcome(),
                    !e.ok());
            if (settings.mcpFollow && e.ok() && e.navKind() != null) {
                followAgent(e);
            }
        });
    }

    /** Reveal, in the UI, the resource an agent call just touched. Runs on the FX thread. */
    private void followAgent(McpActivity.Event e) {
        if (e.navNamespace() != null && !e.navNamespace().isBlank()
                && !e.navNamespace().equals(namespaceBox.getValue())) {
            namespaceBox.setValue(e.navNamespace());
        }
        selectKind(e.navKind());               // switches nav + view and reloads the table
        if (e.navName() != null && !e.navName().isBlank()) {
            Tab target = "pod_logs".equals(e.tool()) ? logsTab : yamlTab;
            openDetails(e.navKind(), e.navName(), null, target);
        }
    }

    /**
     * Open the Ctrl/Cmd+P quick-switcher. Builds a fresh jump list each time so it reflects the
     * contexts/namespaces currently loaded; every entry just drives an existing handler.
     */
    private void openPalette() {
        if (palette == null) {
            palette = new CommandPalette();
        }
        if (palette.isShowing()) {
            palette.hide();
            return;
        }
        List<CommandPalette.Item> items = new ArrayList<>();

        // Resources — the most frequent jump.
        for (ResourceKind kind : ResourceKind.values()) {
            if (kindAvailable(kind)) {
                items.add(new CommandPalette.Item("Resource", kind.label(), () -> selectKind(kind)));
            }
        }
        // Views.
        items.add(new CommandPalette.Item("View", "Overview", this::enterOverview));
        items.add(new CommandPalette.Item("View", "Health", this::enterHealth));
        items.add(new CommandPalette.Item("View", "Topology", this::enterTopology));
        items.add(new CommandPalette.Item("View", "Events", this::enterEvents));
        // Tools.
        items.add(new CommandPalette.Item("Tool", "Seal a Secret…", this::openSealSecretDialog));
        items.add(new CommandPalette.Item("Tool", "Base64 encode / decode…", this::openBase64Dialog));
        items.add(new CommandPalette.Item("Tool", "Decode a JWT…", () -> openJwtDialog(null)));
        items.add(new CommandPalette.Item("Tool", "Inspect a certificate…", () -> openCertDialog(null)));
        items.add(new CommandPalette.Item("Tool", "Explain a cron schedule…", () -> openCronDialog(null)));
        items.add(new CommandPalette.Item("App", "Settings…", this::openSettings));
        // Namespaces in the current context.
        for (String ns : namespaceBox.getItems()) {
            if (ns != null && !ns.isBlank()) {
                items.add(new CommandPalette.Item("Namespace", ns, () -> namespaceBox.setValue(ns)));
            }
        }
        // Clusters — every one in the rail (across all loaded kube.conf files). Searchable by the
        // context name, the custom label, and the environment; selecting switches and shows its Overview.
        for (ContextInfo c : allClusters) {
            if (c == null || settings.hiddenClusters.contains(c.name())) {
                continue;
            }
            String env = effectiveEnvironment(c.name());
            String label = settings.clusterLabels.get(c.name());
            StringBuilder text = new StringBuilder(c.name());
            if (label != null && !label.isBlank()) {
                text.append("  (").append(label).append(')');
            }
            if (env != null && !env.isBlank()) {
                text.append("  · ").append(env);
            }
            items.add(new CommandPalette.Item("Cluster", text.toString(), () -> switchAndSummarize(c)));
        }

        palette.show(this, items);
    }

    private void chooseKubeConfig() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Select a kube.conf file");
        File start = new File(System.getProperty("user.home"), ".kube");
        if (start.isDirectory()) {
            chooser.setInitialDirectory(start);
        }
        File chosen = chooser.showOpenDialog(getScene() != null ? getScene().getWindow() : null);
        if (chosen != null) {
            // Remember the file so its clusters stay in the rail; switch to it as the active config.
            String path = chosen.getAbsolutePath();
            if (!settings.kubeConfigPaths.contains(path)) {
                settings.kubeConfigPaths.add(path);
            }
            service.setKubeConfigFile(chosen);
            activeConfigFile = chosen;
            kubeConfigLabel.setText(chosen.getName());
            settings.kubeConfigPath = path;
            saveSettings();
            status("Loaded kube.conf: " + path);
            // Land on the Overview so the just-registered cluster shows its summary once its
            // namespaces resolve (loadContexts → loadNamespaces → onSelectionChanged → loadOverview).
            setCenterView(ViewMode.OVERVIEW);
            overviewToggle.setSelected(true);
            closeDetails();
            stopWatch();
            loadContexts();
            reloadClusters();
        }
    }

    // --- sidebar ----------------------------------------------------------------------------

    private Region buildSidebar() {
        VBox nav = new VBox(2);
        nav.getStyleClass().add("sidebar");
        nav.setPadding(new Insets(6, 8, 10, 8));
        nav.setMinWidth(190);

        ToggleGroup group = new ToggleGroup();

        // Overview dashboard sits at the very top, above the resource kinds.
        overviewToggle.setToggleGroup(group);
        overviewToggle.setMaxWidth(Double.MAX_VALUE);
        overviewToggle.getStyleClass().add("nav-item");
        overviewToggle.setOnAction(e -> {
            if (overviewToggle.isSelected()) {
                enterOverview();
            }
        });
        nav.getChildren().add(overviewToggle);

        String lastSection = null;
        for (ResourceKind kind : ResourceKind.values()) {
            if (!kind.section().equals(lastSection)) {
                Label section = new Label(kind.section().toUpperCase());
                section.getStyleClass().add("nav-section");
                nav.getChildren().add(section);
                sectionLabels.put(kind.section(), section);
                lastSection = kind.section();
            }
            ToggleButton btn = new ToggleButton("›  " + kind.label());
            btn.setToggleGroup(group);
            btn.setMaxWidth(Double.MAX_VALUE);
            btn.getStyleClass().add("nav-item");
            btn.setUserData(kind);
            if (kind == currentKind) {
                btn.setSelected(true);
            }
            btn.setOnAction(e -> {
                if (btn.isSelected()) {
                    selectKind(kind);
                }
            });
            navButtons.put(kind, btn);
            nav.getChildren().add(btn);
        }

        // A non-resource "view": the namespace topology map.
        Label viewsSection = new Label("VIEWS");
        viewsSection.getStyleClass().add("nav-section");
        nav.getChildren().add(viewsSection);
        healthToggle.setToggleGroup(group);
        healthToggle.setMaxWidth(Double.MAX_VALUE);
        healthToggle.getStyleClass().add("nav-item");
        healthToggle.setOnAction(e -> {
            if (healthToggle.isSelected()) {
                enterHealth();
            }
        });
        nav.getChildren().add(healthToggle);

        topologyToggle.setToggleGroup(group);
        topologyToggle.setMaxWidth(Double.MAX_VALUE);
        topologyToggle.getStyleClass().add("nav-item");
        topologyToggle.setOnAction(e -> {
            if (topologyToggle.isSelected()) {
                enterTopology();
            }
        });
        nav.getChildren().add(topologyToggle);

        eventsToggle.setToggleGroup(group);
        eventsToggle.setMaxWidth(Double.MAX_VALUE);
        eventsToggle.getStyleClass().add("nav-item");
        eventsToggle.setOnAction(e -> {
            if (eventsToggle.isSelected()) {
                enterEvents();
            }
        });
        nav.getChildren().add(eventsToggle);

        // Helm gets its own section — releases aren't a Kubernetes API kind, and this keeps them out
        // of the native-kinds list while reusing the same table + detail scaffolding.
        Label helmSection = new Label("HELM");
        helmSection.getStyleClass().add("nav-section");
        nav.getChildren().add(helmSection);
        helmToggle.setToggleGroup(group);
        helmToggle.setMaxWidth(Double.MAX_VALUE);
        helmToggle.getStyleClass().add("nav-item");
        helmToggle.setOnAction(e -> {
            if (helmToggle.isSelected()) {
                enterHelm();
            }
        });
        nav.getChildren().add(helmToggle);

        // Make the nav scrollable so a short window (e.g. a small VDI screen) shrinks/scrolls the
        // list instead of forcing the whole layout taller than the screen and hiding the status bar.
        ScrollPane scroll = new ScrollPane(nav);
        scroll.getStyleClass().add("sidebar-scroll");
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scroll.setMinHeight(0);
        VBox.setVgrow(scroll, Priority.ALWAYS);

        // Pin the global "+ Create" action to the bottom, outside the scroll area (it applies any kind).
        createBtn = new Button("+ Create");
        createBtn.getStyleClass().add("accent-button");
        createBtn.setMaxWidth(Double.MAX_VALUE);
        createBtn.setOnAction(e -> openCreateDialog());
        VBox createBox = new VBox(createBtn);
        createBox.setPadding(new Insets(10, 12, 12, 12));

        // Brand at the top of the sidebar (the old top-bar logo position).
        Label brand = new Label("KubeDesk");
        brand.getStyleClass().add("brand");
        VBox brandBox = new VBox(brand);
        brandBox.setPadding(new Insets(10, 12, 2, 14));

        VBox left = new VBox(brandBox, scroll, createBox);
        left.getStyleClass().add("sidebar-container");
        left.setMinHeight(0);
        left.setMinWidth(190);
        return left;
    }

    // --- cluster rail (left-edge quick switch) ----------------------------------------------

    /** Pleasant, high-contrast palette; a context always maps to the same color by its name hash. */
    private static final String[] CLUSTER_COLORS = {
            "#326ce5", "#2e7d32", "#ed6c02", "#6b46c1", "#0891b2",
            "#c2185b", "#00838f", "#5d4037", "#7b1fa2", "#f57f17"
    };

    private Region buildClusterRail() {
        clusterRail.getStyleClass().add("cluster-rail");
        clusterRail.setAlignment(Pos.TOP_CENTER);

        ScrollPane scroll = new ScrollPane(clusterRail);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scroll.getStyleClass().add("cluster-rail-scroll");
        scroll.setMinHeight(0);
        VBox.setVgrow(scroll, Priority.ALWAYS);

        // "+" loads another kube.conf (same action as the top-bar button).
        Button add = new Button("+");
        add.getStyleClass().add("cluster-add");
        add.setTooltip(new Tooltip("Load another kube.conf…"));
        add.setOnAction(e -> chooseKubeConfig());

        railBody = new VBox(10, scroll, add);
        railBody.setAlignment(Pos.TOP_CENTER);
        railBody.setMinHeight(0);
        VBox.setVgrow(railBody, Priority.ALWAYS);

        // Chevron to collapse/expand the rail (state persisted).
        railToggle = new Button("‹");
        railToggle.getStyleClass().add("rail-toggle");
        railToggle.setOnAction(e -> setRailCollapsed(!settings.clusterRailCollapsed));

        railWrap = new VBox(8, railToggle, railBody);
        railWrap.setAlignment(Pos.TOP_CENTER);
        railWrap.getStyleClass().add("cluster-rail-wrap");
        railWrap.setPadding(new Insets(10, 8, 12, 8));
        railWrap.setMinHeight(0);
        applyRailCollapsed(settings.clusterRailCollapsed);
        return railWrap;
    }

    private void setRailCollapsed(boolean collapsed) {
        settings.clusterRailCollapsed = collapsed;
        settingsStore.save(settings);
        applyRailCollapsed(collapsed);
    }

    private void applyRailCollapsed(boolean collapsed) {
        railBody.setVisible(!collapsed);
        railBody.setManaged(!collapsed);
        railToggle.setText(collapsed ? "›" : "‹");
        railToggle.setTooltip(new Tooltip(collapsed ? "Show the cluster rail" : "Collapse the cluster rail"));
        double w = collapsed ? 28 : 60;
        railWrap.setMinWidth(w);
        railWrap.setPrefWidth(w);
        railWrap.setMaxWidth(w);
    }

    /**
     * Re-read every loaded kube.conf (default discovery + each remembered file) and aggregate their
     * contexts into the rail. One cluster per name (the first source wins); each remembers its file.
     */
    private void reloadClusters() {
        // Always read the TRUE default config (not the active override) + each remembered file.
        final List<File> sources = new ArrayList<>();
        sources.add(defaultKubeConfigFile());
        for (String p : settings.kubeConfigPaths) {
            if (p != null && !p.isBlank()) {
                File f = new File(p);
                if (sources.stream().noneMatch(s -> sameFile(s, f))) {
                    sources.add(f);
                }
            }
        }
        runAsync(() -> {
            List<Object[]> pairs = new ArrayList<>();
            for (File f : sources) {
                try {
                    for (ContextInfo c : service.listContexts(f)) {
                        pairs.add(new Object[]{c, f});
                    }
                } catch (Exception ignore) {
                    // a missing/broken file just contributes nothing to the rail
                }
            }
            return pairs;
        }, pairs -> {
            allClusters.clear();
            clusterFiles.clear();
            for (Object[] p : pairs) {
                ContextInfo c = (ContextInfo) p[0];
                if (!clusterFiles.containsKey(c.name())) { // first source wins on a name clash
                    clusterFiles.put(c.name(), (File) p[1]);
                    allClusters.add(c);
                }
            }
            refreshClusterRail();
        });
    }

    /** Rebuild the rail's avatars from the aggregated cluster list, honoring label/color/hidden overrides. */
    private void refreshClusterRail() {
        clusterRail.getChildren().clear();
        ContextInfo current = contextBox.getValue();
        int hidden = 0;
        for (ContextInfo c : orderedClusters()) {
            if (settings.hiddenClusters.contains(c.name())) {
                hidden++;
                continue;
            }
            Label avatar = new Label(clusterLabel(c.name()));
            avatar.getStyleClass().add("cluster-avatar");
            avatar.setStyle("-fx-background-color: " + clusterColorFor(c.name()) + ";");
            if (current != null && current.name().equals(c.name())) {
                avatar.getStyleClass().add("cluster-avatar-active");
            }
            String env = effectiveEnvironment(c.name());
            avatar.setTooltip(new Tooltip(c.name() + (env != null && !env.isBlank() ? "  ·  " + env : "")
                    + "\n(click to switch · drag to reorder · right-click to edit)"));
            // Left-click: switch the whole UI to this cluster and show its Overview.
            avatar.setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.PRIMARY) {
                    switchAndSummarize(c);
                }
            });
            // Right-click: open the editor (label / color / environment / forget).
            avatar.setOnContextMenuRequested(e -> {
                openClusterDialog(c);
                e.consume();
            });
            enableClusterReorder(avatar, c);
            clusterRail.getChildren().add(avatar);
        }
        if (hidden > 0) {
            Label more = new Label("⋯");
            more.getStyleClass().add("cluster-add");
            more.setTooltip(new Tooltip(hidden + " hidden — click to manage"));
            // A menu (not a one-click unhide-all) so a stray click never wipes the hidden set.
            ContextMenu hiddenMenu = new ContextMenu();
            for (ContextInfo c : allClusters) {
                if (settings.hiddenClusters.contains(c.name())) {
                    MenuItem show = new MenuItem("Show " + c.name());
                    show.setOnAction(e -> {
                        settings.hiddenClusters.remove(c.name());
                        settingsStore.save(settings);
                        refreshClusterRail();
                    });
                    hiddenMenu.getItems().add(show);
                }
            }
            MenuItem showAll = new MenuItem("Show all hidden");
            showAll.setOnAction(e -> {
                settings.hiddenClusters.clear();
                settingsStore.save(settings);
                refreshClusterRail();
            });
            hiddenMenu.getItems().addAll(new SeparatorMenuItem(), showAll);
            more.setOnMouseClicked(e -> hiddenMenu.show(more, e.getScreenX(), e.getScreenY()));
            clusterRail.getChildren().add(more);
        }
        updateChrome();
    }

    /**
     * {@link #allClusters} sorted by the user's saved rail order ({@code settings.clusterOrder}).
     * Clusters not in that list fall to the end, keeping their original kube.conf order.
     */
    private List<ContextInfo> orderedClusters() {
        List<String> order = settings.clusterOrder;
        List<ContextInfo> out = new ArrayList<>(allClusters);
        out.sort((a, b) -> {
            int ia = order.indexOf(a.name());
            int ib = order.indexOf(b.name());
            if (ia < 0) {
                ia = Integer.MAX_VALUE;
            }
            if (ib < 0) {
                ib = Integer.MAX_VALUE;
            }
            if (ia != ib) {
                return Integer.compare(ia, ib);
            }
            // Both unlisted (or a tie): preserve the aggregated kube.conf order.
            return Integer.compare(allClusters.indexOf(a), allClusters.indexOf(b));
        });
        return out;
    }

    /** Make a rail avatar draggable so the user can reorder clusters; the new order persists. */
    private void enableClusterReorder(Label avatar, ContextInfo c) {
        avatar.setOnDragDetected(e -> {
            Dragboard db = avatar.startDragAndDrop(TransferMode.MOVE);
            ClipboardContent content = new ClipboardContent();
            content.putString(c.name());
            db.setContent(content);
            db.setDragView(avatar.snapshot(null, null));
            e.consume();
        });
        avatar.setOnDragOver(e -> {
            if (e.getGestureSource() != avatar && e.getDragboard().hasString()) {
                e.acceptTransferModes(TransferMode.MOVE);
            }
            e.consume();
        });
        avatar.setOnDragEntered(e -> {
            if (e.getGestureSource() != avatar && e.getDragboard().hasString()) {
                avatar.getStyleClass().add("cluster-avatar-drop");
            }
        });
        avatar.setOnDragExited(e -> avatar.getStyleClass().remove("cluster-avatar-drop"));
        avatar.setOnDragDropped(e -> {
            Dragboard db = e.getDragboard();
            boolean done = false;
            if (db.hasString()) {
                boolean after = e.getY() > avatar.getHeight() / 2;
                moveClusterRelativeTo(db.getString(), c.name(), after);
                done = true;
            }
            e.setDropCompleted(done);
            e.consume();
        });
    }

    /** Reorder the rail so {@code dragged} sits just before/after {@code target}, then persist and redraw. */
    private void moveClusterRelativeTo(String dragged, String target, boolean after) {
        if (dragged == null || dragged.equals(target)) {
            return;
        }
        List<String> names = new ArrayList<>();
        for (ContextInfo c : orderedClusters()) {
            names.add(c.name());
        }
        names.remove(dragged);
        int idx = names.indexOf(target);
        if (idx < 0) {
            idx = names.size();
        } else if (after) {
            idx++;
        }
        names.add(Math.min(idx, names.size()), dragged);
        settings.clusterOrder = names;
        settingsStore.save(settings);
        refreshClusterRail();
    }

    /** Keep the empty-state "Load kube.conf…" button and the top accent strip in sync with state. */
    private void updateChrome() {
        boolean empty = allClusters.isEmpty();
        if (loadConfigBtn != null) {
            loadConfigBtn.setVisible(empty);
            loadConfigBtn.setManaged(empty);
            kubeConfigLabel.setVisible(empty);
            kubeConfigLabel.setManaged(empty);
        }
        ContextInfo cur = contextBox.getValue();
        String color = cur != null ? clusterColorFor(cur.name()) : "transparent";
        clusterAccent.setStyle("-fx-background-color: " + color + ";");
    }

    /** The one place to manage a cluster: its config file, label, color, environment — and switch to it. */
    private void openClusterDialog(ContextInfo c) {
        String name = c.name();
        File src = clusterFiles.get(name);
        boolean fromLoadedFile = src != null
                && settings.kubeConfigPaths.stream().anyMatch(p -> sameFile(new File(p), src))
                && !sameFile(src, defaultKubeConfigFile());
        String fileText = (src == null || sameFile(src, defaultKubeConfigFile()))
                ? "default  (~/.kube/config)" : src.getAbsolutePath();

        Dialog<ButtonType> dialog = new Dialog<>();
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        dialog.setTitle("Cluster");
        dialog.setHeaderText(name);
        var css = getClass().getResource("/styles/app.css");
        if (css != null) {
            dialog.getDialogPane().getStylesheets().add(css.toExternalForm());
        }

        Label fileVal = new Label(fileText);
        fileVal.getStyleClass().add("muted");
        fileVal.setWrapText(true);
        fileVal.setMaxWidth(380);

        TextField labelField = new TextField(settings.clusterLabels.getOrDefault(name, clusterInitials(name)));
        labelField.setPromptText("short label, e.g. DEV / PRD");

        ComboBox<String> envBox = new ComboBox<>(FXCollections.observableArrayList(
                "(none)", "DEV", "DEMO", "STAGING", "PROD"));
        envBox.setEditable(true);
        String curEnv = effectiveEnvironment(name); // shows the inferred value when none is set
        envBox.setValue(curEnv == null || curEnv.isBlank() ? "(none)" : curEnv);

        // Color: an "Auto" option (environment/hash) plus the palette swatches.
        ToggleGroup colorGroup = new ToggleGroup();
        FlowPane colorFlow = new FlowPane(6, 6);
        String curColor = settings.clusterColors.get(name);
        ToggleButton auto = new ToggleButton("Auto");
        auto.setToggleGroup(colorGroup);
        auto.setSelected(curColor == null || curColor.isBlank());
        colorFlow.getChildren().add(auto);
        for (String col : CLUSTER_COLORS) {
            ToggleButton t = new ToggleButton();
            t.setToggleGroup(colorGroup);
            t.setUserData(col);
            t.setMinSize(22, 22);
            t.setPrefSize(22, 22);
            t.setStyle("-fx-background-color: " + col + "; -fx-background-radius: 5;");
            if (col.equals(curColor)) {
                t.setSelected(true);
            }
            colorFlow.getChildren().add(t);
        }

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(12);
        grid.setPadding(new Insets(6, 2, 2, 2));
        grid.addRow(0, new Label("Config file:"), fileVal);
        grid.addRow(1, new Label("Label:"), labelField);
        grid.addRow(2, new Label("Environment:"), envBox);
        grid.addRow(3, new Label("Color:"), colorFlow);
        dialog.getDialogPane().setContent(grid);

        ButtonType switchBtn = new ButtonType("Switch to this cluster", ButtonBar.ButtonData.OK_DONE);
        ButtonType saveBtn = new ButtonType("Save", ButtonBar.ButtonData.APPLY);
        ButtonType hideBtn = new ButtonType("Hide", ButtonBar.ButtonData.LEFT);
        ButtonType forgetBtn = new ButtonType("Forget this kube.conf", ButtonBar.ButtonData.LEFT);
        dialog.getDialogPane().getButtonTypes().add(switchBtn);
        dialog.getDialogPane().getButtonTypes().add(saveBtn);
        dialog.getDialogPane().getButtonTypes().add(hideBtn);
        if (fromLoadedFile) {
            dialog.getDialogPane().getButtonTypes().add(forgetBtn);
        }
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CANCEL);

        ButtonType result = dialog.showAndWait().orElse(ButtonType.CANCEL);
        if (result == ButtonType.CANCEL) {
            return;
        }
        if (result == hideBtn) {
            if (!settings.hiddenClusters.contains(name)) {
                settings.hiddenClusters.add(name);
            }
            settingsStore.save(settings);
            refreshClusterRail();
            return;
        }
        if (result == forgetBtn) {
            removeKubeConfigFile(src);
            return;
        }
        // Save or Switch: persist label / environment / color from the fields.
        String label = labelField.getText() == null ? "" : labelField.getText().trim();
        if (label.isEmpty()) {
            settings.clusterLabels.remove(name);
        } else {
            settings.clusterLabels.put(name, label);
        }
        String env = envBox.getValue() == null ? "" : envBox.getValue().trim();
        if (env.isEmpty() || "(none)".equals(env)) {
            settings.clusterEnvironments.remove(name);
        } else {
            settings.clusterEnvironments.put(name, env);
        }
        var sel = colorGroup.getSelectedToggle();
        String color = sel == null ? null : (String) sel.getUserData();
        if (color == null) {
            settings.clusterColors.remove(name); // Auto (environment/hash)
        } else {
            settings.clusterColors.put(name, color);
        }
        settingsStore.save(settings);
        refreshClusterRail();
        if (result == switchBtn) {
            switchAndSummarize(c); // switch and land on the cluster's Overview summary
        }
    }

    /** Forget a loaded kube.conf: drop it from the remembered list and re-aggregate the rail. */
    private void removeKubeConfigFile(File file) {
        settings.kubeConfigPaths.remove(file.getAbsolutePath());
        settingsStore.save(settings);
        // If it was the active config, fall back to default discovery.
        if (sameFile(file, activeConfigFile)) {
            service.setKubeConfigFile(null);
            activeConfigFile = null;
            settings.kubeConfigPath = null;
            settingsStore.save(settings);
            kubeConfigLabel.setText("(default ~/.kube/config)");
            loadContexts();
        }
        reloadClusters();
        status("Removed kube.conf: " + file.getAbsolutePath());
    }

    /** Left-click behavior: switch the whole UI to this cluster and land on its Overview summary. */
    private void switchAndSummarize(ContextInfo c) {
        boolean alreadyActive = contextBox.getValue() != null
                && c.name().equals(contextBox.getValue().name())
                && sameFile(clusterFiles.get(c.name()), activeConfigFile);
        setCenterView(ViewMode.OVERVIEW);
        overviewToggle.setSelected(true);
        closeDetails();
        stopWatch();
        if (alreadyActive) {
            loadOverview(); // already on this cluster — just (re)show the summary
        } else {
            switchToCluster(c); // changes context → loadNamespaces → onSelectionChanged → loadOverview
        }
    }

    /** Switch the active cluster, loading its kube.conf file first if it differs from the active one. */
    private void switchToCluster(ContextInfo c) {
        File target = clusterFiles.get(c.name());
        if (sameFile(target, activeConfigFile)) {
            // Same file already active — just select the context in the dropdown.
            contextBox.getItems().stream()
                    .filter(x -> x.name().equals(c.name())).findFirst()
                    .ifPresent(match -> {
                        if (!match.equals(contextBox.getValue())) {
                            contextBox.setValue(match); // fires onContextChosen → loadNamespaces
                        }
                    });
            return;
        }
        if (target != null && !target.exists()) {
            statusError("kube.conf for '" + c.name() + "' not found at " + target.getAbsolutePath()
                    + " — it may have moved.");
            return;
        }
        // Point the service at the target file, reload its contexts into the dropdown, then select c.
        service.setKubeConfigFile(target);
        activeConfigFile = target;
        settings.kubeConfigPath = target == null ? null : target.getAbsolutePath();
        saveSettings();
        kubeConfigLabel.setText(target == null ? "(default ~/.kube/config)" : target.getName());
        final String want = c.name();
        runAsync(service::listContexts, ctxs -> {
            contextBox.setOnAction(null);
            contextBox.setItems(FXCollections.observableArrayList(ctxs));
            ContextInfo match = ctxs.stream().filter(x -> x.name().equals(want)).findFirst()
                    .orElse(ctxs.isEmpty() ? null : ctxs.get(0));
            contextBox.setValue(match);
            contextBox.setOnAction(ev -> onContextChosen());
            refreshClusterRail();
            if (match != null) {
                loadNamespaces(match);
            }
        });
    }

    /** The kube.conf that default discovery would use: $KUBECONFIG's first entry, else ~/.kube/config. */
    private static File defaultKubeConfigFile() {
        String env = System.getenv("KUBECONFIG");
        if (env != null && !env.isBlank()) {
            String first = env.split(File.pathSeparator)[0].trim();
            if (!first.isEmpty()) {
                return new File(first);
            }
        }
        return new File(System.getProperty("user.home"), ".kube" + File.separator + "config");
    }

    /** Two kube.conf file references point at the same config (both null = default discovery). */
    private static boolean sameFile(File a, File b) {
        if (a == null && b == null) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        return a.getAbsolutePath().equals(b.getAbsolutePath());
    }

    private String clusterLabel(String name) {
        String override = settings.clusterLabels.get(name);
        return override != null && !override.isBlank() ? override : clusterInitials(name);
    }

    /** Avatar color: explicit override, else the environment's color (PROD=red, …), else a name hash. */
    private String clusterColorFor(String name) {
        String override = settings.clusterColors.get(name);
        if (override != null && !override.isBlank()) {
            return override;
        }
        String envColor = environmentColor(effectiveEnvironment(name));
        return envColor != null ? envColor : clusterColor(name);
    }

    /** The environment to use: the user's explicit choice if set, else one inferred from the name. */
    private String effectiveEnvironment(String name) {
        String override = settings.clusterEnvironments.get(name);
        if (override != null && !override.isBlank()) {
            return override;
        }
        return inferEnvironment(name);
    }

    /** Guess an environment from whole words in the context name (prod wins; no substring false hits). */
    private static String inferEnvironment(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String s = "-" + name.toLowerCase().replaceAll("[^a-z0-9]+", "-") + "-";
        if (s.contains("-prod-") || s.contains("-production-") || s.contains("-prd-")) {
            return "PROD";
        }
        if (s.contains("-staging-") || s.contains("-stage-") || s.contains("-stg-")) {
            return "STAGING";
        }
        if (s.contains("-demo-")) {
            return "DEMO";
        }
        if (s.contains("-dev-") || s.contains("-development-") || s.contains("-develop-")) {
            return "DEV";
        }
        return null;
    }

    private static String environmentColor(String env) {
        if (env == null) {
            return null;
        }
        return switch (env.trim().toUpperCase()) {
            case "PROD", "PRODUCTION" -> "#e11900"; // red
            case "STAGING", "STAGE" -> "#f9a825";   // amber
            case "DEMO" -> "#ed6c02";               // orange
            case "DEV", "DEVELOPMENT" -> "#2e7d32"; // green
            default -> null;
        };
    }

    private static String clusterColor(String name) {
        return CLUSTER_COLORS[Math.floorMod(name.hashCode(), CLUSTER_COLORS.length)];
    }

    /** Two-letter badge: first letters of the first two name parts, else the first two characters. */
    private static String clusterInitials(String name) {
        String[] parts = name.split("[-_.:/ ]+");
        StringBuilder sb = new StringBuilder();
        if (parts.length >= 2) {
            for (int i = 0; i < parts.length && sb.length() < 2; i++) {
                if (!parts[i].isEmpty()) {
                    sb.append(Character.toUpperCase(parts[i].charAt(0)));
                }
            }
        } else if (parts.length == 1 && !parts[0].isEmpty()) {
            sb.append(parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase());
        }
        return sb.length() == 0 ? "?" : sb.toString();
    }

    // --- center content ---------------------------------------------------------------------

    private VBox buildContent() {
        contentTitle.getStyleClass().add("content-title");

        healthRing.setSpacing(16);
        healthRing.setAlignment(Pos.CENTER_LEFT);
        healthRing.setPadding(new Insets(4, 0, 8, 0));

        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        // Pin the row height so rows paint at their final size immediately instead of being
        // measured from cell content (which made chip rows grow taller after a refresh/screen
        // change). Only affects vertical size — column widths and names are unaffected.
        table.setFixedCellSize(30);
        table.setPlaceholder(new Label("No resources to display."));

        buildFilterBar();
        table.setRowFactory(tv -> buildRow());
        // While the details pane is open, it follows the selection (click or ↑/↓), staying on the same tab.
        table.getSelectionModel().selectedItemProperty().addListener((o, a, row) -> {
            if (row == null || detailKind != currentKind
                    || !centerSplit.getItems().contains(detailsPane)) {
                return;
            }
            ResourceRef ref = refOf(row);
            if (ref == null || ref.equals(detailRef)) {
                return; // same resource (e.g. a live refresh re-selected it)
            }
            openDetails(ref, row, detailsTabs.getSelectionModel().getSelectedItem());
        });
        // The "+" button at the top-right of the header lets the user show/hide any column.
        table.setTableMenuButtonVisible(true);
        VBox.setVgrow(table, Priority.ALWAYS);

        topologyView.setVisible(false);
        topologyView.setManaged(false);
        VBox.setVgrow(topologyView, Priority.ALWAYS);

        buildHealthView();
        healthView.setVisible(false);
        healthView.setManaged(false);
        VBox.setVgrow(healthView, Priority.ALWAYS);

        buildEventsView();
        eventsView.setVisible(false);
        eventsView.setManaged(false);
        VBox.setVgrow(eventsView, Priority.ALWAYS);

        buildOverviewView();
        overviewView.setVisible(false);
        overviewView.setManaged(false);
        VBox.setVgrow(overviewView, Priority.ALWAYS);

        buildHelmView();
        helmView.setVisible(false);
        helmView.setManaged(false);
        VBox.setVgrow(helmView, Priority.ALWAYS);

        VBox content = new VBox(12, contentTitle, healthRing, filterBar, table, topologyView, healthView,
                eventsView, overviewView, helmView);
        content.setPadding(new Insets(16));
        content.getStyleClass().add("content");
        content.setMinWidth(320); // keep the table usable no matter how wide the details pane gets
        return content;
    }

    private HBox buildStatusBar() {
        // Selectable + copyable: read-only field styled to look like a plain status label.
        statusBar.setEditable(false);
        statusBar.setFocusTraversable(false);
        statusBar.getStyleClass().add("status-text");
        HBox box = new HBox(statusBar);
        HBox.setHgrow(statusBar, Priority.ALWAYS);
        box.setPadding(new Insets(6, 16, 6, 16));
        box.getStyleClass().add("status-bar");
        return box;
    }

    /**
     * The filter banner above the grid. It appears whenever a filter is narrowing the list — a text
     * search and/or a "Show pods" workload filter — naming the filter, the shown/total counts, and a
     * Clear button that drops all of them. Hidden when nothing is filtering.
     */
    private void buildFilterBar() {
        filterBarLabel.getStyleClass().add("filter-bar-label");
        Button clear = new Button("✕ Clear filter");
        clear.getStyleClass().add("filter-bar-clear");
        clear.setOnAction(e -> clearAllFilters());
        filterBar.setAlignment(Pos.CENTER_LEFT);
        filterBar.getStyleClass().add("filter-bar");
        filterBar.getChildren().setAll(filterBarLabel, spacer(), clear);
        filterBar.setVisible(false);
        filterBar.setManaged(false);
    }

    /** Drop both the text search and any "Show pods" workload filter, then re-render the active view. */
    private void clearAllFilters() {
        workloadPodFilter = null;
        workloadFilterLabel = null;
        searchField.setText(""); // may fire the listener; the explicit re-filter below covers the no-change case
        applyActiveFilter();
    }

    /** True for the views the search box actually filters (list/grid views, not the graph or charts). */
    private boolean isFilterableView() {
        return currentView == ViewMode.RESOURCE || currentView == ViewMode.HELM
                || currentView == ViewMode.HEALTH || currentView == ViewMode.EVENTS;
    }

    private int activeShownCount() {
        return switch (currentView) {
            case HELM -> helmTable.getItems().size();
            case HEALTH -> healthTable.getItems().size();
            case EVENTS -> nsEventsTable.getItems().size();
            default -> table.getItems().size();
        };
    }

    private int activeTotalCount() {
        return switch (currentView) {
            case HELM -> helmAllReleases.size();
            case HEALTH -> healthAllFindings.size();
            case EVENTS -> nsEventsAllRows.size();
            default -> currentData != null ? currentData.rows().size() : table.getItems().size();
        };
    }

    private void updateFilterBar() {
        String q = searchField.getText() == null ? "" : searchField.getText().trim();
        boolean textActive = !q.isEmpty() && isFilterableView();
        boolean workloadActive = workloadPodFilter != null;
        boolean active = textActive || workloadActive;
        filterBar.setVisible(active);
        filterBar.setManaged(active);
        if (!active) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        if (workloadActive) {
            sb.append("Showing pods of ").append(workloadFilterLabel);
        }
        if (workloadActive && textActive) {
            sb.append("   ·   ");
        }
        if (textActive) {
            sb.append("Filter: “").append(q).append('”');
        }
        sb.append("      ").append(activeShownCount()).append(" of ").append(activeTotalCount())
                .append(" shown");
        filterBarLabel.setText(sb.toString());
    }

    /** Drop any active "Show pods" workload filter (does not re-render — caller applies the filter). */
    private void clearWorkloadFilter() {
        workloadPodFilter = null;
        workloadFilterLabel = null;
        updateFilterBar();
    }

    // --- row interactions (context menu + double-click) -------------------------------------

    /** A table row wired with a right-click menu and a double-click-to-open-details gesture. */
    private static <E extends javafx.event.Event> javafx.event.EventHandler<E> combine(
            javafx.event.EventHandler<E> a, javafx.event.EventHandler<E> b) {
        return e -> {
            a.handle(e);
            b.handle(e);
        };
    }

    private TableRow<List<String>> buildRow() {
        TableRow<List<String>> row = new TableRow<>();

        MenuItem details = new MenuItem("View details");
        details.setOnAction(e -> showDetails(row.getItem(), overviewTab));

        MenuItem yaml = new MenuItem("View YAML");
        yaml.setOnAction(e -> showDetails(row.getItem(), yamlTab));

        MenuItem events = new MenuItem("View events");
        events.setOnAction(e -> showDetails(row.getItem(), eventsTab));

        MenuItem logs = new MenuItem("View logs");
        logs.setOnAction(e -> showDetails(row.getItem(), logsTab));

        MenuItem portForward = new MenuItem("Port forward…");
        portForward.setOnAction(e -> openPortForwardDialog(refOf(row.getItem())));

        // Navigation: pod → its controller / Service, and workload → its pods.
        MenuItem goToOwner = new MenuItem("Go to controller");
        goToOwner.setOnAction(e -> goToOwnerAction(refOf(row.getItem())));

        MenuItem goToService = new MenuItem("Go to Service");
        goToService.setOnAction(e -> goToServiceAction(refOf(row.getItem())));

        MenuItem showPods = new MenuItem("Show pods");
        showPods.setOnAction(e -> showPodsForWorkload(refOf(row.getItem())));

        // Secrets: seal into an encrypted SealedSecret (safe to commit to Git).
        MenuItem seal = new MenuItem("🔒 Seal as SealedSecret…");
        seal.setOnAction(e -> sealExistingSecret(refOf(row.getItem())));

        // SealedSecrets: re-seal with edited values (pre-filled from the unsealed Secret).
        MenuItem reseal = new MenuItem("🔒 Re-seal / edit…");
        reseal.setOnAction(e -> resealSealedSecret(refOf(row.getItem())));

        // CronJobs: explain the schedule and show the next run times.
        MenuItem explainSchedule = new MenuItem("⏰ Explain schedule…");
        explainSchedule.setOnAction(e -> openCronDialog(cellValue(row.getItem(), "Schedule")));

        MenuItem copyName = new MenuItem("Copy name");
        copyName.setOnAction(e -> copyToClipboard(nameOfRow(row.getItem())));

        MenuItem copyYaml = new MenuItem("Copy YAML");
        copyYaml.setOnAction(e -> copyYaml(refOf(row.getItem())));

        // Mutating actions
        MenuItem restart = new MenuItem("Restart (rollout)");
        restart.setOnAction(e -> restartAction(refOf(row.getItem())));

        MenuItem restartPod = new MenuItem("Restart (recreate)");
        restartPod.setOnAction(e -> restartPodAction(refOf(row.getItem())));

        MenuItem scale = new MenuItem("Scale…");
        scale.setOnAction(e -> scaleAction(refOf(row.getItem())));

        MenuItem history = new MenuItem("↶ Rollout history / rollback…");
        history.setOnAction(e -> openDetails(refOf(row.getItem()), row.getItem(), historyTab));

        MenuItem cronTrigger = new MenuItem("▶ Run now (trigger)…");
        cronTrigger.setOnAction(e -> cronTriggerAction(refOf(row.getItem())));
        MenuItem cronSuspend = new MenuItem("⏸ Suspend");
        cronSuspend.setOnAction(e -> cronSuspendAction(refOf(row.getItem()), true));
        MenuItem cronResume = new MenuItem("⏵ Resume");
        cronResume.setOnAction(e -> cronSuspendAction(refOf(row.getItem()), false));

        MenuItem delete = new MenuItem("Delete");
        delete.getStyleClass().add("danger-item");
        delete.setOnAction(e -> deleteAction(refOf(row.getItem())));

        ContextMenu menu = new ContextMenu(details, yaml, events, logs, portForward,
                goToOwner, goToService, showPods, seal, reseal, explainSchedule,
                new SeparatorMenuItem(), copyName, copyYaml,
                new SeparatorMenuItem(), restart, restartPod, scale, history,
                cronTrigger, cronSuspend, cronResume, delete);
        menu.setOnShowing(e -> {
            // Tailor the menu to the resource kind: hide (not just disable) what doesn't apply.
            boolean isPod = currentKind == ResourceKind.PODS;
            logs.setVisible(isPod);
            portForward.setVisible(isPod);
            events.setVisible(kindHasEvents(currentKind));
            // Pod → controller/Service navigation; workload → its pods.
            goToOwner.setVisible(isPod);
            goToService.setVisible(isPod);
            showPods.setVisible(currentKind == ResourceKind.DEPLOYMENTS
                    || currentKind == ResourceKind.REPLICASETS
                    || currentKind == ResourceKind.STATEFULSETS
                    || currentKind == ResourceKind.DAEMONSETS
                    || currentKind == ResourceKind.JOBS);
            seal.setVisible(currentKind == ResourceKind.SECRETS);
            reseal.setVisible(currentKind == ResourceKind.SEALEDSECRETS);
            explainSchedule.setVisible(currentKind == ResourceKind.CRONJOBS);
            boolean isDeployment = currentKind == ResourceKind.DEPLOYMENTS;
            restart.setVisible(isDeployment);
            scale.setVisible(isDeployment);
            history.setVisible(isDeployment);
            // A pod "restart" is delete-and-let-the-controller-recreate, so only offer it for managed pods.
            restartPod.setVisible(isPod && isControlledPod(row.getItem()));
            // Disable mutating actions the user isn't allowed to perform (RBAC-aware).
            String g = currentKind.apiGroup(), r = currentKind.resource();
            delete.setVisible(currentKind.deletable()); // other CRD-backed kinds are read-only for now
            delete.setDisable(!currentPermissions.can(g, r, "delete"));
            restartPod.setDisable(!currentPermissions.can(g, r, "delete"));
            boolean canPatch = currentPermissions.can(g, r, "patch")
                    || currentPermissions.can(g, r, "update");
            restart.setDisable(!canPatch);
            scale.setDisable(!canPatch);
            // CronJobs: Run now / Suspend / Resume (only the applicable one of Suspend/Resume shows).
            boolean isCron = currentKind == ResourceKind.CRONJOBS;
            boolean suspended = isCron && "True".equals(cellValue(row.getItem(), "Suspend"));
            cronTrigger.setVisible(isCron);
            cronSuspend.setVisible(isCron && !suspended);
            cronResume.setVisible(isCron && suspended);
            cronTrigger.setDisable(!currentPermissions.can("batch", "jobs", "create"));
            cronSuspend.setDisable(!canPatch);
            cronResume.setDisable(!canPatch);
        });

        // Combined (All / multi-namespace) views use the same menu: every action carries the row's own
        // namespace via refOf(). "Go to this namespace" narrows the selector to it.
        MenuItem goToNs = new MenuItem("Go to this namespace");
        goToNs.setOnAction(e -> {
            String target = namespaceOfRow(row.getItem());
            if (target != null && !target.isBlank()) {
                nsSubset = null;
                if (target.equals(namespaceBox.getValue())) {
                    onSelectionChanged();
                } else {
                    namespaceBox.setValue(target); // fires the normal selection change
                }
            }
        });
        SeparatorMenuItem goToNsSep = new SeparatorMenuItem();
        menu.getItems().addAll(goToNsSep, goToNs);
        menu.setOnShowing(menu.getOnShowing() == null ? null : combine(menu.getOnShowing(), e -> {
            goToNs.setVisible(allNsMode.get());
            goToNsSep.setVisible(allNsMode.get());
        }));

        // Only show a menu on non-empty rows.
        row.contextMenuProperty().bind(
                Bindings.when(row.emptyProperty()).then((ContextMenu) null).otherwise(menu));

        row.setOnMouseClicked(ev -> {
            if (ev.getButton() == MouseButton.PRIMARY && ev.getClickCount() == 2 && !row.isEmpty()) {
                showDetails(row.getItem(), overviewTab);
            }
        });
        return row;
    }

    // --- details panel ----------------------------------------------------------------------

    private VBox buildDetails() {
        detailsPane.getStyleClass().add("details");
        detailsPane.setMinWidth(360); // floor; actual width is set by the draggable split divider

        Button close = new Button("✕");
        close.getStyleClass().add("icon-button");
        close.setOnAction(e -> closeDetails());

        detailsTitle.getStyleClass().add("details-title");
        detailsSubtitle.getStyleClass().add("muted");

        detailsActionsBtn.getStyleClass().add("accent-button");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        detailsNsChip.setStyle("-fx-background-color: #dbeafe; -fx-text-fill: #1d4ed8; "
                + "-fx-background-radius: 10; -fx-padding: 1 8 1 8; -fx-font-size: 11px; -fx-font-weight: bold;");
        detailsNsChip.setTooltip(new Tooltip("Namespace of this resource"));
        HBox subtitleRow = new HBox(8, detailsSubtitle, detailsNsChip);
        subtitleRow.setAlignment(Pos.CENTER_LEFT);
        VBox titleBox = new VBox(2, detailsTitle, subtitleRow);
        HBox header = new HBox(8, titleBox, spacer, detailsActionsBtn, close);
        header.setAlignment(Pos.TOP_LEFT);
        header.setPadding(new Insets(14, 14, 8, 16));
        header.getStyleClass().add("details-header");

        overviewBox.setPadding(new Insets(12, 16, 12, 16));

        yamlArea.setEditable(true);
        yamlArea.setWrapText(false);
        yamlArea.getStyleClass().add("yaml-area");

        eventsArea.setEditable(false);
        eventsArea.setWrapText(true);
        eventsArea.getStyleClass().add("yaml-area");

        overviewTab.setClosable(false);
        ScrollPane overviewScroll = new ScrollPane(overviewBox);
        overviewScroll.setFitToWidth(true);
        overviewScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        overviewTab.setContent(overviewScroll);
        yamlTab.setClosable(false);
        yamlTab.setContent(buildYamlPane());
        eventsTab.setClosable(false);
        eventsTab.setContent(buildEventsPane());
        logsTab.setClosable(false);
        logsTab.setContent(buildLogsPane());
        shellTab.setClosable(false);
        shellTab.setContent(buildShellPane());
        metricsTab.setClosable(false);
        metricsTab.setContent(buildMetricsPane());
        historyTab.setClosable(false);
        historyTab.setContent(buildRolloutPane());
        statusBox.setPadding(new Insets(12));
        javafx.scene.control.ScrollPane statusScroll = new javafx.scene.control.ScrollPane(statusBox);
        statusScroll.setFitToWidth(true);
        statusTab.setClosable(false);
        statusTab.setContent(statusScroll);
        detailsTabs.getTabs().setAll(overviewTab, yamlTab, eventsTab);
        VBox.setVgrow(detailsTabs, Priority.ALWAYS);

        detailsPane.getChildren().setAll(header, detailsTabs);
        return detailsPane;
    }

    /** The YAML tab content: an editable manifest with Apply / Reload. */
    private VBox buildYamlPane() {
        Button apply = new Button("Apply");
        yamlApplyBtn = apply;
        apply.getStyleClass().add("accent-button");
        apply.setOnAction(e -> applyYamlAction());

        Button reload = new Button("Reload");
        reload.getStyleClass().add("icon-button");
        reload.setOnAction(e -> reloadYaml());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label hint = new Label("Editable — edits are applied only when you click Apply.");
        hint.getStyleClass().add("muted");

        HBox controls = new HBox(8, hint, spacer, reload, apply);
        controls.setAlignment(Pos.CENTER_LEFT);
        controls.setPadding(new Insets(8, 12, 8, 12));

        VBox.setVgrow(yamlArea, Priority.ALWAYS);
        return new VBox(controls, yamlArea);
    }

    /**
     * The Deployment History tab: revisions (like {@code kubectl rollout history}), a diff of the selected
     * revision's pod template against what's running, and a one-click rollback.
     */
    private VBox buildRolloutPane() {
        Label hint = new Label("Each revision is a ReplicaSet. Select one to see how it differs from what's running.");
        hint.getStyleClass().add("muted");
        hint.setWrapText(true);
        Button refresh = new Button("⟳");
        refresh.getStyleClass().add("icon-button");
        refresh.setTooltip(new Tooltip("Reload history"));
        refresh.setOnAction(e -> {
            if (rolloutDeployment != null) {
                loadRolloutHistory(rolloutDeployment);
            }
        });
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox top = new HBox(8, hint, sp, refresh);
        top.setAlignment(Pos.CENTER_LEFT);

        rolloutTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        rolloutTable.setFixedCellSize(30);
        rolloutTable.setPrefHeight(190);
        rolloutTable.setMinHeight(120);
        rolloutTable.setPlaceholder(new Label("No revisions found."));
        rolloutTable.getColumns().setAll(List.of(
                simpleCol("Rev", (com.kubedesk.service.Dtos.DeploymentRevision r) ->
                        (r.current() ? "● " : "") + r.revision(), 60),
                simpleCol("Change cause", r -> r.changeCause().isBlank() ? "-" : r.changeCause(), 200),
                simpleCol("Images", com.kubedesk.service.Dtos.DeploymentRevision::images, 220),
                simpleCol("Pods", r -> String.valueOf(r.pods()), 50),
                simpleCol("Age", com.kubedesk.service.Dtos.DeploymentRevision::age, 60)));
        rolloutTable.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> rolloutShowDiff(b));
        rolloutTable.setRowFactory(tv -> {
            TableRow<com.kubedesk.service.Dtos.DeploymentRevision> row = new TableRow<>();
            MenuItem rb = new MenuItem("↶ Roll back to this revision");
            rb.setOnAction(e -> rolloutRollback(row.getItem()));
            ContextMenu menu = new ContextMenu(rb);
            menu.setOnShowing(e -> rb.setDisable(row.getItem() == null || row.getItem().current()
                    || !canPatchDeployments()));
            row.contextMenuProperty().bind(javafx.beans.binding.Bindings.when(row.emptyProperty())
                    .then((ContextMenu) null).otherwise(menu));
            return row;
        });

        rolloutRollbackBtn.getStyleClass().add("accent-button");
        rolloutRollbackBtn.setOnAction(e -> rolloutRollback(rolloutTable.getSelectionModel().getSelectedItem()));
        rolloutDiffHeader.getStyleClass().add("kv-key");
        rolloutDiffHeader.setWrapText(true);
        Region sp2 = new Region();
        HBox.setHgrow(sp2, Priority.ALWAYS);
        HBox diffBar = new HBox(8, rolloutDiffHeader, sp2, rolloutRollbackBtn);
        diffBar.setAlignment(Pos.CENTER_LEFT);

        rolloutDiffList.getStyleClass().add("diff-list");
        rolloutDiffList.setPlaceholder(new Label(""));
        rolloutDiffList.setCellFactory(lv -> diffCell());
        VBox.setVgrow(rolloutDiffList, Priority.ALWAYS);

        VBox box = new VBox(8, top, rolloutTable, diffBar, rolloutDiffList);
        box.setPadding(new Insets(8, 12, 8, 12));
        rolloutShowDiff(null);
        return box;
    }

    private static <T> TableColumn<T, String> simpleCol(String title, java.util.function.Function<T, String> get,
                                                        double width) {
        TableColumn<T, String> col = new TableColumn<>(title);
        col.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue() == null ? "" : nullToDash(get.apply(c.getValue()))));
        col.setPrefWidth(width);
        return col;
    }

    /** A list cell coloring unified-diff lines: "+ " added, "- " removed, "  " context, else muted. */
    private static javafx.scene.control.ListCell<String> diffCell() {
        return new javafx.scene.control.ListCell<>() {
            @Override
            protected void updateItem(String line, boolean empty) {
                super.updateItem(line, empty);
                getStyleClass().removeAll("diff-add", "diff-del", "diff-ctx", "diff-meta");
                if (empty || line == null) {
                    setText(null);
                    return;
                }
                setText(line);
                if (line.startsWith("+ ")) {
                    getStyleClass().add("diff-add");
                } else if (line.startsWith("- ")) {
                    getStyleClass().add("diff-del");
                } else if (line.startsWith("  ")) {
                    getStyleClass().add("diff-ctx");
                } else {
                    getStyleClass().add("diff-meta");
                }
            }
        };
    }

    private boolean canPatchDeployments() {
        return currentPermissions.can("apps", "deployments", "patch")
                || currentPermissions.can("apps", "deployments", "update");
    }

    private void loadRolloutHistory(String name) {
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null) {
            return;
        }
        int gen = ++rolloutGen;
        rolloutDeployment = name;
        rolloutRevisions = List.of();
        rolloutTable.setItems(FXCollections.observableArrayList());
        rolloutTable.setPlaceholder(new Label("Loading…"));
        rolloutShowDiff(null);
        String ns = detailNs();
        runAsync(() -> service.deploymentHistory(ctx.name(), ns, name), revs -> {
            if (gen != rolloutGen) {
                return;
            }
            rolloutRevisions = revs;
            rolloutTable.setPlaceholder(new Label("No revisions found."));
            rolloutTable.setItems(FXCollections.observableArrayList(revs));
            // Preselect the previous revision — the usual rollback target — so its diff shows right away.
            revs.stream().filter(r -> !r.current()).findFirst()
                    .ifPresent(r -> rolloutTable.getSelectionModel().select(r));
        });
    }

    private void rolloutShowDiff(com.kubedesk.service.Dtos.DeploymentRevision rev) {
        var running = rolloutRevisions.stream().filter(com.kubedesk.service.Dtos.DeploymentRevision::current)
                .findFirst().orElse(null);
        rolloutRollbackBtn.setDisable(true);
        if (rev == null) {
            rolloutDiffHeader.setText(rolloutRevisions.size() <= 1 && !rolloutRevisions.isEmpty()
                    ? "Only one revision so far — nothing to roll back to."
                    : "Select a revision to compare it with what's running.");
            rolloutDiffList.getItems().clear();
            return;
        }
        if (rev.current() || running == null) {
            rolloutDiffHeader.setText("Revision " + rev.revision() + " is what's running now.");
            rolloutDiffList.setItems(FXCollections.observableArrayList(
                    ("  " + rev.templateYaml().replace("\n", "\n  ")).split("\n")));
            return;
        }
        rolloutDiffHeader.setText("Rolling back to revision " + rev.revision() + " changes the pod template like this"
                + "  (− running rev " + running.revision() + ", + rev " + rev.revision() + ")");
        rolloutDiffList.setItems(FXCollections.observableArrayList(
                unifiedDiff(running.templateYaml(), rev.templateYaml()).split("\n")));
        rolloutRollbackBtn.setText("↶ Roll back to revision " + rev.revision());
        rolloutRollbackBtn.setDisable(!canPatchDeployments());
    }

    private void rolloutRollback(com.kubedesk.service.Dtos.DeploymentRevision rev) {
        String name = rolloutDeployment;
        ContextInfo ctx = contextBox.getValue();
        if (rev == null || rev.current() || name == null || ctx == null) {
            return;
        }
        String ns = detailNs();
        boolean ok = confirm("Roll back " + name + " to revision " + rev.revision() + "?",
                "Images: " + rev.images()
                        + (rev.changeCause().isBlank() ? "" : "\nChange cause: " + rev.changeCause())
                        + "\n\nThis copies revision " + rev.revision() + "'s pod template back into the Deployment "
                        + "and starts a normal rolling update — same as\n"
                        + "kubectl rollout undo deployment/" + name + " --to-revision=" + rev.revision()
                        + "\n\nIt then shows up as the newest revision number.");
        if (!ok) {
            return;
        }
        status("Rolling back " + name + " to revision " + rev.revision() + "…");
        runAsyncVoid(() -> service.rollbackDeployment(ctx.name(), ns, name, rev.revision()), () -> {
            status("Rolled back " + name + " to revision " + rev.revision() + " — rolling update started.");
            afterMutation();
            // Give the controller a moment to renumber the revisions, then reload.
            javafx.animation.PauseTransition wait = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(1.5));
            wait.setOnFinished(e -> {
                if (name.equals(rolloutDeployment)) {
                    loadRolloutHistory(name);
                }
            });
            wait.play();
        });
    }

    /** The Shell tab: a command console into a pod container (connect, type commands, see output). */
    private VBox buildShellPane() {
        shellContainerBox.setMinWidth(150);

        shellConnectBtn.getStyleClass().add("accent-button");
        shellConnectBtn.setOnAction(e -> toggleShell());

        shellScriptBtn.setDisable(true);
        shellScriptBtn.setTooltip(new Tooltip(
                "Paste a multi-line script and run it through an interpreter on the pod.\n"
                + "The script is base64-encoded and piped in, so newlines, indentation and\n"
                + "quotes survive intact — unlike typing it line by line."));
        shellScriptBtn.setOnAction(e -> openRunScriptDialog());

        // Mode toggle: TTY (interactive, default) vs Console. Switching while connected
        // closes the live session first.
        shellTtyRadio.setToggleGroup(shellModeGroup);
        shellConsoleRadio.setToggleGroup(shellModeGroup);
        shellTtyRadio.setSelected(true);
        shellTtyRadio.setTooltip(new Tooltip("A real terminal (TTY): live prompt, arrow-key history, and interactive "
                + "programs like vim, top and less. Click the terminal to type."));
        shellConsoleRadio.setTooltip(new Tooltip("Type whole commands in the line below and press Enter. "
                + "Interactive programs won't work, but it's the simplest way to run a quick "
                + "command."));
        // TTY is the default; the radio order matches.
        HBox modeGroup = new HBox(6, shellTtyRadio, shellConsoleRadio);
        modeGroup.setAlignment(Pos.CENTER_LEFT);
        modeGroup.getStyleClass().add("shell-mode");
        modeGroup.setPadding(new Insets(2, 6, 2, 8));
        shellModeGroup.selectedToggleProperty().addListener((o, a, b) -> {
            if (execSession != null) {
                closeExec();
            }
        });

        shellCopyBtn = new Button("Copy");
        shellCopyBtn.getStyleClass().add("icon-button");
        shellCopyBtn.setTooltip(new Tooltip("Copy the terminal contents to the clipboard"));
        shellCopyBtn.setOnAction(e -> {
            String text = (shellTtyMode() && shellTerminal != null)
                    ? shellTerminal.toText()
                    : shellArea.getText();
            if (text != null && !text.isEmpty()) {
                var clipContent = new javafx.scene.input.ClipboardContent();
                clipContent.putString(text);
                javafx.scene.input.Clipboard.getSystemClipboard().setContent(clipContent);
                shellCopyBtn.setText("✓");
                javafx.animation.PauseTransition pt = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(1.2));
                pt.setOnFinished(ev -> shellCopyBtn.setText("Copy"));
                pt.play();
            }
        });

        Button shellDetachBtn = new Button("⧉ Detach");
        shellDetachBtn.getStyleClass().add("icon-button");
        shellDetachBtn.setTooltip(new Tooltip("Open a new shell for this pod in its own window. It's a separate session: "
                + "this tab's session isn't moved, and closing the window ends only that one."));
        shellDetachBtn.setOnAction(e -> detachShell());

        // A FlowPane wraps onto a second row on narrow windows instead of clipping/distorting.
        // The mode explanation lives in the radio tooltips rather than a long inline note.
        HBox containerGroup = new HBox(6, new Label("Container:"), shellContainerBox);
        containerGroup.setAlignment(Pos.CENTER_LEFT);
        FlowPane controls = new FlowPane(8, 6,
                containerGroup, modeGroup, shellConnectBtn, shellScriptBtn, shellCopyBtn, shellDetachBtn);
        controls.setAlignment(Pos.CENTER_LEFT);
        controls.setRowValignment(javafx.geometry.VPos.CENTER);
        controls.setPadding(new Insets(8, 12, 8, 12));

        shellArea.setEditable(false);
        shellArea.setWrapText(false);
        shellArea.getStyleClass().addAll("yaml-area", "logs-area");
        VBox.setVgrow(shellArea, Priority.ALWAYS);
        // In TTY mode keystrokes are captured by scene-level filters (see installTtyKeyCapture) and the
        // terminal grid reports its own size changes, which are forwarded to the PTY.

        shellInput.setPromptText("Type a command and press Enter…");
        shellInput.getStyleClass().add("shell-input");
        shellInput.setDisable(true);
        shellInput.setOnAction(e -> sendShellCommand());

        VBox pane = new VBox(controls, shellArea, shellInput);
        return pane;
    }

    private boolean shellTtyMode() {
        return execSession != null && execSession.isTty();
    }

    /**
     * Switch the Shell tab between the ANSI terminal grid (TTY) and the plain TextArea (console).
     * The terminal is created lazily on first use, sized to the area it replaces.
     */
    private void showTerminal(boolean show) {
        if (show) {
            if (shellTerminal == null) {
                // The grid sizes itself to the space it is given and reports every change.
                shellTerminal = new TerminalGrid();
                shellTerminal.setFocusTraversable(true);
                shellTerminal.setOnGridResize((c, r) -> {
                    ExecSession es = execSession;
                    if (es != null && es.isTty()) {
                        es.resize(c, r);
                    }
                });
                shellTerminal.setOnPaste(txt -> {
                    ExecSession es = execSession;
                    if (es != null && es.isTty()) {
                        es.sendRaw(txt.getBytes(StandardCharsets.UTF_8));
                    }
                });
                // Insert the terminal at the same position as shellArea in the parent VBox.
                javafx.scene.layout.VBox parent = (javafx.scene.layout.VBox) shellArea.getParent();
                int idx = parent.getChildren().indexOf(shellArea);
                parent.getChildren().add(idx, shellTerminal);
                // Resize the terminal to fill the area (same growth policy).
                VBox.setVgrow(shellTerminal, Priority.ALWAYS);
            }
            shellArea.setVisible(false);
            shellArea.setManaged(false);
            shellTerminal.setVisible(true);
            shellTerminal.setManaged(true);
        } else {
            if (shellTerminal != null) {
                shellTerminal.setVisible(false);
                shellTerminal.setManaged(false);
            }
            shellArea.setVisible(true);
            shellArea.setManaged(true);
        }
    }

    /** Forward a key press (special keys, Ctrl combos, copy/paste) from the terminal to the PTY. */
    private void forwardTtyKey(javafx.scene.input.KeyEvent e) {
        ExecSession s = execSession;
        if (s != null && s.isTty() && shellTerminal != null) {
            shellTerminal.handleKeyPressed(e, s::sendRaw);
        }
    }

    /** Forward printable characters (letters, digits, symbols, IME text) from KEY_TYPED events. */
    private void forwardTtyTyped(javafx.scene.input.KeyEvent e) {
        ExecSession s = execSession;
        if (s != null && s.isTty() && shellTerminal != null) {
            shellTerminal.handleKeyTyped(e, s::sendRaw);
        }
    }

    /** Push the terminal's current size to the PTY so interactive apps lay out correctly. */
    private void sendTtyResize() {
        ExecSession s = execSession;
        if (s == null || !s.isTty()) {
            return;
        }
        if (shellTerminal != null && shellTerminal.isVisible()) {
            // The grid owns its own size; the PTY must match it exactly.
            s.resize(shellTerminal.getCols(), shellTerminal.getRows());
        }
    }

    private void toggleShell() {
        if (execSession != null) {
            closeExec();
        } else {
            connectShell();
        }
    }

    /** Open the shell in a separate window (keeps the inline tab's session alive). */
    private void detachShell() {
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null || shellPod == null) {
            return;
        }
        if (openWindows.focusExisting(OpenWindows.key(OpenWindows.Kind.SHELL, ctx.name(),
                detailNs(), shellPod))) {
            return; // already detached: just bring it forward
        }
        new ShellWindow(service, ctx.name(), detailNs(), shellPod,
                shellContainerBox.getValue(), openWindows).show();
    }

    private void connectShell() {
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null || shellPod == null) {
            return;
        }
        String container = shellContainerBox.getValue();
        String pod = shellPod;
        String ns = detailNs();
        boolean tty = shellTtyRadio.isSelected();
        shellArea.appendText("Connecting to " + pod
                + (container != null ? " [" + container + "]" : "")
                + (tty ? " (terminal)" : " (simple)") + " …\n");
        shellConnectBtn.setDisable(true);

        final boolean wantTty = tty;
        ttyConnecting = wantTty;
        if (wantTty) {
            showTerminal(true); // so the shell's first prompt isn't lost while we finish connecting
            shellTerminal.write("\u001bc\u001b[3J"); // fresh screen for the new session
        }
        Task<ExecSession> task = new Task<>() {
            @Override protected ExecSession call() {
                return wantTty
                        ? service.execTty(ctx.name(), ns, pod, container,
                                MainView.this::appendShellOutput, MainView.this::onExecClosed)
                        : service.exec(ctx.name(), ns, pod, container,
                                MainView.this::appendShellOutput, MainView.this::onExecClosed);
            }
        };
        task.setOnSucceeded(e -> {
            shellConnectBtn.setDisable(false);
            ttyConnecting = false;
            ExecSession session = task.getValue();
            if (!pod.equals(shellPod)) { // user moved to another pod while we were connecting
                session.close();
                return;
            }
            execSession = session;
            if (session.isTty()) {
                // Switch to the ANSI terminal grid.
                showTerminal(true);
                shellArea.clear();
                shellInput.setDisable(true);
                shellScriptBtn.setDisable(true);
                sendTtyResize();
                installTtyKeyCapture();
                if (shellTerminal != null) {
                    shellTerminal.requestFocus();
                }
            } else {
                showTerminal(false);
                shellArea.appendText("✓ Connected (" + session.shell() + "). There's no prompt in this console: "
                        + "type a command below (e.g. ls, env, cat /etc/os-release) and press Enter.\n");
                shellInput.setDisable(false);
                shellScriptBtn.setDisable(false);
                shellInput.requestFocus();
            }
            shellConnectBtn.setText("Disconnect");
        });
        task.setOnFailed(e -> {
            shellConnectBtn.setDisable(false);
            ttyConnecting = false;
            showTerminal(false);
            Throwable ex = task.getException();
            shellArea.appendText("✗ " + (ex != null ? ex.getMessage() : "Could not open a shell.") + "\n");
        });
        pool.submit(task);
    }

    private void sendShellCommand() {
        if (execSession == null) {
            return;
        }
        String cmd = shellInput.getText();
        shellArea.appendText("$ " + cmd + "\n"); // echo, since we run without a TTY
        execSession.send(cmd + "\n");
        shellInput.clear();
    }

    /** Illustrative script shown pre-filled in the Run-script dialog; users replace it with their own. */
    private static final String EXAMPLE_SCRIPT = """
            # Example: check this pod can reach its blob storage.
            # Replace with your own script, then click Run.
            import os
            import sys

            conn = os.environ.get("AZURE_STORAGE_CONNECTION_STRING")
            if not conn:
                sys.exit("FAIL: AZURE_STORAGE_CONNECTION_STRING is not set")

            from azure.storage.blob import BlobServiceClient

            svc = BlobServiceClient.from_connection_string(conn)
            containers = [c.name for c in svc.list_containers()]
            print("OK: blob storage reachable. Containers:", containers)
            """;

    /**
     * Prompt for a multi-line script and the interpreter command to feed it to, then run it on the pod.
     * Typing a script line by line into an interactive {@code /bin/sh} mangles blank lines, indentation
     * and quoting; here the whole script is base64-encoded locally and piped straight into the chosen
     * interpreter ({@code … | base64 -d | <command>}), so its bytes never touch the shell parser.
     */
    private void openRunScriptDialog() {
        if (execSession == null) {
            return;
        }

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Run script on pod");
        dialog.initOwner(getScene() != null ? getScene().getWindow() : null);
        ButtonType runType = new ButtonType("Run", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(runType, ButtonType.CANCEL);

        TextArea scriptArea = new TextArea(EXAMPLE_SCRIPT);
        scriptArea.setPromptText("Paste your script here — e.g. a Python snippet the agent gave you.");
        scriptArea.setWrapText(false);
        scriptArea.setPrefRowCount(16);
        scriptArea.setPrefColumnCount(72);
        scriptArea.getStyleClass().add("yaml-area");
        VBox.setVgrow(scriptArea, Priority.ALWAYS);

        TextField commandField = new TextField(lastScriptCommand);
        commandField.setPromptText("python3 -   (or: sh, bash, node, ruby …)");

        Label pipeLabel = new Label("Pipe into:");
        HBox commandRow = new HBox(8, pipeLabel, commandField);
        commandRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(commandField, Priority.ALWAYS);

        Label hint = new Label("The script is base64-encoded and piped in, so indentation and quotes"
                + " survive. Non-TTY: interactive prompts won't work. Requires base64 on the pod.");
        hint.getStyleClass().add("muted");
        hint.setWrapText(true);

        VBox content = new VBox(10, scriptArea, commandRow, hint);
        content.setPadding(new Insets(10));
        content.setPrefWidth(560);
        dialog.getDialogPane().setContent(content);

        // Disable Run until there's a script and a command to run it with.
        var runBtn = dialog.getDialogPane().lookupButton(runType);
        runBtn.setDisable(true);
        Runnable validate = () -> runBtn.setDisable(
                scriptArea.getText().isBlank() || commandField.getText().isBlank());
        scriptArea.textProperty().addListener((o, a, b) -> validate.run());
        commandField.textProperty().addListener((o, a, b) -> validate.run());
        validate.run();

        Platform.runLater(scriptArea::requestFocus);

        Optional<ButtonType> result = dialog.showAndWait();
        if (result.isPresent() && result.get() == runType) {
            runScriptOnPod(scriptArea.getText(), commandField.getText().trim());
        }
    }

    /** Base64-encode {@code script} and pipe it into {@code command} on the connected pod. */
    private void runScriptOnPod(String script, String command) {
        if (execSession == null || script == null || command.isBlank()) {
            return;
        }
        lastScriptCommand = command;

        String b64 = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_8));
        // Guard on base64's presence so a minimal/distroless image gives a clear message, not a hang.
        String line = "if command -v base64 >/dev/null 2>&1; then "
                + "printf '%s' '" + b64 + "' | base64 -d | " + command + "; "
                + "else echo '[kubedesk] base64 not found on this pod — cannot run script this way'; fi\n";

        long lines = script.lines().count();
        shellArea.appendText("$ [run script: " + lines + (lines == 1 ? " line" : " lines")
                + " piped into `" + command + "`]\n");
        execSession.send(line);
    }

    private void appendShellOutput(String text) {
        Platform.runLater(() -> {
            if ((shellTtyMode() || ttyConnecting) && shellTerminal != null) {
                shellTerminal.write(text);
            } else {
                shellArea.appendText(text);
                shellArea.setScrollTop(Double.MAX_VALUE);
            }
        });
    }

    private void onExecClosed() {
        Platform.runLater(() -> {
            boolean wasTty = shellTtyMode();
            execSession = null;
            if (wasTty && shellTerminal != null) {
                // Keep the final screen visible instead of swapping the view away.
                shellTerminal.write("\r\n[session closed]\r\n");
            } else {
                shellArea.appendText("\n[session closed]\n");
            }
            shellConnectBtn.setText("Connect");
            shellInput.setDisable(true);
            shellScriptBtn.setDisable(true);
            removeTtyKeyCapture();
        });
    }


    /** Close any active shell session (on pod change, panel close, or app shutdown). */
    private void closeExec() {
        if (execSession != null) {
            try {
                execSession.close();
            } catch (Exception ignored) {
                // best-effort
            }
            execSession = null;
        }
        shellConnectBtn.setText("Connect");
        shellInput.setDisable(true);
        shellScriptBtn.setDisable(true);
        removeTtyKeyCapture();
    }

    /**
     * Install a scene-level key handler that forwards keystrokes to the PTY while the terminal
     * has focus. A focused non-editable {@link TextArea} swallows KeyEvent without reliably
     * delivering {@code setOnKeyPressed}, so we capture at the scene level (bubbling phase).
     */
    private void installTtyKeyCapture() {
        javafx.scene.Scene scene = shellArea.getScene();
        if (scene == null) {
            return;
        }
        removeTtyKeyCapture();
        // Capturing-phase filters run before the focused TextArea (or focus traversal / shortcuts)
        // can swallow the event, and don't clobber any existing scene handlers.
        ttyKeyScene = scene;
        scene.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, ttyPressedFilter);
        scene.addEventFilter(javafx.scene.input.KeyEvent.KEY_TYPED, ttyTypedFilter);
    }

    private javafx.scene.Scene ttyKeyScene;
    private final javafx.event.EventHandler<javafx.scene.input.KeyEvent> ttyPressedFilter = e -> {
        // In TTY mode the TextArea is hidden; forward when the terminal (or any of its children)
        // holds focus. We check the scene's focus owner to be safe.
        if (shellTtyMode() && terminalFocused()) {
            forwardTtyKey(e);
        }
    };
    private final javafx.event.EventHandler<javafx.scene.input.KeyEvent> ttyTypedFilter = e -> {
        if (shellTtyMode() && terminalFocused()) {
            forwardTtyTyped(e);
        }
    };

    /** True when the TTY terminal grid holds keyboard focus (or any descendant does). */
    private boolean terminalFocused() {
        if (shellTerminal == null || shellTerminal.getScene() == null) {
            return false;
        }
        javafx.scene.Node focus = shellTerminal.getScene().getFocusOwner();
        if (focus == null) {
            return false;
        }
        // Walk up the parent chain: if any ancestor is the terminal, it's "focused".
        javafx.scene.Node n = focus;
        while (n != null) {
            if (n == shellTerminal) {
                return true;
            }
            n = n.getParent();
        }
        return false;
    }

    /** Remove the TTY key-capture filters installed by {@link #installTtyKeyCapture()}. */
    private void removeTtyKeyCapture() {
        if (ttyKeyScene != null) {
            ttyKeyScene.removeEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, ttyPressedFilter);
            ttyKeyScene.removeEventFilter(javafx.scene.input.KeyEvent.KEY_TYPED, ttyTypedFilter);
            ttyKeyScene = null;
        }
    }

    private void reloadYaml() {
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null || currentDetailName == null) {
            return;
        }
        yamlArea.setText("Loading…");
        runAsync(() -> service.describeYaml(ctx.name(), detailNs(), detailKind, currentDetailName),
                yamlArea::setText);
    }

    /** The Events tab content: a refresh + copy toolbar above the read-only event text. */
    private VBox buildEventsPane() {
        Button refresh = new Button("↻");
        refresh.getStyleClass().add("icon-button");
        refresh.setTooltip(new Tooltip("Reload events"));
        refresh.setOnAction(e -> reloadEvents());

        Button copy = copyButton("Copy all events to the clipboard", eventsArea::getText, "events");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox controls = new HBox(8, refresh, spacer, copy);
        controls.setAlignment(Pos.CENTER_LEFT);
        controls.setPadding(new Insets(8, 12, 8, 12));

        VBox.setVgrow(eventsArea, Priority.ALWAYS);
        return new VBox(controls, eventsArea);
    }

    private void reloadEvents() {
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null || currentDetailName == null) {
            return;
        }
        eventsArea.setText("Loading…");
        runAsync(() -> service.describeEvents(ctx.name(), detailNs(), detailKind, currentDetailName),
                eventsArea::setText);
    }

    /**
     * A "⧉ Copy" toolbar button that copies whatever {@code text} yields when clicked (so it always
     * grabs the current content, not a snapshot) and confirms in the status bar.
     */
    private Button copyButton(String tooltip, Supplier<String> text, String what) {
        Button copy = new Button("⧉ Copy");
        copy.getStyleClass().add("icon-button");
        copy.setTooltip(new Tooltip(tooltip));
        copy.setOnAction(e -> {
            String value = text.get();
            if (value == null || value.isBlank() || "Loading…".equals(value)) {
                status("Nothing to copy yet.");
                return;
            }
            copyToClipboard(value);
            long lines = value.lines().count();
            status("Copied " + lines + (lines == 1 ? " line" : " lines") + " of " + what + " to the clipboard.");
        });
        return copy;
    }

    /**
     * A "Filter lines…" box plus its "✕" clear button and a live "showing X of Y" count. The case
     * insensitive filter hides non-matching lines from view only — Copy/Save still grab everything —
     * and the count makes it obvious when the box is narrowing the stream (e.g. to a handful of
     * lines in a 5000-line tail). Shared by the inline Logs tab and the detached {@link LogWindow}.
     */
    public static HBox buildFilterGroup(TextField filterField, LogBuffer buffer) {
        filterField.setPromptText("Filter lines…");
        filterField.setPrefColumnCount(20);

        Button clearFilter = new Button("✕");
        clearFilter.getStyleClass().add("icon-button");
        clearFilter.setTooltip(new Tooltip("Clear the line filter"));
        clearFilter.setOnAction(e -> filterField.clear());

        Label count = new Label();
        count.getStyleClass().add("log-filter-count");
        // Update the count whenever the query changes; the buffer re-renders as a side effect.
        filterField.textProperty().addListener((o, a, b) -> buffer.setFilter(b));
        // The buffer tells us whenever the view changes (text filter, level choice, grouping, new lines).
        buffer.addChangeListener(() -> updateFilterCount(count, buffer));

        HBox group = new HBox(4, filterField, clearFilter, count);
        group.setAlignment(Pos.CENTER_LEFT);
        return group;
    }

    /** "showing X of Y lines" while any view option narrows the log; hidden when everything is shown. */
    private static void updateFilterCount(Label count, LogBuffer buffer) {
        if (!buffer.isNarrowed()) {
            count.setText("");
            count.setVisible(false);
            count.setManaged(false);
            return;
        }
        count.setText("showing " + buffer.shownLineCount() + " of " + buffer.totalLineCount());
        count.setVisible(true);
        count.setManaged(true);
    }

    /**
     * A "Level" menu for the log toolbar: tick which severities to show (with live counts) or use a quick
     * pick ("Errors only", "Warnings and above"). Lines without a level of their own (stack traces) follow the
     * line above them. Disabled until a recognisable severity shows up in the logs. Shared by the inline Logs tab
     * and the detached {@link LogWindow}.
     */
    public static javafx.scene.control.MenuButton buildLevelControl(LogBuffer buffer) {
        javafx.scene.control.MenuButton btn = new javafx.scene.control.MenuButton("Level");
        btn.getStyleClass().add("icon-button");

        java.util.Map<LogLevel, javafx.scene.control.CheckMenuItem> items = new java.util.EnumMap<>(LogLevel.class);
        for (LogLevel l : LogLevel.values()) {
            javafx.scene.control.CheckMenuItem it = new javafx.scene.control.CheckMenuItem(l.label());
            it.setSelected(true);
            it.setOnAction(e -> {
                java.util.Set<LogLevel> sel = java.util.EnumSet.noneOf(LogLevel.class);
                items.forEach((lv, mi) -> {
                    if (mi.isSelected()) {
                        sel.add(lv);
                    }
                });
                buffer.setVisibleLevels(sel);
            });
            items.put(l, it);
        }

        javafx.scene.control.MenuItem errorsOnly = new javafx.scene.control.MenuItem("Errors only");
        errorsOnly.setOnAction(e -> applyLevels(buffer, items, java.util.EnumSet.of(LogLevel.ERROR)));
        javafx.scene.control.MenuItem warnUp = new javafx.scene.control.MenuItem("Warnings and above");
        warnUp.setOnAction(e -> applyLevels(buffer, items, java.util.EnumSet.of(LogLevel.ERROR, LogLevel.WARN)));
        javafx.scene.control.MenuItem all = new javafx.scene.control.MenuItem("Show all");
        all.setOnAction(e -> applyLevels(buffer, items, java.util.EnumSet.allOf(LogLevel.class)));

        btn.getItems().addAll(errorsOnly, warnUp, all, new SeparatorMenuItem());
        btn.getItems().addAll(items.values());

        Runnable refresh = () -> {
            for (LogLevel l : LogLevel.values()) {
                items.get(l).setText(l.label() + "  (" + buffer.countOf(l) + ")");
            }
            boolean any = buffer.hasLevels();
            btn.setDisable(!any);
            btn.setTooltip(new Tooltip(any
                    ? "Show only some severities (ERROR / WARN / …)"
                    : "No severity levels (ERROR / WARN / INFO …) detected in these logs yet"));
            java.util.Set<LogLevel> vis = buffer.visibleLevels();
            for (LogLevel l : LogLevel.values()) {
                items.get(l).setSelected(vis.contains(l)); // keep in step when the banner changes levels
            }
            String label = "Level";
            if (vis.size() != LogLevel.values().length) {
                label += ": " + (vis.size() <= 2
                        ? vis.stream().map(LogLevel::label).collect(java.util.stream.Collectors.joining(" · "))
                        : vis.size() + " of " + LogLevel.values().length);
            }
            btn.setText(label);
        };
        buffer.addChangeListener(refresh);
        refresh.run();
        return btn;
    }

    /**
     * A warning strip for heavy log streams, hidden otherwise. It explains that older lines are being
     * dropped to keep the app responsive and offers the three sensible responses: narrow to errors,
     * pause the view, or switch to a raw view with all processing off. Shared by the inline Logs tab and
     * the detached {@link LogWindow}.
     */
    public static HBox buildLogHealthBanner(LogBuffer buffer) {
        Label text = new Label();
        text.setWrapText(true);
        text.setMinWidth(0);
        HBox.setHgrow(text, Priority.ALWAYS);

        Button errorsOnly = new Button("Errors only");
        errorsOnly.getStyleClass().add("icon-button");
        errorsOnly.setTooltip(new Tooltip("Keep only ERROR lines (filtered as they arrive, so it reaches further back)"));
        errorsOnly.setOnAction(e -> buffer.setVisibleLevels(java.util.EnumSet.of(LogLevel.ERROR)));

        Button pause = new Button("Pause");
        pause.getStyleClass().add("icon-button");
        pause.setOnAction(e -> buffer.setPaused(!buffer.isPaused()));

        Button rawBtn = new Button("Raw view");
        rawBtn.getStyleClass().add("icon-button");
        rawBtn.setOnAction(e -> buffer.setRawMode(!buffer.isRawMode()));

        HBox banner = new HBox(10, text, errorsOnly, pause, rawBtn);
        banner.getStyleClass().add("log-warning");
        banner.setAlignment(Pos.CENTER_LEFT);
        banner.setPadding(new Insets(6, 12, 6, 12));

        Runnable refresh = () -> {
            boolean show = buffer.isHeavy();
            banner.setVisible(show);
            banner.setManaged(show);
            if (!show) {
                return;
            }
            StringBuilder sb = new StringBuilder("⚠ High-volume logs");
            if (buffer.lastRate() > 0) {
                sb.append(" (~").append(Math.round(buffer.lastRate())).append(" lines/s)");
            }
            sb.append(" — showing the latest ").append(LogBuffer.RETAIN_LINES)
                    .append(" lines; ").append(buffer.droppedLines()).append(" older dropped to keep the app responsive.");
            if (buffer.isRawMode()) {
                sb.append(" Raw view: filters off.");
            } else if (buffer.isNarrowed()) {
                sb.append(" Filtering as lines arrive; filtered-out lines are not kept.");
            }
            if (buffer.isPaused()) {
                sb.append(" Paused — ").append(buffer.linesWhilePaused()).append(" new lines.");
            }
            text.setText(sb.toString());
            pause.setText(buffer.isPaused() ? "Resume" : "Pause");
            rawBtn.setText(buffer.isRawMode() ? "Use filters" : "Raw view");
        };
        buffer.addChangeListener(refresh);
        refresh.run();
        return banner;
    }

    private static void applyLevels(LogBuffer buffer,
                                    java.util.Map<LogLevel, javafx.scene.control.CheckMenuItem> items,
                                    java.util.Set<LogLevel> levels) {
        items.forEach((lv, mi) -> mi.setSelected(levels.contains(lv)));
        buffer.setVisibleLevels(levels);
    }

    /** A thin vertical rule that visually groups the log toolbar (what / how / actions). */
    public static Region toolbarSep() {
        Region sep = new Region();
        sep.getStyleClass().add("sep");
        return sep;
    }

    /** A "● live"/"● ended" pill for a log stream, kept in sync with {@code alive}. */
    public static Label logLiveIndicator() {
        Label pill = new Label("● live");
        pill.getStyleClass().add("log-live");
        pill.setTooltip(new Tooltip("Live: new log lines stream in as they arrive"));
        return pill;
    }

    /** Update a live/ended pill: green "● live" while {@code alive}, amber "● ended" (or hidden) after. */
    public static void setLogLive(Label pill, boolean alive) {
        pill.pseudoClassStateChanged(ENDED_PSEUDO, !alive);
        pill.setText(alive ? "● live" : "● ended");
        pill.setTooltip(new Tooltip(alive
                ? "Live: new log lines stream in as they arrive"
                : "The stream has ended — new lines won't arrive until you press Follow again"));
    }

    /** The Logs tab content: container picker + tail-size picker + refresh + a monospace log view. */
    private VBox buildLogsPane() {
        containerBox.setMinWidth(150);
        containerBox.setOnAction(e -> loadLogs());

        tailBox.setItems(FXCollections.observableArrayList(100, 500, 1000, 5000));
        tailBox.setValue(500);
        tailBox.setOnAction(e -> loadLogs());

        // A colored dot reflecting the pod's phase (green Running, amber Pending, red failing).
        logStatusDot.getStyleClass().add("status-dot");
        logStatusDot.setVisible(false);

        Button refresh = new Button("↻");
        refresh.getStyleClass().add("icon-button");
        refresh.setOnAction(e -> loadLogs());

        // Follow = live tail (kubectl logs -f). A toggle that starts/stops the stream; the button
        // reads "Follow" (start) or "Following…" (stop), and the ● live / ● ended pill beside it
        // shows whether the stream is actually connected. Toggling re-runs loadLogs(), which starts
        // or stops the stream from this button's state.
        Label livePill = logLivePill = logLiveIndicator();
        livePill.setVisible(false);
        livePill.setManaged(false);
        followToggle.getStyleClass().add("log-follow");
        followToggle.setOnAction(e -> loadLogs());
        followToggle.selectedProperty().addListener((o, was, following) -> {
            followToggle.setText(following ? "Following…" : "Follow");
            followToggle.setTooltip(new Tooltip(following
                    ? "Stop following (keeps the lines shown so far)"
                    : "Follow live — stream new log lines as they arrive (kubectl logs -f)"));
            setLogLive(livePill, following && logStreamAlive);
        });
        followToggle.setText("Follow");
        followToggle.setTooltip(new Tooltip("Follow live — stream new log lines as they arrive (kubectl logs -f)"));

        Button detach = new Button("⧉ Detach");
        detach.getStyleClass().add("icon-button");
        detach.setTooltip(new Tooltip("Open these logs in a separate window (keeps streaming while you work)"));
        detach.setOnAction(e -> detachLogs());

        // Previous = logs of the prior (terminated) container — the way to see why a pod crashed.
        // A dead container can't stream, so turning this on disables Follow.
        previousCheck.setTooltip(new Tooltip("Show the previous (crashed/restarted) container's logs"));
        previousCheck.setOnAction(e -> loadLogs());
        followToggle.disableProperty().bind(previousCheck.selectedProperty());

        // Timestamps = prefix each line with the server's timestamp (works live and one-shot).
        timestampsCheck.setTooltip(new Tooltip("Prefix each line with the server timestamp"));
        timestampsCheck.setOnAction(e -> loadLogs());

        Button save = new Button("Save…");
        save.getStyleClass().add("accent-button");
        save.setOnAction(e -> saveLogs());

        Button copy = copyButton("Copy the whole log tail to the clipboard", logBuffer::raw, "logs");

        // Filter: a case-insensitive "show only matching lines" box with a live "showing X of Y"
        // count and a ✕ to clear it. The full log is kept in logBuffer, so filtering only hides
        // lines from view (Copy/Save still get everything).
        TextField filterField = new TextField();
        HBox filterGroup = buildFilterGroup(filterField, logBuffer);

        // Wrap long lines on/off.
        ToggleButton wrap = new ToggleButton("⤶");
        wrap.getStyleClass().add("log-follow");
        wrap.setTooltip(new Tooltip("Wrap long lines"));
        logsArea.wrapTextProperty().bind(wrap.selectedProperty());

        // Clear the current view (the stream, if following, keeps appending new lines after).
        // A plain word, not "⌫" — that glyph reads as "delete" and this wipes the view without undo.
        Button clear = new Button("Clear");
        clear.getStyleClass().add("icon-button");
        clear.setTooltip(new Tooltip("Clear the log view (the live stream keeps appending new lines)"));
        clear.setOnAction(e -> {
            logBuffer.clear();
            livePill.setVisible(false);
            livePill.setManaged(false);
        });

        // The toolbar groups into WHAT (container, tail) | HOW (follow, previous, timestamps) |
        // ACTIONS (filter, wrap, clear, copy, save, detach), with thin rules between the groups so
        // the row reads at a glance. A FlowPane wraps it to a second line on a narrow window.
        HBox containerGroup = new HBox(6, new Label("Container:"), containerBox);
        containerGroup.setAlignment(Pos.CENTER_LEFT);
        HBox tailGroup = new HBox(6, new Label("Tail:"), tailBox);
        tailGroup.setAlignment(Pos.CENTER_LEFT);
        HBox howGroup = new HBox(8, followToggle, livePill, previousCheck, timestampsCheck);
        howGroup.setAlignment(Pos.CENTER_LEFT);

        FlowPane controls = new FlowPane(8, 8,
                logStatusDot, containerGroup, tailGroup, refresh,
                toolbarSep(), howGroup,
                toolbarSep(), filterGroup, buildLevelControl(logBuffer), wrap, clear, copy, save,
                toolbarSep(), detach);
        controls.getStyleClass().add("log-toolbar");
        controls.setAlignment(Pos.CENTER_LEFT);
        controls.setPadding(new Insets(8, 12, 8, 12));

        logsArea.setEditable(false);
        logsArea.getStyleClass().addAll("yaml-area", "logs-area");

        // A "jump to latest" pill floats over the bottom-right of the log view while you're scrolled
        // up; clicking it re-pins to the newest line. Hidden whenever you're already at the bottom.
        Button jump = new Button("↓ Jump to latest");
        jump.getStyleClass().add("jump-latest");
        jump.setOnAction(e -> logTail.scrollToBottom());
        jump.visibleProperty().bind(logTail.atBottomProperty().not());
        jump.managedProperty().bind(jump.visibleProperty());
        StackPane.setAlignment(jump, Pos.BOTTOM_RIGHT);
        StackPane.setMargin(jump, new Insets(0, 16, 16, 0));

        StackPane logStack = new StackPane(logsArea, jump);
        VBox.setVgrow(logStack, Priority.ALWAYS);

        VBox pane = new VBox(controls, buildLogHealthBanner(logBuffer), logStack);
        return pane;
    }

    /** Open details for a table row (uses the current kind and the row's cell values for Overview). */
    private void showDetails(List<String> row, Tab target) {
        if (row == null) {
            return;
        }
        openDetails(refOf(row), row, target);
    }

    /** Open details for a resource by kind + name (used by the topology view; row may be null). */
    private void showDetailsFor(ResourceKind kind, String name) {
        openDetails(kind, name, null, yamlTab);
    }

    /** Open details for a resource named in the current single-namespace scope (topology, navigation). */
    private void openDetails(ResourceKind kind, String name, List<String> row, Tab target) {
        openDetails(refInScope(kind, name), row, target);
    }

    /**
     * Populate and reveal the details panel for a resource. When {@code row} is non-null its cell
     * values populate the Overview; otherwise only the name is shown (YAML has the full picture).
     */
    private void openDetails(ResourceRef ref, List<String> row, Tab target) {
        if (ref == null || ref.name().isEmpty()) {
            return;
        }
        ResourceKind kind = ref.kind();
        String name = ref.name();
        detailRef = ref;
        detailKind = kind;
        currentDetailName = name;
        detailsTitle.setText(name);
        detailsSubtitle.setText(kind.label());
        detailsNsChip.setText(ref.namespace());
        detailsNsChip.setVisible(kind.namespaced() && !ref.namespace().isEmpty());
        detailsNsChip.setManaged(detailsNsChip.isVisible());
        populateDetailsActions(ref);

        // Overview: from the row's cells when we have them, else just the name. Values are selectable
        // read-only fields, so you can select + Ctrl+C or right-click → Copy to share them.
        overviewBox.getChildren().clear();
        StringBuilder all = new StringBuilder();
        if (row != null) {
            List<String> cols = currentData.columns();
            for (int i = 0; i < cols.size(); i++) {
                String value = i < row.size() ? row.get(i) : "";
                all.append(cols.get(i)).append(": ").append(value).append('\n');
                Label key = new Label(cols.get(i));
                key.getStyleClass().add("kv-key");
                key.setMinWidth(110);
                Label valueLabel = wrappedValue(value);
                String statusStyle = statusStyle(cols.get(i), value);
                if (statusStyle != null) {
                    valueLabel.setStyle(statusStyle);
                }
                HBox line = new HBox(10, key, valueLabel);
                line.setAlignment(Pos.TOP_LEFT);
                overviewBox.getChildren().add(line);
            }
        } else {
            all.append("Name: ").append(name).append('\n');
            Label key = new Label("Name");
            key.getStyleClass().add("kv-key");
            key.setMinWidth(110);
            Label hint = new Label("See the YAML tab for full details.");
            hint.getStyleClass().add("muted");
            overviewBox.getChildren().addAll(new HBox(10, key, wrappedValue(name)), hint);
        }
        // A "Copy all" button above the fields, to grab the whole Overview at once.
        String allText = all.toString();
        Button copyAll = new Button("⧉ Copy all");
        copyAll.getStyleClass().add("icon-button");
        copyAll.setTooltip(new Tooltip("Copy all fields to the clipboard"));
        copyAll.setOnAction(e -> copyToClipboard(allText));
        Region copyAllSpacer = new Region();
        HBox.setHgrow(copyAllSpacer, Priority.ALWAYS);
        overviewBox.getChildren().add(0, new HBox(copyAllSpacer, copyAll));
        overviewMeta.getChildren().clear();
        overviewEvents.getChildren().clear();
        overviewPods.getChildren().clear();
        overviewBox.getChildren().addAll(overviewMeta, overviewPods, overviewEvents);

        // Build the tab set for this kind: Overview + YAML always; Events when applicable; Logs for pods.
        boolean isPod = kind == ResourceKind.PODS;
        detailsTabs.getTabs().setAll(overviewTab, yamlTab);
        if (kind.crdBacked()) {
            detailsTabs.getTabs().add(1, statusTab); // right after Overview
        }
        // CRD-backed kinds are read-only for now: no editing/Apply from the YAML tab.
        yamlArea.setEditable(!kind.crdBacked());
        if (yamlApplyBtn != null) {
            yamlApplyBtn.setDisable(kind.crdBacked());
        }
        if (kindHasEvents(kind)) {
            detailsTabs.getTabs().add(eventsTab);
        }
        if (isPod) {
            detailsTabs.getTabs().add(logsTab);
            detailsTabs.getTabs().add(shellTab);
            detailsTabs.getTabs().add(metricsTab);
        }
        if (kind == ResourceKind.DEPLOYMENTS) {
            detailsTabs.getTabs().add(historyTab);
            loadRolloutHistory(name);
        }
        // Any previously open shell belongs to the old selection — end it.
        closeExec();

        // Reveal the pane in the split (default ~40% width; user can drag it past half).
        if (!centerSplit.getItems().contains(detailsPane)) {
            centerSplit.getItems().add(detailsPane);
            SplitPane.setResizableWithParent(detailsPane, false);
            centerSplit.setDividerPositions(0.6);
        }
        // Don't try to select a tab that isn't present (e.g. Logs on a non-pod).
        detailsTabs.getSelectionModel().select(
                detailsTabs.getTabs().contains(target) ? target : overviewTab);

        ContextInfo ctx = contextBox.getValue();
        if (ctx == null) {
            yamlArea.setText("# no context selected");
            return;
        }

        // YAML: fetched lazily off the FX thread.
        yamlArea.setText("Loading…");
        runAsync(() -> service.describeYaml(ctx.name(), ref.namespace(), kind, name), yaml -> {
            yamlArea.setText(yaml);
            if (ref.equals(detailRef)) { // ignore a late answer for a resource we've moved away from
                renderOverviewMeta(yaml);
            }
        });

        if (kind == ResourceKind.DEPLOYMENTS || kind == ResourceKind.REPLICASETS
                || kind == ResourceKind.STATEFULSETS || kind == ResourceKind.DAEMONSETS
                || kind == ResourceKind.JOBS) {
            runAsync(() -> service.podsForWorkload(ctx.name(), ref.namespace(), kind, name), names -> {
                if (ref.equals(detailRef)) {
                    renderOverviewPods(ref, names);
                }
            });
        }

        if (kind.crdBacked()) {
            loadCrdStatus(ctx.name(), ref.namespace(), kind, name);
        }

        // Events: the "why" behind a failing resource (skipped for kinds that don't emit events).
        if (kindHasEvents(kind)) {
            eventsArea.setText("Loading…");
            runAsync(() -> service.describeEvents(ctx.name(), ref.namespace(), kind, name), text -> {
                eventsArea.setText(text);
                if (ref.equals(detailRef)) {
                    renderOverviewEvents(text);
                }
            });
        }

        // Logs: load the container list, then the log tail.
        if (isPod) {
            currentLogPod = name;
            shellPod = name;
            setLogStatusDot(columnValue(row, "Status"));
            shellArea.clear();
            logsArea.setText("Loading…");
            String ns = ref.namespace();
            runAsync(() -> service.listPodContainers(ctx.name(), ns, name), containers -> {
                // Populate with the handler detached so we trigger exactly one load below,
                // even when the first container name is unchanged from the previous pod.
                containerBox.setOnAction(null);
                containerBox.setItems(FXCollections.observableArrayList(containers));
                containerBox.setValue(containers.isEmpty() ? null : containers.get(0));
                containerBox.setOnAction(e -> loadLogs());
                loadLogs();
                // The shell shares the same container list.
                shellContainerBox.setItems(FXCollections.observableArrayList(containers));
                shellContainerBox.setValue(containers.isEmpty() ? null : containers.get(0));
            });
            startMetricsPolling(ctx.name(), ns, name);
        } else {
            currentLogPod = null;
            shellPod = null;
            setLogStatusDot(null);
            stopLogStream();
            stopMetricsPolling();
        }
    }

    // --- Overview extras: metadata + events ---------------------------------------------------

    /** Labels, owner, created time and annotations, read from the YAML we already fetched. */
    @SuppressWarnings("unchecked")
    private void renderOverviewMeta(String yaml) {
        overviewMeta.getChildren().clear();
        java.util.Map<String, Object> root;
        try {
            Object parsed = io.fabric8.kubernetes.client.utils.Serialization.unmarshal(yaml, java.util.Map.class);
            if (!(parsed instanceof java.util.Map<?, ?> m) || !(m.get("metadata") instanceof java.util.Map<?, ?>)) {
                return;
            }
            root = (java.util.Map<String, Object>) m;
        } catch (RuntimeException ex) {
            return; // not parseable (e.g. a "not found" comment): just skip the extras
        }
        java.util.Map<String, Object> meta = (java.util.Map<String, Object>) root.get("metadata");

        List<javafx.scene.Node> out = new ArrayList<>();
        out.addAll(overviewSpecSections(root, detailKind));
        out.add(sectionTitle("Metadata"));
        Object created = meta.get("creationTimestamp");
        if (created != null) {
            String age = ageOf(String.valueOf(created));
            out.add(kvLine("Created", (age.isEmpty() ? "" : age + "  ") + "(" + created + ")"));
        }
        if (meta.get("ownerReferences") instanceof List<?> owners && !owners.isEmpty()) {
            List<String> parts = new ArrayList<>();
            for (Object o : owners) {
                if (o instanceof java.util.Map<?, ?> om) {
                    parts.add(om.get("kind") + "/" + om.get("name"));
                }
            }
            out.add(kvLine("Owner", String.join(", ", parts)));
        }
        Object uid = meta.get("uid");
        if (uid != null) {
            out.add(kvLine("UID", String.valueOf(uid)));
        }

        if (meta.get("labels") instanceof java.util.Map<?, ?> labels && !labels.isEmpty()) {
            out.add(sectionTitle("Labels"));
            out.add(labelChips(asMap(labels)));
        }
        if (meta.get("annotations") instanceof java.util.Map<?, ?> anns && !anns.isEmpty()) {
            out.add(sectionTitle("Annotations"));
            for (var e : anns.entrySet()) {
                String key = String.valueOf(e.getKey());
                String value = String.valueOf(e.getValue());
                // kubectl's last-applied blob is a whole copy of the manifest: just note it.
                boolean blob = key.equals("kubectl.kubernetes.io/last-applied-configuration");
                out.add(kvLine(key, blob ? "(omitted — see the YAML tab)" : value));
            }
        }
        overviewMeta.getChildren().setAll(withSectionCopy(out));
    }

    private HBox kvLine(String key, String value) {
        Label k = new Label(key);
        k.getStyleClass().add("kv-key");
        k.setMinWidth(110);
        k.setMaxWidth(220);
        HBox line = new HBox(10, k, wrappedValue(value));
        line.setAlignment(Pos.TOP_LEFT);
        return line;
    }

    /**
     * A value that wraps onto further lines instead of being clipped (long images, annotations…).
     * Double-click or right-click → Copy puts the full text on the clipboard.
     */
    private Label wrappedValue(String text) {
        String v = text == null ? "" : text;
        Label l = new Label(v);
        l.setWrapText(true);
        l.getStyleClass().add("kv-value");
        l.setMinWidth(0);
        l.setPrefWidth(10); // let the HBox hand it the remaining width, then wrap to it
        l.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(l, Priority.ALWAYS);
        MenuItem copy = new MenuItem("Copy");
        copy.setOnAction(e -> copyToClipboard(v));
        l.setContextMenu(new ContextMenu(copy));
        l.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) {
                copyToClipboard(v);
            }
        });
        return l;
    }

    @SuppressWarnings("unchecked")
    private static java.util.Map<String, Object> asMap(Object o) {
        return o instanceof java.util.Map<?, ?> m ? (java.util.Map<String, Object>) m : java.util.Map.of();
    }

    @SuppressWarnings("unchecked")
    private static List<Object> asList(Object o) {
        return o instanceof List<?> l ? (List<Object>) l : List.of();
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static String num(java.util.Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v == null ? "0" : String.valueOf(v);
    }

    private Label chip(String text, String bg, String fg) {
        Label l = new Label(text);
        l.setStyle("-fx-background-color: " + bg + "; -fx-text-fill: " + fg + "; -fx-background-radius: 10; "
                + "-fx-padding: 1 8 1 8; -fx-font-size: 11px;");
        return l;
    }

    /** key=value chips (click to copy), wrapping across lines. */
    private javafx.scene.layout.FlowPane labelChips(java.util.Map<String, Object> labels) {
        javafx.scene.layout.FlowPane flow = new javafx.scene.layout.FlowPane(6, 6);
        flow.setMinWidth(0);
        flow.setPrefWidth(10);
        HBox.setHgrow(flow, Priority.ALWAYS);
        for (var e : labels.entrySet()) {
            Label l = chip(e.getKey() + "=" + e.getValue(), "#eef2f7", "#1f2937");
            l.setWrapText(true);
            l.setTooltip(new Tooltip("Click to copy"));
            l.setOnMouseClicked(ev -> copyToClipboard(e.getKey() + "=" + e.getValue()));
            flow.getChildren().add(l);
        }
        return flow;
    }

    private HBox kvNode(String key, javafx.scene.Node value) {
        Label k = new Label(key);
        k.getStyleClass().add("kv-key");
        k.setMinWidth(110);
        k.setMaxWidth(220);
        HBox line = new HBox(10, k, value);
        line.setAlignment(Pos.TOP_LEFT);
        return line;
    }

    private static void addFact(List<javafx.scene.Node> into, java.util.function.BiFunction<String, String, HBox> line,
                                String key, String value) {
        if (value != null && !value.isBlank()) {
            into.add(line.apply(key, value));
        }
    }

    private static String pairs(java.util.Map<String, Object> m) {
        List<String> parts = new ArrayList<>();
        for (var e : m.entrySet()) {
            parts.add(e.getKey() + " " + e.getValue());
        }
        return String.join(", ", parts);
    }

    /** "689d 5h ago" style age for an RFC-3339 timestamp, or "" if it can't be parsed. */
    private static String ageOf(String timestamp) {
        try {
            long secs = java.time.Duration.between(java.time.Instant.parse(timestamp), java.time.Instant.now())
                    .getSeconds();
            if (secs < 0) {
                return "";
            }
            long d = secs / 86400, h = secs % 86400 / 3600, m = secs % 3600 / 60;
            return (d > 0 ? d + "d " : "") + (d > 0 || h > 0 ? h + "h " : "") + (d == 0 ? m + "m " : "") + "ago";
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** Kind-specific facts, containers and conditions from the resource's spec/status. */
    private List<javafx.scene.Node> overviewSpecSections(java.util.Map<String, Object> root, ResourceKind kind) {
        List<javafx.scene.Node> out = new ArrayList<>();
        var spec = asMap(root.get("spec"));
        var status = asMap(root.get("status"));
        java.util.function.BiFunction<String, String, HBox> line = this::kvLine;

        var tpl = asMap(asMap(spec.get("template")).get("spec"));
        var jobTpl = asMap(asMap(asMap(asMap(spec.get("jobTemplate")).get("spec")).get("template")).get("spec"));
        var podSpec = !tpl.isEmpty() ? tpl : !jobTpl.isEmpty() ? jobTpl : spec;

        List<javafx.scene.Node> facts = new ArrayList<>();
        switch (kind) {
            case PODS -> {
                addFact(facts, line, "Node", str(spec.get("nodeName")));
                addFact(facts, line, "Pod IP", str(status.get("podIP")));
                addFact(facts, line, "Host IP", str(status.get("hostIP")));
                addFact(facts, line, "QoS class", str(status.get("qosClass")));
                addFact(facts, line, "Service account", str(spec.get("serviceAccountName")));
                addFact(facts, line, "Started", str(status.get("startTime")));
            }
            case DEPLOYMENTS, STATEFULSETS, REPLICASETS -> {
                String desired = spec.get("replicas") == null ? "1" : str(spec.get("replicas"));
                addFact(facts, line, "Replicas", kind == ResourceKind.DEPLOYMENTS
                        ? desired + " desired, " + num(status, "updatedReplicas") + " updated, "
                                + num(status, "replicas") + " total, " + num(status, "availableReplicas")
                                + " available, " + num(status, "unavailableReplicas") + " unavailable"
                        : desired + " desired, " + num(status, "readyReplicas") + " ready, "
                                + num(status, "replicas") + " total");
                var strat = asMap(spec.get(kind == ResourceKind.STATEFULSETS ? "updateStrategy" : "strategy"));
                var ru = asMap(strat.get("rollingUpdate"));
                String stratText = str(strat.get("type"));
                if (ru.get("maxUnavailable") != null || ru.get("maxSurge") != null) {
                    stratText += ". " + (ru.get("maxUnavailable") != null
                            ? "Max unavailable: " + ru.get("maxUnavailable") : "")
                            + (ru.get("maxUnavailable") != null && ru.get("maxSurge") != null ? ", " : "")
                            + (ru.get("maxSurge") != null ? "max surge: " + ru.get("maxSurge") : "");
                } else if (ru.get("partition") != null) {
                    stratText += ". Partition: " + ru.get("partition");
                }
                addFact(facts, line, "Strategy", stratText);
                var match = asMap(asMap(spec.get("selector")).get("matchLabels"));
                if (!match.isEmpty()) {
                    facts.add(kvNode("Selector", labelChips(match)));
                }
                var nodeSel = asMap(podSpec.get("nodeSelector"));
                if (!nodeSel.isEmpty()) {
                    facts.add(kvNode("Node selector", labelChips(nodeSel)));
                }
                addFact(facts, line, "Service account", str(podSpec.get("serviceAccountName")));
                if (spec.get("progressDeadlineSeconds") != null) {
                    addFact(facts, line, "Progress deadline", spec.get("progressDeadlineSeconds") + "s");
                }
                addFact(facts, line, "Revision history limit", str(spec.get("revisionHistoryLimit")));
            }
            case DAEMONSETS -> {
                addFact(facts, line, "Pods", num(status, "desiredNumberScheduled") + " desired, "
                        + num(status, "currentNumberScheduled") + " scheduled, " + num(status, "numberReady")
                        + " ready, " + num(status, "numberAvailable") + " available");
                addFact(facts, line, "Strategy", str(asMap(spec.get("updateStrategy")).get("type")));
                var match = asMap(asMap(spec.get("selector")).get("matchLabels"));
                if (!match.isEmpty()) {
                    facts.add(kvNode("Selector", labelChips(match)));
                }
            }
            case SERVICES -> {
                addFact(facts, line, "Type", str(spec.get("type")));
                addFact(facts, line, "Cluster IP", str(spec.get("clusterIP")));
                addFact(facts, line, "External name", str(spec.get("externalName")));
                List<String> lb = new ArrayList<>();
                for (Object o : asList(asMap(status.get("loadBalancer")).get("ingress"))) {
                    var m = asMap(o);
                    lb.add(m.get("ip") != null ? str(m.get("ip")) : str(m.get("hostname")));
                }
                addFact(facts, line, "Load balancer", String.join(", ", lb));
                List<String> ports = new ArrayList<>();
                for (Object o : asList(spec.get("ports"))) {
                    var m = asMap(o);
                    String proto = m.get("protocol") == null ? "TCP" : str(m.get("protocol"));
                    ports.add(str(m.get("port")) + " → " + str(m.get("targetPort")) + "/" + proto
                            + (m.get("nodePort") != null ? " (nodePort " + m.get("nodePort") + ")" : "")
                            + (m.get("name") != null ? "  " + m.get("name") : ""));
                }
                addFact(facts, line, "Ports", String.join("\n", ports));
                var sel = asMap(spec.get("selector"));
                if (!sel.isEmpty()) {
                    facts.add(kvNode("Selector", labelChips(sel)));
                }
            }
            default -> { }
        }
        if (!facts.isEmpty()) {
            out.add(sectionTitle("Details"));
            out.addAll(facts);
        }

        // Conditions: status chips (green/red for the ones that mean "healthy" when True).
        List<Object> conds = asList(status.get("conditions"));
        if (!conds.isEmpty()) {
            out.add(sectionTitle("Conditions"));
            java.util.Set<String> healthyWhenTrue = java.util.Set.of("Ready", "Available", "Progressing",
                    "Initialized", "ContainersReady", "PodScheduled", "Complete", "Established", "Accepted",
                    "Programmed", "Approved", "NamesAccepted");
            javafx.scene.layout.FlowPane flow = new javafx.scene.layout.FlowPane(6, 6);
            List<javafx.scene.Node> attention = new ArrayList<>();
            for (Object o : conds) {
                var c = asMap(o);
                String type = str(c.get("type"));
                String st = str(c.get("status"));
                boolean good = healthyWhenTrue.contains(type) ? "True".equals(st) : false;
                boolean bad = healthyWhenTrue.contains(type) ? !"True".equals(st) : "True".equals(st);
                Label ch = chip(type, good ? "#dcfce7" : bad ? "#fee2e2" : "#e5e7eb",
                        good ? "#15803d" : bad ? "#b91c1c" : "#4b5563");
                String why = (str(c.get("reason")) + " " + str(c.get("message"))).trim();
                ch.setTooltip(new Tooltip(type + ": " + st + (why.isEmpty() ? "" : "\n" + why)));
                flow.getChildren().add(ch);
                String since = ageOf(str(c.get("lastTransitionTime")));
                attention.add(kvLine(type, st + (since.isEmpty() ? "" : " · " + since)
                        + (str(c.get("reason")).isEmpty() ? "" : " · " + c.get("reason"))
                        + (bad && !str(c.get("message")).isEmpty() ? "\n" + c.get("message") : "")));
            }
            out.add(flow);
            out.addAll(attention);
        }

        // Containers (pods, and the pod template of workloads / jobs / cronjobs).
        for (String[] group : new String[][]{{"initContainers", "initContainerStatuses", "Init containers"},
                {"containers", "containerStatuses", "Containers"}}) {
            List<Object> cs = asList(podSpec.get(group[0]));
            if (cs.isEmpty()) {
                continue;
            }
            java.util.Map<String, java.util.Map<String, Object>> statuses = new java.util.HashMap<>();
            for (Object o : asList(status.get(group[1]))) {
                statuses.put(str(asMap(o).get("name")), asMap(o));
            }
            out.add(sectionTitle(group[2]));
            for (Object o : cs) {
                var c = asMap(o);
                out.add(containerCard(c, statuses.getOrDefault(str(c.get("name")), java.util.Map.of())));
            }
        }
        return out;
    }

    /** Green / amber / red styling for status-like Overview values (Running, Pending, CrashLoopBackOff…). */
    private static String statusStyle(String column, String value) {
        String c = column == null ? "" : column.toLowerCase();
        if (!(c.equals("status") || c.equals("phase") || c.equals("state") || c.equals("ready")
                || c.equals("health") || c.equals("available"))) {
            return null;
        }
        String v = value == null ? "" : value.trim().toLowerCase();
        if (v.isEmpty() || v.equals("-")) {
            return null;
        }
        String color;
        java.util.regex.Matcher frac = java.util.regex.Pattern.compile("(\\d+)/(\\d+)").matcher(v);
        if (frac.matches()) {
            int a = Integer.parseInt(frac.group(1)), b = Integer.parseInt(frac.group(2));
            color = b == 0 ? null : a == b ? "#15803d" : a == 0 ? "#b91c1c" : "#b45309";
        } else if (v.contains("error") || v.contains("backoff") || v.contains("fail") || v.contains("oom")
                || v.equals("evicted") || v.equals("notready") || v.equals("false") || v.equals("lost")
                || v.contains("cannot") || v.contains("invalid")) {
            color = "#b91c1c";
        } else if (java.util.Set.of("running", "active", "bound", "ready", "available", "succeeded", "complete",
                "completed", "true", "healthy", "approved", "synced", "deployed").contains(v)) {
            color = "#15803d";
        } else if (v.contains("pending") || v.contains("creating") || v.contains("terminating")
                || v.contains("init") || v.equals("unknown") || v.equals("progressing") || v.equals("waiting")
                || v.equals("released")) {
            color = "#b45309";
        } else {
            color = null;
        }
        return color == null ? null : "-fx-text-fill: " + color + "; -fx-font-weight: bold;";
    }

    /** The plain text a node shows, for the per-section Copy button. */
    private static String nodeText(javafx.scene.Node n) {
        if (n instanceof javafx.scene.control.Labeled l) {
            return l.getText();
        }
        if (n instanceof TextArea t) {
            return t.getText();
        }
        if (n instanceof javafx.scene.layout.FlowPane f) {
            List<String> parts = new ArrayList<>();
            f.getChildren().forEach(c -> parts.add(nodeText(c)));
            return String.join(", ", parts);
        }
        if (n instanceof HBox h) {
            if (h.getChildren().size() == 2 && h.getChildren().get(0) instanceof Label k
                    && k.getStyleClass().contains("kv-key")) {
                return k.getText() + ": " + nodeText(h.getChildren().get(1));
            }
            List<String> parts = new ArrayList<>();
            h.getChildren().forEach(c -> parts.add(nodeText(c)));
            return String.join(" ", parts);
        }
        if (n instanceof VBox v) {
            List<String> parts = new ArrayList<>();
            v.getChildren().forEach(c -> parts.add(nodeText(c)));
            return String.join("\n", parts);
        }
        return "";
    }

    /** Give every section (a title plus the nodes up to the next title) a small "copy this section" button. */
    private List<javafx.scene.Node> withSectionCopy(List<javafx.scene.Node> nodes) {
        List<javafx.scene.Node> out = new ArrayList<>();
        int i = 0;
        while (i < nodes.size()) {
            javafx.scene.Node n = nodes.get(i);
            if (n instanceof Label title && "section".equals(title.getUserData())) {
                int j = i + 1;
                while (j < nodes.size()
                        && !(nodes.get(j) instanceof Label next && "section".equals(next.getUserData()))) {
                    j++;
                }
                List<javafx.scene.Node> body = nodes.subList(i + 1, j);
                StringBuilder text = new StringBuilder(title.getText()).append('\n');
                for (javafx.scene.Node b : body) {
                    text.append(nodeText(b)).append('\n');
                }
                String copied = text.toString().strip();
                Button copy = new Button("⧉");
                copy.getStyleClass().add("icon-button");
                copy.setTooltip(new Tooltip("Copy this section"));
                copy.setOnAction(e -> {
                    copyToClipboard(copied);
                    status("Copied “" + title.getText() + "”.");
                });
                // Small, right next to the title so it's clearly this section's copy button.
                copy.setStyle("-fx-font-size: 13px; -fx-padding: 1 6 1 6;");
                HBox header = new HBox(4, title, copy);
                header.setAlignment(Pos.CENTER_LEFT);
                out.add(header);
                out.addAll(body);
                i = j;
            } else {
                out.add(n);
                i++;
            }
        }
        return out;
    }

    private static String probeText(java.util.Map<String, Object> pr) {
        String what;
        if (pr.get("httpGet") != null) {
            var h = asMap(pr.get("httpGet"));
            what = "http-get " + str(h.get("path")) + " port " + str(h.get("port"))
                    + (h.get("scheme") != null ? " " + h.get("scheme") : "");
        } else if (pr.get("tcpSocket") != null) {
            what = "tcp port " + str(asMap(pr.get("tcpSocket")).get("port"));
        } else if (pr.get("exec") != null) {
            what = "exec " + String.join(" ", asList(asMap(pr.get("exec")).get("command")).stream()
                    .map(String::valueOf).toList());
        } else if (pr.get("grpc") != null) {
            what = "grpc port " + str(asMap(pr.get("grpc")).get("port"));
        } else {
            what = "configured";
        }
        java.util.function.BiFunction<String, String, String> or = (k, d) -> pr.get(k) == null ? d : str(pr.get(k));
        return what + "\ndelay " + or.apply("initialDelaySeconds", "0") + "s · period "
                + or.apply("periodSeconds", "10") + "s · timeout " + or.apply("timeoutSeconds", "1")
                + "s · success " + or.apply("successThreshold", "1") + " · failure "
                + or.apply("failureThreshold", "3");
    }

    private VBox containerCard(java.util.Map<String, Object> c, java.util.Map<String, Object> st) {
        Label name = new Label(str(c.get("name")));
        name.setStyle("-fx-font-weight: bold;");
        HBox head = new HBox(8, name);
        head.setAlignment(Pos.CENTER_LEFT);
        if (!st.isEmpty()) {
            var state = asMap(st.get("state"));
            String key = state.keySet().stream().findFirst().orElse("");
            String reason = str(asMap(state.get(key)).get("reason"));
            boolean ready = Boolean.TRUE.equals(st.get("ready"));
            boolean good = ready || ("terminated".equals(key) && "Completed".equals(reason));
            boolean bad = "waiting".equals(key) || ("terminated".equals(key) && !good);
            head.getChildren().add(chip(key.isEmpty() ? "unknown" : key + (reason.isEmpty() ? "" : " · " + reason),
                    good ? "#dcfce7" : bad ? "#fee2e2" : "#e5e7eb",
                    good ? "#15803d" : bad ? "#b91c1c" : "#4b5563"));
        }
        VBox card = new VBox(4, head, kvLine("Image", str(c.get("image"))));
        if (c.get("imagePullPolicy") != null) {
            card.getChildren().add(kvLine("Pull policy", str(c.get("imagePullPolicy"))));
        }
        card.setStyle("-fx-border-color: #e5e7eb; -fx-border-radius: 6; -fx-padding: 8;");

        List<String> ports = new ArrayList<>();
        for (Object o : asList(c.get("ports"))) {
            var p = asMap(o);
            ports.add(str(p.get("containerPort")) + "/" + (p.get("protocol") == null ? "TCP" : str(p.get("protocol")))
                    + (p.get("name") != null ? " (" + p.get("name") + ")" : ""));
        }
        if (!ports.isEmpty()) {
            card.getChildren().add(kvLine("Ports", String.join(", ", ports)));
        }
        var res = asMap(c.get("resources"));
        String req = pairs(asMap(res.get("requests"))), lim = pairs(asMap(res.get("limits")));
        card.getChildren().add(kvLine("Resources", req.isEmpty() && lim.isEmpty() ? "not set"
                : (req.isEmpty() ? "" : "requests " + req) + (!req.isEmpty() && !lim.isEmpty() ? " · " : "")
                        + (lim.isEmpty() ? "" : "limits " + lim)));
        if (!st.isEmpty() && !"0".equals(num(st, "restartCount"))) {
            card.getChildren().add(kvLine("Restarts", num(st, "restartCount")));
        }
        for (String k : new String[]{"livenessProbe", "readinessProbe", "startupProbe"}) {
            if (c.get(k) != null) {
                String label = k.substring(0, 1).toUpperCase() + k.replace("Probe", "").substring(1);
                card.getChildren().add(kvLine(label, probeText(asMap(c.get(k)))));
            }
        }
        int env = asList(c.get("env")).size() + asList(c.get("envFrom")).size();
        if (env > 0) {
            card.getChildren().add(kvLine("Environment", env + (env == 1 ? " source" : " sources")));
        }
        return card;
    }

    /** Pods owned by the open workload, as links that open each pod's details. */
    private void renderOverviewPods(ResourceRef workload, List<String> names) {
        overviewPods.getChildren().clear();
        if (names == null || names.isEmpty()) {
            return;
        }
        VBox links = new VBox(2);
        for (String pod : names) {
            javafx.scene.control.Hyperlink link = new javafx.scene.control.Hyperlink(pod);
            link.setOnAction(e -> openDetails(
                    new ResourceRef(workload.context(), workload.namespace(), ResourceKind.PODS, pod),
                    null, overviewTab));
            links.getChildren().add(link);
        }
        overviewPods.getChildren().setAll(withSectionCopy(
                List.<javafx.scene.Node>of(sectionTitle("Pods (" + names.size() + ")"), links)));
    }

    /** The resource's recent events, inline on Overview (the Events tab keeps the full text). */
    private void renderOverviewEvents(String text) {
        overviewEvents.getChildren().clear();
        if (text == null || text.isBlank()) {
            return;
        }
        TextArea area = new TextArea(text.strip());
        area.setEditable(false);
        area.setWrapText(true);
        area.setPrefRowCount(6);
        area.getStyleClass().add("yaml-area");
        overviewEvents.getChildren().setAll(withSectionCopy(
                List.<javafx.scene.Node>of(sectionTitle("Events"), area)));
    }

    // --- CRD status tab (Gateway API, …) ----------------------------------------------------

    private void loadCrdStatus(String ctxName, String ns, ResourceKind kind, String name) {
        statusBox.getChildren().setAll(muted("Loading…"));
        runAsync(() -> service.crdDetails(ctxName, ns, kind, name), d -> {
            // Ignore a late answer for a resource the user has already moved away from.
            if (detailKind == kind && name.equals(currentDetailName)) {
                renderCrdStatus(d, ns);
            }
        });
    }

    private Label muted(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("muted");
        l.setWrapText(true);
        return l;
    }

    private Label sectionTitle(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-font-weight: bold; -fx-font-size: 13px;");
        l.setUserData("section");
        return l;
    }

    private void renderCrdStatus(com.kubedesk.service.Dtos.CrdDetails d, String currentNs) {
        List<javafx.scene.Node> out = new ArrayList<>();

        out.add(sectionTitle("Conditions"));
        if (d.conditions().isEmpty()) {
            out.add(muted("No status reported yet. This usually means no controller has processed the object "
                    + "(for example, no Gateway controller is installed for this class)."));
        }
        for (var c : d.conditions()) {
            boolean ok = "True".equals(c.status());
            boolean bad = "False".equals(c.status());
            Label glyph = new Label(ok ? "✓" : bad ? "✗" : "?");
            glyph.setMinWidth(18);
            glyph.setStyle("-fx-font-weight: bold; -fx-text-fill: "
                    + (ok ? "#2e7d32" : bad ? "#d32f2f" : "#ed6c02") + ";");
            Label title = new Label(c.type() + (c.scope().isBlank() ? "" : "  ·  " + c.scope()));
            title.setStyle("-fx-font-weight: bold;");
            VBox text = new VBox(2, title);
            if (!c.reason().isBlank()) {
                text.getChildren().add(muted(c.reason()));
            }
            if (!c.message().isBlank()) {
                Label msg = new Label(c.message());
                msg.setWrapText(true);
                text.getChildren().add(msg);
            }
            HBox row = new HBox(8, glyph, text);
            row.setAlignment(Pos.TOP_LEFT);
            out.add(row);
        }

        java.util.Map<String, List<com.kubedesk.service.Dtos.CrdRelation>> bySection = new java.util.LinkedHashMap<>();
        for (var r : d.relations()) {
            bySection.computeIfAbsent(r.section(), k -> new ArrayList<>()).add(r);
        }
        for (var e : bySection.entrySet()) {
            out.add(new Separator());
            out.add(sectionTitle(e.getKey()));
            for (var r : e.getValue()) {
                ResourceKind target = r.kind().isBlank() ? null : resourceKindForEventKind(r.kind());
                boolean sameNs = r.namespace().isBlank() || r.namespace().equals(currentNs);
                javafx.scene.Node nameNode;
                if (target != null && sameNs && kindAvailable(target) && !"not found".equals(r.info())) {
                    javafx.scene.control.Hyperlink link = new javafx.scene.control.Hyperlink(
                            r.kind() + "  " + r.name());
                    link.setOnAction(ev -> openDetails(target, r.name(), null, overviewTab));
                    nameNode = link;
                } else {
                    String shown = (r.kind().isBlank() ? "" : r.kind() + "  ")
                            + (!sameNs ? r.namespace() + "/" : "") + r.name();
                    nameNode = new Label(shown);
                }
                HBox row = new HBox(10, nameNode);
                row.setAlignment(Pos.CENTER_LEFT);
                if (!r.info().isBlank()) {
                    row.getChildren().add(muted(r.info()));
                }
                out.add(row);
            }
        }
        if (d.relations().isEmpty()) {
            out.add(new Separator());
            out.add(muted("No related objects found."));
        }
        statusBox.getChildren().setAll(out);
    }

    // --- live pod metrics -------------------------------------------------------------------

    private VBox buildMetricsPane() {
        LineChart<Number, Number> cpuChart = liveChart("CPU (millicores)", cpuSeries);
        LineChart<Number, Number> memChart = liveChart("Memory (MiB)", memSeries);

        Label hint = new Label("Live — samples every 10s while open (needs metrics-server). "
                + "The chart builds up client-side as you watch, since metrics-server keeps no history.");
        hint.getStyleClass().add("muted");
        hint.setWrapText(true);

        VBox.setVgrow(cpuChart, Priority.ALWAYS);
        VBox.setVgrow(memChart, Priority.ALWAYS);
        VBox box = new VBox(8, hint, cpuChart, memChart);
        box.setPadding(new Insets(8));
        return box;
    }

    private LineChart<Number, Number> liveChart(String yLabel, XYChart.Series<Number, Number> series) {
        NumberAxis x = new NumberAxis();
        x.setLabel("seconds");
        x.setForceZeroInRange(false);
        NumberAxis y = new NumberAxis();
        y.setLabel(yLabel);
        y.setForceZeroInRange(true);

        // x values are elapsed seconds since the pane opened; the readout shows a tidy "Nm Ns".
        java.util.function.DoubleFunction<String> elapsedLabel = CrosshairLineChart::formatElapsed;
        java.util.function.DoubleFunction<String> valueLabel = val -> val >= 100
                ? String.format("%.0f %s", val, yLabel)
                : String.format("%.1f %s", val, yLabel);

        CrosshairLineChart chart = new CrosshairLineChart(x, y, elapsedLabel, valueLabel);
        chart.setLegendVisible(false);
        chart.setAnimated(false);
        chart.setCreateSymbols(false);
        chart.getData().add(series);
        return chart;
    }

    private void startMetricsPolling(String ctxName, String ns, String pod) {
        stopMetricsPolling();
        metricsNs = ns;
        metricsPod = pod;
        cpuSeries.getData().clear();
        memSeries.getData().clear();
        metricsStartMillis = System.currentTimeMillis();
        sampleMetrics(ctxName); // first sample immediately
        metricsTimeline = new Timeline(new KeyFrame(Duration.seconds(10), e -> sampleMetrics(ctxName)));
        metricsTimeline.setCycleCount(Timeline.INDEFINITE);
        metricsTimeline.play();
    }

    private void stopMetricsPolling() {
        if (metricsTimeline != null) {
            metricsTimeline.stop();
            metricsTimeline = null;
        }
    }

    private void sampleMetrics(String ctxName) {
        String ns = metricsNs;
        String pod = metricsPod;
        if (pod == null) {
            return;
        }
        runAsync(() -> service.podUsageSample(ctxName, ns, pod), sample -> {
            if (sample == null || !pod.equals(metricsPod)) {
                return; // no metrics yet, or the details switched to another pod
            }
            double t = (System.currentTimeMillis() - metricsStartMillis) / 1000.0;
            cpuSeries.getData().add(new XYChart.Data<>(t, sample.cpuMillicores()));
            memSeries.getData().add(new XYChart.Data<>(t, sample.memoryMiB()));
            // Keep ~5 minutes of history (30 samples at 10s).
            if (cpuSeries.getData().size() > 30) {
                cpuSeries.getData().remove(0);
            }
            if (memSeries.getData().size() > 30) {
                memSeries.getData().remove(0);
            }
        });
    }

    /** (Re)load the log tail for the currently shown pod + selected container. */
    private void loadLogs() {
        // Any change (container, tail, refresh, follow toggle, new pod) stops the previous stream first.
        stopLogStream();
        if (detailKind != ResourceKind.PODS || currentLogPod == null) {
            return;
        }
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null) {
            return;
        }
        String ns = detailNs();
        String pod = currentLogPod;
        String container = containerBox.getValue();
        int tail = tailBox.getValue() != null ? tailBox.getValue() : 500;
        boolean previous = previousCheck.isSelected();
        boolean timestamps = timestampsCheck.isSelected();

        // Not following: the "live" pill is meaningless for a one-shot tail, so hide it.
        if (logLivePill != null) {
            setLogLive(logLivePill, false);
            logLivePill.setVisible(false);
            logLivePill.setManaged(false);
        }

        // Follow streams a live container; a previous (terminated) container can't stream.
        if (followToggle.isSelected() && !previous) {
            startFollow(ctx.name(), ns, pod, container, tail, timestamps);
            return;
        }
        logsArea.setText("Loading logs…");
        runAsync(() -> service.podLogs(ctx.name(), ns, pod, container, tail, previous, timestamps),
                logs -> {
                    logBuffer.setText(logs);
                    // A pod that has emitted nothing shouldn't just show a blank "Loading…" box.
                    if (logBuffer.raw() == null || logBuffer.raw().isBlank()) {
                        logsArea.setText("No log lines for "
                                + (container != null && !container.isBlank() ? container : "this pod") + "."
                                + (previous ? " (the container has not restarted yet)" : ""));
                    }
                });
    }

    /** Open a live log stream (kubectl logs -f) and append chunks as they arrive, auto-scrolling. */
    private void startFollow(String ctxName, String ns, String pod, String container, int tail,
                             boolean timestamps) {
        logBuffer.clear();
        logStreamAlive = true;
        if (logLivePill != null) {
            setLogLive(logLivePill, true);
            logLivePill.setVisible(true);
            logLivePill.setManaged(true);
        }
        status("Following logs for " + pod + "… (toggle Follow off to stop)");
        try {
            logStream = service.followLogs(ctxName, ns, pod, container, tail, timestamps,
                    chunk -> Platform.runLater(() -> {
                        // Ignore late chunks if the user switched pods or turned Follow off meanwhile.
                        if (!followToggle.isSelected() || !pod.equals(currentLogPod)) {
                            return;
                        }
                        logBuffer.append(chunk);
                    }),
                    err -> Platform.runLater(() -> {
                        // Only the newest, still-active stream for this pod should mark itself ended.
                        if (!pod.equals(currentLogPod) || !followToggle.isSelected()) {
                            return;
                        }
                        logStreamAlive = false;
                        logBuffer.append("\n[log stream ended"
                                + (err != null ? ": " + err.getMessage() : "") + "]\n");
                        if (logLivePill != null) {
                            setLogLive(logLivePill, false);
                        }
                        // The stream is dead: un-tick Follow so the button can't claim it's live.
                        followToggle.setSelected(false);
                    }));
        } catch (Exception e) {
            logStreamAlive = false;
            followToggle.setSelected(false);
            statusError("Could not follow logs: " + e.getMessage());
        }
    }

    /** Set the log-toolbar status dot from a pod status/phase string (null/blank hides it). */
    private void setLogStatusDot(String status) {
        currentLogPodStatus = status;
        logStatusDot.getStyleClass().removeAll("dot-ok", "dot-warn", "dot-bad", "dot-neutral");
        if (status == null || status.isBlank()) {
            logStatusDot.setVisible(false);
            return;
        }
        logStatusDot.setVisible(true);
        logStatusDot.getStyleClass().add(chipClassFor(status).replace("chip-", "dot-"));
        logStatusDot.setTooltip(new Tooltip(status));
    }

    /** The value of a named column in a table row (case-insensitive), or null if not present. */
    private String columnValue(List<String> row, String column) {
        if (row == null) {
            return null;
        }
        List<String> cols = currentData.columns();
        for (int i = 0; i < cols.size(); i++) {
            if (cols.get(i).equalsIgnoreCase(column) && i < row.size()) {
                return row.get(i);
            }
        }
        return null;
    }

    /** Stop and free any running live log stream (on pod change, refresh, panel close, or shutdown). */
    private void stopLogStream() {
        if (logStream != null) {
            try {
                logStream.close();
            } catch (Exception ignored) {
                // best-effort
            }
            logStream = null;
        }
        logStreamAlive = false;
    }

    /**
     * Pop the current pod's logs into a standalone window that keeps streaming on its own, sharing
     * this app's {@link ClusterService}. Carries over the current container, tail size and follow state.
     */
    private void detachLogs() {
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null || currentLogPod == null) {
            status("Open a pod's logs first, then detach.");
            return;
        }
        if (openWindows.focusExisting(OpenWindows.key(OpenWindows.Kind.LOGS, ctx.name(),
                detailNs(), currentLogPod))) {
            return; // already detached: just bring it forward
        }
        int tail = tailBox.getValue() != null ? tailBox.getValue() : 500;
        new LogWindow(service, ctx.name(), detailNs(), currentLogPod,
                containerBox.getValue(), tail, followToggle.isSelected(), currentLogPodStatus, openWindows).show();
    }

    /** Save the full (unfiltered) log to a .log file the user can share with colleagues. */
    private void saveLogs() {
        String content = logBuffer.raw();
        if (content == null || content.isBlank() || currentLogPod == null) {
            status("Nothing to save — open a pod's logs first.");
            return;
        }
        String container = containerBox.getValue();
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        String suggested = sanitizeFileName(currentLogPod
                + (container != null && !container.isBlank() ? "_" + container : "")
                + "_" + stamp + ".log");

        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save pod logs");
        chooser.setInitialFileName(suggested);
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Log file (*.log)", "*.log"),
                new FileChooser.ExtensionFilter("Text file (*.txt)", "*.txt"),
                new FileChooser.ExtensionFilter("All files", "*.*"));

        File target = chooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (target == null) {
            return;
        }
        try {
            Files.writeString(target.toPath(), content);
            status("Saved logs to " + target.getAbsolutePath());
        } catch (Exception ex) {
            status("Could not save logs: " + ex.getMessage());
        }
    }

    /** Strip characters that are invalid in file names across Windows/macOS/Linux. */
    private String sanitizeFileName(String name) {
        return name.replaceAll("[\\\\/:*?\"<>|]", "-");
    }

    private void closeDetails() {
        closeExec();
        stopLogStream();
        stopMetricsPolling();
        metricsPod = null;
        centerSplit.getItems().remove(detailsPane);
        detailRef = null;
    }

    // --- mutating actions -------------------------------------------------------------------

    /** Build the details-panel "Actions" menu for the shown resource — same handlers as the table. */
    private void populateDetailsActions(ResourceRef ref) {
        ResourceKind kind = ref.kind();
        String name = ref.name();
        detailsActionsBtn.getItems().clear();

        // RBAC-aware: disable actions the user isn't allowed to perform (mirrors the row menu).
        String g = kind.apiGroup(), r = kind.resource();
        boolean canPatch = currentPermissions.can(g, r, "patch") || currentPermissions.can(g, r, "update");

        if (kind == ResourceKind.DEPLOYMENTS) {
            MenuItem restart = new MenuItem("Restart (rollout)");
            restart.setOnAction(e -> restartAction(ref));
            restart.setDisable(!canPatch);
            MenuItem scale = new MenuItem("Scale…");
            scale.setOnAction(e -> scaleAction(ref));
            scale.setDisable(!canPatch);
            detailsActionsBtn.getItems().addAll(restart, scale);
        }
        if (kind == ResourceKind.CRONJOBS) {
            MenuItem trigger = new MenuItem("▶ Run now (trigger)…");
            trigger.setOnAction(e -> cronTriggerAction(ref));
            trigger.setDisable(!currentPermissions.can("batch", "jobs", "create"));
            MenuItem suspend = new MenuItem("⏸ Suspend");
            suspend.setOnAction(e -> cronSuspendAction(ref, true));
            suspend.setDisable(!canPatch);
            MenuItem resume = new MenuItem("⏵ Resume");
            resume.setOnAction(e -> cronSuspendAction(ref, false));
            resume.setDisable(!canPatch);
            detailsActionsBtn.getItems().addAll(trigger, suspend, resume);
        }
        if (kind == ResourceKind.PODS) {
            MenuItem restartPod = new MenuItem("Restart (recreate)");
            restartPod.setOnAction(e -> restartPodAction(ref));
            restartPod.setDisable(!currentPermissions.can(g, r, "delete"));
            MenuItem portForward = new MenuItem("Port forward…");
            portForward.setOnAction(e -> openPortForwardDialog(ref));
            detailsActionsBtn.getItems().addAll(restartPod, portForward);
        }
        if (!detailsActionsBtn.getItems().isEmpty()) {
            detailsActionsBtn.getItems().add(new SeparatorMenuItem());
        }

        MenuItem copyName = new MenuItem("Copy name");
        copyName.setOnAction(e -> copyToClipboard(name));
        MenuItem copyYaml = new MenuItem("Copy YAML");
        copyYaml.setOnAction(e -> copyYaml(ref));
        MenuItem delete = new MenuItem("Delete");
        delete.getStyleClass().add("danger-item");
        delete.setOnAction(e -> deleteAction(ref));
        delete.setDisable(!currentPermissions.can(g, r, "delete"));
        if (!kind.deletable()) { // read-only kinds: no Delete
            detailsActionsBtn.getItems().addAll(copyName, copyYaml);
        } else {
            detailsActionsBtn.getItems().addAll(copyName, copyYaml, new SeparatorMenuItem(), delete);
        }
    }

    /** Refresh whatever view is showing after a mutation (topology, health, or table). */
    private void afterMutation() {
        switch (currentView) {
            case TOPOLOGY -> loadTopology();
            case HEALTH -> loadHealth();
            default -> refreshContent();
        }
    }

    /** Delete a resource named in the current single-namespace scope (topology). */
    private void deleteAction(ResourceKind kind, String name) {
        deleteAction(refInScope(kind, name));
    }

    private void deleteAction(ResourceRef ref) {
        if (ref == null) {
            return;
        }
        ResourceKind kind = ref.kind();
        String name = ref.name();
        String ctxName = ref.context();
        String ns = ref.namespace();
        boolean ok = confirm("Delete " + kind.label().toLowerCase() + "?",
                "Delete \"" + name + "\""
                        + (kind.namespaced() ? " in namespace \"" + ns + "\"" : "") + "?\n\n"
                        + "This cannot be undone. (If it's managed by a controller, a replacement "
                        + "may be created automatically.)"
                        + (kind == ResourceKind.SEALEDSECRETS
                        ? "\n\nThe Secret the controller unsealed from it is normally deleted too "
                        + "(unless it already existed before this SealedSecret)." : ""));
        if (!ok) {
            return;
        }
        status("Deleting " + name + "…");
        runAsyncVoid(() -> service.deleteResource(ctxName, ns, kind, name),
                () -> {
                    status("Deleted " + name + ".");
                    if (ref.equals(detailRef)) {
                        closeDetails();
                    }
                    afterMutation();
                });
    }

    /** The two cleanup choices, used by the health view's "Clean up" menu. */
    private List<MenuItem> buildCleanupMenuItems() {
        MenuItem failed = new MenuItem("Remove evicted / failed pods");
        failed.setOnAction(e -> cleanupPodsAction(java.util.Set.of("Failed"), "evicted / failed"));
        MenuItem all = new MenuItem("Remove failed + completed pods");
        all.setOnAction(e -> cleanupPodsAction(java.util.Set.of("Failed", "Succeeded"), "failed / completed"));
        return List.of(failed, all);
    }

    /** Bulk-delete terminal pods in the current namespace, after confirming the exact count. */
    private void cleanupPodsAction(java.util.Set<String> phases, String label) {
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null) {
            status("Select a context first.");
            return;
        }
        String ns = namespaceBox.getValue();
        if (ns == null || ns.isEmpty()) {
            status("Select a namespace first.");
            return;
        }
        status("Scanning for " + label + " pods…");
        // Dry-run count first so the confirmation shows the real number.
        runAsync(() -> service.cleanupPods(ctx.name(), ns, phases, true), count -> {
            if (count == 0) {
                status("No " + label + " pods to clean up in \"" + ns + "\".");
                return;
            }
            String noun = count == 1 ? "pod" : "pods";
            boolean ok = confirm("Clean up " + count + " " + noun + "?",
                    "Delete " + count + " " + label + " " + noun + " in namespace \"" + ns + "\"?\n\n"
                            + "These are terminal pod records — running workloads are unaffected. "
                            + "This cannot be undone.");
            if (!ok) {
                status("Cleanup cancelled.");
                return;
            }
            status("Cleaning up " + count + " " + noun + "…");
            runAsync(() -> service.cleanupPods(ctx.name(), ns, phases, false), deleted -> {
                status("Cleaned up " + deleted + " " + (deleted == 1 ? "pod" : "pods") + ".");
                afterMutation();
            });
        });
    }

    /** Suspend ({@code true}) or resume ({@code false}) a CronJob. */
    private void cronSuspendAction(ResourceRef ref, boolean suspend) {
        if (ref == null) {
            return;
        }
        String name = ref.name();
        String ctxName = ref.context();
        String ns = ref.namespace();
        if (suspend && !confirm("Suspend CronJob?", "Stop \"" + name + "\" from creating new Jobs?\n\n"
                + "Jobs already running are not affected. You can resume it at any time.")) {
            return;
        }
        status((suspend ? "Suspending " : "Resuming ") + name + "…");
        runAsyncVoid(() -> service.setCronJobSuspended(ctxName, ns, name, suspend),
                () -> {
                    status(name + (suspend ? " suspended." : " resumed — it will run on its next schedule."));
                    afterMutation();
                });
    }

    /** Run a CronJob once now (its schedule is untouched). */
    private void cronTriggerAction(ResourceRef ref) {
        if (ref == null) {
            return;
        }
        String name = ref.name();
        String ctxName = ref.context();
        String ns = ref.namespace();
        if (!confirm("Run CronJob now?", "Create a Job from \"" + name + "\" in \"" + ns + "\" and run it "
                + "right away?\n\nThe schedule isn't changed" + "; works even while the CronJob is suspended.")) {
            return;
        }
        status("Triggering " + name + "…");
        runAsyncVoid(() -> {
            String job = service.triggerCronJob(ctxName, ns, name);
            Platform.runLater(() -> status("Created Job " + job + " from " + name + "."));
        }, this::afterMutation);
    }

    private void restartAction(ResourceRef ref) {
        if (ref == null) {
            return;
        }
        String name = ref.name();
        String ctxName = ref.context();
        String ns = ref.namespace();
        boolean ok = confirm("Restart deployment?",
                "Trigger a rolling restart of \"" + name + "\" in \"" + ns + "\"?\n\n"
                        + "Pods will be recreated gradually with no downtime if replicas > 1.");
        if (!ok) {
            return;
        }
        status("Restarting " + name + "…");
        runAsyncVoid(() -> service.restartDeployment(ctxName, ns, name),
                () -> {
                    status("Rolling restart triggered for " + name + ".");
                    afterMutation();
                });
    }

    /**
     * "Restart" a pod: Kubernetes has no restart verb for pods, so this deletes it and relies on its
     * controller (ReplicaSet/StatefulSet/DaemonSet/Job) to create a fresh replacement. The service
     * refuses bare pods, so a mistaken click can't silently lose an unmanaged pod.
     */
    private void restartPodAction(ResourceRef ref) {
        if (ref == null) {
            return;
        }
        String name = ref.name();
        String ctxName = ref.context();
        String ns = ref.namespace();
        boolean ok = confirm("Restart pod?",
                "Restart \"" + name + "\" in \"" + ns + "\"?\n\n"
                        + "Pods can't be restarted in place: this deletes the pod and its controller "
                        + "creates a fresh replacement (with a new name). Expect a brief blip if this is "
                        + "the only replica. To restart a whole Deployment with no downtime, use "
                        + "Restart (rollout) on the Deployment instead.");
        if (!ok) {
            return;
        }
        status("Restarting " + name + "…");
        runAsync(() -> service.restartPod(ctxName, ns, name),
                owner -> {
                    status("Deleted " + name + " — " + owner + " is creating a replacement.");
                    if (ref.equals(detailRef)) {
                        closeDetails();
                    }
                    afterMutation();
                });
    }

    /** Whether a pod row (from the table) has a controller owner, per its "Controlled By" column. */
    private boolean isControlledPod(List<String> row) {
        int idx = currentData.columns().indexOf("Controlled By");
        if (idx < 0 || row == null || idx >= row.size()) {
            return true; // unknown — let the service make the final call
        }
        String owner = row.get(idx);
        return owner != null && !owner.isBlank() && !"-".equals(owner);
    }

    private void scaleAction(ResourceRef ref) {
        if (ref == null) {
            return;
        }
        String name = ref.name();
        String ctxName = ref.context();
        String ns = ref.namespace();
        // Fetch the current replica count so the dialog is prefilled accurately, regardless of
        // whether we were invoked from a table row, the details panel, or the topology.
        status("Reading current scale of " + name + "…");
        runAsync(() -> service.getDeploymentReplicas(ctxName, ns, name),
                current -> showScaleDialog(ctxName, ns, name, current));
    }

    private void showScaleDialog(String ctxName, String ns, String name, Integer current) {
        TextInputDialog dialog = new TextInputDialog(current != null ? String.valueOf(current) : "");
        dialog.setTitle("Scale deployment");
        dialog.setHeaderText("Scale \"" + name + "\""
                + (current != null ? "  (currently " + current + " replicas)" : ""));
        dialog.setContentText("Desired replicas:");
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        Optional<String> answer = dialog.showAndWait();
        if (answer.isEmpty()) {
            return;
        }
        int replicas;
        try {
            replicas = Integer.parseInt(answer.get().trim());
            if (replicas < 0) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException ex) {
            status("Scale cancelled — \"" + answer.get() + "\" is not a valid replica count.");
            return;
        }
        status("Scaling " + name + " to " + replicas + "…");
        runAsyncVoid(() -> service.scaleDeployment(ctxName, ns, name, replicas),
                () -> {
                    status("Scaled " + name + " to " + replicas + " replicas.");
                    afterMutation();
                });
    }

    private void applyYamlAction() {
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null || currentDetailName == null) {
            return;
        }
        String ns = detailNs();
        boolean ok = confirm("Apply changes?",
                "Apply your edits to \"" + currentDetailName + "\"?\n\n"
                        + "This replaces the live resource with the YAML shown here.");
        if (!ok) {
            return;
        }
        String yaml = yamlArea.getText();
        status("Applying changes to " + currentDetailName + "…");
        runAsyncVoid(() -> service.applyYaml(ctx.name(), ns, yaml),
                () -> {
                    status("Applied changes to " + currentDetailName + ".");
                    afterMutation();
                });
    }

    /** The global "+ Create" action: a blank editor to paste/open manifests and apply them. */
    private void openCreateDialog() {
        if (contextBox.getValue() == null) {
            status("Select a context first.");
            return;
        }
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Create / Apply YAML");
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        ButtonType applyType = new ButtonType("Apply", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(applyType, ButtonType.CANCEL);

        TextArea editor = new TextArea();
        editor.setPromptText("Paste or write Kubernetes manifests here.\n"
                + "Multiple documents separated by --- are supported.");
        editor.getStyleClass().add("yaml-area");
        editor.setPrefColumnCount(90);
        editor.setPrefRowCount(26);
        VBox.setVgrow(editor, Priority.ALWAYS);

        Button openFile = new Button("Open file…");
        openFile.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.setTitle("Open manifest");
            fc.getExtensionFilters().addAll(
                    new FileChooser.ExtensionFilter("YAML (*.yaml, *.yml)", "*.yaml", "*.yml"),
                    new FileChooser.ExtensionFilter("All files", "*.*"));
            File f = fc.showOpenDialog(dialog.getOwner());
            if (f != null) {
                try {
                    editor.setText(Files.readString(f.toPath()));
                } catch (Exception ex) {
                    editor.setText("# could not read file: " + ex.getMessage());
                }
            }
        });

        ContextInfo ctx = contextBox.getValue();
        Button validateBtn = new Button("Validate (dry-run)");
        validateBtn.setTooltip(new Tooltip("Server-side dry-run: check against the cluster's "
                + "schema and admission without applying"));
        validateBtn.setOnAction(e -> {
            String text = editor.getText();
            if (text == null || text.isBlank()) {
                status("Nothing to validate.");
                return;
            }
            status("Validating (server dry-run)…");
            runAsync(() -> service.validateManifests(ctx.name(), scopeNamespace(), text),
                    summary -> showReport("Validation (dry-run)", summary));
        });

        String ns = scopeNamespace();
        Label hint = new Label("Server-side apply · resources without a namespace go to: "
                + (ns != null ? ns : "(context default)"));
        hint.getStyleClass().add("muted");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox top = new HBox(8, openFile, validateBtn, spacer, hint);
        top.setAlignment(Pos.CENTER_LEFT);

        // Live YAML syntax lint under the editor (client-side, debounced as you type).
        Label lintLabel = new Label();
        Runnable doLint = () -> {
            YamlLint.LintResult r = YamlLint.check(editor.getText());
            lintLabel.setText((r.ok() ? "✓ " : "✗ ") + r.message());
            lintLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: "
                    + (r.ok() ? "#15803d" : "#b91c1c") + ";");
        };
        PauseTransition lintPause = new PauseTransition(Duration.millis(350));
        lintPause.setOnFinished(e -> doLint.run());
        editor.textProperty().addListener((o, a, b) -> lintPause.playFromStart());
        doLint.run();

        VBox content = new VBox(8, top, editor, lintLabel);
        content.setPrefSize(780, 560);
        dialog.getDialogPane().setContent(content);

        Optional<ButtonType> result = dialog.showAndWait();
        if (result.isPresent() && result.get() == applyType) {
            applyManifestText(editor.getText());
        }
    }

    private void applyManifestText(String yaml) {
        if (yaml == null || yaml.isBlank()) {
            status("Nothing to apply.");
            return;
        }
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null) {
            return;
        }
        String ns = scopeNamespace();
        status("Applying manifests…");
        runAsync(() -> service.applyManifests(ctx.name(), ns, yaml), summary -> {
            showReport("Apply result", summary);
            status("Apply complete.");
            refreshContent();
        });
    }

    /** True if the bytes decode as clean UTF-8 text (so a value can be shown/edited as text). */
    private static boolean looksTextual(byte[] b) {
        try {
            var decoder = StandardCharsets.UTF_8.newDecoder();
            decoder.onMalformedInput(java.nio.charset.CodingErrorAction.REPORT);
            decoder.onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT);
            java.nio.CharBuffer cb = decoder.decode(java.nio.ByteBuffer.wrap(b));
            for (int i = 0; i < cb.length(); i++) {
                char c = cb.charAt(i);
                if ((c < 0x09) || (c > 0x0d && c < 0x20)) {
                    return false; // control char other than tab/newline/CR → treat as binary
                }
            }
            return true;
        } catch (Exception notText) {
            return false;
        }
    }

    /**
     * Parse pasted {@code key=value} / {@code key: value} lines (dotenv- or YAML-style) into an ordered
     * key→value map. Blank lines and {@code #} comments are ignored, a leading {@code export } is dropped,
     * the first {@code =} or {@code :} (whichever comes first) separates key from value, and matching
     * surrounding quotes are stripped. Multiline values aren't supported here — use the form / File… for those.
     */
    private static Map<String, String> parseBulkEntries(String text) {
        Map<String, String> out = new LinkedHashMap<>();
        if (text == null) {
            return out;
        }
        for (String raw : text.split("\\r?\\n")) {
            String t = raw.strip();
            if (t.isEmpty() || t.startsWith("#")) {
                continue;
            }
            if (t.startsWith("export ")) {
                t = t.substring("export ".length()).strip();
            }
            int eq = t.indexOf('=');
            int colon = t.indexOf(':');
            int sep;
            if (eq >= 0 && colon >= 0) {
                sep = Math.min(eq, colon);
            } else if (eq >= 0) {
                sep = eq;
            } else if (colon >= 0) {
                sep = colon;
            } else {
                continue; // no separator — skip
            }
            String key = t.substring(0, sep).strip();
            String val = t.substring(sep + 1).strip();
            if (val.length() >= 2) {
                char f = val.charAt(0);
                char l = val.charAt(val.length() - 1);
                if ((f == '"' && l == '"') || (f == '\'' && l == '\'')) {
                    val = val.substring(1, val.length() - 1);
                }
            }
            if (!key.isEmpty()) {
                out.put(key, val);
            }
        }
        return out;
    }

    /** Read an existing Secret (async) and open the Seal dialog pre-filled from it. */
    private void sealExistingSecret(ResourceRef ref) {
        if (ref == null) {
            return;
        }
        String ns = ref.namespace();
        String name = ref.name();
        status("Reading " + name + "…");
        runAsync(() -> service.readSecret(ref.context(), ns, name),
                content -> openSealSecretDialog(content));
    }

    private void openSealSecretDialog() {
        openSealSecretDialog(null);
    }

    /**
     * Fetch the Sealed Secrets controller's public sealing certificate so it can be copied or saved
     * (the equivalent of {@code kubeseal --fetch-cert}). It's a public key: it can encrypt but never
     * decrypt, so sharing it is safe — the fingerprint lets you verify you got the right one.
     */
    private void openSealCertDialog() {
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null) {
            status("Select a context first.");
            return;
        }
        javafx.stage.Window owner = getScene() != null ? getScene().getWindow() : null;
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Sealed Secrets certificate");
        dialog.setResizable(true);
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        Label intro = new Label("The controller's public sealing certificate. It can only encrypt — it "
                + "cannot decrypt anything — so it's safe to share or commit. Use it to seal offline with "
                + "kubeseal --cert, or in CI. Only the controller's private key (kept in the cluster) can "
                + "decrypt.");
        intro.setWrapText(true);
        intro.getStyleClass().add("muted");

        TextField ctrlNs = new TextField("kube-system");
        ctrlNs.setPrefColumnCount(12);
        TextField ctrlName = new TextField("sealed-secrets-controller");
        ctrlName.setPrefColumnCount(20);
        Button fetchBtn = new Button("Fetch");
        HBox fetchRow = new HBox(8, new Label("Controller ns:"), ctrlNs, new Label("name:"), ctrlName, fetchBtn);
        fetchRow.setAlignment(Pos.CENTER_LEFT);

        Label info = new Label("Connecting to the Sealed Secrets controller…");
        info.setWrapText(true);
        info.getStyleClass().add("muted");

        TextArea pemArea = new TextArea();
        pemArea.setEditable(false);
        pemArea.getStyleClass().add("yaml-area");
        pemArea.setPrefRowCount(10);

        Button copyBtn = new Button("Copy PEM");
        copyBtn.setDisable(true);
        copyBtn.setOnAction(e -> {
            copyToClipboard(pemArea.getText());
            status("Sealing certificate copied to clipboard.");
        });
        Button saveBtn = new Button("Save as .pem…");
        saveBtn.setDisable(true);
        saveBtn.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.setTitle("Save sealing certificate");
            fc.setInitialFileName("sealed-secrets-cert.pem");
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("PEM", "*.pem"));
            File f = fc.showSaveDialog(owner);
            if (f != null) {
                try {
                    Files.writeString(f.toPath(), pemArea.getText());
                    status("Saved certificate to " + f.getName());
                } catch (Exception ex) {
                    status("Could not save: " + ex.getMessage());
                }
            }
        });

        Runnable doFetch = () -> {
            info.setText("Connecting to the Sealed Secrets controller…");
            info.setStyle("-fx-text-fill: #6b7280;");
            pemArea.clear();
            copyBtn.setDisable(true);
            saveBtn.setDisable(true);
            runAsync(() -> {
                try {
                    return service.fetchSealedSecretCert(ctx.name(), ctrlNs.getText().trim(),
                            ctrlName.getText().trim());
                } catch (RuntimeException ex) {
                    return new com.kubedesk.service.Dtos.SealedSecretCert("", "", "# " + ex.getMessage());
                }
            }, cert -> {
                if (cert.pem().startsWith("# ")) {
                    info.setText("✗ " + cert.pem().substring(2));
                    info.setStyle("-fx-text-fill: #b91c1c;");
                    return;
                }
                try {
                    java.security.cert.X509Certificate x = (java.security.cert.X509Certificate)
                            java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(
                                    new java.io.ByteArrayInputStream(cert.pem().getBytes(StandardCharsets.UTF_8)));
                    byte[] fp = java.security.MessageDigest.getInstance("SHA-256").digest(x.getEncoded());
                    String fpHex = java.util.HexFormat.ofDelimiter(":").withUpperCase().formatHex(fp);
                    ctrlNs.setText(cert.namespace());
                    ctrlName.setText(cert.name());
                    pemArea.setText(cert.pem());
                    info.setText("✓ From " + cert.namespace() + "/" + cert.name()
                            + "\nExpires: " + x.getNotAfter() + "\nSHA-256: " + fpHex);
                    info.setStyle("-fx-text-fill: #15803d;");
                    copyBtn.setDisable(false);
                    saveBtn.setDisable(false);
                } catch (Exception ex) {
                    pemArea.setText(cert.pem());
                    info.setText("Fetched, but could not parse the certificate: " + ex.getMessage());
                    copyBtn.setDisable(false);
                    saveBtn.setDisable(false);
                }
            });
        };
        fetchBtn.setOnAction(e -> doFetch.run());

        VBox body = new VBox(10, intro, fetchRow, info, pemArea, new HBox(8, copyBtn, saveBtn));
        body.setPadding(new Insets(12));
        body.setPrefWidth(640);
        dialog.getDialogPane().setContent(body);
        doFetch.run();
        dialog.show();
    }

    /**
     * Re-seal / edit a SealedSecret. Its own values are encrypted and unreadable, but the controller
     * has already unsealed it into a Secret of the same name — load that to pre-fill the Seal dialog.
     * If that Secret can't be read (not unsealed yet, or no RBAC), open an empty dialog instead.
     */
    private void resealSealedSecret(ResourceRef ref) {
        if (ref == null) {
            return;
        }
        String ns = ref.namespace();
        String name = ref.name();
        status("Reading unsealed Secret " + name + "…");
        runAsync(() -> {
            try {
                return service.readSecret(ref.context(), ns, name);
            } catch (RuntimeException ex) {
                return null;
            }
        }, content -> {
            if (content == null) {
                status("No readable Secret named " + name + " — starting an empty Seal dialog.");
            }
            openSealSecretDialog(content);
        });
    }

    /**
     * A small local Base64 encode/decode utility. Everything happens on this machine — the point is to
     * decode a Secret's Base64 value (or encode one to paste into a Secret) without sending it to a
     * website. The Secret view keeps showing values Base64-encoded, exactly as Kubernetes stores them.
     */
    private void openBase64Dialog() {
        javafx.stage.Window owner = getScene() != null ? getScene().getWindow() : null;

        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Base64 encode / decode");
        dialog.setResizable(true);
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        Label intro = new Label("Encode text to Base64, or decode a Secret's Base64 value back to "
                + "plaintext. Nothing leaves this machine — so this is the safe place to read a secret, "
                + "not an online decoder.");
        intro.setWrapText(true);
        intro.getStyleClass().add("muted");

        TextArea plainArea = new TextArea();
        plainArea.setPromptText("Plain text…");
        plainArea.getStyleClass().add("yaml-area");
        plainArea.setPrefRowCount(7);
        plainArea.setWrapText(true);

        TextArea b64Area = new TextArea();
        b64Area.setPromptText("Base64…");
        b64Area.getStyleClass().add("yaml-area");
        b64Area.setPrefRowCount(7);
        b64Area.setWrapText(true);

        Label statusLabel = new Label();
        statusLabel.getStyleClass().add("muted");
        statusLabel.setWrapText(true);

        Button encodeBtn = new Button("Encode ↓");
        encodeBtn.setTooltip(new Tooltip("Plain text → Base64"));
        Button decodeBtn = new Button("Decode ↑");
        decodeBtn.setTooltip(new Tooltip("Base64 → plain text"));

        encodeBtn.setOnAction(e -> {
            statusLabel.setStyle("");
            String encoded = Base64.getEncoder().encodeToString(
                    plainArea.getText().getBytes(StandardCharsets.UTF_8));
            b64Area.setText(encoded);
            statusLabel.setText("Encoded " + plainArea.getText().length() + " character(s).");
        });
        decodeBtn.setOnAction(e -> {
            statusLabel.setStyle("");
            // Tolerate whitespace/newlines a pasted value often carries.
            String src = b64Area.getText().replaceAll("\\s", "");
            if (src.isEmpty()) {
                statusLabel.setText("Nothing to decode.");
                return;
            }
            try {
                byte[] bytes = Base64.getDecoder().decode(src);
                String text = new String(bytes, StandardCharsets.UTF_8);
                plainArea.setText(text);
                // Round-trip check: if re-encoding differs, the bytes weren't valid UTF-8 text (e.g. a
                // .p12 or other binary), so what's shown is a lossy view — say so rather than mislead.
                boolean binary = !Base64.getEncoder().encodeToString(
                        text.getBytes(StandardCharsets.UTF_8)).equals(
                        Base64.getEncoder().encodeToString(bytes));
                statusLabel.setText(binary
                        ? "Decoded " + bytes.length + " byte(s) — this looks like binary data, so the text "
                          + "shown is an approximation."
                        : "Decoded " + bytes.length + " byte(s).");
            } catch (IllegalArgumentException ex) {
                statusLabel.setStyle("-fx-text-fill: #b91c1c;");
                statusLabel.setText("✗ Not valid Base64.");
            }
        });

        Button copyPlain = new Button("⧉ Copy");
        copyPlain.setOnAction(e -> copyToClipboard(plainArea.getText()));
        Button copyB64 = new Button("⧉ Copy");
        copyB64.setOnAction(e -> copyToClipboard(b64Area.getText()));
        Button clear = new Button("Clear");
        clear.setOnAction(e -> {
            plainArea.clear();
            b64Area.clear();
            statusLabel.setText("");
            statusLabel.setStyle("");
        });

        HBox plainBar = new HBox(8, new Label("Plain text"), spacer(), copyPlain);
        plainBar.setAlignment(Pos.CENTER_LEFT);
        HBox b64Bar = new HBox(8, new Label("Base64"), spacer(), copyB64);
        b64Bar.setAlignment(Pos.CENTER_LEFT);

        HBox actions = new HBox(10, encodeBtn, decodeBtn, spacer(), clear);
        actions.setAlignment(Pos.CENTER_LEFT);

        VBox content = new VBox(10, intro,
                plainBar, plainArea,
                actions,
                b64Bar, b64Area,
                statusLabel);
        content.setPrefWidth(560);
        VBox.setVgrow(plainArea, Priority.ALWAYS);
        VBox.setVgrow(b64Area, Priority.ALWAYS);
        dialog.getDialogPane().setContent(content);
        dialog.show();
    }

    /** A horizontal spacer that pushes following nodes to the right of an HBox. */
    private static Region spacer() {
        Region r = new Region();
        HBox.setHgrow(r, Priority.ALWAYS);
        return r;
    }

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * Decode a JWT locally — header, claims, and a human read of exp/iat/nbf. No signature check (that
     * needs the signing key); this is for inspecting what a token says, without pasting it into a website.
     */
    private void openJwtDialog(String prefill) {
        javafx.stage.Window owner = getScene() != null ? getScene().getWindow() : null;
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Decode JWT");
        dialog.setResizable(true);
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        Label intro = new Label("Paste a JWT (e.g. a service-account or bearer token) to read its header "
                + "and claims. Decoded on this machine — the token is never sent anywhere, and the "
                + "signature is not verified (that needs the signing key).");
        intro.setWrapText(true);
        intro.getStyleClass().add("muted");

        TextArea in = new TextArea();
        in.setPromptText("eyJhbGciOi…");
        in.getStyleClass().add("yaml-area");
        in.setPrefRowCount(4);
        in.setWrapText(true);
        if (prefill != null && !prefill.isBlank()) {
            in.setText(prefill.trim());
        }

        Label badge = new Label();
        badge.setWrapText(true);
        TextArea out = new TextArea();
        out.setEditable(false);
        out.getStyleClass().add("yaml-area");
        out.setPrefRowCount(16);
        out.setPromptText("Header and claims appear here after you Decode.");
        VBox.setVgrow(out, Priority.ALWAYS);

        Button decode = new Button("Decode");
        decode.getStyleClass().add("accent-button");
        Button copy = new Button("⧉ Copy");
        copy.setOnAction(e -> copyToClipboard(out.getText()));
        Runnable doDecode = () -> {
            badge.setStyle("");
            out.clear();
            String[] parts = in.getText().trim().split("\\.");
            if (parts.length < 2) {
                badge.setStyle("-fx-text-fill: #b91c1c;");
                badge.setText("✗ Not a JWT (expected header.payload.signature).");
                return;
            }
            try {
                ObjectMapper om = new ObjectMapper();
                JsonNode header = om.readTree(Base64.getUrlDecoder().decode(parts[0]));
                JsonNode payload = om.readTree(Base64.getUrlDecoder().decode(parts[1]));
                String pretty = "=== Header ===\n"
                        + om.writerWithDefaultPrettyPrinter().writeValueAsString(header)
                        + "\n\n=== Payload (claims) ===\n"
                        + om.writerWithDefaultPrettyPrinter().writeValueAsString(payload);
                out.setText(pretty);
                badge.setText(jwtTimeSummary(payload));
                badge.setStyle(payload.has("exp")
                        && payload.get("exp").asLong() * 1000L < System.currentTimeMillis()
                        ? "-fx-text-fill: #b91c1c;" : "-fx-text-fill: #15803d;");
            } catch (Exception ex) {
                badge.setStyle("-fx-text-fill: #b91c1c;");
                badge.setText("✗ Couldn't decode: " + ex.getMessage());
            }
        };
        decode.setOnAction(e -> doDecode.run());

        HBox bar = new HBox(10, decode, spacer(), copy);
        bar.setAlignment(Pos.CENTER_LEFT);
        VBox content = new VBox(10, intro, new Label("Token"), in, bar, badge, out);
        content.setPrefWidth(620);
        dialog.getDialogPane().setContent(content);
        if (!in.getText().isBlank()) {
            doDecode.run();
        }
        dialog.show();
    }

    /** Render the time-related claims (exp/iat/nbf) of a JWT payload as a one-line human summary. */
    private String jwtTimeSummary(JsonNode payload) {
        StringBuilder sb = new StringBuilder();
        if (payload.has("exp")) {
            long exp = payload.get("exp").asLong();
            long now = System.currentTimeMillis() / 1000L;
            sb.append(exp < now
                    ? "⚠ Expired " + humanizeSeconds(now - exp) + " ago"
                    : "✓ Valid — expires in " + humanizeSeconds(exp - now));
            sb.append(" (exp ").append(fmtEpoch(exp)).append(")");
        } else {
            sb.append("No exp claim (does not expire).");
        }
        if (payload.has("iat")) {
            sb.append("  ·  issued ").append(fmtEpoch(payload.get("iat").asLong()));
        }
        if (payload.has("nbf")) {
            sb.append("  ·  not before ").append(fmtEpoch(payload.get("nbf").asLong()));
        }
        return sb.toString();
    }

    /** Inspect an X.509 certificate from PEM (or a Secret's base64 tls.crt/DER): subject, SANs, expiry. */
    private void openCertDialog(String prefill) {
        javafx.stage.Window owner = getScene() != null ? getScene().getWindow() : null;
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Inspect certificate");
        dialog.setResizable(true);
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        Label intro = new Label("Paste a PEM certificate (or a Secret's base64 tls.crt / ca.crt) to read "
                + "its subject, SANs, issuer and expiry. Parsed locally — nothing is sent anywhere.");
        intro.setWrapText(true);
        intro.getStyleClass().add("muted");

        TextArea in = new TextArea();
        in.setPromptText("-----BEGIN CERTIFICATE-----\n…");
        in.getStyleClass().add("yaml-area");
        in.setPrefRowCount(6);
        in.setWrapText(true);
        if (prefill != null && !prefill.isBlank()) {
            in.setText(prefill.trim());
        }

        Label badge = new Label();
        badge.setWrapText(true);
        TextArea out = new TextArea();
        out.setEditable(false);
        out.getStyleClass().add("yaml-area");
        out.setPrefRowCount(14);
        out.setPromptText("Certificate details appear here after you Inspect.");
        VBox.setVgrow(out, Priority.ALWAYS);

        Button inspect = new Button("Inspect");
        inspect.getStyleClass().add("accent-button");
        Button copy = new Button("⧉ Copy");
        copy.setOnAction(e -> copyToClipboard(out.getText()));
        Runnable doInspect = () -> {
            badge.setStyle("");
            out.clear();
            try {
                String text = in.getText().trim();
                byte[] bytes;
                if (text.contains("BEGIN CERTIFICATE")) {
                    bytes = text.getBytes(StandardCharsets.UTF_8);
                } else {
                    // A pasted Secret value is base64 of the PEM/DER; decode a layer first.
                    try {
                        bytes = Base64.getMimeDecoder().decode(text);
                    } catch (IllegalArgumentException bad) {
                        bytes = text.getBytes(StandardCharsets.UTF_8);
                    }
                }
                java.security.cert.X509Certificate cert = (java.security.cert.X509Certificate)
                        java.security.cert.CertificateFactory.getInstance("X.509")
                                .generateCertificate(new java.io.ByteArrayInputStream(bytes));
                out.setText(describeCert(cert));
                long days = (cert.getNotAfter().getTime() - System.currentTimeMillis())
                        / (1000L * 60 * 60 * 24);
                if (days < 0) {
                    badge.setStyle("-fx-text-fill: #b91c1c;");
                    badge.setText("⚠ Expired " + (-days) + " day(s) ago.");
                } else {
                    badge.setStyle(days < 30 ? "-fx-text-fill: #b45309;" : "-fx-text-fill: #15803d;");
                    badge.setText((days < 30 ? "⚠ " : "✓ ") + "Expires in " + days + " day(s).");
                }
            } catch (Exception ex) {
                badge.setStyle("-fx-text-fill: #b91c1c;");
                badge.setText("✗ Not a valid certificate: " + ex.getMessage());
            }
        };
        inspect.setOnAction(e -> doInspect.run());

        HBox bar = new HBox(10, inspect, spacer(), copy);
        bar.setAlignment(Pos.CENTER_LEFT);
        VBox content = new VBox(10, intro, new Label("Certificate (PEM)"), in, bar, badge, out);
        content.setPrefWidth(640);
        dialog.getDialogPane().setContent(content);
        if (!in.getText().isBlank()) {
            doInspect.run();
        }
        dialog.show();
    }

    private String describeCert(java.security.cert.X509Certificate c) {
        StringBuilder sb = new StringBuilder();
        sb.append("Subject:    ").append(c.getSubjectX500Principal().getName()).append('\n');
        sb.append("Issuer:     ").append(c.getIssuerX500Principal().getName()).append('\n');
        sb.append("Serial:     ").append(c.getSerialNumber().toString(16)).append('\n');
        sb.append("Not before: ").append(fmtEpoch(c.getNotBefore().getTime() / 1000L)).append('\n');
        sb.append("Not after:  ").append(fmtEpoch(c.getNotAfter().getTime() / 1000L)).append('\n');
        sb.append("Sig alg:    ").append(c.getSigAlgName()).append('\n');
        try {
            var sans = c.getSubjectAlternativeNames();
            if (sans != null && !sans.isEmpty()) {
                List<String> names = new ArrayList<>();
                for (List<?> san : sans) {
                    Object type = san.get(0);
                    Object val = san.get(1);
                    String kind = "2".equals(String.valueOf(type)) ? "DNS"
                            : "7".equals(String.valueOf(type)) ? "IP" : "SAN";
                    names.add(kind + ":" + val);
                }
                sb.append("SANs:       ").append(String.join(", ", names)).append('\n');
            }
        } catch (Exception ignored) {
            // malformed SAN extension — skip rather than fail the whole inspection
        }
        return sb.toString();
    }

    /** Explain a cron schedule in plain English and list the next run times. */
    private void openCronDialog(String prefill) {
        javafx.stage.Window owner = getScene() != null ? getScene().getWindow() : null;
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Explain cron schedule");
        dialog.setResizable(true);
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        Label intro = new Label("Enter a CronJob schedule to see it in plain English and the next run "
                + "times. Kubernetes runs CronJobs in UTC unless the CronJob sets spec.timeZone, so times "
                + "are shown in both UTC and your local zone.");
        intro.setWrapText(true);
        intro.getStyleClass().add("muted");

        TextField in = new TextField();
        in.setPromptText("*/5 * * * *   (or @daily, @hourly, …)");
        if (prefill != null && !prefill.isBlank() && !prefill.equals("-")) {
            in.setText(prefill.trim());
        }

        Label desc = new Label();
        desc.setWrapText(true);
        desc.getStyleClass().add("form-section");
        TextArea runs = new TextArea();
        runs.setEditable(false);
        runs.getStyleClass().add("yaml-area");
        runs.setPrefRowCount(7);
        runs.setPromptText("The next run times appear here.");
        VBox.setVgrow(runs, Priority.ALWAYS);

        Button explain = new Button("Explain");
        explain.getStyleClass().add("accent-button");
        ZoneId local = ZoneId.systemDefault();
        Runnable doExplain = () -> {
            try {
                CronSchedule cron = CronSchedule.parse(in.getText());
                desc.setStyle("");
                desc.setText(cron.describe());
                StringBuilder sb = new StringBuilder("Next 5 runs:\n");
                List<ZonedDateTime> next = cron.nextRuns(Instant.now(), 5);
                if (next.isEmpty()) {
                    sb.append("  (none within the next ~5 years)");
                }
                for (ZonedDateTime utc : next) {
                    ZonedDateTime loc = utc.withZoneSameInstant(local);
                    sb.append("\n  • ").append(TS.format(utc)).append(" UTC")
                            .append("   ·   ").append(TS.format(loc)).append(' ').append(loc.getZone());
                }
                runs.setText(sb.toString());
            } catch (IllegalArgumentException ex) {
                desc.setStyle("-fx-text-fill: #b91c1c;");
                desc.setText("✗ " + ex.getMessage());
                runs.clear();
            }
        };
        explain.setOnAction(e -> doExplain.run());
        in.setOnAction(e -> doExplain.run());

        HBox bar = new HBox(10, new Label("Schedule:"), in, explain);
        bar.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(in, Priority.ALWAYS);
        VBox content = new VBox(10, intro, bar, desc, runs);
        content.setPrefWidth(600);
        dialog.getDialogPane().setContent(content);
        if (!in.getText().isBlank()) {
            doExplain.run();
        }
        dialog.show();
    }

    /** Format an epoch-seconds timestamp as "yyyy-MM-dd HH:mm:ss UTC". */
    private static String fmtEpoch(long epochSeconds) {
        return TS.format(Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.of("UTC"))) + " UTC";
    }

    /** Humanize a duration in seconds as e.g. "3d 4h", "12m", "45s". */
    private static String humanizeSeconds(long s) {
        if (s < 60) {
            return s + "s";
        }
        long m = s / 60;
        long h = m / 60;
        long d = h / 24;
        if (d > 0) {
            return d + "d " + (h % 24) + "h";
        }
        if (h > 0) {
            return h + "h " + (m % 60) + "m";
        }
        return m + "m";
    }

    /** As {@link #openSealSecretDialog()}, pre-filling name/type/values from an existing Secret. */
    private void openSealSecretDialog(SecretContent prefill) {
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null) {
            status("Select a context first.");
            return;
        }
        javafx.stage.Window owner = getScene() != null ? getScene().getWindow() : null;

        // Namespace default: the Secret being re-sealed if present, else the toolbar selection. Shown in
        // an editable dropdown so it can be changed (strict scope binds the SealedSecret to its namespace).
        String inferredNs = prefill != null ? prefill.namespace()
                : (allNsMode.get() ? "" : scopeNamespace());

        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Seal a Secret");
        dialog.setResizable(true);
        if (owner != null) {
            dialog.initOwner(owner);
        }
        // The Seal action lives in the dialog's own button bar, which is always pinned at the bottom —
        // inside the scrolling/split content it could be pushed off-screen on smaller displays.
        ButtonType sealType = new ButtonType("🔒 Seal →", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(sealType, ButtonType.CLOSE);

        Label intro = new Label("Turn secret values into an encrypted SealedSecret that's safe to commit "
                + "to Git. Each value can be typed, or loaded from a file (e.g. a .json or .p12). Nothing "
                + "leaves this machine unencrypted.");
        intro.setWrapText(true);
        intro.getStyleClass().add("muted");

        // --- input mode: a simple form, or paste a whole Secret manifest (kubeseal-style) ---
        ToggleGroup inputMode = new ToggleGroup();
        RadioButton yamlMode = new RadioButton("Paste a Secret YAML");
        RadioButton typeMode = new RadioButton("Enter values");
        yamlMode.setToggleGroup(inputMode);
        typeMode.setToggleGroup(inputMode);
        yamlMode.setSelected(true); // kubeseal-style paste is the default
        HBox modeRow = new HBox(16, new Label("Input:"), yamlMode, typeMode);
        modeRow.setAlignment(Pos.CENTER_LEFT);

        // --- name + namespace (editable dropdown, prefilled from the toolbar) ---
        TextField nameField = new TextField();
        nameField.setPromptText("secret name (e.g. admin-backend-files)");
        HBox.setHgrow(nameField, Priority.ALWAYS);

        ComboBox<String> nsBox = new ComboBox<>();
        nsBox.setEditable(true);
        nsBox.setPromptText("namespace");
        nsBox.setMinWidth(170);
        for (String n : namespaceBox.getItems()) {
            if (n != null && !n.isBlank() && !ALL_NAMESPACES.equals(n)) {
                nsBox.getItems().add(n);
            }
        }
        if (inferredNs != null && !inferredNs.isBlank()) {
            if (!nsBox.getItems().contains(inferredNs)) {
                nsBox.getItems().add(0, inferredNs);
            }
            nsBox.setValue(inferredNs);
        }
        // The live namespace text, whether picked from the list or typed in.
        Supplier<String> nsValue = () -> {
            String v = nsBox.getEditor().getText();
            if (v == null || v.isBlank()) {
                v = nsBox.getValue();
            }
            return v == null ? "" : v.trim();
        };
        HBox nameRow = new HBox(8, new Label("Name:"), nameField, new Label("   Namespace:"), nsBox);
        nameRow.setAlignment(Pos.CENTER_LEFT);

        // --- certificate: auto-fetched on open; the knobs live under Advanced ---
        RSAPublicKey[] pubKey = {null};
        Label certStatus = new Label("Connecting to the Sealed Secrets controller…");
        certStatus.getStyleClass().add("muted");
        certStatus.setWrapText(true);

        ComboBox<SealedSecrets.Scope> scopeBox = new ComboBox<>(
                FXCollections.observableArrayList(SealedSecrets.Scope.values()));
        scopeBox.setValue(SealedSecrets.Scope.STRICT);
        Label scopeHelp = new Label(SealedSecrets.Scope.STRICT.help());
        scopeHelp.getStyleClass().add("muted");
        scopeHelp.setWrapText(true);
        scopeBox.valueProperty().addListener((o, a, b) -> scopeHelp.setText(b == null ? "" : b.help()));

        ComboBox<String> typeBox = new ComboBox<>(FXCollections.observableArrayList(
                "Opaque", "kubernetes.io/tls", "kubernetes.io/dockerconfigjson",
                "kubernetes.io/basic-auth", "kubernetes.io/ssh-auth"));
        typeBox.setEditable(true);
        typeBox.setValue("Opaque");

        ToggleGroup certSource = new ToggleGroup();
        RadioButton fetchRadio = new RadioButton("Fetch from cluster");
        RadioButton pasteRadio = new RadioButton("Paste / load PEM");
        fetchRadio.setToggleGroup(certSource);
        pasteRadio.setToggleGroup(certSource);
        fetchRadio.setSelected(true);

        TextField ctrlNs = new TextField("kube-system");
        ctrlNs.setPrefColumnCount(12);
        TextField ctrlName = new TextField("sealed-secrets-controller");
        ctrlName.setPrefColumnCount(20);
        Button fetchBtn = new Button("Re-fetch");
        HBox fetchRow = new HBox(8, new Label("Controller ns:"), ctrlNs,
                new Label("name:"), ctrlName, fetchBtn);
        fetchRow.setAlignment(Pos.CENTER_LEFT);
        Label fetchHint = new Label("Auto-detected on open. Only change these if the controller can't be "
                + "found (the fields update to where it's found).");
        fetchHint.getStyleClass().add("muted");
        fetchHint.setWrapText(true);

        TextArea pemArea = new TextArea();
        pemArea.setPromptText("-----BEGIN CERTIFICATE-----\n…paste the controller's cert.pem…\n-----END CERTIFICATE-----");
        pemArea.getStyleClass().add("yaml-area");
        pemArea.setPrefRowCount(4);
        Label pemHint = new Label("Use this when KubeDesk can't reach the controller (e.g. no proxy "
                + "permission). Get the PEM with:  kubeseal --fetch-cert");
        pemHint.getStyleClass().add("muted");
        pemHint.setWrapText(true);
        Button loadPem = new Button("Load .pem…");
        loadPem.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.setTitle("Load certificate (PEM)");
            fc.getExtensionFilters().addAll(
                    new FileChooser.ExtensionFilter("PEM / cert", "*.pem", "*.crt", "*.cert"),
                    new FileChooser.ExtensionFilter("All files", "*.*"));
            File f = fc.showOpenDialog(owner);
            if (f != null) {
                try {
                    pemArea.setText(Files.readString(f.toPath()));
                } catch (Exception ex) {
                    pemArea.setText("# could not read file: " + ex.getMessage());
                }
            }
        });
        pemArea.textProperty().addListener((o, a, b) -> pubKey[0] = null);
        VBox pasteBox = new VBox(6, pemHint, pemArea, loadPem);

        TitledPane advanced = new TitledPane();
        advanced.setText("Advanced — scope, secret type, certificate source");
        advanced.setExpanded(false);
        VBox advBody = new VBox(10,
                new HBox(8, new Label("Scope:"), scopeBox), scopeHelp,
                new HBox(8, new Label("Secret type:"), typeBox),
                new Separator(),
                new Label("Certificate source"),
                new HBox(16, fetchRadio, pasteRadio),
                fetchRow, fetchHint, pasteBox);
        advanced.setContent(advBody);

        // Fetch the cert (auto on open, and on demand); on failure, surface the knobs.
        Runnable doFetch = () -> {
            pubKey[0] = null;
            certStatus.setText("Connecting to the Sealed Secrets controller…");
            certStatus.setStyle("-fx-text-fill: #6b7280;");
            runAsync(() -> service.fetchSealedSecretCert(ctx.name(), ctrlNs.getText().trim(),
                            ctrlName.getText().trim()),
                    cert -> {
                        try {
                            pubKey[0] = SealedSecrets.publicKeyFromPem(cert.pem());
                            // Reflect where the controller was actually found (discovery may differ from the hints).
                            ctrlNs.setText(cert.namespace());
                            ctrlName.setText(cert.name());
                            certStatus.setText("✓ Controller certificate loaded from " + cert.namespace()
                                    + "/" + cert.name() + " (RSA " + pubKey[0].getModulus().bitLength()
                                    + "-bit) — ready to seal.");
                            certStatus.setStyle("-fx-text-fill: #15803d;");
                        } catch (Exception ex) {
                            certStatus.setText("✗ " + ex.getMessage());
                            certStatus.setStyle("-fx-text-fill: #b91c1c;");
                            advanced.setExpanded(true);
                        }
                    });
        };

        Runnable syncCertSource = () -> {
            boolean fetch = fetchRadio.isSelected();
            fetchRow.setVisible(fetch);
            fetchRow.setManaged(fetch);
            fetchHint.setVisible(fetch);
            fetchHint.setManaged(fetch);
            pasteBox.setVisible(!fetch);
            pasteBox.setManaged(!fetch);
        };
        fetchRadio.setOnAction(e -> { syncCertSource.run(); doFetch.run(); });
        pasteRadio.setOnAction(e -> {
            pubKey[0] = null;
            syncCertSource.run();
            certStatus.setText("Using a pasted / loaded certificate (checked when you seal).");
            certStatus.setStyle("-fx-text-fill: #6b7280;");
        });
        fetchBtn.setOnAction(e -> doFetch.run());
        syncCertSource.run();

        // --- values: ONE box, no grid of rows ---
        // Typed values go here, one per line (key=value or key: value). Binary / large values are kept
        // separately as file attachments, so there's never a grid of cells to manage.
        TextArea valuesArea = new TextArea();
        valuesArea.setPromptText("key=value or key: value — one entry per line");
        valuesArea.getStyleClass().add("yaml-area");
        valuesArea.setPrefRowCount(8);
        VBox.setVgrow(valuesArea, Priority.ALWAYS);

        Map<String, byte[]> attachments = new LinkedHashMap<>(); // key -> raw bytes (binary/large values)
        VBox attachList = new VBox(4);
        Runnable[] renderAttach = new Runnable[1];
        renderAttach[0] = () -> {
            attachList.getChildren().clear();
            for (Map.Entry<String, byte[]> en : attachments.entrySet()) {
                String k = en.getKey();
                Label nm = new Label("📄 " + k + " · " + en.getValue().length + " bytes");
                nm.getStyleClass().add("muted");
                Button rm = new Button("✕");
                rm.getStyleClass().add("icon-button");
                rm.setOnAction(ev -> {
                    attachments.remove(k);
                    renderAttach[0].run();
                });
                HBox chip = new HBox(8, nm, rm);
                chip.setAlignment(Pos.CENTER_LEFT);
                attachList.getChildren().add(chip);
            }
        };
        Button attachBtn = new Button("Attach a file…");
        attachBtn.setTooltip(new Tooltip("For binary or large values — a .p12, a .json, a certificate"));
        attachBtn.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.setTitle("Attach a file as a key");
            File f = fc.showOpenDialog(owner);
            if (f == null) {
                return;
            }
            try {
                byte[] bytes = Files.readAllBytes(f.toPath());
                TextInputDialog keyDlg = new TextInputDialog(f.getName());
                keyDlg.setTitle("Attach file");
                keyDlg.setHeaderText(null);
                keyDlg.setContentText("Key for this file:");
                if (owner != null) {
                    keyDlg.initOwner(owner);
                }
                String key = keyDlg.showAndWait().map(String::trim).orElse(null);
                if (key != null && !key.isEmpty()) {
                    attachments.put(key, bytes);
                    renderAttach[0].run();
                }
            } catch (Exception ex) {
                statusError("Could not read file: " + ex.getMessage());
            }
        });

        Label dataLabel = new Label("Values");
        dataLabel.setStyle("-fx-font-weight: bold;");
        Label dataHint = new Label("One entry per line, for example:\n"
                + "username=admin\npassword=s3cr3t\napi-key: abc123\n"
                + "For binary or multi-line values, use Attach a file.");
        dataHint.getStyleClass().add("muted");
        Button sealInlineForm = new Button("🔒 Seal →");
        sealInlineForm.getStyleClass().add("accent-button");
        Region attachSpacer = new Region();
        HBox.setHgrow(attachSpacer, Priority.ALWAYS);
        HBox attachRow = new HBox(8, attachBtn, attachSpacer, sealInlineForm);
        attachRow.setAlignment(Pos.CENTER_LEFT);
        VBox dataSection = new VBox(8, dataLabel, dataHint, valuesArea, attachList, attachRow);
        dataSection.getStyleClass().add("form-section");

        // --- alternative input: paste a whole Secret manifest (kubeseal-style) ---
        TextArea yamlArea = new TextArea();
        yamlArea.setPromptText("Paste a Secret manifest (kind: Secret) here…");
        yamlArea.getStyleClass().add("yaml-area");
        yamlArea.setPrefRowCount(14);
        VBox.setVgrow(yamlArea, Priority.ALWAYS);
        Label yamlHint = new Label("Paste a plain Secret (name, namespace, type, data/stringData). "
                + "It's sealed into the SealedSecret below — the plaintext never leaves this machine.");
        yamlHint.getStyleClass().add("muted");
        yamlHint.setWrapText(true);
        Button insertExample = new Button("Insert example");
        insertExample.setTooltip(new Tooltip("Fill in a sample Secret you can edit"));
        insertExample.setOnAction(e -> yamlArea.setText(SAMPLE_SECRET_YAML));
        Button sealInlineYaml = new Button("🔒 Seal →");
        sealInlineYaml.getStyleClass().add("accent-button");
        Region exampleSpacer = new Region();
        HBox.setHgrow(exampleSpacer, Priority.ALWAYS);
        HBox exampleRow = new HBox(8, insertExample, exampleSpacer, sealInlineYaml);
        exampleRow.setAlignment(Pos.CENTER_LEFT);
        VBox yamlBox = new VBox(8, yamlHint, exampleRow, yamlArea);
        yamlBox.getStyleClass().add("form-section");

        // The two input layouts; one is shown at a time based on the mode toggle.
        VBox formBox = new VBox(14, nameRow, dataSection);
        VBox.setVgrow(dataSection, Priority.ALWAYS); // let the values area take the free vertical space
        Runnable syncInputMode = () -> {
            boolean yaml = yamlMode.isSelected();
            formBox.setVisible(!yaml);
            formBox.setManaged(!yaml);
            yamlBox.setVisible(yaml);
            yamlBox.setManaged(yaml);
        };
        typeMode.setOnAction(e -> syncInputMode.run());
        yamlMode.setOnAction(e -> syncInputMode.run());
        syncInputMode.run();

        // --- output ---
        TextArea output = new TextArea();
        output.setEditable(false);
        output.getStyleClass().add("yaml-area");
        output.setPrefRowCount(10);
        output.setPromptText("The SealedSecret manifest appears here after you Seal.");
        VBox.setVgrow(output, Priority.ALWAYS);
        Button copyBtn = new Button("⧉ Copy");
        Button saveBtn = new Button("Save .yaml…");
        Button applyBtn = new Button("Apply to cluster…");
        applyBtn.getStyleClass().add("accent-button");
        // The output actions do nothing until there's a result.
        copyBtn.disableProperty().bind(output.textProperty().isEmpty());
        saveBtn.disableProperty().bind(output.textProperty().isEmpty());
        applyBtn.disableProperty().bind(output.textProperty().isEmpty());
        HBox outputBtns = new HBox(8, copyBtn, saveBtn, applyBtn);
        Label outputLabel = new Label("SealedSecret manifest");
        VBox outputSection = new VBox(8, outputLabel, output, outputBtns);

        copyBtn.setOnAction(e -> {
            ClipboardContent cc = new ClipboardContent();
            cc.putString(output.getText());
            Clipboard.getSystemClipboard().setContent(cc);
            status("SealedSecret YAML copied to clipboard.");
        });
        saveBtn.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.setTitle("Save SealedSecret");
            String base = nameField.getText().isBlank() ? "sealed-secret" : nameField.getText().trim();
            fc.setInitialFileName(base + ".yaml");
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("YAML", "*.yaml", "*.yml"));
            File f = fc.showSaveDialog(owner);
            if (f != null) {
                try {
                    Files.writeString(f.toPath(), output.getText());
                    status("Saved " + f.getName() + ".");
                } catch (Exception ex) {
                    statusError("Could not save: " + ex.getMessage());
                }
            }
        });
        applyBtn.setOnAction(e -> {
            String ns = nsValue.get();
            if (!confirm("Apply SealedSecret?", "Create SealedSecret \"" + nameField.getText().trim()
                    + "\" in namespace " + ns + "?\n\nThe controller will unseal it into a real Secret.")) {
                return;
            }
            status("Applying SealedSecret…");
            runAsync(() -> service.applyManifests(ctx.name(), ns, output.getText()), summary -> {
                showReport("Apply result", summary);
                status("Apply complete.");
            });
        });

        // --- seal action ---
        // A hidden button holds the seal logic; the pinned dialog button below fires it (and, being a
        // dialog button, must not close the dialog).
        Button sealBtn = new Button();
        Button sealDialogBtn = (Button) dialog.getDialogPane().lookupButton(sealType);
        sealDialogBtn.getStyleClass().add("accent-button");
        sealInlineForm.setOnAction(e -> sealBtn.fire());
        sealInlineYaml.setOnAction(e -> sealBtn.fire());
        sealDialogBtn.addEventFilter(javafx.event.ActionEvent.ACTION, ev -> {
            ev.consume();
            sealBtn.fire();
        });
        sealBtn.setOnAction(e -> {
            String name;
            String ns;
            String type;
            Map<String, byte[]> data = new LinkedHashMap<>();
            if (yamlMode.isSelected()) {
                // Parse a pasted Secret manifest; it carries name/namespace/type/values.
                SecretContent parsed;
                try {
                    parsed = service.parseSecretYaml(yamlArea.getText());
                } catch (Exception ex) {
                    statusError(ex.getMessage());
                    return;
                }
                name = parsed.name() == null ? "" : parsed.name().trim();
                ns = (parsed.namespace() != null && !parsed.namespace().isBlank())
                        ? parsed.namespace().trim() : nsValue.get();
                type = (parsed.type() != null && !parsed.type().isBlank()) ? parsed.type() : "Opaque";
                if (parsed.data() != null) {
                    data.putAll(parsed.data());
                }
                if (ns.isBlank()) {
                    statusError("The pasted Secret has no namespace — add metadata.namespace.");
                    return;
                }
            } else {
                name = nameField.getText() == null ? "" : nameField.getText().trim();
                ns = nsValue.get();
                type = typeBox.getValue() == null ? "Opaque" : typeBox.getValue().trim();
                for (Map.Entry<String, String> en : parseBulkEntries(valuesArea.getText()).entrySet()) {
                    data.put(en.getKey(), en.getValue().getBytes(StandardCharsets.UTF_8));
                }
                for (Map.Entry<String, byte[]> en : attachments.entrySet()) {
                    data.put(en.getKey(), en.getValue()); // an attachment overrides a typed key of the same name
                }
                if (ns.isBlank()) {
                    statusError("Enter a namespace.");
                    return;
                }
            }
            if (name.isBlank()) {
                statusError("Enter a secret name.");
                return;
            }
            if (data.isEmpty()) {
                statusError("Add at least one value (or paste a Secret with data).");
                return;
            }
            // Resolve the public key from the active source.
            try {
                if (pasteRadio.isSelected()) {
                    pubKey[0] = SealedSecrets.publicKeyFromPem(pemArea.getText());
                } else if (pubKey[0] == null) {
                    certStatus.setText("✗ No controller certificate yet — open Advanced to set the "
                            + "controller Service name/namespace and Re-fetch, or switch to Paste / load PEM.");
                    certStatus.setStyle("-fx-text-fill: #b91c1c;");
                    advanced.setExpanded(true);
                    statusError("No controller certificate — see the dialog.");
                    return;
                }
            } catch (Exception ex) {
                certStatus.setText("✗ Certificate problem: " + ex.getMessage());
                certStatus.setStyle("-fx-text-fill: #b91c1c;");
                statusError("Certificate problem: " + ex.getMessage());
                return;
            }
            try {
                String yaml = SealedSecrets.buildYaml(pubKey[0], ns, name, scopeBox.getValue(),
                        type, data, null, null);
                output.setText(yaml);
                status("Sealed " + data.size() + " value(s). Review, then copy, save or apply.");
            } catch (Exception ex) {
                statusError("Sealing failed: " + ex.getMessage());
            }
        });

        // Re-sealing an existing Secret: fill in its name, type and current values. Simple one-line text
        // values go into the box as key=value; binary or multi-line values become file attachments.
        if (prefill != null) {
            // Re-sealing an existing Secret pre-fills the form, so switch to it.
            typeMode.setSelected(true);
            syncInputMode.run();
            dialog.setTitle("Seal \"" + prefill.name() + "\"");
            nameField.setText(prefill.name());
            if (prefill.type() != null && !prefill.type().isBlank()) {
                typeBox.setValue(prefill.type());
            }
            if (prefill.data() != null) {
                StringBuilder lines = new StringBuilder();
                for (Map.Entry<String, byte[]> en : prefill.data().entrySet()) {
                    byte[] b = en.getValue();
                    String asText = looksTextual(b) ? new String(b, StandardCharsets.UTF_8) : null;
                    if (asText != null && !asText.contains("\n")) {
                        lines.append(en.getKey()).append('=').append(asText).append('\n');
                    } else {
                        attachments.put(en.getKey(), b); // multi-line text or binary → attachment
                    }
                }
                valuesArea.setText(lines.toString());
                renderAttach[0].run();
            }
        }

        // Config (cert status + Advanced) sits up top; below it a draggable vertical split puts the input
        // (paste/form) over the result. The split fills the dialog and grows with it (incl. maximized).
        VBox topConfig = new VBox(14, intro, modeRow, certStatus, advanced);
        VBox inputStack = new VBox(14, formBox, yamlBox);
        VBox.setVgrow(formBox, Priority.ALWAYS);
        VBox.setVgrow(yamlBox, Priority.ALWAYS);
        VBox inputPane = new VBox(10, inputStack);
        VBox.setVgrow(inputStack, Priority.ALWAYS);
        inputPane.setMinHeight(0);
        outputSection.setMinHeight(0);
        SplitPane ioSplit = new SplitPane(inputPane, outputSection);
        ioSplit.setOrientation(Orientation.VERTICAL);
        ioSplit.setDividerPositions(0.6);
        VBox content = new VBox(14, topConfig, ioSplit);
        VBox.setVgrow(ioSplit, Priority.ALWAYS);
        content.setMinHeight(0);
        // Fit the visible screen (minus title bar / button bar / taskbar) so nothing is clipped by default.
        double maxH = javafx.stage.Screen.getPrimary().getVisualBounds().getHeight() - 190;
        content.setPrefSize(680, Math.max(380, Math.min(640, maxH)));
        content.setPadding(new Insets(10));
        dialog.getDialogPane().setContent(content);

        // Auto-fetch the controller certificate as the dialog opens, and focus the active input.
        doFetch.run();
        Platform.runLater(() -> (yamlMode.isSelected() ? yamlArea : nameField).requestFocus());
        dialog.showAndWait();
    }

    /** One editable entry row in the New Secret dialog (typed value, or an attached file's bytes). */
    private static final class SecretRow {
        final TextField key = new TextField();
        final javafx.scene.control.PasswordField masked = new javafx.scene.control.PasswordField();
        final TextField plain = new TextField();
        byte[] file; // non-null => attached file, value fields unused

        String text() {
            return plain.getText() == null ? "" : plain.getText();
        }
    }

    /** Create a plain Secret from a form: name, namespace, type, key/value rows, file attachments. */
    private void openNewSecretDialog() {
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null) {
            status("Select a context first.");
            return;
        }
        javafx.stage.Window owner = getScene() != null ? getScene().getWindow() : null;
        String inferredNs = allNsMode.get() ? "" : scopeNamespace();

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("New Secret");
        dialog.setResizable(true);
        if (owner != null) {
            dialog.initOwner(owner);
        }
        ButtonType createType = new ButtonType("Create Secret", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(createType, ButtonType.CANCEL);

        // --- header ---
        Label title = new Label("Create a Secret");
        title.setStyle("-fx-font-size: 18px; -fx-font-weight: bold;");
        Label subtitle = new Label("in cluster " + ctx.name() + " — values are stored Base64-encoded by Kubernetes.");
        subtitle.getStyleClass().add("muted");
        subtitle.setWrapText(true);
        VBox header = new VBox(2, title, subtitle);

        // --- details grid ---
        TextField nameField = new TextField();
        nameField.setPromptText("e.g. db-credentials");
        nameField.setMaxWidth(Double.MAX_VALUE);

        ComboBox<String> nsBox = new ComboBox<>();
        nsBox.setEditable(true);
        nsBox.setPromptText("namespace");
        nsBox.setMaxWidth(Double.MAX_VALUE);
        for (String n : namespaceBox.getItems()) {
            if (n != null && !n.isBlank() && !ALL_NAMESPACES.equals(n)) {
                nsBox.getItems().add(n);
            }
        }
        if (!inferredNs.isBlank()) {
            if (!nsBox.getItems().contains(inferredNs)) {
                nsBox.getItems().add(0, inferredNs);
            }
            nsBox.setValue(inferredNs);
        }
        Supplier<String> nsValue = () -> {
            String v = nsBox.getEditor().getText();
            if (v == null || v.isBlank()) {
                v = nsBox.getValue();
            }
            return v == null ? "" : v.trim();
        };

        ComboBox<String> typeBox = new ComboBox<>(FXCollections.observableArrayList(
                "Opaque", "kubernetes.io/tls", "kubernetes.io/dockerconfigjson",
                "kubernetes.io/basic-auth", "kubernetes.io/ssh-auth"));
        typeBox.setEditable(true);
        typeBox.setValue("Opaque");
        typeBox.setMaxWidth(Double.MAX_VALUE);

        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        javafx.scene.layout.ColumnConstraints c0 = new javafx.scene.layout.ColumnConstraints();
        c0.setMinWidth(90);
        javafx.scene.layout.ColumnConstraints c1 = new javafx.scene.layout.ColumnConstraints();
        c1.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(c0, c1);
        grid.addRow(0, new Label("Name"), nameField);
        grid.addRow(1, new Label("Namespace"), nsBox);
        grid.addRow(2, new Label("Type"), typeBox);

        // --- entries (key / value rows) ---
        List<SecretRow> rows = new ArrayList<>();
        VBox rowsBox = new VBox(6);
        CheckBox showValues = new CheckBox("Show values");
        Label statusLine = new Label();
        statusLine.setWrapText(true);
        statusLine.setMinHeight(Region.USE_PREF_SIZE);
        Runnable[] revalidate = new Runnable[1];
        Runnable[] addRow = new Runnable[1];

        Runnable render = () -> {
            rowsBox.getChildren().clear();
            for (SecretRow r : rows) {
                r.key.setPromptText("key");
                r.key.setPrefColumnCount(14);
                r.masked.setPromptText("value");
                r.plain.setPromptText("value");
                HBox.setHgrow(r.masked, Priority.ALWAYS);
                HBox.setHgrow(r.plain, Priority.ALWAYS);
                r.masked.visibleProperty().bind(showValues.selectedProperty().not());
                r.masked.managedProperty().bind(r.masked.visibleProperty());
                r.plain.visibleProperty().bind(showValues.selectedProperty());
                r.plain.managedProperty().bind(r.plain.visibleProperty());
                Button rm = new Button("✕");
                rm.getStyleClass().add("icon-button");
                rm.setTooltip(new Tooltip("Remove this entry"));
                rm.setOnAction(e -> {
                    rows.remove(r);
                    if (rows.isEmpty()) {
                        addRow[0].run();
                    }
                    revalidate[0].run();
                });
                HBox line;
                if (r.file != null) {
                    Label f = new Label("📄 file · " + r.file.length + " bytes");
                    f.getStyleClass().add("muted");
                    HBox.setHgrow(f, Priority.ALWAYS);
                    f.setMaxWidth(Double.MAX_VALUE);
                    line = new HBox(8, r.key, f, rm);
                } else {
                    line = new HBox(8, r.key, r.masked, r.plain, rm);
                }
                line.setAlignment(Pos.CENTER_LEFT);
                rowsBox.getChildren().add(line);
            }
        };
        addRow[0] = () -> {
            SecretRow r = new SecretRow();
            // The two value fields stay in sync so toggling "Show values" keeps what was typed.
            r.masked.textProperty().bindBidirectional(r.plain.textProperty());
            r.key.textProperty().addListener((o, a, b) -> revalidate[0].run());
            r.plain.textProperty().addListener((o, a, b) -> revalidate[0].run());
            // Enter in the value field adds another entry.
            r.plain.setOnAction(e -> {
                if (rows.get(rows.size() - 1) == r) {
                    addRow[0].run();
                }
            });
            r.masked.setOnAction(r.plain.getOnAction());
            rows.add(r);
            render.run();
            Platform.runLater(r.key::requestFocus);
        };

        Button addBtn = new Button("＋ Add entry");
        addBtn.setOnAction(e -> addRow[0].run());

        Button attachBtn = new Button("📎 Attach file…");
        attachBtn.setTooltip(new Tooltip("For binary or multi-line values — a .p12, a .json, a certificate"));
        attachBtn.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.setTitle("Attach a file as a key");
            File f = fc.showOpenDialog(dialog.getDialogPane().getScene().getWindow());
            if (f == null) {
                return;
            }
            try {
                SecretRow r = new SecretRow();
                r.file = Files.readAllBytes(f.toPath());
                r.key.setText(f.getName());
                r.key.textProperty().addListener((o, a, b) -> revalidate[0].run());
                // Drop a trailing empty typed row so attachments don't leave blank lines behind.
                if (rows.size() == 1 && rows.get(0).file == null && rows.get(0).key.getText().isBlank()
                        && rows.get(0).text().isEmpty()) {
                    rows.clear();
                }
                rows.add(r);
                render.run();
                revalidate[0].run();
            } catch (Exception ex) {
                statusLine.setText("Could not read file: " + ex.getMessage());
                statusLine.setStyle("-fx-text-fill: #b91c1c;");
            }
        });

        Button pasteBtn = new Button("📋 Paste .env…");
        pasteBtn.setTooltip(new Tooltip("Paste several key=value lines at once"));
        pasteBtn.setOnAction(e -> {
            TextArea area = new TextArea();
            area.setPromptText("username=admin\npassword=s3cr3t\napi-key: abc123");
            area.getStyleClass().add("yaml-area");
            area.setPrefRowCount(10);
            area.setPrefColumnCount(48);
            Dialog<ButtonType> pd = new Dialog<>();
            pd.setTitle("Paste entries");
            pd.initOwner(dialog.getDialogPane().getScene().getWindow());
            pd.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
            Label l = new Label("One entry per line — key=value or key: value. Lines starting with # are ignored.");
            l.getStyleClass().add("muted");
            VBox pv = new VBox(8, l, area);
            pv.setPadding(new Insets(8));
            pd.getDialogPane().setContent(pv);
            if (pd.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
                return;
            }
            if (rows.size() == 1 && rows.get(0).file == null && rows.get(0).key.getText().isBlank()
                    && rows.get(0).text().isEmpty()) {
                rows.clear();
            }
            for (Map.Entry<String, String> en : parseBulkEntries(area.getText()).entrySet()) {
                SecretRow r = new SecretRow();
                r.masked.textProperty().bindBidirectional(r.plain.textProperty());
                r.key.setText(en.getKey());
                r.plain.setText(en.getValue());
                r.key.textProperty().addListener((o, a, b) -> revalidate[0].run());
                r.plain.textProperty().addListener((o, a, b) -> revalidate[0].run());
                rows.add(r);
            }
            if (rows.isEmpty()) {
                addRow[0].run();
            } else {
                render.run();
            }
            revalidate[0].run();
        });

        Label entriesLabel = new Label("Entries");
        entriesLabel.setStyle("-fx-font-weight: bold;");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox entriesHead = new HBox(8, entriesLabel, sp, showValues);
        entriesHead.setAlignment(Pos.CENTER_LEFT);
        ScrollPane rowsScroll = new ScrollPane(rowsBox);
        rowsScroll.setFitToWidth(true);
        rowsScroll.setPrefViewportHeight(190);
        rowsScroll.setMinHeight(120);
        VBox.setVgrow(rowsScroll, Priority.ALWAYS);
        HBox actions = new HBox(8, addBtn, attachBtn, pasteBtn);

        VBox entriesSection = new VBox(8, entriesHead, rowsScroll, actions);
        entriesSection.getStyleClass().add("form-section");
        VBox.setVgrow(entriesSection, Priority.ALWAYS);

        VBox content = new VBox(16, header, grid, entriesSection, statusLine);
        content.setPadding(new Insets(14));
        content.setPrefSize(680, 560);
        dialog.getDialogPane().setContent(content);

        // --- live validation: Create stays disabled until the form is valid; the reason shows inline ---
        Button createBtn = (Button) dialog.getDialogPane().lookupButton(createType);
        createBtn.getStyleClass().add("accent-button");
        Supplier<String> problem = () -> {
            String name = nameField.getText() == null ? "" : nameField.getText().trim();
            String ns = nsValue.get();
            String type = typeBox.getEditor().getText() == null ? "" : typeBox.getEditor().getText().trim();
            if (name.isEmpty()) {
                return "Enter a secret name.";
            }
            if (!name.matches("[a-z0-9]([-a-z0-9.]*[a-z0-9])?")) {
                return "Name must be lowercase letters, digits, '-' or '.', starting and ending alphanumeric.";
            }
            if (ns.isEmpty()) {
                return "Choose or type a namespace.";
            }
            if (!ns.matches("[a-z0-9]([-a-z0-9]*[a-z0-9])?")) {
                return "Invalid namespace name.";
            }
            if (!type.isEmpty() && !type.matches("[A-Za-z0-9./_-]+")) {
                return "Invalid secret type.";
            }
            int count = 0;
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (SecretRow r : rows) {
                String k = r.key.getText() == null ? "" : r.key.getText().trim();
                boolean hasVal = r.file != null || !r.text().isEmpty();
                if (k.isEmpty() && !hasVal) {
                    continue; // untouched blank row
                }
                if (k.isEmpty()) {
                    return "An entry has a value but no key.";
                }
                if (!k.matches("[-._a-zA-Z0-9]+")) {
                    return "Invalid key \"" + k + "\" — use letters, digits, '-', '_' and '.'.";
                }
                if (!seen.add(k)) {
                    return "Duplicate key \"" + k + "\".";
                }
                count++;
            }
            return count == 0 ? "Add at least one key and value." : null;
        };
        revalidate[0] = () -> {
            String p = problem.get();
            createBtn.setDisable(p != null);
            statusLine.setText(p == null ? "" : p);
            statusLine.setStyle("-fx-text-fill: #6b7280;");
        };
        nameField.textProperty().addListener((o, a, b) -> revalidate[0].run());
        nsBox.getEditor().textProperty().addListener((o, a, b) -> revalidate[0].run());
        nsBox.valueProperty().addListener((o, a, b) -> revalidate[0].run());
        typeBox.getEditor().textProperty().addListener((o, a, b) -> revalidate[0].run());

        addRow[0].run();
        revalidate[0].run();
        // Don't nag about the empty form before the user has typed anything.
        statusLine.setText("");

        createBtn.addEventFilter(javafx.event.ActionEvent.ACTION, ev -> {
            String name = nameField.getText().trim();
            String ns = nsValue.get();
            String type = typeBox.getEditor().getText() == null || typeBox.getEditor().getText().isBlank()
                    ? "Opaque" : typeBox.getEditor().getText().trim();
            Map<String, byte[]> data = new LinkedHashMap<>();
            for (SecretRow r : rows) {
                String k = r.key.getText().trim();
                if (k.isEmpty()) {
                    continue;
                }
                data.put(k, r.file != null ? r.file : r.text().getBytes(StandardCharsets.UTF_8));
            }
            // Everything is emitted as Base64 under `data`, so any characters are safe in the YAML.
            StringBuilder yaml = new StringBuilder("apiVersion: v1\nkind: Secret\nmetadata:\n  name: ")
                    .append(name).append("\n  namespace: ").append(ns)
                    .append("\ntype: ").append(type).append("\ndata:\n");
            for (Map.Entry<String, byte[]> en : data.entrySet()) {
                yaml.append("  ").append(en.getKey()).append(": ")
                        .append(Base64.getEncoder().encodeToString(en.getValue())).append('\n');
            }
            status("Creating Secret " + name + "…");
            runAsync(() -> service.applyManifests(ctx.name(), ns, yaml.toString()), summary -> {
                status("Secret " + name + " applied in " + ns + ".");
                afterMutation();
            });
        });

        Platform.runLater(nameField::requestFocus);
        dialog.showAndWait();
    }

    /** Show a multi-line, read-only report (e.g. the result of applying manifests). */
    private void showReport(String header, String text) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("KubeDesk");
        alert.setHeaderText(header);
        if (getScene() != null) {
            alert.initOwner(getScene().getWindow());
        }
        TextArea area = new TextArea(text);
        area.setEditable(false);
        area.setWrapText(true);
        area.setPrefSize(540, 280);
        alert.getDialogPane().setContent(area);
        alert.showAndWait();
    }

    // --- port forwarding --------------------------------------------------------------------

    private void openPortForwardDialog(ResourceRef ref) {
        ContextInfo ctx = contextBox.getValue();
        if (ref == null || ctx == null) {
            return;
        }
        String ns = ref.namespace();
        String pod = ref.name();
        status("Reading ports for " + pod + "…");
        runAsync(() -> service.listPodPorts(ref.context(), ns, pod),
                ports -> showForwardConfig(ctx, ns, pod, ports));
    }

    private void showForwardConfig(ContextInfo ctx, String ns, String pod, List<Integer> ports) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Port forward");
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        ButtonType startType = new ButtonType("Start", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(startType, ButtonType.CANCEL);

        ComboBox<String> remoteBox = new ComboBox<>();
        remoteBox.setEditable(true);
        remoteBox.setPromptText("pod port");
        for (Integer p : ports) {
            remoteBox.getItems().add(String.valueOf(p));
        }
        TextField localField = new TextField();
        localField.setPromptText("local port");
        if (!ports.isEmpty()) {
            remoteBox.setValue(String.valueOf(ports.get(0)));
            localField.setText(String.valueOf(ports.get(0)));
        }

        Label hint = new Label(ports.isEmpty()
                ? "This pod declares no container ports — type the port you want to reach."
                : "Pick or type the pod port, and the local port to bind.");
        hint.getStyleClass().add("muted");

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(6, 4, 4, 4));
        grid.add(new Label("Pod:"), 0, 0);
        grid.add(new Label(ns + "/" + pod), 1, 0);
        grid.add(new Label("Pod port:"), 0, 1);
        grid.add(remoteBox, 1, 1);
        grid.add(new Label("Local port:"), 0, 2);
        grid.add(localField, 1, 2);
        dialog.getDialogPane().setContent(new VBox(8, grid, hint));

        Optional<ButtonType> res = dialog.showAndWait();
        if (res.isEmpty() || res.get() != startType) {
            return;
        }
        Integer remote = parsePort(remoteBox.getValue());
        if (remote == null) {
            status("Port-forward cancelled — invalid pod port.");
            return;
        }
        int local = 0;
        if (!localField.getText().isBlank()) {
            Integer lp = parsePort(localField.getText());
            if (lp == null) {
                status("Port-forward cancelled — invalid local port.");
                return;
            }
            local = lp;
        }
        startForward(ctx, ns, pod, remote, local);
    }

    private Integer parsePort(String s) {
        if (s == null) {
            return null;
        }
        try {
            int p = Integer.parseInt(s.trim());
            return (p > 0 && p <= 65535) ? p : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void startForward(ContextInfo ctx, String ns, String pod, int remote, int local) {
        status("Starting port-forward " + pod + " :" + remote + " …");
        runAsync(() -> service.startPortForward(ctx.name(), ns, pod, remote, local), pf -> {
            portForwards.add(pf);
            updatePfButton();
            persistPortForwards();
            showReport("Port-forward started",
                    "Forwarding " + ns + "/" + pod + " :" + pf.remotePort()
                            + "  →  localhost:" + pf.localPort()
                            + "\n\nManage active forwards from the “Port-forwards” button "
                            + "in the toolbar.");
        });
    }

    private void updatePfButton() {
        int n = portForwards.size();
        pfButton.setText("Port-forwards (" + n + ")");
        pfButton.setVisible(n > 0);
        pfButton.setManaged(n > 0);
    }

    private void openForwardsManager() {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Active port-forwards");
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        VBox list = new VBox(8);
        list.setPadding(new Insets(6));
        list.setMinWidth(480);
        rebuildForwardsList(list);
        dialog.getDialogPane().setContent(list);
        dialog.showAndWait();
    }

    private void rebuildForwardsList(VBox list) {
        list.getChildren().clear();
        if (portForwards.isEmpty()) {
            list.getChildren().add(new Label("No active port-forwards."));
            return;
        }
        for (PortForward pf : new ArrayList<>(portForwards)) {
            Circle dot = new Circle(5);
            dot.setStyle("-fx-fill: " + (pf.isAlive() ? "#16a34a" : "#dc2626") + ";");

            String address = pf.namespace() + "/" + pf.pod() + "  :" + pf.remotePort()
                    + "  →  localhost:" + pf.localPort();
            Label label = new Label(address);
            label.setTooltip(new Tooltip(address));
            // The long address is the flexible part — let it ellipsize, not the buttons.
            label.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(label, Priority.ALWAYS);

            Button copy = new Button("Copy");
            copy.setTooltip(new Tooltip("Copy localhost:" + pf.localPort() + " to the clipboard"));
            copy.setOnAction(e -> copyToClipboard("localhost:" + pf.localPort()));

            Button open = new Button("Open");
            open.setTooltip(new Tooltip("Open http://localhost:" + pf.localPort() + " in your browser"));
            open.setOnAction(e -> openInBrowser("http://localhost:" + pf.localPort()));

            Button stop = new Button("Stop");
            stop.setTooltip(new Tooltip("Stop this port-forward"));
            stop.setOnAction(e -> {
                closeForward(pf);
                rebuildForwardsList(list);
            });

            // Keep buttons at their natural size so their labels never collapse to "…".
            for (Button b : new Button[]{copy, open, stop}) {
                b.setMinWidth(Region.USE_PREF_SIZE);
            }

            HBox rowBox = new HBox(8, dot, label, copy, open, stop);
            rowBox.setAlignment(Pos.CENTER_LEFT);
            list.getChildren().add(rowBox);
        }
    }

    private void closeForward(PortForward pf) {
        try {
            pf.close();
        } catch (Exception ignore) {
            // best-effort
        }
        portForwards.remove(pf);
        updatePfButton();
        persistPortForwards();
    }

    private void openInBrowser(String url) {
        try {
            if (Desktop.isDesktopSupported()
                    && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(url));
            } else {
                status("Can't open a browser here. URL: " + url);
            }
        } catch (Exception e) {
            status("Could not open browser: " + e.getMessage());
        }
    }

    /** Confirm dialog returning true if the user accepted. */
    private boolean confirm(String header, String body) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, body, ButtonType.CANCEL, ButtonType.OK);
        alert.setTitle("KubeDesk");
        alert.setHeaderText(header);
        if (getScene() != null) {
            alert.initOwner(getScene().getWindow());
        }
        return alert.showAndWait().filter(b -> b == ButtonType.OK).isPresent();
    }

    private void copyYaml(ResourceRef ref) {
        if (ref == null) {
            return;
        }
        String name = ref.name();
        status("Copying YAML for " + name + "…");
        runAsync(() -> service.describeYaml(ref.context(), ref.namespace(), ref.kind(), name),
                yaml -> {
                    copyToClipboard(yaml);
                    status("Copied YAML for " + name + " to clipboard.");
                });
    }

    private void copyToClipboard(String text) {
        if (text == null) {
            return;
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    /** A selectable, read-only field that looks like a value label but can be copied. */
    private TextField copyableValue(String text) {
        TextField f = new TextField(text == null ? "" : text);
        f.setEditable(false);
        f.setFocusTraversable(false);
        f.getStyleClass().addAll("kv-value", "flat-field");
        f.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(f, Priority.ALWAYS);
        return f;
    }

    /** ConfigMaps and Secrets don't emit events, so the Events action is noise for them. */
    private boolean kindHasEvents(ResourceKind kind) {
        return kind != ResourceKind.CONFIGMAPS && kind != ResourceKind.SECRETS;
    }

    /** The resource name is always column 0 of our table data. */
    private String resourceName(List<String> row) {
        return row != null && !row.isEmpty() ? row.get(0) : "";
    }

    /** The value in {@code row} under the column with this header (by the live table's column order), or "". */
    private String cellValue(List<String> row, String columnName) {
        if (row == null) {
            return "";
        }
        var cols = table.getColumns();
        for (int i = 0; i < cols.size(); i++) {
            if (columnName.equalsIgnoreCase(cols.get(i).getText()) && i < row.size()) {
                return row.get(i);
            }
        }
        return "";
    }

    /** In all-namespaces mode the leading column is Namespace and Name is second. */
    private String nameOfRow(List<String> row) {
        if (allNsMode.get()) {
            return row != null && row.size() > 1 ? row.get(1) : "";
        }
        return resourceName(row);
    }

    /** The namespace a row belongs to: its Namespace column in all-namespaces mode, else the box. */
    private String namespaceOfRow(List<String> row) {
        if (allNsMode.get()) {
            return row != null && !row.isEmpty() ? row.get(0) : scopeNamespace();
        }
        return scopeNamespace();
    }

    private String safeNamespace() {
        String ns = namespaceBox.getValue();
        return ns == null ? "" : ns;
    }

    /**
     * The identity of the resource a table row shows. The one place that knows how rows are laid out
     * (Namespace column prepended in All / multi-namespace mode), so actions never guess the namespace.
     */
    private ResourceRef refOf(List<String> row) {
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null || row == null) {
            return null;
        }
        String name = nameOfRow(row);
        if (name == null || name.isEmpty()) {
            return null;
        }
        String ns = currentKind.namespaced() ? namespaceOfRow(row) : "";
        return new ResourceRef(ctx.name(), ns, currentKind, name);
    }

    /** A ref for something named by the single-namespace views (topology, navigation, MCP follow). */
    private ResourceRef refInScope(ResourceKind kind, String name) {
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null || name == null || name.isEmpty()) {
            return null;
        }
        return new ResourceRef(ctx.name(), kind.namespaced() ? scopeNamespace() : "", kind, name);
    }

    /** The namespace of the resource open in the details pane (captured when it was opened). */
    private String detailNs() {
        return detailRef != null ? detailRef.namespace() : scopeNamespace();
    }

    // --- data loading -----------------------------------------------------------------------

    private void onContextChosen() {
        ContextInfo c = contextBox.getValue();
        if (c != null) {
            loadNamespaces(c);
        }
    }

    private void loadContexts() {
        status("Reading kube.conf…");
        runAsync(service::listContexts, contexts -> {
            // Prefer the last-used context, else the kube.conf's current-context.
            ContextInfo preferred = null;
            if (settings.lastContext != null) {
                preferred = contexts.stream().filter(c -> c.name().equals(settings.lastContext))
                        .findFirst().orElse(null);
            }
            if (preferred == null) {
                preferred = contexts.stream().filter(ContextInfo::current).findFirst()
                        .orElse(contexts.isEmpty() ? null : contexts.get(0));
            }
            final ContextInfo current = preferred;
            // Set the value with the handler detached so we drive the load exactly once below.
            contextBox.setOnAction(null);
            contextBox.setItems(FXCollections.observableArrayList(contexts));
            contextBox.setValue(current);
            contextBox.setOnAction(e -> onContextChosen());
            refreshClusterRail();
            if (current != null) {
                loadNamespaces(current);
            } else {
                status("No contexts found in kube.conf.");
            }
            restoreForwardsOnce();
        });
    }

    private void loadNamespaces(ContextInfo context) {
        status("Loading namespaces for " + context.name() + "…");
        runAsync(() -> service.listNamespaces(context.name()), namespaces -> {
            String chosen;
            String remembered = settings.namespaceByContext.get(context.name());
            if (remembered != null && !remembered.isBlank()
                    && (namespaces.isEmpty() || namespaces.contains(remembered))) {
                chosen = remembered;
            } else if (context.name().equals(settings.lastContext) && settings.lastNamespace != null
                    && (namespaces.isEmpty() || namespaces.contains(settings.lastNamespace))) {
                chosen = settings.lastNamespace;
            } else if (namespaces.contains(context.namespace())) {
                chosen = context.namespace();
            } else if (namespaces.isEmpty()) {
                // Couldn't enumerate namespaces (e.g. a namespace-scoped token). Trust the namespace
                // from the kubeconfig context so resources still load; the box is editable if you
                // need a different one.
                chosen = context.namespace();
                status("Couldn't list namespaces (token may be namespace-scoped) — using \"" + chosen
                        + "\" from your kube.conf. You can type another namespace in the box.");
            } else if (namespaces.contains("default")) {
                chosen = "default";
            } else {
                chosen = namespaces.get(0);
            }
            // Populate with the handler detached, then trigger a single reload + watch. Offer the
            // "All namespaces" sentinel (first) only when there's more than one namespace to search.
            namespaceBox.setOnAction(null);
            List<String> items = new ArrayList<>();
            if (namespaces.size() > 1) {
                items.add(ALL_NAMESPACES);
            }
            items.addAll(namespaces);
            namespaceBox.setItems(FXCollections.observableArrayList(items));
            namespaceBox.setValue(chosen);
            namespaceBox.setOnAction(e -> onSelectionChanged());
            onSelectionChanged();
        });
    }

    /**
     * The namespace that scopes list loading and create/apply flows: the box value, or the kubeconfig
     * context's namespace when the box is blank or shows a combined (All / multi) selection. Actions on an
     * existing resource must NOT use this — they take the row's {@link ResourceRef} instead.
     */
    private String scopeNamespace() {
        String ns = namespaceBox.getValue();
        if (ns != null && !ns.isBlank() && !ALL_NAMESPACES.equals(ns) && nsSubset == null) {
            return ns;
        }
        ContextInfo ctx = contextBox.getValue();
        return ctx != null ? ctx.namespace() : null;
    }

    private void refreshContent() {
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null) {
            return;
        }
        if (allNsMode.get() && currentKind.namespaced()) {
            loadAcrossNamespaces(ctx);
            return;
        }
        String ns = scopeNamespace();
        if (currentKind.namespaced() && (ns == null || ns.isBlank())) {
            status("Type your namespace in the Namespace box to load "
                    + currentKind.label().toLowerCase() + ".");
            return;
        }
        status("Loading " + currentKind.label() + "…");
        runAsync(() -> service.listResource(ctx.name(), ns, currentKind), data -> {
            currentData = data;
            renderTable(data);
            applyFilter();
            status(data.rows().size() + " " + currentKind.label().toLowerCase() + " loaded.");
            applyPendingSelection();
        });

        if (currentKind == ResourceKind.PODS) {
            runAsync(() -> service.podHealth(ctx.name(), ns), this::renderHealthRing);
        } else {
            healthRing.getChildren().clear();
        }
    }

    /** The namespaces to search in "All namespaces" mode: everything in the dropdown but the sentinel. */
    private List<String> listedNamespaces() {
        if (nsSubset != null) {
            return new ArrayList<>(nsSubset);
        }
        List<String> out = new ArrayList<>();
        for (String s : namespaceBox.getItems()) {
            if (!ALL_NAMESPACES.equals(s) && s != null && !s.isBlank()) {
                out.add(s);
            }
        }
        return out;
    }

    private static String subsetLabel(List<String> nss) {
        return "▣ " + nss.size() + " namespaces";
    }

    /** Dialog to tick several namespaces; 1 = plain selection, 2+ = combined read-only view. */
    private void pickNamespaces() {
        List<String> all = new ArrayList<>();
        for (String s : namespaceBox.getItems()) {
            if (!ALL_NAMESPACES.equals(s) && s != null && !s.isBlank()) {
                all.add(s);
            }
        }
        if (all.size() < 2) {
            status("Only one namespace is available.");
            return;
        }
        java.util.Set<String> picked = new java.util.LinkedHashSet<>();
        if (nsSubset != null) {
            picked.addAll(nsSubset);
        } else if (namespaceBox.getValue() != null && all.contains(namespaceBox.getValue())) {
            picked.add(namespaceBox.getValue());
        }

        TextField filter = new TextField();
        filter.setPromptText("Filter…");
        javafx.collections.transformation.FilteredList<String> shown =
                new javafx.collections.transformation.FilteredList<>(FXCollections.observableArrayList(all));
        filter.textProperty().addListener((o, a, b) -> {
            String q = b == null ? "" : b.toLowerCase();
            shown.setPredicate(s -> q.isEmpty() || s.toLowerCase().contains(q));
        });
        Label count = new Label();
        Runnable updateCount = () -> count.setText(picked.size() + " of " + all.size() + " selected");
        updateCount.run();
        ListView<String> list = new ListView<>(shown);
        list.setPrefSize(320, 360);
        list.setCellFactory(lv -> new javafx.scene.control.ListCell<>() {
            private final CheckBox cb = new CheckBox();
            {
                cb.setOnAction(e -> {
                    String item = getItem();
                    if (item == null) {
                        return;
                    }
                    if (cb.isSelected()) {
                        picked.add(item);
                    } else {
                        picked.remove(item);
                    }
                    updateCount.run();
                });
            }
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                } else {
                    cb.setText(item);
                    cb.setSelected(picked.contains(item));
                    setGraphic(cb);
                }
            }
        });
        Button selectShown = new Button("Select shown");
        selectShown.setOnAction(e -> {
            picked.addAll(shown);
            list.refresh();
            updateCount.run();
        });
        Button clear = new Button("Clear");
        clear.setOnAction(e -> {
            picked.clear();
            list.refresh();
            updateCount.run();
        });
        HBox tools = new HBox(8, selectShown, clear, count);
        tools.setAlignment(Pos.CENTER_LEFT);

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Select namespaces");
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        VBox box = new VBox(8, filter, list, tools);
        box.setPadding(new Insets(4));
        dialog.getDialogPane().setContent(box);
        if (dialog.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK || picked.isEmpty()) {
            return;
        }
        List<String> chosen = new ArrayList<>();
        for (String s : all) { // keep the cluster's order
            if (picked.contains(s)) {
                chosen.add(s);
            }
        }
        if (chosen.size() == 1) {
            nsSubset = null;
            namespaceBox.setValue(chosen.get(0));
        } else if (chosen.size() == all.size()) {
            nsSubset = null;
            namespaceBox.setValue(ALL_NAMESPACES);
        } else {
            nsSubset = chosen;
            String label = subsetLabel(chosen);
            if (label.equals(namespaceBox.getValue())) {
                onSelectionChanged(); // same label, different members: no value change to fire it
            } else {
                namespaceBox.setValue(label);
            }
        }
    }

    private void loadAcrossNamespaces(ContextInfo ctx) {
        List<String> nss = listedNamespaces();
        if (nss.isEmpty()) {
            status("No namespaces to search.");
            return;
        }
        healthRing.getChildren().clear();
        status("Loading " + currentKind.label() + " across " + nss.size() + " namespaces…");
        ResourceKind kind = currentKind;
        runAsync(() -> service.listResourceAcrossNamespaces(ctx.name(), nss, kind), data -> {
            currentData = data;
            renderTable(data);
            applyFilter();
            status(data.rows().size() + " " + kind.label().toLowerCase() + " across "
                    + nss.size() + " namespaces.  (Right-click a row to act on it in its own namespace.)");
        });
    }

    // --- live updates (watches) -------------------------------------------------------------

    /** Called when the user changes context/namespace/kind: reload data and (re)start the watch. */
    private void onSelectionChanged() {
        // A context/namespace/kind change invalidates any "Show pods" snapshot.
        clearWorkloadFilter();
        ContextInfo c = contextBox.getValue();
        String ns = namespaceBox.getValue();
        if (nsSubset != null && !subsetLabel(nsSubset).equals(ns)) {
            nsSubset = null; // the user picked/typed something else
        }
        boolean sentinel = ALL_NAMESPACES.equals(ns) || nsSubset != null;
        // All-namespaces behavior only applies to namespaced kinds (Nodes etc. ignore it).
        allNsMode.set(sentinel && currentKind.namespaced());
        settings.lastContext = c != null ? c.name() : null;
        // Don't persist the "All namespaces" sentinel as a real namespace.
        if (!sentinel) {
            settings.lastNamespace = ns;
            if (c != null && ns != null && !ns.isBlank()) {
                settings.namespaceByContext.put(c.name(), ns);
            }
        }
        saveSettings();
        refreshPermissions(c, scopeNamespace());
        switch (currentView) {
            case TOPOLOGY -> loadTopology();
            case HEALTH -> loadHealth();
            case EVENTS -> loadEvents();
            case OVERVIEW -> loadOverview();
            case HELM -> loadHelm();
            default -> {
                refreshContent();
                if (paused) {
                    updateLiveUi();
                } else {
                    restartWatch();
                }
            }
        }
    }

    // --- RBAC awareness (proactive) ---------------------------------------------------------

    /** Fetch what the user can do in this namespace (once per context+namespace), then adapt the UI. */
    private void refreshPermissions(ContextInfo ctx, String ns) {
        refreshApiGroups(ctx);
        if (ctx == null || allNsMode.get() || ns == null || ns.isBlank()) {
            currentPermissions = Permissions.unknown(); // show everything (fail open)
            permKey = null;
            updateNavVisibility();
            updateCreateEnabled();
            return;
        }
        String key = ctx.name() + "|" + ns;
        if (key.equals(permKey)) {
            updateNavVisibility();
            return;
        }
        runAsync(() -> service.permissions(ctx.name(), ns), perms -> {
            currentPermissions = perms;
            permKey = key;
            updateNavVisibility();
            updateCreateEnabled();
        });
    }

    /**
     * Probe (once per cluster) which optional API groups — CRD families like Gateway API — the cluster
     * serves, then re-evaluate the sidebar. Until answered, CRD-backed kinds stay hidden.
     */
    private void refreshApiGroups(ContextInfo ctx) {
        if (ctx == null) {
            return;
        }
        for (String group : com.kubedesk.service.crd.CrdModules.groups()) {
            String key = ctx.name() + "|" + group;
            if (apiGroupAvailable.containsKey(key)) {
                continue;
            }
            apiGroupAvailable.put(key, false); // in flight; avoids duplicate probes
            runAsync(() -> service.apiGroupAvailable(ctx.name(), group), yes -> {
                apiGroupAvailable.put(key, yes);
                updateNavVisibility();
            });
        }
    }

    /** False for a CRD-backed kind whose API group the current cluster doesn't serve. */
    private boolean kindAvailable(ResourceKind kind) {
        if (!kind.crdBacked()) {
            return true;
        }
        ContextInfo ctx = contextBox.getValue();
        return ctx != null && Boolean.TRUE.equals(apiGroupAvailable.get(ctx.name() + "|" + kind.apiGroup()));
    }

    /** Hide resource kinds the user can't list; hide a section header when all its kinds are hidden. */
    private void updateNavVisibility() {
        for (var entry : navButtons.entrySet()) {
            ResourceKind kind = entry.getKey();
            ToggleButton btn = entry.getValue();
            boolean visible = kindAvailable(kind)
                    && (!kind.namespaced() // cluster-scoped kinds aren't covered by the namespace review
                    || currentPermissions.can(kind.apiGroup(), kind.resource(), "list"));
            btn.setVisible(visible);
            btn.setManaged(visible);
        }
        for (var entry : sectionLabels.entrySet()) {
            boolean any = navButtons.entrySet().stream()
                    .anyMatch(e -> e.getKey().section().equals(entry.getKey()) && e.getValue().isVisible());
            entry.getValue().setVisible(any);
            entry.getValue().setManaged(any);
        }
    }

    private void updateCreateEnabled() {
        boolean canCreate = false;
        for (ResourceKind k : ResourceKind.values()) {
            if (!k.crdBacked() && currentPermissions.can(k.apiGroup(), k.resource(), "create")) {
                canCreate = true;
                break;
            }
        }
        if (createBtn != null) {
            createBtn.setDisable(!canCreate);
            createBtn.setTooltip(canCreate ? null
                    : new Tooltip("You don't have permission to create resources in this namespace."));
        }
    }

    // --- view switching (resource table / topology / health) --------------------------------

    /** Switch to a resource-kind table view (also used by topology/health node clicks). */
    private void selectKind(ResourceKind kind) {
        // Navigating to a kind clears any "Show pods" filter; showPodsForWorkload() re-sets it
        // immediately after calling this, before the async pod load delivers data to applyFilter().
        clearWorkloadFilter();
        currentKind = kind;
        contentTitle.setText(kind.label());
        ToggleButton btn = navButtons.get(kind);
        if (btn != null) {
            btn.setSelected(true);
        }
        setCenterView(ViewMode.RESOURCE);
        closeDetails();
        onSelectionChanged();
    }

    private void enterTopology() {
        setCenterView(ViewMode.TOPOLOGY);
        topologyToggle.setSelected(true);
        closeDetails();
        stopWatch();
        loadTopology();
    }

    private void enterHealth() {
        setCenterView(ViewMode.HEALTH);
        healthToggle.setSelected(true);
        closeDetails();
        stopWatch();
        loadHealth();
    }

    private void enterOverview() {
        setCenterView(ViewMode.OVERVIEW);
        overviewToggle.setSelected(true);
        closeDetails();
        stopWatch();
        loadOverview();
    }

    private void enterEvents() {
        setCenterView(ViewMode.EVENTS);
        eventsToggle.setSelected(true);
        closeDetails();
        stopWatch();
        loadEvents();
    }

    private void enterHelm() {
        setCenterView(ViewMode.HELM);
        helmToggle.setSelected(true);
        closeDetails();
        stopWatch();
        loadHelm();
    }

    /** Show exactly one of the resource table (+ring), the topology, health, or events view. */
    private void setCenterView(ViewMode mode) {
        currentView = mode;
        boolean res = mode == ViewMode.RESOURCE;
        table.setVisible(res);
        table.setManaged(res);
        if (!res) {
            healthRing.getChildren().clear();
        }
        healthRing.setVisible(res);
        healthRing.setManaged(res);
        topologyView.setVisible(mode == ViewMode.TOPOLOGY);
        topologyView.setManaged(mode == ViewMode.TOPOLOGY);
        healthView.setVisible(mode == ViewMode.HEALTH);
        healthView.setManaged(mode == ViewMode.HEALTH);
        eventsView.setVisible(mode == ViewMode.EVENTS);
        eventsView.setManaged(mode == ViewMode.EVENTS);
        overviewView.setVisible(mode == ViewMode.OVERVIEW);
        overviewView.setManaged(mode == ViewMode.OVERVIEW);
        helmView.setVisible(mode == ViewMode.HELM);
        helmView.setManaged(mode == ViewMode.HELM);
        if (mode != ViewMode.OVERVIEW) {
            stopOverviewMetrics();
        }
        // The Secret tools (Seal…, Base64…, JWT…, Cert…) belong only to the Secrets list view.
        boolean onSecrets = mode == ViewMode.RESOURCE && currentKind == ResourceKind.SECRETS;
        // Seal… (create a new SealedSecret) and Base64 are also useful from the SealedSecrets list.
        boolean onSealed = mode == ViewMode.RESOURCE && currentKind == ResourceKind.SEALEDSECRETS;
        newSecretBtn.setVisible(onSecrets);
        newSecretBtn.setManaged(onSecrets);
        sealSecretBtn.setVisible(onSecrets || onSealed);
        sealSecretBtn.setManaged(onSecrets || onSealed);
        sealCertBtn.setVisible(onSecrets || onSealed);
        sealCertBtn.setManaged(onSecrets || onSealed);
        base64Btn.setVisible(onSecrets || onSealed);
        base64Btn.setManaged(onSecrets || onSealed);
        jwtBtn.setVisible(onSecrets);
        jwtBtn.setManaged(onSecrets);
        certBtn.setVisible(onSecrets);
        certBtn.setManaged(onSecrets);
        // The Schedule explainer belongs only to the CronJobs list view.
        boolean onCronJobs = mode == ViewMode.RESOURCE && currentKind == ResourceKind.CRONJOBS;
        cronBtn.setVisible(onCronJobs);
        cronBtn.setManaged(onCronJobs);
        // Refresh the filter banner for the new view (e.g. hide it on the graph/charts views).
        updateFilterBar();
    }

    private void loadTopology() {
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null) {
            return;
        }
        if (allNsMode.get()) {
            status("Pick a single namespace to view its topology.");
            return;
        }
        String ns = namespaceBox.getValue();
        contentTitle.setText("Topology · " + safeNamespace());
        status("Building topology…");
        topologyView.resetZoom();
        runAsync(() -> service.getTopology(ctx.name(), ns), data -> {
            topologyView.render(data, this::onTopoNodeClick, this::buildTopoNodeMenu);
            status(data.nodes().size() + " nodes · " + data.edges().size() + " links."
                    + "  (Ctrl+scroll to zoom, drag to pan, click a node to open it.)");
        });
    }

    // --- health view ------------------------------------------------------------------------

    private void buildHealthView() {
        Button rescan = new Button("↻ Rescan");
        rescan.getStyleClass().add("accent-button");
        rescan.setOnAction(e -> loadHealth());

        MenuButton healthCleanup = new MenuButton("🧹 Clean up");
        healthCleanup.getItems().setAll(buildCleanupMenuItems());
        healthCleanup.setTooltip(new Tooltip("Delete terminal (evicted/failed/completed) pods"));

        healthSummary.getStyleClass().add("muted");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox controls = new HBox(10, healthSummary, spacer, healthCleanup, rescan);
        controls.setAlignment(Pos.CENTER_LEFT);

        healthTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        healthTable.setFixedCellSize(30); // see note on `table`: stable row height, no content re-measure
        healthTable.setPlaceholder(new Label("No issues found ✓"));
        VBox.setVgrow(healthTable, Priority.ALWAYS);

        TableColumn<HealthFinding, String> sev = new TableColumn<>("Severity");
        sev.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue().severity() == HealthSeverity.CRITICAL ? "Critical" : "Warning"));
        sev.setCellFactory(c -> severityChipCell());
        sev.setPrefWidth(110);
        sev.setMaxWidth(130);

        TableColumn<HealthFinding, String> check = new TableColumn<>("Check");
        check.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().check()));
        check.setPrefWidth(190);
        check.setMaxWidth(240);

        TableColumn<HealthFinding, String> resource = new TableColumn<>("Resource");
        resource.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue().kind().label() + "/" + c.getValue().name()));
        resource.setPrefWidth(260);

        TableColumn<HealthFinding, String> detail = new TableColumn<>("Detail");
        detail.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().detail()));

        healthTable.getColumns().setAll(List.of(sev, check, resource, detail));

        // Double-click → open details; right-click → the shared view/act menu.
        healthTable.setRowFactory(tv -> {
            TableRow<HealthFinding> row = new TableRow<>();
            row.itemProperty().addListener((o, a, b) ->
                    row.setContextMenu(b == null ? null : buildResourceMenu(b.kind(), b.name())));
            row.setOnMouseClicked(ev -> {
                if (ev.getButton() == MouseButton.PRIMARY && ev.getClickCount() == 2 && !row.isEmpty()) {
                    HealthFinding hf = row.getItem();
                    openDetails(hf.kind(), hf.name(), null, kindHasEvents(hf.kind()) ? eventsTab : yamlTab);
                }
            });
            return row;
        });

        healthView.getChildren().setAll(controls, healthTable);
    }

    private TableCell<HealthFinding, String> severityChipCell() {
        return new TableCell<>() {
            @Override
            protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                getStyleClass().removeAll("chip", "chip-bad", "chip-warn");
                if (empty || value == null) {
                    setText(null);
                } else {
                    setText(value);
                    getStyleClass().add("chip");
                    getStyleClass().add("Critical".equals(value) ? "chip-bad" : "chip-warn");
                }
            }
        };
    }

    private void loadHealth() {
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null) {
            return;
        }
        if (allNsMode.get()) {
            status("Pick a single namespace to run the health scan.");
            return;
        }
        String ns = namespaceBox.getValue();
        contentTitle.setText("Health · " + safeNamespace());
        healthSummary.setText("Scanning…");
        status("Running health scan…");
        runAsync(() -> service.healthCheck(ctx.name(), ns), findings -> {
            healthAllFindings = findings;
            healthApplyFilter();
            long crit = findings.stream().filter(h -> h.severity() == HealthSeverity.CRITICAL).count();
            long warn = findings.size() - crit;
            if (findings.isEmpty()) {
                healthSummary.setText("No issues found ✓");
            } else {
                healthSummary.setText(crit + " critical · " + warn + " warning" + (warn == 1 ? "" : "s"));
            }
            status("Health scan complete — " + findings.size() + " finding(s). Double-click to inspect, "
                    + "right-click to act.");
        });
    }

    // --- overview dashboard -----------------------------------------------------------------

    private void buildOverviewView() {
        // Cluster header: color dot + name + environment chip, with the config file beneath.
        ovDot.getStyleClass().add("ov-dot");
        ovName.getStyleClass().add("ov-cluster-name");
        ovEnvChip.getStyleClass().add("ov-env-chip");
        ovEnvChip.setVisible(false);
        ovEnvChip.setManaged(false);
        ovMeta.getStyleClass().add("muted");
        HBox titleRow = new HBox(10, ovDot, ovName, ovEnvChip);
        titleRow.setAlignment(Pos.CENTER_LEFT);
        VBox header = new VBox(2, titleRow, ovMeta);
        header.setPadding(new Insets(0, 0, 4, 0));

        FlowPane tiles = new FlowPane(12, 12,
                tilePods.box, tileWarnings.box, tileDeployments.box, tileNodes.box, tileNamespaces.box);
        tiles.getStyleClass().add("stat-tiles");

        // Tiles double as navigation: jump to the matching resource list or the health view.
        tilePods.onClick(() -> selectKind(ResourceKind.PODS));
        tileDeployments.onClick(() -> selectKind(ResourceKind.DEPLOYMENTS));
        tileNodes.onClick(() -> selectKind(ResourceKind.NODES));
        tileWarnings.onClick(this::enterHealth);

        Label capacityHeader = new Label("Capacity");
        capacityHeader.getStyleClass().add("overview-section");
        Label nodesHeader = new Label("Nodes");
        nodesHeader.getStyleClass().add("overview-section");
        Label unhealthyHeader = new Label("Unhealthy pods");
        unhealthyHeader.getStyleClass().add("overview-section");
        Label eventsHeader = new Label("Warning events");
        eventsHeader.getStyleClass().add("overview-section");

        // Capacity and Nodes share one row, each taking half the width (prefWidth 0 + equal Hgrow
        // makes them split the viewport evenly regardless of their content width).
        VBox capacityCol = new VBox(10, capacityHeader, overviewCapacityBox);
        VBox nodesCol = new VBox(10, nodesHeader, overviewNodesBox);
        capacityCol.setPrefWidth(0);
        nodesCol.setPrefWidth(0);
        capacityCol.setMaxWidth(Double.MAX_VALUE);
        nodesCol.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(capacityCol, Priority.ALWAYS);
        HBox.setHgrow(nodesCol, Priority.ALWAYS);
        HBox topRow = new HBox(24, capacityCol, nodesCol);

        buildOverviewMetricsSection();

        VBox lists = new VBox(14, overviewMetricsBox, topRow, unhealthyHeader, overviewUnhealthyBox,
                eventsHeader, overviewEventsBox);
        ScrollPane scroll = new ScrollPane(lists);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("overview-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        overviewView.getChildren().setAll(header, tiles, scroll);
    }

    // --- Overview live cluster metrics -------------------------------------------------------

    private void buildOverviewMetricsSection() {
        Label metricsHeader = new Label("Live infrastructure metrics");
        metricsHeader.getStyleClass().add("overview-section");

        clusterCpuChart = wallClockChart("Cluster CPU demand", "millicores", clusterCpuSeries);
        clusterMemChart = wallClockChart("Memory allocation", "MiB", clusterMemSeries);
        clusterCpuChart.setPrefHeight(200);
        clusterMemChart.setPrefHeight(200);
        clusterCpuChart.setMaxWidth(Double.MAX_VALUE);
        clusterMemChart.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(clusterCpuChart, Priority.ALWAYS);
        HBox.setHgrow(clusterMemChart, Priority.ALWAYS);
        HBox charts = new HBox(24, clusterCpuChart, clusterMemChart);

        overviewMetricsHint.getStyleClass().add("muted");
        overviewMetricsHint.setWrapText(true);

        overviewMetricsBox.getChildren().setAll(metricsHeader, charts, overviewMetricsHint);
    }

    private LineChart<Number, Number> wallClockChart(String title, String yLabel,
                                                     XYChart.Series<Number, Number> series) {
        NumberAxis x = new NumberAxis();
        x.setForceZeroInRange(false);
        x.setAnimated(false);
        x.setMinorTickVisible(false);
        x.setTickLabelFormatter(new javafx.util.StringConverter<>() {
            private final java.time.format.DateTimeFormatter fmt =
                    java.time.format.DateTimeFormatter.ofPattern("HH:mm");

            @Override
            public String toString(Number v) {
                return java.time.Instant.ofEpochSecond(v.longValue() + metricsBaseEpochSec)
                        .atZone(java.time.ZoneId.systemDefault()).format(fmt);
            }

            @Override
            public Number fromString(String s) {
                return null;
            }
        });
        NumberAxis y = new NumberAxis();
        y.setLabel(yLabel);
        y.setForceZeroInRange(true);
        y.setAnimated(false);
        y.setMinorTickVisible(false);

        // Tooltip formatters: data-space x (seconds relative to the chart's epoch base) -> clock
        // time, and the interpolated y value -> a labelled number. metricsBaseEpochSec is read
        // live at hover time so the labels stay correct as the window scrolls.
        java.util.function.DoubleFunction<String> timeLabel = epochRel ->
                java.time.Instant.ofEpochSecond((long) epochRel + metricsBaseEpochSec)
                        .atZone(java.time.ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofPattern("HH:mm:ss"));
        java.util.function.DoubleFunction<String> valueLabel = val -> val >= 100
                ? String.format("%.0f %s", val, yLabel)
                : String.format("%.1f %s", val, yLabel);

        CrosshairLineChart chart = new CrosshairLineChart(x, y, timeLabel, valueLabel);
        chart.setTitle(title);
        chart.setLegendVisible(false);
        chart.setAnimated(false);
        chart.setCreateSymbols(false);
        chart.getData().add(series);
        return chart;
    }

    /** Start polling if not already running for this context; re-entering the Overview won't churn it. */
    private void startOverviewMetrics(String ctxName) {
        startOverviewMetrics(ctxName, false);
    }

    /** Start (or restart) polling cluster CPU/memory while the Overview is open, honoring settings. */
    private void startOverviewMetrics(String ctxName, boolean force) {
        startOverviewMetrics(ctxName, force, true);
    }

    /** {@code sampleNow=false} lets the caller feed the first sample itself (loadOverview already fetches capacity). */
    private void startOverviewMetrics(String ctxName, boolean force, boolean sampleNow) {
        boolean on = settings.metricsChartsEnabled;
        if (!force && on && overviewMetricsTimeline != null && ctxName != null
                && ctxName.equals(overviewMetricsContext)) {
            overviewMetricsBox.setVisible(true);
            overviewMetricsBox.setManaged(true);
            return; // already sampling this context — leave the running timer alone
        }
        stopOverviewMetrics();
        overviewMetricsBox.setVisible(on);
        overviewMetricsBox.setManaged(on);
        if (!on || ctxName == null) {
            return;
        }
        if (metricsBaseEpochSec == 0) {
            metricsBaseEpochSec = System.currentTimeMillis() / 1000L;
        }
        if (!ctxName.equals(overviewMetricsContext)) {
            clusterSamples.clear();
            overviewMetricsContext = ctxName;
        }
        if (clusterSamples.isEmpty() && settings.metricsPersist) {
            clusterSamples.addAll(metricsHistoryStore.load(ctxName));
            trimClusterSamples();
        }
        rebuildClusterSeries();
        overviewMetricsHint.setText("Live · sampling cluster-wide usage every "
                + settings.metricsIntervalSeconds + "s (needs metrics-server).");
        if (sampleNow) {
            sampleClusterMetrics(ctxName); // first sample immediately
        }
        overviewMetricsTimeline = new Timeline(new KeyFrame(
                Duration.seconds(settings.metricsIntervalSeconds), e -> {
                    if (windowActive()) { // don't poll the cluster while minimized / in the background
                        sampleClusterMetrics(ctxName);
                    }
                }));
        overviewMetricsTimeline.setCycleCount(Timeline.INDEFINITE);
        overviewMetricsTimeline.play();
    }

    /** True while the app window is visible and not minimized. */
    private boolean windowActive() {
        javafx.scene.Scene sc = overviewMetricsBox.getScene();
        if (sc == null || !(sc.getWindow() instanceof javafx.stage.Stage st)) {
            return true;
        }
        return st.isShowing() && !st.isIconified();
    }

    private void stopOverviewMetrics() {
        if (overviewMetricsTimeline != null) {
            overviewMetricsTimeline.stop();
            overviewMetricsTimeline = null;
        }
        if (settings.metricsPersist && overviewMetricsContext != null && !clusterSamples.isEmpty()) {
            String ctx = overviewMetricsContext;
            List<double[]> copy = new ArrayList<>(clusterSamples);
            pool.submit(() -> metricsHistoryStore.save(ctx, copy));
        }
    }

    /** Re-apply metrics settings to the running Overview (called when the Settings dialog changes them). */
    private void applyOverviewMetricsSettings() {
        if (currentView == ViewMode.OVERVIEW) {
            ContextInfo ctx = contextBox.getValue();
            startOverviewMetrics(ctx == null ? null : ctx.name(), true);
        } else {
            overviewMetricsBox.setVisible(settings.metricsChartsEnabled);
            overviewMetricsBox.setManaged(settings.metricsChartsEnabled);
        }
    }

    private void sampleClusterMetrics(String ctxName) {
        runAsync(() -> service.clusterCapacity(ctxName), cap -> recordClusterSample(ctxName, cap));
    }

    private void recordClusterSample(String ctxName, ClusterCapacity cap) {
        if (!ctxName.equals(overviewMetricsContext) || !settings.metricsChartsEnabled) {
            return; // context switched since this sample was requested, or charts are off
        }
        if (cap == null || !cap.metricsAvailable()) {
            overviewMetricsHint.setText("No live metrics — metrics-server isn't available on this "
                    + "cluster. (The charts need it; everything else still works.)");
            return;
        }
        long nowSec = System.currentTimeMillis() / 1000L;
        double[] sample = {nowSec, cap.cpuUsedMillicores(), cap.memUsedMiB()};
        clusterSamples.add(sample);
        int before = clusterSamples.size();
        trimClusterSamples();
        int dropped = before - clusterSamples.size();
        var cpuData = clusterCpuSeries.getData();
        var memData = clusterMemSeries.getData();
        if (cpuData.size() + 1 - dropped == clusterSamples.size() && memData.size() == cpuData.size()) {
            // Incremental update: drop expired points in one change, append the new one.
            if (dropped > 0) {
                cpuData.remove(0, dropped);
                memData.remove(0, dropped);
            }
            double x = sample[0] - metricsBaseEpochSec;
            cpuData.add(new XYChart.Data<>(x, sample[1]));
            memData.add(new XYChart.Data<>(x, sample[2]));
        } else {
            rebuildClusterSeries();
        }
        overviewMetricsHint.setText("Live · sampling cluster-wide usage every "
                + settings.metricsIntervalSeconds + "s · showing the last "
                + windowLabel(settings.metricsWindowMinutes)
                + " (metrics-server keeps no history, so this builds up while the app is open).");
        if (settings.metricsPersist && (++overviewMetricsSaveTick % 3 == 0)) {
            List<double[]> copy = new ArrayList<>(clusterSamples);
            pool.submit(() -> metricsHistoryStore.save(ctxName, copy));
        }
    }

    private void trimClusterSamples() {
        long cutoff = System.currentTimeMillis() / 1000L - settings.metricsWindowMinutes * 60L;
        clusterSamples.removeIf(s -> s[0] < cutoff);
    }

    private void rebuildClusterSeries() {
        List<XYChart.Data<Number, Number>> cpu = new ArrayList<>(clusterSamples.size());
        List<XYChart.Data<Number, Number>> mem = new ArrayList<>(clusterSamples.size());
        for (double[] s : clusterSamples) {
            double x = s[0] - metricsBaseEpochSec; // relative seconds; small values keep the axis sane
            cpu.add(new XYChart.Data<>(x, s[1]));
            mem.add(new XYChart.Data<>(x, s[2]));
        }
        clusterCpuSeries.getData().setAll(cpu); // one change event per series, not one per point
        clusterMemSeries.getData().setAll(mem);
    }

    private static String windowLabel(int minutes) {
        return minutes >= 60 ? (minutes / 60) + "h" : minutes + "m";
    }

    private void loadOverview() {
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null) {
            return;
        }
        if (allNsMode.get()) {
            status("Pick a single namespace for the overview.");
            return;
        }
        String ns = namespaceBox.getValue();
        contentTitle.setText("Overview · " + safeNamespace());

        // Cluster-identity header (color, name, environment, config file).
        String cn = ctx.name();
        ovName.setText(cn);
        ovDot.setStyle("-fx-text-fill: " + clusterColorFor(cn) + ";");
        String env = effectiveEnvironment(cn);
        boolean hasEnv = env != null && !env.isBlank();
        ovEnvChip.setText(hasEnv ? env : "");
        ovEnvChip.setVisible(hasEnv);
        ovEnvChip.setManaged(hasEnv);
        if (hasEnv) {
            String ec = environmentColor(env);
            ovEnvChip.setStyle("-fx-background-color: " + (ec != null ? ec : clusterColorFor(cn)) + ";");
        }
        File src = clusterFiles.get(cn);
        String fileText = (src == null || sameFile(src, defaultKubeConfigFile()))
                ? "default ~/.kube/config" : src.getAbsolutePath();
        ovMeta.setText("namespace: " + safeNamespace() + "    ·    " + fileText);

        // The first sample comes from the capacity fetch below, so don't fetch it twice.
        startOverviewMetrics(ctx.name(), false, false);

        final int gen = ++overviewGen;
        tilePods.set("…", "");
        tileWarnings.set("…", "");
        tileDeployments.set("…", "");
        tileNodes.set("…", "");
        tileNamespaces.set("…", "");
        overviewCapacityBox.getChildren().setAll(mutedLabel("Loading…"));
        overviewNodesBox.getChildren().setAll(mutedLabel("Loading…"));
        overviewUnhealthyBox.getChildren().setAll(mutedLabel("Loading…"));
        overviewEventsBox.getChildren().setAll(mutedLabel("Loading…"));
        status("Loading overview…");

        // Pods tile from the pod-phase summary.
        runAsync(() -> service.podHealth(ctx.name(), ns), hs -> {
            if (gen != overviewGen) {
                return;
            }
            int total = hs.total();
            int running = hs.phaseCounts().getOrDefault("Running", 0);
            int pending = hs.phaseCounts().getOrDefault("Pending", 0);
            int failed = hs.phaseCounts().getOrDefault("Failed", 0)
                    + hs.phaseCounts().getOrDefault("Unknown", 0);
            int notReady = hs.phaseCounts().getOrDefault("Not ready", 0);
            tilePods.set(running + "/" + total,
                    failed > 0 ? failed + " failing"
                            : notReady > 0 ? notReady + " not ready"
                            : (pending > 0 ? pending + " pending" : "all running"));
        });

        // Deployments tile: how many are fully available.
        runAsync(() -> service.listResource(ctx.name(), ns, ResourceKind.DEPLOYMENTS), rd -> {
            if (gen != overviewGen) {
                return;
            }
            int total = rd.rows().size();
            int avail = 0;
            for (List<String> row : rd.rows()) {
                String[] parts = cell(row, rd.columns(), "Ready").split("/");
                if (parts.length == 2 && parts[0].equals(parts[1]) && !"0".equals(parts[1])) {
                    avail++;
                }
            }
            tileDeployments.set(avail + "/" + total, total == 0 ? "none" : (total - avail) + " not ready");
        });

        // Nodes tile (cluster-wide; the namespace is ignored for this kind).
        runAsync(() -> service.listResource(ctx.name(), ns, ResourceKind.NODES), rd -> {
            if (gen != overviewGen) {
                return;
            }
            int total = rd.rows().size();
            long ready = rd.rows().stream()
                    .filter(r -> "Ready".equalsIgnoreCase(cell(r, rd.columns(), "Status"))).count();
            tileNodes.set(ready + "/" + total, ready == total ? "all ready" : (total - ready) + " not ready");
            // Per-node usage table (name · status · CPU% · Mem%) from the same enriched listing.
            if (rd.rows().isEmpty()) {
                overviewNodesBox.getChildren().setAll(mutedLabel("No nodes visible."));
            } else {
                overviewNodesBox.getChildren().setAll(
                        rd.rows().stream().map(r -> overviewNodeRow(r, rd.columns())).toList());
            }
        });

        // Namespaces tile (cluster-wide count).
        runAsync(() -> service.listNamespaces(ctx.name()), names -> {
            if (gen != overviewGen) {
                return;
            }
            tileNamespaces.set(String.valueOf(names.size()), "in the cluster");
        });

        // Cluster capacity: requested/used vs allocatable for CPU and memory, as labeled meters.
        runAsync(() -> service.clusterCapacity(ctx.name()), cap -> {
            if (gen != overviewGen) {
                return;
            }
            buildCapacityMeters(cap);
            recordClusterSample(ctx.name(), cap); // doubles as the chart's first sample
        });

        // Health findings → Warnings tile + the unhealthy-pods list.
        runAsync(() -> service.healthCheck(ctx.name(), ns), findings -> {
            if (gen != overviewGen) {
                return;
            }
            long crit = findings.stream().filter(h -> h.severity() == HealthSeverity.CRITICAL).count();
            tileWarnings.set(String.valueOf(findings.size()), crit + " critical");
            List<HealthFinding> pods = findings.stream()
                    .filter(h -> h.kind() == ResourceKind.PODS).limit(12).toList();
            if (pods.isEmpty()) {
                overviewUnhealthyBox.getChildren().setAll(mutedLabel("No unhealthy pods ✓"));
            } else {
                overviewUnhealthyBox.getChildren().setAll(
                        pods.stream().map(this::overviewUnhealthyRow).toList());
            }
        });

        // Warning events (most-recent first, capped).
        runAsync(() -> service.listEvents(ctx.name(), ns), rd -> {
            if (gen != overviewGen) {
                return;
            }
            List<Node> lines = new ArrayList<>();
            for (List<String> row : rd.rows()) {
                if ("Warning".equalsIgnoreCase(cell(row, rd.columns(), "Type"))) {
                    lines.add(overviewEventLine(row, rd.columns()));
                    if (lines.size() >= 12) {
                        break;
                    }
                }
            }
            overviewEventsBox.getChildren().setAll(
                    lines.isEmpty() ? List.of(mutedLabel("No warning events ✓")) : lines);
            status("Overview ready.");
        });
    }

    /** Render the Capacity section: CPU/memory requested and used, each as a labeled meter. */
    private void buildCapacityMeters(ClusterCapacity cap) {
        double cpuAlloc = cap.cpuAllocatableMillicores();
        double memAlloc = cap.memAllocatableMiB();
        if (cpuAlloc <= 0 && memAlloc <= 0) {
            overviewCapacityBox.getChildren().setAll(mutedLabel("No node capacity data."));
            return;
        }
        List<Node> meters = new ArrayList<>();
        meters.add(capacityMeter("CPU requested",
                fmtCores(cap.cpuRequestedMillicores()) + " / " + fmtCores(cpuAlloc)
                        + "  (" + pct(cap.cpuRequestedMillicores(), cpuAlloc) + "%)",
                frac(cap.cpuRequestedMillicores(), cpuAlloc)));
        meters.add(capacityMeter("Memory requested",
                fmtGi(cap.memRequestedMiB()) + " / " + fmtGi(memAlloc)
                        + "  (" + pct(cap.memRequestedMiB(), memAlloc) + "%)",
                frac(cap.memRequestedMiB(), memAlloc)));
        if (cap.metricsAvailable()) {
            meters.add(capacityMeter("CPU used",
                    fmtCores(cap.cpuUsedMillicores()) + " / " + fmtCores(cpuAlloc)
                            + "  (" + pct(cap.cpuUsedMillicores(), cpuAlloc) + "%)",
                    frac(cap.cpuUsedMillicores(), cpuAlloc)));
            meters.add(capacityMeter("Memory used",
                    fmtGi(cap.memUsedMiB()) + " / " + fmtGi(memAlloc)
                            + "  (" + pct(cap.memUsedMiB(), memAlloc) + "%)",
                    frac(cap.memUsedMiB(), memAlloc)));
        } else {
            meters.add(mutedLabel("Live usage needs metrics-server (kubectl top) — not installed."));
        }
        overviewCapacityBox.getChildren().setAll(meters);
    }

    /** One capacity row: a label, a right-aligned value, and a fill bar beneath (colored when hot). */
    private Node capacityMeter(String label, String valueText, double fraction) {
        Label name = new Label(label);
        name.getStyleClass().add("capacity-label");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label value = new Label(valueText);
        value.getStyleClass().add("capacity-value");
        value.setStyle("-fx-text-fill: " + utilColor(fraction) + ";");
        HBox top = new HBox(8, name, spacer, value);
        top.setAlignment(Pos.CENTER_LEFT);

        ProgressBar bar = new ProgressBar(Math.max(0, Math.min(1, fraction)));
        bar.setMaxWidth(Double.MAX_VALUE);
        bar.getStyleClass().add("capacity-bar");
        if (fraction >= 0.9) {
            bar.getStyleClass().add("capacity-bar-hot");
        } else if (fraction >= 0.75) {
            bar.getStyleClass().add("capacity-bar-warn");
        }
        return new VBox(4, top, bar);
    }

    /** One Overview node row: name · status · CPU% · Mem%, click-through to the node's details. */
    private Node overviewNodeRow(List<String> row, List<String> cols) {
        String nodeName = cell(row, cols, "Name");
        String statusText = cell(row, cols, "Status");
        Label name = new Label(nodeName);
        name.getStyleClass().add("overview-row-title");
        HBox.setHgrow(name, Priority.ALWAYS);
        name.setMaxWidth(Double.MAX_VALUE);
        Label status = new Label(statusText.isBlank() ? "-" : statusText);
        status.setMinWidth(70);
        status.setStyle("-fx-text-fill: " + ("Ready".equalsIgnoreCase(statusText) ? "#2e7d32" : "#d32f2f") + ";");
        Label cpu = utilizationLabel("CPU ", cell(row, cols, "CPU"));
        cpu.setMinWidth(72);
        Label mem = utilizationLabel("Mem ", cell(row, cols, "Mem"));
        mem.setMinWidth(72);
        HBox box = new HBox(12, name, status, cpu, mem);
        box.setAlignment(Pos.CENTER_LEFT);
        box.getStyleClass().add("overview-row");
        box.setOnMouseClicked(e -> openDetails(ResourceKind.NODES, nodeName, null,
                kindHasEvents(ResourceKind.NODES) ? eventsTab : yamlTab));
        return box;
    }

    private static String dashIfBlank(String s) {
        return s == null || s.isBlank() ? "-" : s;
    }

    /**
     * A "{prefix}{pct}" label colored by utilization (green/orange/red). When the percent can't be
     * parsed (metrics unavailable → "-"), it stays muted gray.
     */
    private Label utilizationLabel(String prefix, String pctText) {
        Label label = new Label(prefix + dashIfBlank(pctText));
        Integer p = parsePercent(pctText);
        if (p == null) {
            label.getStyleClass().add("muted");
        } else {
            label.setStyle("-fx-text-fill: " + utilColor(p / 100.0) + ";");
        }
        return label;
    }

    /** Traffic-light color for a 0–1 utilization: green &lt;75%, orange 75–90%, red ≥90%. */
    private static String utilColor(double fraction) {
        if (fraction >= 0.90) {
            return "#d32f2f";
        }
        if (fraction >= 0.75) {
            return "#ed6c02";
        }
        return "#2e7d32";
    }

    /** Parse "18%" → 18; null if there's no number (e.g. "-"). */
    private static Integer parsePercent(String s) {
        if (s == null) {
            return null;
        }
        try {
            return Integer.parseInt(s.replace("%", "").trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Millicores → a compact cores string: whole numbers plain ("24"), else two decimals ("2.10"). */
    private static String fmtCores(double millicores) {
        double cores = millicores / 1000.0;
        return cores == Math.rint(cores) ? String.format("%.0f", cores) : String.format("%.2f", cores);
    }

    /** MiB → a one-decimal GiB string with the Kubernetes "Gi" suffix ("4.4Gi"). */
    private static String fmtGi(double mib) {
        return String.format("%.1f", mib / 1024.0) + "Gi";
    }

    /** Whole-number percentage of part/whole, guarding divide-by-zero. */
    private static long pct(double part, double whole) {
        return whole <= 0 ? 0 : Math.round(part / whole * 100.0);
    }

    /** Fraction (0–1) of part/whole for a progress bar, guarding divide-by-zero. */
    private static double frac(double part, double whole) {
        return whole <= 0 ? 0 : part / whole;
    }

    private Label mutedLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("muted");
        return l;
    }

    /** A clickable unhealthy-pod row (opens the pod's details on click). */
    private Node overviewUnhealthyRow(HealthFinding f) {
        Label name = new Label(f.name());
        name.getStyleClass().add("overview-row-title");
        Label detail = new Label(f.check() + " — " + f.detail());
        detail.getStyleClass().add("muted");
        detail.setWrapText(true);
        VBox box = new VBox(1, name, detail);
        box.getStyleClass().addAll("overview-row", "overview-row-danger");
        // Deep-link into the resource list for this kind, with the row selected and its details open.
        box.setOnMouseClicked(e -> openInResourceView(f.kind(), f.name()));
        return box;
    }

    /**
     * Switch to the resource list for {@code kind}, then (once it loads) select the named row and open
     * its details panel — used to deep-link from the Overview's unhealthy-pods list.
     */
    /**
     * Navigation targets live in one namespace's table, so before jumping, narrow the selector to the
     * namespace of the resource we came from (a no-op when it is already the selected one).
     */
    private void scopeToNamespace(String ns) {
        if (ns == null || ns.isBlank() || ns.equals(namespaceBox.getValue())) {
            return;
        }
        nsSubset = null;
        namespaceBox.setOnAction(null); // the navigation that follows reloads exactly once
        namespaceBox.setValue(ns);
        namespaceBox.setOnAction(e -> onSelectionChanged());
    }

    private void openInResourceView(ResourceKind kind, String name) {
        pendingSelectName = name;
        selectKind(kind); // sets the view + triggers an async table load; applyPendingSelection runs after
    }

    /** Pod menu: jump to the workload that owns this pod (Deployment/StatefulSet/DaemonSet/Job). */
    private void goToOwnerAction(ResourceRef pod) {
        if (pod == null || pod.namespace().isBlank()) {
            return;
        }
        String ns = pod.namespace();
        String podName = pod.name();
        runAsync(() -> service.ownerWorkload(pod.context(), ns, podName), ref -> {
            if (ref == null) {
                status("“" + podName + "” has no controller to jump to (it's a bare pod).");
            } else {
                scopeToNamespace(ns);
                openInResourceView(ref.kind(), ref.name());
            }
        });
    }

    /** Pod menu: jump to the Service(s) whose selector matches this pod's labels. */
    private void goToServiceAction(ResourceRef pod) {
        if (pod == null || pod.namespace().isBlank()) {
            return;
        }
        String ns = pod.namespace();
        String podName = pod.name();
        runAsync(() -> service.servicesForPod(pod.context(), ns, podName), svcs -> {
            if (svcs == null || svcs.isEmpty()) {
                status("No Service selects “" + podName + "”.");
            } else if (svcs.size() == 1) {
                scopeToNamespace(ns);
                openInResourceView(ResourceKind.SERVICES, svcs.get(0));
            } else {
                ChoiceDialog<String> dlg = new ChoiceDialog<>(svcs.get(0), svcs);
                dlg.setTitle("Go to Service");
                dlg.setHeaderText(svcs.size() + " services select this pod");
                dlg.setContentText("Service:");
                if (getScene() != null) {
                    dlg.initOwner(getScene().getWindow());
                }
                dlg.showAndWait().ifPresent(s -> {
                    scopeToNamespace(ns);
                    openInResourceView(ResourceKind.SERVICES, s);
                });
            }
        });
    }

    /** Workload menu: switch to Pods filtered to just the pods this workload owns (its label selector). */
    private void showPodsForWorkload(ResourceRef workload) {
        if (workload == null) {
            return;
        }
        ResourceKind kind = workload.kind();
        String name = workload.name();
        String ns = workload.namespace();
        if (ns.isBlank()) {
            status("Pick a namespace first to list a workload's pods.");
            return;
        }
        status("Finding pods of " + singularKind(kind) + " " + name + "…");
        runAsync(() -> service.podsForWorkload(workload.context(), ns, kind, name), names -> {
            if (names == null || names.isEmpty()) {
                status(singularKind(kind) + " “" + name + "” has no matching pods.");
                return;
            }
            scopeToNamespace(ns);
            selectKind(ResourceKind.PODS); // clears any prior filter, starts the async pod load
            // Set the snapshot AFTER selectKind so it survives for the pending async load's applyFilter.
            workloadPodFilter = new HashSet<>(names);
            workloadFilterLabel = singularKind(kind) + " " + name;
            updateFilterBar();
            applyFilter();
        });
    }

    /** The singular display name for a workload kind, for filter-bar text (e.g. "Deployments" → "Deployment"). */
    private String singularKind(ResourceKind kind) {
        String label = kind.label();
        return label.endsWith("s") ? label.substring(0, label.length() - 1) : label;
    }

    /** After a resource-table load, honor a pending deep-link: select the row and reveal its details. */
    private void applyPendingSelection() {
        if (pendingSelectName == null) {
            return;
        }
        String want = pendingSelectName;
        pendingSelectName = null;
        for (List<String> row : currentData.rows()) {
            if (want.equals(nameOfRow(row))) {
                table.getSelectionModel().select(row);
                table.scrollTo(row);
                showDetails(row, kindHasEvents(currentKind) ? eventsTab : yamlTab);
                return;
            }
        }
        // Not in the table (e.g. filtered out or already gone) — still open details by name.
        openDetails(currentKind, want, null, kindHasEvents(currentKind) ? eventsTab : yamlTab);
    }

    private Node overviewEventLine(List<String> row, List<String> cols) {
        Label head = new Label(cell(row, cols, "Reason") + "   " + cell(row, cols, "Object"));
        head.getStyleClass().add("overview-row-title");
        Label body = new Label(cell(row, cols, "Message"));
        body.getStyleClass().add("muted");
        body.setWrapText(true);
        VBox box = new VBox(1, head, body);
        box.getStyleClass().addAll("overview-row", "overview-row-warn");
        // Deep-link to the event's object (Pod/Deployment/…), like the unhealthy-pods list. When the
        // object isn't a kind KubeDesk browses, fall back to the full Events view.
        String object = cell(row, cols, "Object"); // "Kind/name"
        int slash = object.indexOf('/');
        String objName = slash >= 0 ? object.substring(slash + 1) : object;
        ResourceKind rk = slash > 0 ? resourceKindForEventKind(object.substring(0, slash)) : null;
        if (rk != null && !objName.isBlank()) {
            box.setOnMouseClicked(e -> openInResourceView(rk, objName));
        } else {
            box.setOnMouseClicked(e -> enterEvents());
        }
        return box;
    }

    /** Map an event involvedObject Kind ("Pod", "Deployment", …) to a browsable kind; null if none. */
    private static ResourceKind resourceKindForEventKind(String kind) {
        return switch (kind) {
            case "Pod" -> ResourceKind.PODS;
            case "Deployment" -> ResourceKind.DEPLOYMENTS;
            case "ReplicaSet" -> ResourceKind.REPLICASETS;
            case "StatefulSet" -> ResourceKind.STATEFULSETS;
            case "DaemonSet" -> ResourceKind.DAEMONSETS;
            case "Job" -> ResourceKind.JOBS;
            case "CronJob" -> ResourceKind.CRONJOBS;
            case "Service" -> ResourceKind.SERVICES;
            case "Ingress" -> ResourceKind.INGRESSES;
            case "ConfigMap" -> ResourceKind.CONFIGMAPS;
            case "Secret" -> ResourceKind.SECRETS;
            case "PersistentVolumeClaim" -> ResourceKind.PVCS;
            case "Node" -> ResourceKind.NODES;
            default -> ResourceKind.forCrdKindName(kind); // CRD families (Gateway API, …)
        };
    }

    /** The value of a named column in a (columns, row) pair, case-insensitive; "" if absent. */
    private static String cell(List<String> row, List<String> cols, String name) {
        for (int i = 0; i < cols.size(); i++) {
            if (cols.get(i).equalsIgnoreCase(name) && i < row.size()) {
                return row.get(i);
            }
        }
        return "";
    }

    // --- events view ------------------------------------------------------------------------

    private void buildEventsView() {
        Button refresh = new Button("↻ Refresh");
        refresh.getStyleClass().add("accent-button");
        refresh.setOnAction(e -> loadEvents());

        eventsSummary.getStyleClass().add("muted");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox controls = new HBox(10, eventsSummary, spacer, refresh);
        controls.setAlignment(Pos.CENTER_LEFT);

        nsEventsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        nsEventsTable.setFixedCellSize(30); // see note on `table`: stable row height, no content re-measure
        nsEventsTable.setPlaceholder(new Label("No events (Kubernetes keeps them for only ~1 hour)."));
        VBox.setVgrow(nsEventsTable, Priority.ALWAYS);

        // Columns map to the listEvents row order: Type, Reason, Object, Count, Last Seen, Message.
        String[] headers = {"Type", "Reason", "Object", "Count", "Last Seen", "Message"};
        double[] widths = {90, 200, 230, 70, 110, 400};
        for (int i = 0; i < headers.length; i++) {
            final int idx = i;
            TableColumn<List<String>, String> col = new TableColumn<>(headers[i]);
            col.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                    c.getValue() != null && idx < c.getValue().size() ? c.getValue().get(idx) : ""));
            col.setPrefWidth(widths[i]);
            if (isAgeColumn(headers[i])) {
                col.setComparator(AGE_COMPARATOR);
            }
            nsEventsTable.getColumns().add(col);
        }

        nsEventsTable.setRowFactory(tv -> {
            TableRow<List<String>> row = new TableRow<>();
            row.itemProperty().addListener((o, a, b) -> {
                row.getStyleClass().remove("event-warning");
                if (b != null && !b.isEmpty() && "Warning".equals(b.get(0))) {
                    row.getStyleClass().add("event-warning");
                }
            });
            MenuItem copyMsg = new MenuItem("Copy message");
            copyMsg.setOnAction(e -> {
                List<String> it = row.getItem();
                if (it != null && it.size() > 5) {
                    copyToClipboard(it.get(5));
                }
            });
            row.setContextMenu(new ContextMenu(copyMsg));
            return row;
        });

        eventsView.getChildren().setAll(controls, nsEventsTable);
    }

    private void loadEvents() {
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null) {
            return;
        }
        String ns = namespaceBox.getValue();
        if (ALL_NAMESPACES.equals(ns) || nsSubset != null) {
            status("Pick a single namespace to view its events.");
            return;
        }
        if (ns == null || ns.isBlank()) {
            ns = scopeNamespace();
        }
        if (ns == null || ns.isBlank()) {
            status("No namespace selected.");
            return;
        }
        contentTitle.setText("Events · " + ns);
        eventsSummary.setText("Loading…");
        status("Loading events…");
        final String namespace = ns;
        runAsync(() -> service.listEvents(ctx.name(), namespace), data -> {
            nsEventsAllRows = data.rows();
            eventsApplyFilter();
            long warns = data.rows().stream()
                    .filter(r -> !r.isEmpty() && "Warning".equals(r.get(0))).count();
            eventsSummary.setText(data.rows().size() + " events · " + warns
                    + " warning" + (warns == 1 ? "" : "s"));
            status(data.rows().size() + " events in " + namespace + ".");
        });
    }

    // --- Helm releases view -----------------------------------------------------------------

    private void buildHelmView() {
        Button refresh = new Button("↻ Refresh");
        refresh.getStyleClass().add("accent-button");
        refresh.setOnAction(e -> loadHelm());

        helmSummary.getStyleClass().add("muted");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox controls = new HBox(10, helmSummary, spacer, refresh);
        controls.setAlignment(Pos.CENTER_LEFT);

        // Master: releases table (latest revision per release).
        helmTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        helmTable.setFixedCellSize(30); // stable row height, no content re-measure (see note on `table`)
        helmTable.setPlaceholder(new Label("No Helm releases in this scope."));
        helmTable.getColumns().setAll(List.of(
                helmCol("Name", HelmRelease::name, 180),
                helmCol("Namespace", HelmRelease::namespace, 130),
                helmCol("Revision", r -> String.valueOf(r.revision()), 80),
                helmStatusCol(),
                helmCol("Chart", r -> r.chart() + (r.chartVersion().isBlank() ? "" : "-" + r.chartVersion()), 180),
                helmCol("App version", HelmRelease::appVersion, 110),
                helmCol("Updated", HelmRelease::updated, 90)));
        helmTable.getSelectionModel().selectedItemProperty().addListener(
                (o, a, b) -> showHelmRelease(b));
        VBox.setVgrow(helmTable, Priority.ALWAYS);

        // Detail: tabbed panel that reuses the resource details look.
        helmDetailTitle.getStyleClass().add("details-title");
        configureHelmTextArea(helmValuesArea);
        configureHelmTextArea(helmManifestArea);
        configureHelmTextArea(helmNotesArea);

        helmHistoryTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        helmHistoryTable.setFixedCellSize(30);
        helmHistoryTable.setPlaceholder(new Label("Select a release to see its revision history."));
        helmHistoryTable.getColumns().setAll(List.of(
                helmCol("Rev", r -> String.valueOf(r.revision()), 60),
                helmStatusCol(),
                helmCol("Updated", HelmRelease::updated, 90),
                helmCol("Chart ver", HelmRelease::chartVersion, 100),
                helmCol("Description", HelmRelease::description, 320)));

        ScrollPane overviewScroll = new ScrollPane(helmOverviewBox);
        overviewScroll.setFitToWidth(true);
        overviewScroll.getStyleClass().add("details-scroll");
        helmOverviewBox.setPadding(new Insets(4));

        Tab ovTab = new Tab("Overview", overviewScroll);
        Tab changesTab = new Tab("Changes", buildHelmChangesPane());
        Tab histTab = new Tab("History", buildHelmHistoryPane());
        Tab valTab = new Tab("Values", helmValuesArea);
        Tab manTab = new Tab("Manifest", helmManifestArea);
        Tab notesTab = new Tab("Notes", helmNotesArea);
        for (Tab t : List.of(ovTab, changesTab, histTab, valTab, manTab, notesTab)) {
            t.setClosable(false);
        }
        helmTabs.getTabs().setAll(ovTab, changesTab, histTab, valTab, manTab, notesTab);
        VBox.setVgrow(helmTabs, Priority.ALWAYS);

        // Detail header: title + a close button that collapses the pane to a full-width table.
        Button closeDetail = new Button("✕");
        closeDetail.getStyleClass().add("icon-button");
        closeDetail.setTooltip(new Tooltip("Close detail panel"));
        closeDetail.setOnAction(e -> {
            helmTable.getSelectionModel().clearSelection();
            helmCloseDetail();
        });
        Region titleSpacer = new Region();
        HBox.setHgrow(titleSpacer, Priority.ALWAYS);
        HBox detailHeader = new HBox(8, helmDetailTitle, titleSpacer, closeDetail);
        detailHeader.setAlignment(Pos.CENTER_LEFT);

        helmDetailPane = new VBox(8, detailHeader, helmTabs);
        helmDetailPane.setPadding(new Insets(0, 0, 0, 8));
        VBox.setVgrow(helmTabs, Priority.ALWAYS);

        helmSplit = new SplitPane(new VBox(helmTable), helmDetailPane);
        helmSplit.setDividerPositions(0.42);
        VBox.setVgrow(helmSplit, Priority.ALWAYS);
        VBox.setVgrow(helmTable, Priority.ALWAYS);

        helmView.getChildren().setAll(controls, helmSplit);
        showHelmRelease(null); // start with the detail pane closed
    }

    /** The Helm History tab: the revisions table plus "roll back to the selected revision". */
    private VBox buildHelmHistoryPane() {
        Button rollback = new Button("↶ Roll back to selected revision");
        rollback.getStyleClass().add("accent-button");
        rollback.setDisable(true);
        rollback.setOnAction(e -> helmRollbackAction(helmHistoryTable.getSelectionModel().getSelectedItem()));
        helmHistoryTable.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> {
            rollback.setDisable(b == null || "deployed".equals(b.status()));
            rollback.setText(b == null ? "↶ Roll back to selected revision" : "↶ Roll back to revision " + b.revision());
        });
        helmHistoryTable.setRowFactory(tv -> {
            TableRow<HelmRelease> row = new TableRow<>();
            MenuItem rb = new MenuItem("↶ Roll back to this revision");
            rb.setOnAction(e -> helmRollbackAction(row.getItem()));
            ContextMenu menu = new ContextMenu(rb);
            menu.setOnShowing(e -> rb.setDisable(row.getItem() == null || "deployed".equals(row.getItem().status())));
            row.contextMenuProperty().bind(javafx.beans.binding.Bindings.when(row.emptyProperty())
                    .then((ContextMenu) null).otherwise(menu));
            return row;
        });
        Label hint = new Label("Like helm rollback: you see the plan (dry run) before anything changes.");
        hint.getStyleClass().add("muted");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox bar = new HBox(8, hint, sp, rollback);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(4, 0, 4, 0));
        VBox.setVgrow(helmHistoryTable, Priority.ALWAYS);
        return new VBox(4, bar, helmHistoryTable);
    }

    /** Dry-run a Helm rollback, show the plan, and apply it on confirm. */
    private void helmRollbackAction(HelmRelease rev) {
        HelmRelease rel = helmTable.getSelectionModel().getSelectedItem();
        ContextInfo ctx = contextBox.getValue();
        if (rev == null || rel == null || ctx == null) {
            return;
        }
        String name = rel.name();
        String ns = rel.namespace();
        int to = rev.revision();
        status("Checking rollback of " + name + " to revision " + to + " (dry run)…");
        runAsync(() -> service.helmRollback(ctx.name(), ns, name, to, true), plan -> {
            StringBuilder b = new StringBuilder();
            b.append("Running now: revision ").append(plan.fromRevision())
                    .append(". This writes revision ").append(plan.newRevision())
                    .append(" as a copy of revision ").append(to).append(", like helm rollback.\n\n");
            appendPlan(b, "Create", plan.created());
            appendPlan(b, "Update", plan.updated());
            appendPlan(b, "Delete", plan.deleted());
            appendPlan(b, "Keep (resource-policy: keep)", plan.kept());
            if (plan.created().isEmpty() && plan.updated().isEmpty() && plan.deleted().isEmpty()) {
                b.append("No resource changes between the two revisions; the release record is still updated and "
                        + "every object is re-applied to undo any drift.\n\n");
            }
            if (plan.chartHasHooks()) {
                b.append("⚠ This chart has hooks. KubeDesk doesn't run chart hooks (e.g. pre/post-rollback jobs). "
                        + "If they matter, use: helm rollback ").append(name).append(' ').append(to)
                        .append(" -n ").append(ns).append("\n\n");
            }
            b.append("✓ These changes passed a server-side dry run.");
            if (!confirm("Roll back " + name + " to revision " + to + "?", b.toString())) {
                status("Rollback cancelled.");
                return;
            }
            status("Rolling back " + name + " to revision " + to + "…");
            runAsync(() -> service.helmRollback(ctx.name(), ns, name, to, false), res -> {
                status("Rolled back " + name + " to revision " + to + " (now revision " + res.newRevision() + ").");
                helmReselect = ns + "/" + name;
                loadHelm();
            });
        });
    }

    private static void appendPlan(StringBuilder b, String verb, List<String> items) {
        if (items.isEmpty()) {
            return;
        }
        b.append(verb).append(" (").append(items.size()).append("): ");
        int max = 12;
        b.append(String.join(", ", items.subList(0, Math.min(max, items.size()))));
        if (items.size() > max) {
            b.append(", … and ").append(items.size() - max).append(" more");
        }
        b.append("\n\n");
    }

    /** Filter the releases table by the global search box, matching name / namespace / chart / status. */
    private void helmApplyFilter() {
        String q = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase();
        List<HelmRelease> shown;
        if (q.isEmpty()) {
            shown = helmAllReleases;
        } else {
            shown = helmAllReleases.stream()
                    .filter(r -> (r.name() + " " + r.namespace() + " " + r.chart() + " " + r.status())
                            .toLowerCase().contains(q))
                    .toList();
        }
        helmTable.setItems(FXCollections.observableArrayList(shown));
        updateFilterBar();
    }

    /** Collapse the detail pane so the releases table uses the full width. */
    private void helmCloseDetail() {
        if (helmSplit != null && helmSplit.getItems().contains(helmDetailPane)) {
            helmSplit.getItems().remove(helmDetailPane);
        }
    }

    /** Re-show the detail pane (after it was closed) when a release is opened. */
    private void helmOpenDetail() {
        if (helmSplit != null && !helmSplit.getItems().contains(helmDetailPane)) {
            helmSplit.getItems().add(helmDetailPane);
            helmSplit.setDividerPositions(0.42);
        }
    }

    /** The "Changes" tab: revision pickers, a plain settings diff, and a raw manifest diff. */
    private javafx.scene.Node buildHelmChangesPane() {
        Label compareLabel = new Label("Compare revision");
        Label arrow = new Label("→");
        helmFromRev.setMinWidth(70);
        helmToRev.setMinWidth(70);
        helmFromRev.valueProperty().addListener((o, a, b) -> { if (!helmDiffSuppress) helmComputeDiff(); });
        helmToRev.valueProperty().addListener((o, a, b) -> { if (!helmDiffSuppress) helmComputeDiff(); });
        HBox picker = new HBox(8, compareLabel, helmFromRev, arrow, helmToRev);
        picker.setAlignment(Pos.CENTER_LEFT);

        Label plainHeader = new Label("What changed · settings");
        plainHeader.getStyleClass().add("kv-key");
        helmPlainDiffBox.setPadding(new Insets(4, 0, 4, 0));
        ScrollPane plainScroll = new ScrollPane(helmPlainDiffBox);
        plainScroll.setFitToWidth(true);
        plainScroll.setPrefHeight(160);
        plainScroll.setMinHeight(90);

        Label manifestHeader = new Label("What changed · rendered manifest");
        manifestHeader.getStyleClass().add("kv-key");
        Button copyDiff = new Button("⧉ Copy all");
        copyDiff.getStyleClass().add("icon-button");
        copyDiff.setTooltip(new Tooltip("Copy the whole manifest diff"));
        copyDiff.setOnAction(e -> copyToClipboard(String.join("\n", helmManifestDiffList.getItems())));
        Region mhSpacer = new Region();
        HBox.setHgrow(mhSpacer, Priority.ALWAYS);
        HBox manifestHeaderRow = new HBox(8, manifestHeader, mhSpacer, copyDiff);
        manifestHeaderRow.setAlignment(Pos.CENTER_LEFT);

        helmManifestDiffList.getStyleClass().add("diff-list");
        helmManifestDiffList.setPlaceholder(new Label(""));
        helmManifestDiffList.getSelectionModel().setSelectionMode(
                javafx.scene.control.SelectionMode.MULTIPLE);
        // Color each line by its unified-diff prefix: "+ " added (green), "- " removed (red),
        // "  " context (plain), elision/"(identical)" markers muted.
        helmManifestDiffList.setCellFactory(lv -> diffCell());
        // Ctrl+C copies the selected lines (Copy all button grabs everything).
        helmManifestDiffList.setOnKeyPressed(e -> {
            if (e.isControlDown() && e.getCode() == javafx.scene.input.KeyCode.C) {
                copyToClipboard(String.join("\n",
                        helmManifestDiffList.getSelectionModel().getSelectedItems()));
            }
        });
        VBox.setVgrow(helmManifestDiffList, Priority.ALWAYS);

        VBox box = new VBox(8, picker, plainHeader, plainScroll, manifestHeaderRow, helmManifestDiffList);
        box.setPadding(new Insets(4));
        VBox.setVgrow(box, Priority.ALWAYS);
        return box;
    }

    /** Populate the revision pickers from the loaded history and show the latest change by default. */
    private void helmPopulateDiffPickers() {
        helmDiffSuppress = true;
        List<Integer> revs = helmHistoryList.stream()
                .map(HelmRelease::revision)
                .sorted(java.util.Comparator.reverseOrder())
                .toList();
        helmFromRev.setItems(FXCollections.observableArrayList(revs));
        helmToRev.setItems(FXCollections.observableArrayList(revs));
        if (revs.isEmpty()) {
            helmFromRev.setValue(null);
            helmToRev.setValue(null);
        } else {
            Integer latest = revs.get(0);
            Integer prev = revs.size() > 1 ? revs.get(1) : latest;
            helmToRev.setValue(latest);
            helmFromRev.setValue(prev);
        }
        helmDiffSuppress = false;
        helmComputeDiff();
    }

    private HelmRelease helmRevision(Integer rev) {
        if (rev == null) {
            return null;
        }
        return helmHistoryList.stream().filter(h -> h.revision() == rev).findFirst().orElse(null);
    }

    /** Compute and render the plain settings diff and the manifest diff for the chosen revisions. */
    private void helmComputeDiff() {
        HelmRelease from = helmRevision(helmFromRev.getValue());
        HelmRelease to = helmRevision(helmToRev.getValue());
        helmPlainDiffBox.getChildren().clear();

        if (to == null) {
            helmPlainDiffBox.getChildren().add(mutedLabel("Select a release to compare revisions."));
            helmManifestDiffList.getItems().clear();
            return;
        }
        if (from == null || from.revision() == to.revision()) {
            String msg = (helmHistoryList.size() <= 1)
                    ? "This release has only one revision — nothing to compare yet."
                    : "Pick two different revisions to see what changed.";
            helmPlainDiffBox.getChildren().add(mutedLabel(msg));
            helmManifestDiffList.getItems().clear();
            return;
        }

        // Plain settings diff (valuesFlat: dotted path → value), ordered: changed, added, removed.
        Map<String, String> a = from.valuesFlat();
        Map<String, String> b = to.valuesFlat();
        java.util.TreeSet<String> keys = new java.util.TreeSet<>();
        keys.addAll(a.keySet());
        keys.addAll(b.keySet());
        List<Label> changed = new ArrayList<>();
        List<Label> added = new ArrayList<>();
        List<Label> removed = new ArrayList<>();
        for (String k : keys) {
            String av = a.get(k);
            String bv = b.get(k);
            if (av == null && bv != null) {
                added.add(diffLabel("+ " + k + " = " + bv, "#3fb950"));
            } else if (av != null && bv == null) {
                removed.add(diffLabel("− " + k + " = " + av, "#f85149"));
            } else if (av != null && !av.equals(bv)) {
                changed.add(diffLabel("~ " + k + ":  " + av + "  →  " + bv, "#d29922"));
            }
        }
        if (changed.isEmpty() && added.isEmpty() && removed.isEmpty()) {
            helmPlainDiffBox.getChildren().add(mutedLabel(
                    "No user-supplied settings changed between revision " + from.revision()
                            + " and " + to.revision() + "."));
        } else {
            helmPlainDiffBox.getChildren().addAll(changed);
            helmPlainDiffBox.getChildren().addAll(added);
            helmPlainDiffBox.getChildren().addAll(removed);
        }

        // Raw manifest diff (unified, with context); colored per line and copyable (Copy all / Ctrl+C).
        String diff = unifiedDiff(from.manifestYaml(), to.manifestYaml());
        helmManifestDiffList.setItems(FXCollections.observableArrayList(diff.split("\n")));
    }

    private Label diffLabel(String text, String colorHex) {
        Label l = new Label(text);
        l.setStyle("-fx-font-family: monospace; -fx-text-fill: " + colorHex + ";");
        l.setWrapText(true);
        return l;
    }

    /**
     * A unified line diff (LCS-based) of two texts, with up to 3 lines of context around each change
     * and long unchanged runs elided. Cheap enough for rendered Helm manifests; falls back to a size
     * summary for pathologically large inputs.
     */
    private static String unifiedDiff(String fromText, String toText) {
        String f = fromText == null ? "" : fromText;
        String t = toText == null ? "" : toText;
        if (f.isBlank() && t.isBlank()) {
            return "(no manifest recorded for either revision)";
        }
        if (f.equals(t)) {
            return "(manifests are identical)";
        }
        String[] fa = f.split("\n", -1);
        String[] fb = t.split("\n", -1);
        if (fa.length > 3000 || fb.length > 3000) {
            return "Manifest too large to diff inline (" + fa.length + " vs " + fb.length
                    + " lines). Use the Manifest tab on each revision.";
        }
        int n = fa.length, m = fb.length;
        int[][] c = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                c[i][j] = fa[i].equals(fb[j]) ? c[i + 1][j + 1] + 1 : Math.max(c[i + 1][j], c[i][j + 1]);
            }
        }
        // Build the edit sequence: '=' equal, '-' only-in-from, '+' only-in-to.
        List<String> lines = new ArrayList<>();
        List<Character> types = new ArrayList<>();
        int i = 0, j = 0;
        while (i < n && j < m) {
            if (fa[i].equals(fb[j])) {
                types.add('='); lines.add(fa[i]); i++; j++;
            } else if (c[i + 1][j] >= c[i][j + 1]) {
                types.add('-'); lines.add(fa[i]); i++;
            } else {
                types.add('+'); lines.add(fb[j]); j++;
            }
        }
        while (i < n) { types.add('-'); lines.add(fa[i++]); }
        while (j < m) { types.add('+'); lines.add(fb[j++]); }

        // Keep changed lines plus up to CTX context lines around them; elide the rest.
        final int ctx = 3;
        int size = types.size();
        boolean[] keep = new boolean[size];
        for (int k = 0; k < size; k++) {
            if (types.get(k) != '=') {
                for (int d = Math.max(0, k - ctx); d <= Math.min(size - 1, k + ctx); d++) {
                    keep[d] = true;
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        int k = 0;
        while (k < size) {
            if (keep[k]) {
                char ty = types.get(k);
                String prefix = ty == '=' ? "  " : (ty == '-' ? "- " : "+ ");
                sb.append(prefix).append(lines.get(k)).append('\n');
                k++;
            } else {
                int run = 0;
                while (k < size && !keep[k]) { k++; run++; }
                sb.append("⋯ ").append(run).append(" unchanged line").append(run == 1 ? "" : "s").append('\n');
            }
        }
        return sb.toString();
    }

    private TableColumn<HelmRelease, String> helmCol(String title,
                                                     java.util.function.Function<HelmRelease, String> get,
                                                     double width) {
        TableColumn<HelmRelease, String> col = new TableColumn<>(title);
        col.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue() == null ? "" : nullToDash(get.apply(c.getValue()))));
        col.setPrefWidth(width);
        if (isAgeColumn(title)) {
            col.setComparator(AGE_COMPARATOR);
        }
        return col;
    }

    /** Status column with a subtle traffic-light color (deployed green, failed red, else muted). */
    private TableColumn<HelmRelease, String> helmStatusCol() {
        TableColumn<HelmRelease, String> col = new TableColumn<>("Status");
        col.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue() == null ? "" : nullToDash(c.getValue().status())));
        col.setPrefWidth(110);
        col.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                if (empty || value == null) {
                    setText(null);
                    setStyle("");
                    return;
                }
                setText(value);
                String v = value.toLowerCase();
                if (v.equals("deployed")) {
                    setStyle("-fx-text-fill: #3fb950;");
                } else if (v.equals("failed") || v.startsWith("pending") && v.contains("fail")) {
                    setStyle("-fx-text-fill: #f85149;");
                } else {
                    setStyle("-fx-text-fill: -color-fg-muted;");
                }
            }
        });
        return col;
    }

    private void configureHelmTextArea(TextArea area) {
        area.setEditable(false);
        area.setWrapText(false);
        area.getStyleClass().add("yaml-area");
    }

    private static String nullToDash(String s) {
        return (s == null || s.isBlank()) ? "-" : s;
    }

    private void loadHelm() {
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null) {
            return;
        }
        String nsSel = namespaceBox.getValue();
        List<String> subset = nsSubset;
        boolean all = subset != null || allNsMode.get() || ALL_NAMESPACES.equals(nsSel);
        String ns = all ? "" : nsSel;
        String scope = subset != null ? subset.size() + " namespaces"
                : all ? "all namespaces" : (ns == null || ns.isBlank() ? "all namespaces" : ns);
        contentTitle.setText("Helm releases · " + scope);
        helmSummary.setText("Loading…");
        status("Loading Helm releases…");
        helmTable.getSelectionModel().clearSelection();
        showHelmRelease(null);
        runAsync(() -> {
            var rs = service.listHelmReleases(ctx.name(), ns);
            return subset == null ? rs : rs.stream().filter(r -> subset.contains(r.namespace())).toList();
        }, releases -> {
            helmAllReleases = releases;
            helmApplyFilter();
            helmSummary.setText(releases.size() + " release" + (releases.size() == 1 ? "" : "s")
                    + " · " + scope);
            status(releases.size() + " Helm release" + (releases.size() == 1 ? "" : "s") + " in " + scope
                    + ".  Click a release to see its history and values.");
            if (helmReselect != null) {
                String key = helmReselect;
                helmReselect = null;
                helmTable.getItems().stream().filter(r -> key.equals(r.namespace() + "/" + r.name()))
                        .findFirst().ifPresent(r -> helmTable.getSelectionModel().select(r));
            }
        });
    }

    /** Populate the detail tabs for the selected release; fetches full revision payloads async. */
    private void showHelmRelease(HelmRelease r) {
        int gen = ++helmDetailGen;
        helmOverviewBox.getChildren().clear();
        if (r == null) {
            helmDetailTitle.setText("");
            helmHistoryTable.setItems(FXCollections.observableArrayList());
            helmValuesArea.clear();
            helmManifestArea.clear();
            helmNotesArea.clear();
            helmHistoryList = List.of();
            helmPopulateDiffPickers();
            helmCloseDetail();
            return;
        }
        helmOpenDetail();
        helmDetailTitle.setText(r.name() + "  ·  " + r.namespace());

        // Overview rows from the list data we already have (instant), reusing the kv-row look.
        helmOverviewBox.getChildren().setAll(
                helmKv("Status", r.status()),
                helmKv("Revision", String.valueOf(r.revision())),
                helmKv("Chart", r.chart() + (r.chartVersion().isBlank() ? "" : "-" + r.chartVersion())),
                helmKv("App version", r.appVersion()),
                helmKv("Updated", r.updated()),
                helmKv("Description", r.description()));

        helmValuesArea.setText("Loading…");
        helmManifestArea.setText("Loading…");
        helmNotesArea.setText("Loading…");
        helmHistoryTable.setItems(FXCollections.observableArrayList());

        ContextInfo ctx = contextBox.getValue();
        if (ctx == null) {
            return;
        }
        runAsync(() -> service.helmHistory(ctx.name(), r.namespace(), r.name()), history -> {
            if (gen != helmDetailGen) {
                return; // a newer selection superseded this fetch
            }
            helmHistoryList = history;
            helmHistoryTable.setItems(FXCollections.observableArrayList(history));
            helmPopulateDiffPickers();
            // The full payload for the selected revision (history is newest-first).
            HelmRelease full = history.stream()
                    .filter(h -> h.revision() == r.revision())
                    .findFirst()
                    .orElse(history.isEmpty() ? null : history.get(0));
            if (full != null) {
                helmValuesArea.setText(blankToPlaceholder(full.valuesYaml(), "# (no values)\n"));
                helmManifestArea.setText(blankToPlaceholder(full.manifestYaml(), "# (empty manifest)\n"));
                helmNotesArea.setText(blankToPlaceholder(full.notes(), "(no NOTES.txt for this release)"));
            }
        });
    }

    private HBox helmKv(String key, String value) {
        Label k = new Label(key);
        k.getStyleClass().add("kv-key");
        k.setMinWidth(110);
        HBox line = new HBox(10, k, copyableValue(nullToDash(value)));
        line.setAlignment(Pos.CENTER_LEFT);
        return line;
    }

    private static String blankToPlaceholder(String s, String placeholder) {
        return (s == null || s.isBlank()) ? placeholder : s;
    }

    /** Clicking a topology node opens its details in place (the topology view stays visible). */
    private void onTopoNodeClick(TopoNode node) {
        ResourceKind kind = kindOf(node.kind());
        if (kind != null) {
            showDetailsFor(kind, node.name());
        }
    }

    private ResourceKind kindOf(String topoKind) {
        return switch (topoKind) {
            case "Ingress" -> ResourceKind.INGRESSES;
            case "Service" -> ResourceKind.SERVICES;
            case "Deployment" -> ResourceKind.DEPLOYMENTS;
            case "StatefulSet" -> ResourceKind.STATEFULSETS;
            case "DaemonSet" -> ResourceKind.DAEMONSETS;
            case "Pod" -> ResourceKind.PODS;
            default -> ResourceKind.forCrdKindName(topoKind);
        };
    }

    /** Right-click menu for a topology node — reuses the shared (kind, name) menu builder. */
    private ContextMenu buildTopoNodeMenu(TopoNode node) {
        ResourceKind kind = kindOf(node.kind());
        if (kind == null) {
            return null;
        }
        return buildResourceMenu(kind, node.name());
    }

    /** A view/act context menu for any resource, keyed by (kind, name) — shared everywhere. */
    private ContextMenu buildResourceMenu(ResourceKind kind, String name) {
        ContextMenu menu = new ContextMenu();

        MenuItem details = new MenuItem("View details");
        details.setOnAction(e -> openDetails(kind, name, null, overviewTab));
        MenuItem yaml = new MenuItem("View YAML");
        yaml.setOnAction(e -> openDetails(kind, name, null, yamlTab));
        menu.getItems().addAll(details, yaml);
        if (kindHasEvents(kind)) {
            MenuItem events = new MenuItem("View events");
            events.setOnAction(e -> openDetails(kind, name, null, eventsTab));
            menu.getItems().add(events);
        }
        if (kind == ResourceKind.PODS) {
            MenuItem logs = new MenuItem("View logs");
            logs.setOnAction(e -> openDetails(kind, name, null, logsTab));
            menu.getItems().add(logs);
        }
        menu.getItems().add(new SeparatorMenuItem());

        if (kind == ResourceKind.DEPLOYMENTS) {
            MenuItem restart = new MenuItem("Restart (rollout)");
            restart.setOnAction(e -> restartAction(refInScope(kind, name)));
            MenuItem scale = new MenuItem("Scale…");
            scale.setOnAction(e -> scaleAction(refInScope(kind, name)));
            MenuItem history = new MenuItem("↶ Rollout history / rollback…");
            history.setOnAction(e -> openDetails(kind, name, null, historyTab));
            menu.getItems().addAll(restart, scale, history);
        }
        if (kind == ResourceKind.PODS) {
            MenuItem restartPod = new MenuItem("Restart (recreate)");
            restartPod.setOnAction(e -> restartPodAction(refInScope(kind, name)));
            MenuItem portForward = new MenuItem("Port forward…");
            portForward.setOnAction(e -> openPortForwardDialog(refInScope(kind, name)));
            menu.getItems().addAll(restartPod, portForward);
        }
        if (kind == ResourceKind.SECRETS) {
            MenuItem seal = new MenuItem("🔒 Seal as SealedSecret…");
            seal.setOnAction(e -> sealExistingSecret(refInScope(kind, name)));
            menu.getItems().add(seal);
        }
        if (kind == ResourceKind.SEALEDSECRETS) {
            MenuItem reseal = new MenuItem("🔒 Re-seal / edit…");
            reseal.setOnAction(e -> resealSealedSecret(refInScope(kind, name)));
            menu.getItems().add(reseal);
        }

        MenuItem copyName = new MenuItem("Copy name");
        copyName.setOnAction(e -> copyToClipboard(name));
        MenuItem copyYaml = new MenuItem("Copy YAML");
        copyYaml.setOnAction(e -> copyYaml(refInScope(kind, name)));
        MenuItem delete = new MenuItem("Delete");
        delete.getStyleClass().add("danger-item");
        delete.setOnAction(e -> deleteAction(kind, name));
        if (!kind.deletable()) {
            menu.getItems().addAll(copyName, copyYaml);
        } else {
            menu.getItems().addAll(copyName, copyYaml, new SeparatorMenuItem(), delete);
        }
        return menu;
    }

    /** Toggle live updates on/off without losing your place. */
    private void togglePause() {
        paused = !paused;
        if (paused) {
            stopWatch();
        } else {
            restartWatch();
            refreshContent(); // catch up on anything that changed while paused
        }
        updateLiveUi();
    }

    /** Stop any existing watch and start a fresh one for the current selection. */
    private void restartWatch() {
        stopWatch();
        if (paused) {
            return;
        }
        if (allNsMode.get()) {
            return; // no live watch in all-namespaces mode
        }
        ContextInfo ctx = contextBox.getValue();
        if (ctx == null) {
            return;
        }
        String ns = scopeNamespace();
        if (currentKind.namespaced() && (ns == null || ns.isBlank())) {
            return;
        }
        try {
            currentWatch = service.watchResource(ctx.name(), ns, currentKind,
                    this::scheduleAutoRefresh, this::onWatchClosed);
        } catch (Exception e) {
            status("Live updates unavailable: " + e.getMessage());
        }
        updateLiveUi();
    }

    private void stopWatch() {
        if (currentWatch != null) {
            try {
                currentWatch.close();
            } catch (Exception ignored) {
                // best-effort close
            }
            currentWatch = null;
        }
        updateLiveUi();
    }

    /** Watch event arrived (background thread) — debounce a re-list onto the FX thread. */
    private void scheduleAutoRefresh() {
        Platform.runLater(autoRefreshPause::playFromStart);
    }

    /** A watch dropped unexpectedly — reconnect for the still-current selection. */
    private void onWatchClosed(Exception cause) {
        Platform.runLater(() -> {
            if (paused) {
                return;
            }
            status("Live updates dropped, reconnecting…");
            restartWatch();
        });
    }

    /** Reflect the current live/paused state in the top-bar indicator + toggle button. */
    private void updateLiveUi() {
        // Show the indicator whenever updates are live or explicitly paused.
        boolean show = currentWatch != null || paused;
        liveBox.setVisible(show);
        liveBox.setManaged(show);

        if (paused) {
            liveLabel.setText("❚❚ Paused");
            liveLabel.getStyleClass().setAll("live-indicator", "paused");
            pauseButton.setText("▶");
            pauseButton.getStyleClass().setAll("live-toggle");
            pauseButton.setTooltip(new Tooltip("Resume live updates"));
        } else {
            liveLabel.setText("● Live");
            liveLabel.getStyleClass().setAll("live-indicator");
            pauseButton.setText("⏸");
            pauseButton.getStyleClass().setAll("live-toggle");
            pauseButton.setTooltip(new Tooltip("Pause live updates"));
        }
    }

    /** Release the watch and worker threads on shutdown so the JVM can exit cleanly. */
    public void shutdown() {
        // Close all detached windows first so their streams/sessions are released cleanly.
        for (OpenWindows.Handle h : new java.util.ArrayList<>(openWindows.windows())) {
            h.close();
        }
        closeExec();
        stopLogStream();
        stopMetricsPolling();
        // Stop the Overview metrics timer and persist synchronously (pool is about to be killed below,
        // so an async save would be lost).
        if (overviewMetricsTimeline != null) {
            overviewMetricsTimeline.stop();
            overviewMetricsTimeline = null;
        }
        if (settings.metricsPersist && overviewMetricsContext != null && !clusterSamples.isEmpty()) {
            metricsHistoryStore.save(overviewMetricsContext, new ArrayList<>(clusterSamples));
        }
        if (console != null) {
            console.shutdown();
        }
        for (PortForward pf : new ArrayList<>(portForwards)) {
            try {
                pf.close();
            } catch (Exception ignore) {
                // best-effort
            }
        }
        portForwards.clear();
        stopWatch();
        if (mcpServer != null) {
            mcpServer.stop();
        }
        pool.shutdownNow();
    }

    // --- rendering --------------------------------------------------------------------------

    private void renderTable(ResourceData data) {
        table.getColumns().clear();
        // In all-namespaces mode the columns shift (Namespace prepended); don't apply per-kind hiding.
        Set<String> hidden = allNsMode.get()
                ? Set.of()
                : hiddenColumns.computeIfAbsent(currentKind, k -> new HashSet<>());
        List<String> cols = data.columns();
        for (int i = 0; i < cols.size(); i++) {
            final int idx = i;
            String name = cols.get(i);
            TableColumn<List<String>, String> col = new TableColumn<>(name);
            col.setCellValueFactory(cell -> {
                List<String> row = cell.getValue();
                String v = idx < row.size() ? row.get(idx) : "";
                return new javafx.beans.property.SimpleStringProperty(v);
            });
            // Per-column sizing so "Name" gets room while "Age"/"Restarts" stay tight.
            col.setPrefWidth(columnPrefWidth(name));
            col.setMinWidth(columnMinWidth(name));
            col.setMaxWidth(columnMaxWidth(name));
            if (isCenteredColumn(name)) {
                col.setStyle("-fx-alignment: CENTER;");
            }
            if (isStatusColumn(name)) {
                final int readyIdx = cols.indexOf("Ready");
                col.setCellFactory(c -> statusChipCell(readyIdx));
            } else if (name.equals("Ready")) {
                col.setCellFactory(c -> readyChipCell(cols.indexOf("Status")));
            }
            if (isAgeColumn(name)) {
                col.setComparator(AGE_COMPARATOR);
            }
            // Restore the user's show/hide choice and keep tracking it for this kind.
            col.setVisible(!hidden.contains(name));
            col.visibleProperty().addListener((obs, was, isVisible) -> {
                if (isVisible) {
                    hidden.remove(name);
                } else {
                    hidden.add(name);
                }
                persistHiddenColumns();
            });
            table.getColumns().add(col);
        }
        table.setItems(FXCollections.observableArrayList(data.rows()));
    }

    private boolean isStatusColumn(String name) {
        return name.equalsIgnoreCase("Status");
    }

    /** Columns rendered as a compact age ("24d", "3h", "12m") that must sort by real elapsed time. */
    private boolean isAgeColumn(String name) {
        return name != null && (name.equalsIgnoreCase("Age")
                || name.equalsIgnoreCase("Updated")
                || name.equalsIgnoreCase("Last Seen")
                || name.equalsIgnoreCase("Last Schedule"));
    }

    /** Sorts the compact age strings by real magnitude, so "2d" precedes "24d" (not lexicographically). */
    private static final java.util.Comparator<String> AGE_COMPARATOR =
            java.util.Comparator.comparingLong(MainView::ageToSeconds);

    /**
     * Parse a compact age string ("24d", "3h", "12m", "30s", "-") back into seconds for sorting.
     * Unknown/blank/"-" sort last (treated as {@link Long#MAX_VALUE}). Mirrors the units emitted by
     * {@code Fabric8ClusterService.age(...)}.
     */
    private static long ageToSeconds(String age) {
        if (age == null) {
            return Long.MAX_VALUE;
        }
        String s = age.trim();
        if (s.isEmpty() || s.equals("-") || s.equalsIgnoreCase("<none>")) {
            return Long.MAX_VALUE;
        }
        try {
            char unit = s.charAt(s.length() - 1);
            long n = Long.parseLong(s.substring(0, s.length() - 1).trim());
            return switch (unit) {
                case 'd' -> n * 86_400L;
                case 'h' -> n * 3_600L;
                case 'm' -> n * 60L;
                case 's' -> n;
                default -> Long.MAX_VALUE;
            };
        } catch (RuntimeException e) {
            return Long.MAX_VALUE;
        }
    }

    /** Preferred starting width per column; the constrained policy grows these to fill the table. */
    private double columnPrefWidth(String name) {
        return switch (name) {
            case "Image" -> 260;
            case "Name" -> 220;
            case "Node", "Hosts", "Volume", "Controlled By" -> 200;
            case "Ports" -> 170;
            case "Address", "Schedule" -> 150;
            case "Roles", "Version", "Cluster-IP", "StorageClass", "Last Schedule", "Access Modes" -> 140;
            case "Status", "Type", "Class", "IP" -> 120;
            case "Up-to-date", "Completions", "QoS" -> 100;
            case "Available", "Restarts", "Ready", "Desired", "Active", "Capacity", "Memory" -> 90;
            case "Suspend", "Data", "CPU", "Mem" -> 80;
            case "Age" -> 70;
            default -> 130;
        };
    }

    /** Floor width so narrow columns never collapse and "Name" never gets crushed. */
    private double columnMinWidth(String name) {
        return switch (name) {
            case "Name" -> 160;
            case "Image" -> 140;
            case "Node", "Ports", "Cluster-IP", "Roles", "Version", "Hosts", "Address",
                 "Controlled By", "IP" -> 100;
            case "Age" -> 56;
            default -> 70;
        };
    }

    /**
     * Hard ceiling per column. "Name" is capped so it can't balloon to fill the table; the leftover
     * space flows to free-text columns (Node, Ports, Roles) which have no cap.
     */
    private double columnMaxWidth(String name) {
        return switch (name) {
            case "Name" -> 260;
            case "Status", "Type" -> 140;
            case "IP" -> 170;
            case "QoS" -> 130;
            case "Ready", "Up-to-date", "Available", "Restarts", "CPU", "Memory", "Mem" -> 110;
            case "Age" -> 90;
            default -> Double.MAX_VALUE;
        };
    }

    /** Short, fixed-format columns read better centered; free-text columns stay left-aligned. */
    private boolean isCenteredColumn(String name) {
        return switch (name) {
            case "Ready", "Up-to-date", "Available", "Restarts", "Age", "Type", "Version",
                 "Desired", "Completions", "Active", "Suspend", "Data", "Capacity", "Last Schedule",
                 "CPU", "Memory", "Mem" -> true;
            default -> false;
        };
    }

    /** A table cell that draws the value as a coloured status chip. */
    private TableCell<List<String>, String> statusChipCell(int readyIdx) {
        return new TableCell<>() {
            @Override protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                getStyleClass().removeAll("chip", "chip-ok", "chip-warn", "chip-bad", "chip-neutral");
                if (empty || value == null) {
                    setText(null);
                } else {
                    setText(value);
                    getStyleClass().add("chip");
                    String cls = chipClassFor(value);
                    // "Running" with containers not ready (failing readiness probe) is not healthy.
                    if (readyIdx >= 0 && cls.equals("chip-ok") && value.equalsIgnoreCase("Running")
                            && getTableRow() != null && getTableRow().getItem() instanceof List<?> row
                            && readyIdx < row.size()) {
                        String ready = readyChipClass(String.valueOf(row.get(readyIdx)));
                        if (!ready.equals("chip-ok")) {
                            cls = ready;
                        }
                    }
                    getStyleClass().add(cls);
                }
            }
        };
    }

    /** "n/m" ready counts: green when all ready, amber when partly, red when none (neutral if m is 0). */
    private static String readyChipClass(String value) {
        String[] parts = value == null ? new String[0] : value.trim().split("/");
        if (parts.length != 2) {
            return "chip-neutral";
        }
        try {
            int have = Integer.parseInt(parts[0].trim());
            int want = Integer.parseInt(parts[1].trim());
            if (want == 0 || have >= want) {
                return want == 0 ? "chip-neutral" : "chip-ok";
            }
            return have == 0 ? "chip-bad" : "chip-warn";
        } catch (NumberFormatException e) {
            return "chip-neutral";
        }
    }

    /** The Ready column (e.g. 1/2) as a health-coloured chip. */
    private TableCell<List<String>, String> readyChipCell(int statusIdx) {
        return new TableCell<>() {
            @Override protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                getStyleClass().removeAll("chip", "chip-ok", "chip-warn", "chip-bad", "chip-neutral");
                if (empty || value == null) {
                    setText(null);
                } else {
                    setText(value);
                    getStyleClass().add("chip");
                    String cls = readyChipClass(value);
                    // Finished pods (Completed/Succeeded) legitimately show 0/n — don't flag them.
                    if (statusIdx >= 0 && getTableRow() != null && getTableRow().getItem() instanceof List<?> row
                            && statusIdx < row.size()) {
                        String st = String.valueOf(row.get(statusIdx)).toLowerCase();
                        if (st.contains("completed") || st.contains("succeeded")) {
                            cls = "chip-neutral";
                        }
                    }
                    getStyleClass().add(cls);
                }
            }
        };
    }

    private String chipClassFor(String value) {
        String v = value.toLowerCase();
        if (v.contains("running") || v.contains("ready") || v.contains("active") || v.contains("succeeded")
                || v.contains("complete") || v.contains("bound")) {
            return "chip-ok";
        }
        if (v.contains("pending") || v.contains("containercreating") || v.contains("terminating")) {
            return "chip-warn";
        }
        if (v.contains("fail") || v.contains("error") || v.contains("crash") || v.contains("notready")
                || v.contains("backoff") || v.contains("unknown") || v.contains("oom")
                || v.contains("evict") || v.contains("imagepull") || v.contains("errimage")
                || v.contains("lost")) {
            return "chip-bad";
        }
        return "chip-neutral";
    }

    private void renderHealthRing(HealthSummary summary) {
        healthRing.getChildren().clear();
        if (summary.total() == 0) {
            healthRing.getChildren().add(new Label("No pods in this namespace."));
            return;
        }
        PieChart chart = new PieChart();
        chart.setLegendVisible(false);
        chart.setLabelsVisible(false);
        chart.setPrefSize(140, 140);
        chart.setMaxSize(140, 140);
        chart.setStartAngle(90);

        summary.phaseCounts().forEach((phase, count) ->
                chart.getData().add(new PieChart.Data(phase, count)));

        // Colour each slice by phase health.
        chart.getData().forEach(d ->
                d.getNode().setStyle("-fx-pie-color: " + ringColorFor(d.getName()) + ";"));

        // Donut hole + total count in the middle.
        Circle hole = new Circle(34);
        hole.getStyleClass().add("ring-hole");
        Label total = new Label(String.valueOf(summary.total()));
        total.getStyleClass().add("ring-total");
        Label caption = new Label("pods");
        caption.getStyleClass().add("ring-caption");
        VBox center = new VBox(total, caption);
        center.setAlignment(Pos.CENTER);
        StackPane ring = new StackPane(chart, hole, center);

        VBox legend = new VBox(4);
        legend.setAlignment(Pos.CENTER_LEFT);
        summary.phaseCounts().forEach((phase, count) -> {
            Circle dot = new Circle(5);
            dot.setStyle("-fx-fill: " + ringColorFor(phase) + ";");
            Label l = new Label(phase + ": " + count);
            HBox row = new HBox(8, dot, l);
            row.setAlignment(Pos.CENTER_LEFT);
            legend.getChildren().add(row);
        });

        HBox card = new HBox(20, ring, legend);
        card.setAlignment(Pos.CENTER_LEFT);
        card.getStyleClass().add("card");
        card.setPadding(new Insets(12, 20, 12, 12));
        healthRing.getChildren().add(card);
    }

    private String ringColorFor(String phase) {
        String p = phase.toLowerCase();
        if (p.contains("not ready")) {
            return "#f97316"; // orange: running but not ready
        }
        if (p.contains("running") || p.contains("succeeded")) {
            return "#16a34a"; // green
        }
        if (p.contains("pending")) {
            return "#f59e0b"; // amber
        }
        if (p.contains("fail") || p.contains("unknown")) {
            return "#dc2626"; // red
        }
        return "#9ca3af"; // grey
    }

    /** Client-side filter across all columns of the current data. */
    /** Route the global search box to whichever item view is active. */
    private void onSearchChanged() {
        applyActiveFilter();
    }

    /** Re-run the active view's filter (resource table, Helm, Health or Events); no-op for non-list views. */
    private void applyActiveFilter() {
        switch (currentView) {
            case HELM -> helmApplyFilter();
            case HEALTH -> healthApplyFilter();
            case EVENTS -> eventsApplyFilter();
            case RESOURCE -> applyFilter();
            default -> updateFilterBar(); // TOPOLOGY / OVERVIEW: search doesn't apply
        }
    }

    private void applyFilter() {
        String q = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase();
        java.util.stream.Stream<List<String>> rows = currentData.rows().stream();
        // "Show pods" workload filter (a snapshot of owned pod names), ANDed with the text search.
        if (workloadPodFilter != null) {
            rows = rows.filter(row -> workloadPodFilter.contains(nameOfRow(row)));
        }
        if (!q.isEmpty()) {
            rows = rows.filter(row -> row.stream().anyMatch(c -> c != null && c.toLowerCase().contains(q)));
        }
        table.setItems(FXCollections.observableArrayList(rows.toList()));
        updateFilterBar();
    }

    private void healthApplyFilter() {
        String q = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase();
        List<HealthFinding> shown = q.isEmpty() ? healthAllFindings
                : healthAllFindings.stream()
                        .filter(h -> (h.severity() + " " + h.kind().label() + " " + h.name() + " "
                                + h.check() + " " + h.detail()).toLowerCase().contains(q))
                        .toList();
        healthTable.setItems(FXCollections.observableArrayList(shown));
        updateFilterBar();
    }

    private void eventsApplyFilter() {
        String q = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase();
        List<List<String>> shown = q.isEmpty() ? nsEventsAllRows
                : nsEventsAllRows.stream()
                        .filter(row -> row.stream().anyMatch(c -> c != null && c.toLowerCase().contains(q)))
                        .toList();
        nsEventsTable.setItems(FXCollections.observableArrayList(shown));
        updateFilterBar();
    }

    private void openSettings() {
        SettingsPanel.show(getScene() == null ? null : getScene().getWindow(), settings,
                () -> pool.submit(() -> settingsStore.save(settings)),
                this::applyOverviewMetricsSettings);
    }

    // --- async plumbing ---------------------------------------------------------------------

    /** Run a blocking service call off the FX thread and deliver the result back on it. */
    private <T> void runAsync(Supplier<T> work, Consumer<T> onSuccess) {
        Task<T> task = new Task<>() {
            @Override protected T call() {
                return work.get();
            }
        };
        task.setOnSucceeded(e -> onSuccess.accept(task.getValue()));
        task.setOnFailed(e -> {
            Throwable ex = task.getException();
            statusError(withForbiddenHint(ex != null ? ex.getMessage() : "unknown"));
        });
        pool.submit(task);
    }

    /** If a message looks like an RBAC denial, add a hint to set the namespace. */
    private String withForbiddenHint(String message) {
        String base = "Error: " + message;
        if (message != null && message.toLowerCase().contains("forbidden")) {
            return base + "  — if your token is namespace-scoped, type your namespace "
                    + "in the Namespace box and press Enter.";
        }
        return base;
    }

    /** Like {@link #runAsync} but for a mutation that returns nothing. */
    private void runAsyncVoid(Runnable work, Runnable onSuccess) {
        Task<Void> task = new Task<>() {
            @Override protected Void call() {
                work.run();
                return null;
            }
        };
        task.setOnSucceeded(e -> onSuccess.run());
        task.setOnFailed(e -> {
            Throwable ex = task.getException();
            statusError("Error: " + (ex != null ? ex.getMessage() : "unknown"));
        });
        pool.submit(task);
    }

    private void status(String message) {
        setStatus(message, false);
    }

    /** Show an error in the status bar, rendered prominently (red, bold) so it isn't missed. */
    private void statusError(String message) {
        setStatus(message, true);
    }

    private void setStatus(String message, boolean error) {
        Runnable apply = () -> {
            statusBar.setText(message);
            statusBar.pseudoClassStateChanged(ERROR_PSEUDO, error);
            // Errors would otherwise sit red in the bar forever; auto-reset to "Ready." after a pause.
            // Any newer status (incl. one from navigating to another view) restarts/cancels this.
            statusErrorClear.stop();
            if (error) {
                statusErrorClear.playFromStart();
            }
        };
        if (Platform.isFxApplicationThread()) {
            apply.run();
        } else {
            Platform.runLater(apply);
        }
    }

    /** A dashboard stat tile: a colored icon badge, a title, a big value, and a muted subtitle. */
    private static final class StatTile {
        final HBox box = new HBox(12);
        final Label value = new Label("—");
        final Label subtitle = new Label();

        StatTile(String title, String icon, String badgeClass) {
            Label badge = new Label(icon);
            badge.getStyleClass().addAll("stat-badge", badgeClass);

            Label titleLabel = new Label(title);
            titleLabel.getStyleClass().add("stat-title");
            value.getStyleClass().add("stat-value");
            subtitle.getStyleClass().add("stat-subtitle");

            VBox text = new VBox(1, titleLabel, value, subtitle);
            box.getChildren().setAll(badge, text);
            box.setAlignment(Pos.CENTER_LEFT);
            box.getStyleClass().add("stat-tile");
        }

        void set(String v, String sub) {
            value.setText(v);
            subtitle.setText(sub == null ? "" : sub);
        }

        /** Make the tile act as a button that navigates somewhere (adds a hand cursor + hover). */
        void onClick(Runnable action) {
            box.getStyleClass().add("stat-clickable");
            box.setOnMouseClicked(e -> action.run());
        }
    }

    private static ThreadFactory daemonThreads() {
        return r -> {
            Thread t = new Thread(r, "kubedesk-worker");
            t.setDaemon(true);
            return t;
        };
    }
}
