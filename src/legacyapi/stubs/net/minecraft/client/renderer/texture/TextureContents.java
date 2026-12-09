// Compile-only stub of a 26.x host type for src/legacyapi; never packaged.
package net.minecraft.client.renderer.texture;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceProvider;

import java.io.IOException;

public final class TextureContents implements TextureProvider.IntermediaryResources {
    private TextureContents() {}
    public static TextureContents load(ResourceProvider provider, Identifier id) throws IOException { throw new UnsupportedOperationException(); }
    public static TextureContents createMissing() { throw new UnsupportedOperationException(); }
    public NativeImage image() { throw new UnsupportedOperationException(); }
    @Override public void close() { throw new UnsupportedOperationException(); }
}
