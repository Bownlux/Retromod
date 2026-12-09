/*
 * Retromod Test Mod (NeoForge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.neoforge;

/** Added by the grown-shadow mixins, so a case can tell they applied and run the old shadows through them (#443). */
public interface GrownShadowProbe {

    /** The value of the old no-argument shadow the mixin declares. */
    double retromod$oldShadowValue();
}
