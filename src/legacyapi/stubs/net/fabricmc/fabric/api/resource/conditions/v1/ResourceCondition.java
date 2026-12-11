// Compile-only stub of a Fabric API 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.resource.conditions.v1;

import com.mojang.serialization.Codec;

// test is left out: it takes a RegistryOps.RegistryInfoLookup on 26.1 to 26.3 and a HolderGetter.Provider on 26.4.
public interface ResourceCondition {
    Codec<ResourceCondition> CODEC = null;
    ResourceConditionType<?> getType();
}
