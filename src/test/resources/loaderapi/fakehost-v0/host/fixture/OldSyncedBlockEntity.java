/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package fixture;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** An old mod block entity with its own client tag methods, as BlockEntityClientSerializable required. */
public class OldSyncedBlockEntity extends BlockEntity {
    public OldSyncedBlockEntity(Level level, BlockPos pos, BlockState state) {
        super(level, pos, state);
    }

    public Object toClientTag(Object tag) {
        V0Fixtures.record("toClientTag " + tag);
        return tag;
    }

    public void fromClientTag(Object tag) {
        V0Fixtures.record("fromClientTag " + tag);
    }
}
