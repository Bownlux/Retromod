package net.fabricmc.fabric.api.client.rendering.v1.level;

import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;

public interface LevelTerrainRenderContext extends AbstractLevelRenderContext {
    ChunkSectionsToRender sectionsToRender();
}
