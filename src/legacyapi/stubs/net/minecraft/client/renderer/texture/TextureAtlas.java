// Compile-only stub of a 26.1 to 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.client.renderer.texture;

import net.minecraft.resources.Identifier;

public class TextureAtlas extends AbstractTexture {
    public static final Identifier LOCATION_BLOCKS = null;
    public TextureAtlas(Identifier location) { throw new UnsupportedOperationException(); }
    // 26.4.
    public TextureAtlas(TextureManager textureManager, Identifier location) { throw new UnsupportedOperationException(); }
    public void upload(SpriteLoader.Preparations preparations) { throw new UnsupportedOperationException(); }
    public TextureAtlasSprite getSprite(Identifier location) { throw new UnsupportedOperationException(); }
    public void clearTextureData() { throw new UnsupportedOperationException(); }
    public void cycleAnimationFrames() { throw new UnsupportedOperationException(); }
    public Identifier location() { throw new UnsupportedOperationException(); }
    public void close() { throw new UnsupportedOperationException(); }
}
