// Compile-only stub of a 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.gui.components.debug;

import net.minecraft.resources.Identifier;

public interface DebugScreenDisplayer {
    void addToGroup(Identifier group, java.util.Collection<String> lines);
    // 26.4 names a group object where 26.3 named an id.
    void addToGroup(DebugGroup group, java.util.Collection<String> lines);
    void addToGroup(DebugGroup group, String line);
}
