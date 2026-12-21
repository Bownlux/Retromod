// Compile-only stub of a 1.21.11 to 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.client;

import com.mojang.blaze3d.platform.InputConstants;

public class KeyMapping {
    public void setKey(InputConstants.Key key) { throw new UnsupportedOperationException(); }
    // 26.3 and 26.4.
    public boolean matchesMouse(net.minecraft.client.input.MouseButtonEvent event) { throw new UnsupportedOperationException(); }
}
