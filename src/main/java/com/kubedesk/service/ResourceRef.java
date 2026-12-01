package com.kubedesk.service;

/**
 * The identity of one Kubernetes resource: which cluster context, namespace, kind and name.
 *
 * <p>Actions take one of these, captured at the moment of the click, instead of reading the
 * namespace selector later — so an action can never run against a different namespace than the row
 * it was started from (even in the combined multi-namespace views, or after the selector changes).
 *
 * @param namespace the resource's namespace, or "" for cluster-scoped kinds
 */
public record ResourceRef(String context, String namespace, ResourceKind kind, String name) {

    public ResourceRef {
        namespace = namespace == null ? "" : namespace;
    }

    /** "ns/name" for namespaced resources, else just the name. */
    public String display() {
        return namespace.isEmpty() ? name : namespace + "/" + name;
    }
}
