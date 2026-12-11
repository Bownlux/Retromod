// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.phys;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

public class BlockHitResult extends HitResult {
    public BlockHitResult(Vec3 location, net.minecraft.core.Direction direction, net.minecraft.core.BlockPos pos, boolean inside) {
        throw new UnsupportedOperationException();
    }
    // The host's codec reads any netty ByteBuf, which FriendlyByteBuf is.
    public static final StreamCodec<? super FriendlyByteBuf, BlockHitResult> STREAM_CODEC = null;
}
