// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.block;

import net.minecraft.core.Direction;
import net.minecraft.core.Position;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.world.level.block.state.properties.EnumProperty;

public class DispenserBlock extends Block {
    public static final EnumProperty<Direction> FACING = null;
    public static Position getDispensePosition(BlockSource source) { throw new UnsupportedOperationException(); }
}
