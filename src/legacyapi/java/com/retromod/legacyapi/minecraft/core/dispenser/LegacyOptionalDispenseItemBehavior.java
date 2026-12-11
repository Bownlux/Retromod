/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.core.dispenser;

import net.minecraft.core.dispenser.BlockSource;

/** 26.3's {@code OptionalDispenseItemBehavior}: the click on success and the failure click otherwise; it links only on 26.4 and newer. */
public abstract class LegacyOptionalDispenseItemBehavior extends LegacyDefaultDispenseItemBehavior {

    static final int FAILURE_SOUND = 1001;

    private boolean success = true;

    public LegacyOptionalDispenseItemBehavior() {}

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    @Override
    protected void playSound(BlockSource source) {
        source.level().levelEvent(success ? DISPENSE_SOUND : FAILURE_SOUND, source.pos(), 0);
    }
}
