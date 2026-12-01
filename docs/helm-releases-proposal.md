# Proposal: Helm releases in KubeDesk

Status: draft · Target: a future release (not scheduled) · Author: (KubeDesk)

## Summary

Add a read-only **Helm** view that lists releases and their revision history ("changes"),
with per-revision values, rendered manifest, notes, and a diff between revisions. It reuses
the existing table + details-tab scaffolding and needs **no `helm` CLI** — all the data is
already in the cluster.

## Why it fits without the Helm CLI

Helm 3 persists each release *revision* in the cluster as a `Secret`:

- Name: `sh.helm.release.v1.<release>.v<n>`
- Type: `helm.sh/release.v1`
- Labels: `owner=helm`, `name=<release>`, `version=<n>`, `status=<status>`
- Namespace: the release's namespace (Helm's default storage backend)

The Secret's `release` field is `base64( gzip( base64( JSON ) ) )`. Decoded, the JSON gives
exactly what `helm` surfaces:

- `name`, `namespace`, `version` (revision number)
- `info`: `status` (`deployed` / `superseded` / `failed` / `pending-*`), `first_deployed`,
  `last_deployed`, and `description` — e.g. *"Install complete"*, *"Upgrade complete"*,
  *"Rollback to 2"*. **This description is the human-readable "what changed".**
- `chart`: chart name, chart version, `appVersion`
- `config`: user-supplied values
- `manifest`: the rendered manifest (YAML)
- `notes`: NOTES.txt

A release's history is simply all Secrets sharing `name=<release>`, one per revision.

fabric8 can list these with a label selector (`owner=helm`) and decode them in-process.

## UX

### Placement

A new sidebar section **Helm → Releases** (its own section; cleanest mental model and keeps it
out of the Kubernetes-native kinds). Because Helm releases aren't a Kubernetes API resource, this
needs a dedicated service path rather than the generic `listResource` lister, but it can still
render through the same table component.

### Releases table

Columns: `Name · Namespace · Revision · Status · Chart · App version · Updated`.
Status uses the existing traffic-light scale: `deployed` green, `superseded`/`pending` muted,
`failed` red. (Shows only the latest revision per release.)

### Details panel (reuses the tabbed details pattern)

- **Overview** — status, chart + appVersion, first/last deployed, latest description.
- **History** — one row per revision: `rev · status · updated · chart ver · description`.
  This is the changes view. Selecting two revisions diffs their **manifests** and **values**
  (reuse the YAML viewer; side-by-side or unified).
- **Values** — user-supplied values as YAML.
- **Manifest** — rendered manifest (reuse the existing YAML tab/highlighter).
- **Notes** — NOTES.txt.

## Scope

### v1 (read-only)

- List releases (latest revision per release) across the selected namespace / all namespaces.
- History tab with every revision and its description.
- Values / Manifest / Notes viewers.
- Diff between two revisions (manifest + values).

### Deferred (write tier, behind in-UI confirmation)

- **Rollback** to a revision, **uninstall**, **upgrade**. Rollback is mechanically small (write a
  new release Secret + reconcile workloads) but destructive — it belongs with the parked
  MCP-write / prod-guardrails work, never in the read-only cut.

## Implementation sketch

Service (`ClusterService` + `Fabric8ClusterService`):

- `List<HelmRelease> listHelmReleases(String context, String namespace)` — latest revision each.
- `List<HelmRelease> helmHistory(String context, String namespace, String release)` — all revisions.
- Decode helper: `base64 → gunzip → base64 → JSON` (Helm double-encodes); parse with the JSON
  lib already on the classpath. Guard for non-Helm secrets and malformed payloads.

DTO (`Dtos`):

- `HelmRelease(name, namespace, revision, status, chartName, chartVersion, appVersion,
  lastDeployed, description, valuesYaml, manifestYaml, notes)`.

UI (`MainView`):

- A Helm entry in the sidebar; a Helm-specific list loader + details tabs (History / Values /
  Manifest / Notes), reusing the table and YAML viewer.
- Revision diff: reuse/extend the YAML viewer for a two-revision compare.

## Risks / notes

- Only Helm's default **Secret** storage backend is covered. Legacy ConfigMap storage and custom
  backends are out of scope (rare in Helm 3).
- Large releases have large manifests — render lazily per tab (as resource YAML already is).
- Cluster-wide listing needs secret-read RBAC; a namespace-scoped token lists only its namespace
  (consistent with the rest of the app, which fails open / scopes to the namespace box).

## Open questions

- Own sidebar section vs. folded into an existing one (proposal: own section).
- Revision diff in v1 vs. fast-follow (proposal: v1).
- Live-watch Helm secrets so new revisions appear without refresh (nice-to-have; the app already
  has a watch mechanism for other kinds).
