// Compile-only stub of a Forge 26.2 host type for src/legacyapi; never packaged.
package net.minecraftforge.fml;

public class ModLoadingContext {
    public ModLoadingContext() {}

    // Forge 26.4 builds a context over a container and dropped the static get().
    public ModLoadingContext(ModContainer container) {}

    public <T> T extension() { throw new UnsupportedOperationException(); }

    public static ModLoadingContext get() { throw new UnsupportedOperationException(); }

    public String getActiveNamespace() { throw new UnsupportedOperationException(); }

    public ModContainer getContainer() { throw new UnsupportedOperationException(); }
}
