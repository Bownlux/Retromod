package com.mojang.brigadier.builder;

import java.util.function.Predicate;

public abstract class ArgumentBuilder<S, T extends ArgumentBuilder<S, T>> {
    private static final Predicate<Object> DEFAULT = s -> true;
    @SuppressWarnings("unchecked")
    private Predicate<S> requirement = (Predicate<S>) DEFAULT;
    // Set by Commands, as Fabric API 0.169's CommandsMixin sets its validator on the builders Commands makes.
    private boolean serverTree;
    protected abstract T getThis();
    public T requires(Predicate<S> requirement) {
        if (serverTree && requirement != DEFAULT
                && !(requirement instanceof net.minecraft.server.permissions.PermissionProviderCheck)) {
            throw new UnsupportedOperationException("Unsupported permission check " + requirement);
        }
        this.requirement = requirement;
        return getThis();
    }
    public Predicate<S> getRequirement() { return requirement; }
    public T forServerTree() { serverTree = true; return getThis(); }
}
