package net.fabricmc.fabric.api.networking.v1;

/** Compile only. */
public final class ServerLoginNetworking {
    private ServerLoginNetworking() {}

    @FunctionalInterface
    public interface LoginSynchronizer {
        void waitFor(java.util.concurrent.Future<?> future);
    }
}
