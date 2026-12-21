package net.fabricmc.fabric.api.resource.conditions.v1;

import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import net.minecraft.resources.RegistryOps;

/** The 26.1 to 26.3 shape. The codec knows two test conditions: test:pass and test:fail. */
public interface ResourceCondition {
    Codec<ResourceCondition> CODEC = new Codec<>() {
        @Override
        public <T> DataResult<ResourceCondition> parse(DynamicOps<T> ops, T input) {
            String id = ((JsonObject) input).get("condition").getAsString();
            if (!ResourceConditions.KNOWN.contains(id)) return DataResult.error("Unknown condition " + id);
            boolean passes = id.equals("test:pass");
            return DataResult.success(new ResourceCondition() {
                @Override
                public ResourceConditionType<?> getType() {
                    return null;
                }

                @Override
                public boolean test(RegistryOps.RegistryInfoLookup registryInfo) {
                    return passes;
                }
            });
        }
    };

    ResourceConditionType<?> getType();

    boolean test(RegistryOps.RegistryInfoLookup registryInfo);
}
