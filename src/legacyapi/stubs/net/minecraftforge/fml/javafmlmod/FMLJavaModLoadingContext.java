// Compile-only stub of a Forge 26.2 host type for src/legacyapi; never packaged.
package net.minecraftforge.fml.javafmlmod;

import net.minecraftforge.eventbus.api.bus.BusGroup;
import net.minecraftforge.fml.ModLoadingContext;

public class FMLJavaModLoadingContext extends ModLoadingContext {
    FMLJavaModLoadingContext() { super(null); }

    public BusGroup getModBusGroup() { throw new UnsupportedOperationException(); }
}
