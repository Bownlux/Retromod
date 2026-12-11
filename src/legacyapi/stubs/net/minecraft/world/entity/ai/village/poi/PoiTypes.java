// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.world.entity.ai.village.poi;

import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.state.BlockState;

public class PoiTypes {
    // Private in 26.4's jar; Fabric API 26.4's transitive access widener makes it public.
    public static Holder<PoiType> register(ResourceKey<PoiType> key, Set<BlockState> states, int ticketCount, int searchDistance) { throw new UnsupportedOperationException(); }
}
