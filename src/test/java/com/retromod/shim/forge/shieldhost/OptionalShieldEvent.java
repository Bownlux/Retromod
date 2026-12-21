/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.forge.shieldhost;

import java.util.Optional;

/** NeoForge 26.4.0.34 and 26.4.1's LivingShieldBlockEvent: the blocked amount arrives as an Optional. */
public class OptionalShieldEvent {
    public final LivingEntity entity;
    public final DamageContainer container;
    public final Optional<Float> blockedAmount;
    private int shieldDamage = -1;
    private boolean blocked;

    public OptionalShieldEvent(LivingEntity entity, DamageContainer container, Optional<Float> blockedAmount, boolean blocked) {
        this.entity = entity;
        this.container = container;
        this.blockedAmount = blockedAmount;
        this.blocked = blocked;
    }

    public int shieldDamage() {
        return shieldDamage;
    }

    public void setShieldDamage(int amount) {
        shieldDamage = amount;
    }

    public boolean getBlocked() {
        return blocked;
    }

    public void setBlocked(boolean blocked) {
        this.blocked = blocked;
    }
}
