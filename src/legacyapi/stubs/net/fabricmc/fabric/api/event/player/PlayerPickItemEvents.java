// Compile-only stub of a Fabric API 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.event.player;

import net.fabricmc.fabric.api.event.Event;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

public final class PlayerPickItemEvents {
    public static final Event<PickItemFromBlock> BLOCK = null;
    public static final Event<PickItemFromEntity> ENTITY = null;
    private PlayerPickItemEvents() {}

    public interface PickItemFromBlock {
        ItemStack onPickItemFromBlock(ServerPlayer player, BlockPos pos, BlockState state, boolean requestIncludeData);
    }

    public interface PickItemFromEntity {
        ItemStack onPickItemFromEntity(ServerPlayer player, Entity entity, boolean requestIncludeData);
    }
}
