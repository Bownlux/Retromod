// Compile-only stub of a Fabric API 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.biome.v1;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.attribute.EnvironmentAttribute;

public interface BiomeModificationContext {
    AttributesContext getAttributes();

    interface GenerationSettingsContext {
        void addCarver(ResourceKey<?> carver);
        boolean removeCarver(ResourceKey<?> carver);
    }

    interface AttributesContext {
        <T> void set(EnvironmentAttribute<T> attribute, T value);
    }

    interface EffectsContext {}

    interface WeatherContext {
        void setPrecipitation(boolean hasPrecipitation);
    }
}
