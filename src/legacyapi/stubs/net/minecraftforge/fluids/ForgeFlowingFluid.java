// Compile-only stub of a Forge 26.4 host type for src/legacyapi; never packaged.
// On the host it is a FlowingFluid and so a Fluid. The stub leaves that out, so a subclass can declare 26.4's
// getBucket() beside the 26.3 Fluid stub's.
package net.minecraftforge.fluids;

import java.util.function.Supplier;
import net.minecraft.world.level.material.Fluid;

public class ForgeFlowingFluid {
    public ForgeFlowingFluid(Fluid.Properties fluidProperties, Properties properties) { throw new UnsupportedOperationException(); }

    public static class Properties {
        public Properties(Supplier<?> fluidType) { throw new UnsupportedOperationException(); }

        public Properties block(Supplier<?> block) { throw new UnsupportedOperationException(); }

        public Properties slopeFindDistance(int distance) { throw new UnsupportedOperationException(); }

        public Properties levelDecreasePerBlock(int decrease) { throw new UnsupportedOperationException(); }

        public Properties explosionResistance(float resistance) { throw new UnsupportedOperationException(); }

        public Properties tickRate(int rate) { throw new UnsupportedOperationException(); }
    }
}
