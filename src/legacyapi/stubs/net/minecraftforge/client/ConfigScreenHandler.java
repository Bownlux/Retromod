// Compile-only stub of a Forge 26.4 host type for src/legacyapi; never packaged.
package net.minecraftforge.client;

import java.util.function.BiFunction;
import java.util.function.Function;
import net.minecraftforge.fml.ModLoadingContext;

public class ConfigScreenHandler {
    public static final class ConfigScreenFactory {
        private ConfigScreenFactory() {}

        public static void register(ModLoadingContext context, Function<?, ?> factory) { throw new UnsupportedOperationException(); }

        public static void register(ModLoadingContext context, BiFunction<?, ?, ?> factory) { throw new UnsupportedOperationException(); }
    }
}
