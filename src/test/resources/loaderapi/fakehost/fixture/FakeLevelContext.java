package fixture;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTranslucentRenderContext;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;

/** One context object for every phase, as Fabric API 26.4 passes it. */
public final class FakeLevelContext implements LevelSubmitContext, LevelTranslucentRenderContext {
    private final PoseStack poseStack = new PoseStack();
    private final ChunkSectionsToRender sections = new ChunkSectionsToRender();

    @Override public PoseStack poseStack() { return poseStack; }
    @Override public ChunkSectionsToRender sectionsToRender() { return sections; }
}
