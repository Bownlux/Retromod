package net.minecraft.world.attribute;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

public interface EnvironmentAttributeReader {
    @SuppressWarnings("unchecked")
    default <Value> Value getValue(EnvironmentAttribute<Value> attribute, BlockPos pos) {
        return attribute == EnvironmentAttributes.BED_RULE ? (Value) Level.BED_RULE : null;
    }
}
