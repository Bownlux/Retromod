/*
 * Retromod Test Mod (Forge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.forge;

import com.mojang.serialization.Codec;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraftforge.common.world.ModifiableStructureInfo;
import net.minecraftforge.common.world.StructureModifier;

/** Alex's Mobs and L_Ender's Cataclysm add structure spawns from a structure modifier of their own in the ADD phase. */
final class StructurePhaseCase {

    private StructurePhaseCase() {}

    /** Names the phase and the spawn builders, as the mods' modifiers do. */
    static final class PhaseModifier implements StructureModifier {
        boolean reachedAdd;

        @Override
        public void modify(Holder<Structure> structure, Phase phase, ModifiableStructureInfo.StructureInfo.Builder builder) {
            if (phase != Phase.ADD) return;
            reachedAdd = true;
            if (builder != null) builder.getStructureSettings().getOrAddSpawnOverrides(MobCategory.MONSTER);
        }

        @Override
        public Codec<? extends StructureModifier> codec() {
            return Codec.unit(this);
        }
    }

    /** The phase constants link and the modifier runs its ADD branch. */
    static boolean phaseLinks() {
        PhaseModifier modifier = new PhaseModifier();
        modifier.modify(null, StructureModifier.Phase.ADD, null);
        return modifier.reachedAdd && StructureModifier.Phase.values().length == 5;
    }
}
