// Compile-only stub of a 26.1 to 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.client.renderer.texture;

import net.minecraft.resources.Identifier;

public class TextureManager {
    private TextureManager() {}
    // 1.20 to 1.21.1.
    public void bindForSetup(net.minecraft.resources.ResourceLocation location) { throw new UnsupportedOperationException(); }
    public void register(Identifier location, AbstractTexture texture) { throw new UnsupportedOperationException(); }
    public AbstractTexture getTexture(Identifier location) { throw new UnsupportedOperationException(); }
    // 26.4
    public void registerProvider(Identifier location, TextureProvider<?, ?> provider) { throw new UnsupportedOperationException(); }
    public void release(Identifier location) { throw new UnsupportedOperationException(); }
}
