// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.renderer.texture;

import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;
import java.nio.file.Path;

public interface TextureProvider<R extends TextureProvider.IntermediaryResources, H extends TextureHandle> {
    R prepareState(ResourceManager manager, Identifier id) throws IOException;
    R missingState();
    H createTexture(R resources, Identifier id);
    void dumpContents(Identifier id, Path dir, H handle) throws IOException;
    void releaseTexture(H handle);

    interface IntermediaryResources extends com.mojang.renderpearl.util.UncheckedAutoCloseable {
    }
}
