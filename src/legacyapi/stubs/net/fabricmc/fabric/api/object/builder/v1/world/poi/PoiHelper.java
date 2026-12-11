// Compile-only stub of a Fabric API 26.1 to 26.3 type for src/legacyapi; 26.4 removed it; never packaged.
package net.fabricmc.fabric.api.object.builder.v1.world.poi;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public final class PoiHelper {
    public static PoiType register(Identifier id, int ticketCount, int searchDistance, Block... blocks) { throw new UnsupportedOperationException(); }
    public static PoiType register(Identifier id, int ticketCount, int searchDistance, Iterable<BlockState> states) { throw new UnsupportedOperationException(); }
}
