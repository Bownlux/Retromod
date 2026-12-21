/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.minecraft.world.level;

import fixture.V0Fixtures;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

public class Level {
    private final boolean clientSide;

    public Level(boolean clientSide) {
        this.clientSide = clientSide;
    }

    public boolean isClientSide() {
        return clientSide;
    }

    public void sendBlockUpdated(BlockPos pos, BlockState oldState, BlockState newState, int flags) {
        V0Fixtures.record("block update at " + pos + ", same state " + (oldState == newState));
    }
}
