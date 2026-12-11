// Compile-only stub of a Fabric API 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.entity.event.v1;

import net.minecraft.world.entity.ConversionParams;
import net.minecraft.world.entity.Mob;

public final class ServerLivingEntityEvents {
    private ServerLivingEntityEvents() {}

    public interface MobConversion {
        void onConversion(Mob previous, Mob converted, ConversionParams conversionContext);
    }
}
