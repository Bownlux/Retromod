// Compile-only stub of a NeoForge 26.4 host type for src/legacyapi; never packaged.
package net.neoforged.neoforge.fluids;

import java.util.function.Function;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;

public final class FluidInteractionRegistry {
    public static void addInteraction(Fluid source, InteractionInformation interaction) { throw new UnsupportedOperationException(); }

    // A record on the host.
    public static final class InteractionInformation {
        public InteractionInformation(Fluid type, BlockState state) { throw new UnsupportedOperationException(); }
        public InteractionInformation(Fluid type, Function<FluidState, BlockState> state) { throw new UnsupportedOperationException(); }
    }
}
