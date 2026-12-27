package com.kubedesk.ui;

import io.fabric8.kubernetes.api.model.Config;
import io.fabric8.kubernetes.api.model.NamedContext;
import io.fabric8.kubernetes.client.internal.KubeConfigUtils;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;

/**
 * Makes plain {@code kubectl} in the Terminal mode follow the context and namespace picked in KubeDesk,
 * without touching the user's kubeconfig.
 *
 * <p>The terminal's {@code KUBECONFIG} is {@code <overlay><sep><user's kubeconfig>}. kubectl merges the
 * files and the <em>first</em> file to set a value wins, so this small overlay — which holds only
 * {@code current-context} and that one context entry (same cluster/user, KubeDesk's namespace) —
 * overrides the selection while clusters, users and credentials still come from the user's file.
 * kubectl reads the files on every run, so {@link #write} re-targets an already-open shell.
 *
 * <p>The overlay carries names only, no credentials.
 */
final class KubeconfigOverlay implements AutoCloseable {

    private final Path file;
    private String written; // last content, to skip identical rewrites

    KubeconfigOverlay() throws IOException {
        Path f;
        try {
            f = Files.createTempFile("kubedesk-kubeconfig-", ".yaml",
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        } catch (UnsupportedOperationException e) { // Windows: no POSIX permissions (the user's temp is private)
            f = Files.createTempFile("kubedesk-kubeconfig-", ".yaml");
        }
        this.file = f;
        f.toFile().deleteOnExit();
    }

    Path path() {
        return file;
    }

    /**
     * Point the overlay at {@code context} (null = the kubeconfig's current-context) and {@code namespace}
     * (null/blank = the context's own namespace). Returns the effective context name, or null when it
     * couldn't be resolved — the overlay is then emptied so kubectl falls back to the user's file.
     */
    String write(File kubeconfig, String context, String namespace) {
        String target = null;
        String content = "apiVersion: v1\nkind: Config\n";
        try {
            if (kubeconfig != null && kubeconfig.isFile()) {
                Config kc = KubeConfigUtils.parseConfig(kubeconfig);
                String name = context == null || context.isBlank() ? kc.getCurrentContext() : context;
                NamedContext nc = name == null || kc.getContexts() == null ? null : kc.getContexts().stream()
                        .filter(c -> name.equals(c.getName()))
                        .findFirst().orElse(null);
                if (nc != null && nc.getContext() != null) {
                    target = nc.getName();
                    String ns = namespace == null || namespace.isBlank() ? nc.getContext().getNamespace() : namespace;
                    content += "current-context: " + q(nc.getName()) + "\n"
                            + "contexts:\n"
                            + "- name: " + q(nc.getName()) + "\n"
                            + "  context:\n"
                            + "    cluster: " + q(nc.getContext().getCluster()) + "\n"
                            + "    user: " + q(nc.getContext().getUser()) + "\n"
                            + (ns == null || ns.isBlank() ? "" : "    namespace: " + q(ns) + "\n");
                }
            }
        } catch (Exception e) {
            target = null; // unreadable kubeconfig: leave kubectl to its own discovery
        }
        if (!content.equals(written)) {
            try {
                replace(content);
                written = content;
            } catch (IOException ignored) {
                // best effort; the previous target stays in place
            }
        }
        return target;
    }

    /**
     * Write-then-move so a kubectl starting mid-write never sees half a file. Windows may refuse to
     * replace a file another process (kubectl) has open; fall back to a plain rewrite then.
     */
    private void replace(String content) throws IOException {
        Path tmp = Files.createTempFile(file.getParent(), "kubedesk-kubeconfig-", ".tmp");
        try {
            Files.writeString(tmp, content, StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.writeString(file, content, StandardCharsets.UTF_8);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /** YAML double-quoted scalar (JSON-compatible escaping). */
    private static String q(String s) {
        if (s == null) {
            return "\"\"";
        }
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    @Override
    public void close() {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // deleteOnExit is the fallback
        }
    }
}
