// Compile-only stub of a 26.1 to 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.client.resources.model.sprite;

import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.Identifier;

public class AtlasManager {
    public TextureAtlas getAtlasOrThrow(Identifier atlas) { throw new UnsupportedOperationException(); }
    public net.minecraft.client.renderer.texture.TextureAtlasSprite get(SpriteId sprite) { throw new UnsupportedOperationException(); }
    // 26.4.
    public void tick() { throw new UnsupportedOperationException(); }
}
