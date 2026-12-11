package net.minecraft.resources;

/** The 26.1 to 26.3 shape: conditions test with a registry info lookup. */
public final class RegistryOps {
    private RegistryOps() {}

    public interface RegistryInfoLookup {
        java.util.Optional<?> lookup(ResourceKey<?> registry);
    }
}
