/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.probe;

/** Counts the runs of the test mod's hooks on methods a newer host moved to another class. */
public final class MovedHookProbe {

    /** How many times the hook on a snowball's status handler has run. */
    public static int snowballStatus;

    /** How many times the hook on the crash report's block details has run. */
    public static int blockDetails;

    private MovedHookProbe() {}
}
