// Compile-only stub of a 1.21.11 to 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.attribute;

// A record on the host; 26.3 replaced explodes() with destroyOnUse() and destroyOnLeave().
public final class BedRule {
    public Rule canSetSpawn() { throw new UnsupportedOperationException(); }
    public boolean destroyOnUse() { throw new UnsupportedOperationException(); }
    public boolean canSleep(net.minecraft.world.level.Level level) { throw new UnsupportedOperationException(); }

    public enum Rule { ALWAYS, WHEN_DARK, NEVER }
}
