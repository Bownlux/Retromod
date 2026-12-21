/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.probe;

/** Counts the runs of the test mod's call-wrapping mixins, so a case can tell a wrap applied. */
public final class WrappedCallProbe {

    /** How many times the wrap of Item's tool check in ItemStack has run. */
    public static int toolChecks;

    private WrappedCallProbe() {}
}
