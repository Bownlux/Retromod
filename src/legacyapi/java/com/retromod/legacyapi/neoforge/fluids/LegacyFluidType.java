/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.fluids;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.BlockAndLightGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.SoundAction;
import net.neoforged.neoforge.common.extensions.IFluidExtension;
import net.neoforged.neoforge.common.util.Lazy;
import net.neoforged.neoforge.fluids.FluidStack;

/** NeoForge 26.3's {@code FluidType}, which 26.4 folded into each fluid's own properties. */
public class LegacyFluidType {

    public static final int BUCKET_VOLUME = 1000;
    // 26.3 counted its fluid types; on 26.4 each fluid carries its own settings, so the fluid count stands in.
    public static final Lazy<Integer> SIZE = Lazy.of(() -> BuiltInRegistries.FLUID.size());

    protected final Map<SoundAction, SoundEvent> sounds;
    private final Properties properties;
    private final List<Fluid> fluids = new ArrayList<>();
    // Set when a register builds the type, or for a type read from a host fluid.
    private volatile Identifier id;
    private final Fluid hostFluid;

    public LegacyFluidType(Properties properties) {
        this(properties, null);
    }

    LegacyFluidType(Properties properties, Fluid hostFluid) {
        this.properties = properties;
        this.sounds = new HashMap<>(properties.sounds);
        this.hostFluid = hostFluid;
    }

    void bindId(Identifier id) {
        if (this.id == null) this.id = id;
    }

    Identifier id() {
        return id;
    }

    Properties properties() {
        return properties;
    }

    // Each 26.4 fluid built from this type, the source form first, as the client extension and interaction calls need them.
    void addFluid(Fluid fluid) {
        synchronized (fluids) {
            if (!fluids.contains(fluid)) fluids.add(fluid);
        }
    }

    /** The 26.4 fluids that stand for this type: the host fluid it was read from, or the ones built from it. */
    List<Fluid> fluids() {
        if (hostFluid != null) return List.of(hostFluid);
        boolean unbound;
        synchronized (fluids) {
            unbound = fluids.isEmpty();
        }
        // No flowing fluid was built from it, so look for fluids that name it through their own getFluidType().
        if (unbound) LegacyFluidTypes.bindOwnFluids();
        synchronized (fluids) {
            return List.copyOf(fluids);
        }
    }

    public Component getDescription() {
        return Component.translatable(getDescriptionId());
    }

    public String getDescriptionId() {
        if (properties.descriptionId != null) return properties.descriptionId;
        Identifier known = id;
        if (known == null) return "fluid_type.unregistered";
        return "fluid_type." + known.getNamespace() + "." + known.getPath().replace('/', '.');
    }

    public int getLightLevel() {
        return properties.lightLevel;
    }

    public int getDensity() {
        return properties.density;
    }

    public int getTemperature() {
        return properties.temperature;
    }

    public int getViscosity() {
        return properties.viscosity;
    }

    public Rarity getRarity() {
        return properties.rarity;
    }

    public SoundEvent getSound(SoundAction action) {
        return sounds.get(action);
    }

    public double motionScale(Entity entity) {
        return properties.motionScale;
    }

    public boolean canPushEntity(Entity entity) {
        return properties.canPushEntity;
    }

    public boolean canSwim(Entity entity) {
        return properties.canSwim;
    }

    public float getFallDistanceModifier(Entity entity) {
        return properties.fallDistanceModifier;
    }

    public boolean canExtinguish(Entity entity) {
        return properties.canExtinguish;
    }

    public boolean canDrownIn(LivingEntity entity) {
        return properties.canDrown;
    }

    public boolean supportsBoating(AbstractBoat boat) {
        return properties.supportsBoating;
    }

    public boolean supportsBoating(FluidState state, AbstractBoat boat) {
        return supportsBoating(boat);
    }

    public boolean canRideVehicleUnder(Entity vehicle, Entity rider) {
        return true;
    }

    public boolean canHydrate(Entity entity) {
        return properties.canHydrate;
    }

    public SoundEvent getSound(Entity entity, SoundAction action) {
        return getSound(action);
    }

    public boolean canExtinguish(FluidState state, BlockGetter getter, BlockPos pos) {
        return properties.canExtinguish;
    }

    public boolean canConvertToSource(FluidState state, LevelReader reader, BlockPos pos) {
        return properties.canConvertToSource;
    }

    public PathType getBlockPathType(FluidState state, BlockGetter level, BlockPos pos, Mob mob, boolean canFluidLog) {
        return properties.pathType;
    }

    public PathType getAdjacentBlockPathType(FluidState state, BlockGetter level, BlockPos pos, Mob mob, PathType original) {
        return properties.adjacentPathType;
    }

    public SoundEvent getSound(LivingEntity entity, BlockGetter getter, BlockPos pos, SoundAction action) {
        return getSound(action);
    }

    /** The 1.21.1 and older form, which took a player; 26.3 had already widened it, so old calls had no target there. */
    public SoundEvent getSound(Player player, BlockGetter getter, BlockPos pos, SoundAction action) {
        return getSound((LivingEntity) player, getter, pos, action);
    }

    public boolean canHydrate(FluidState state, BlockGetter getter, BlockState source, BlockPos pos) {
        return properties.canHydrate;
    }

    public int getLightLevel(FluidState state, BlockAndLightGetter getter, BlockPos pos) {
        return getLightLevel();
    }

    public int getDensity(FluidState state, BlockAndLightGetter getter, BlockPos pos) {
        return getDensity();
    }

    public int getTemperature(FluidState state, BlockAndLightGetter getter, BlockPos pos) {
        return getTemperature();
    }

    public int getViscosity(FluidState state, BlockAndLightGetter getter, BlockPos pos) {
        return getViscosity();
    }

    public boolean getIsWaterLike() {
        return properties.isWaterLike;
    }

    public boolean canConvertToSource(FluidStack stack) {
        return properties.canConvertToSource;
    }

    public SoundEvent getSound(FluidStack stack, SoundAction action) {
        return getSound(action);
    }

    public Component getDescription(FluidStack stack) {
        return getDescription();
    }

    public String getDescriptionId(FluidStack stack) {
        return getDescriptionId();
    }

    public boolean canHydrate(FluidStack stack) {
        return properties.canHydrate;
    }

    public int getLightLevel(FluidStack stack) {
        return getLightLevel();
    }

    public int getDensity(FluidStack stack) {
        return getDensity();
    }

    public int getTemperature(FluidStack stack) {
        return getTemperature();
    }

    public int getViscosity(FluidStack stack) {
        return getViscosity();
    }

    public Rarity getRarity(FluidStack stack) {
        return getRarity();
    }

    public final boolean isAir() {
        return hostFluid != null && hostFluid.defaultFluidState().isEmpty();
    }

    public final boolean isVanilla() {
        return hostFluid != null && properties.vanilla;
    }

    /** The filled bucket of the type's first fluid, which 26.4 answers per fluid. */
    public ItemStack getBucket(FluidStack stack) {
        List<Fluid> known = fluids();
        if (known.isEmpty()) return ItemStack.EMPTY;
        return ((IFluidExtension) (Object) known.get(0)).getBucket(stack);
    }

    public final boolean isLighterThanAir() {
        return getDensity() <= 0;
    }

    /** The drip a pointed dripstone makes with this type above it, from {@code addDripstoneDripping}, or null. */
    public DripstoneDripInfo getDripInfo() {
        if (properties.dripParticle == null) return null;
        return new DripstoneDripInfo(properties.dripChance, properties.dripParticle, properties.dripCauldron);
    }

    // 26.4 asks each fluid the questions below, so the type's first fluid answers them, as it does for the bucket.

    public boolean move(LivingEntity entity, Vec3 movement, double gravity) {
        IFluidExtension first = firstFluid();
        return first != null && first.move(entity, movement, gravity);
    }

    public void setItemMovement(ItemEntity entity) {
        IFluidExtension first = firstFluid();
        if (first != null) first.setItemMovement(entity);
    }

    public boolean handleCauldronDrip(Fluid fluid, Level level, BlockPos pos) {
        IFluidExtension first = firstFluid();
        return first != null && first.handleCauldronDrip(fluid, level, pos);
    }

    public boolean isVaporizedOnPlacement(Level level, BlockPos pos, FluidStack stack) {
        IFluidExtension first = firstFluid();
        return first != null && first.isVaporizedOnPlacement(level, pos, stack);
    }

    public void onVaporize(LivingEntity player, Level level, BlockPos pos, FluidStack stack) {
        IFluidExtension first = firstFluid();
        if (first != null) first.onVaporize(player, level, pos, stack);
    }

    /** The 1.21.1 and older form, which took a player. */
    public void onVaporize(Player player, Level level, BlockPos pos, FluidStack stack) {
        onVaporize((LivingEntity) player, level, pos, stack);
    }

    /** The state a stack places, which the stack's own fluid decides on 26.4. */
    public FluidState getStateForPlacement(BlockAndLightGetter getter, BlockPos pos, FluidStack stack) {
        return ((IFluidExtension) (Object) stack.getFluid()).getStateForPlacement(getter, pos, stack);
    }

    public BlockState getBlockForFluidState(BlockAndLightGetter getter, BlockPos pos, FluidState state) {
        return state.createLegacyBlock();
    }

    /** Whether the fluid has a block form to place, which it needs to go into the world. */
    public final boolean canBePlacedInLevel(BlockAndLightGetter getter, BlockPos pos, FluidState state) {
        return !getBlockForFluidState(getter, pos, state).isAir();
    }

    public final boolean canBePlacedInLevel(BlockAndLightGetter getter, BlockPos pos, FluidStack stack) {
        return canBePlacedInLevel(getter, pos, getStateForPlacement(getter, pos, stack));
    }

    private IFluidExtension firstFluid() {
        List<Fluid> known = fluids();
        return known.isEmpty() ? null : (IFluidExtension) (Object) known.get(0);
    }

    @Override
    public String toString() {
        Identifier known = id;
        return known == null ? "Unregistered fluid type" : known.toString();
    }

    /** NeoForge 26.3's {@code FluidType.DripstoneDripInfo}. */
    public record DripstoneDripInfo(float chance, ParticleOptions dripParticle, Block filledCauldron) {}

    /** NeoForge 26.3's {@code FluidType.Properties}, with its defaults. */
    public static final class Properties {

        String descriptionId;
        double motionScale = 0.014D;
        boolean canPushEntity = true;
        boolean canSwim = true;
        boolean canDrown = true;
        float fallDistanceModifier = 0.5F;
        boolean canExtinguish;
        boolean canConvertToSource;
        boolean supportsBoating;
        PathType pathType = PathType.WATER;
        PathType adjacentPathType = PathType.WATER_BORDER;
        final Map<SoundAction, SoundEvent> sounds = new HashMap<>();
        boolean canHydrate;
        int lightLevel;
        int density = 1000;
        int temperature = 300;
        int viscosity = 1000;
        Rarity rarity = Rarity.COMMON;
        boolean isWaterLike;
        float dripChance;
        ParticleOptions dripParticle;
        Block dripCauldron;
        SoundEvent dripSound;
        // Set only for a type read from a minecraft fluid.
        boolean vanilla;

        private Properties() {}

        public static Properties create() {
            return new Properties();
        }

        public Properties descriptionId(String descriptionId) {
            this.descriptionId = descriptionId;
            return this;
        }

        public Properties motionScale(double motionScale) {
            this.motionScale = motionScale;
            return this;
        }

        public Properties canPushEntity(boolean canPushEntity) {
            this.canPushEntity = canPushEntity;
            return this;
        }

        public Properties canSwim(boolean canSwim) {
            this.canSwim = canSwim;
            return this;
        }

        public Properties canDrown(boolean canDrown) {
            this.canDrown = canDrown;
            return this;
        }

        public Properties fallDistanceModifier(float fallDistanceModifier) {
            this.fallDistanceModifier = fallDistanceModifier;
            return this;
        }

        public Properties canExtinguish(boolean canExtinguish) {
            this.canExtinguish = canExtinguish;
            return this;
        }

        public Properties canConvertToSource(boolean canConvertToSource) {
            this.canConvertToSource = canConvertToSource;
            return this;
        }

        public Properties supportsBoating(boolean supportsBoating) {
            this.supportsBoating = supportsBoating;
            return this;
        }

        public Properties pathType(PathType pathType) {
            this.pathType = pathType;
            return this;
        }

        public Properties adjacentPathType(PathType adjacentPathType) {
            this.adjacentPathType = adjacentPathType;
            return this;
        }

        public Properties sound(SoundAction action, SoundEvent sound) {
            sounds.put(action, sound);
            return this;
        }

        public Properties canHydrate(boolean canHydrate) {
            this.canHydrate = canHydrate;
            return this;
        }

        public Properties lightLevel(int lightLevel) {
            this.lightLevel = lightLevel;
            return this;
        }

        public Properties density(int density) {
            this.density = density;
            return this;
        }

        public Properties temperature(int temperature) {
            this.temperature = temperature;
            return this;
        }

        public Properties viscosity(int viscosity) {
            this.viscosity = viscosity;
            return this;
        }

        public Properties rarity(Rarity rarity) {
            this.rarity = rarity;
            return this;
        }

        public Properties addDripstoneDripping(float chance, ParticleOptions particle, Block cauldron, SoundEvent sound) {
            this.dripChance = chance;
            this.dripParticle = particle;
            this.dripCauldron = cauldron;
            this.dripSound = sound;
            return this;
        }

        public Properties isWaterLike(boolean isWaterLike) {
            this.isWaterLike = isWaterLike;
            return this;
        }
    }
}
