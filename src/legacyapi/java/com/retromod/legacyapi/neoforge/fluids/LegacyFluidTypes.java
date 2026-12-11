/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.fluids;

import com.mojang.serialization.Lifecycle;
import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.common.SoundAction;
import net.neoforged.neoforge.common.SoundActions;
import net.neoforged.neoforge.common.extensions.IEntityExtension;
import net.neoforged.neoforge.common.extensions.IFluidExtension;
import net.neoforged.neoforge.common.extensions.ILivingEntityExtension;
import net.neoforged.neoforge.fluids.ExtendedFluidProperties;
import net.neoforged.neoforge.fluids.FluidInteractionRegistry;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** NeoForge 26.3's fluid type lookups and constants, answered on 26.4 where each fluid carries its own settings. */
public final class LegacyFluidTypes {

    // The id 26.3 gave its fluid type registry; 26.4 has no registry under it.
    private static final ResourceKey<Registry<Object>> KEY = ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("neoforge", "fluid_type"));
    private static final SoundAction BUCKET_FILL = SoundAction.get("bucket_fill");
    private static final Map<Fluid, LegacyFluidType> HOST_TYPES = new IdentityHashMap<>();
    // Each fluid class's own getFluidType() that answers this jar's type, as a mixin or a 26.3 override adds it.
    private static final Map<Class<?>, Optional<Method>> OWN_GETTERS = new ConcurrentHashMap<>();
    // The fluid whose own getFluidType() runs on this thread, so a getter that asks for its own type ends there.
    private static final ThreadLocal<Object> ASKING = new ThreadLocal<>();
    private static Registry<Object> registry;
    private static int scannedFluids = -1;
    private static DeferredHolder<Object, Object> water;
    private static DeferredHolder<Object, Object> lava;
    private static DeferredHolder<Object, Object> empty;

    private LegacyFluidTypes() {}

    /** {@code NeoForgeRegistries.Keys.FLUID_TYPES}. */
    public static ResourceKey<Registry<Object>> fluidTypeKey() {
        return KEY;
    }

    /** {@code NeoForgeRegistries.FLUID_TYPES}: a registry of this jar's old fluid types, outside the game's registries. */
    @SuppressWarnings("unchecked")
    public static synchronized Registry<Object> fluidTypeRegistry() {
        if (registry == null) registry = (Registry<Object>) (Object) new MappedRegistry<>(KEY, Lifecycle.stable(), false);
        return registry;
    }

    // A type a register built joins the registry, so old code that walks it finds the type.
    static void added(Identifier id, Object type) {
        Registry<Object> types = fluidTypeRegistry();
        synchronized (LegacyFluidTypes.class) {
            if (types.containsKey(id)) return;
            try {
                Registry.register(types, id, type);
            } catch (RuntimeException refused) {
                LegacyLog.warn("Retromod could not list the old fluid type " + id + ": " + refused);
            }
        }
    }

    /** {@code DeferredRegister.create(key, namespace)}: a fluid type register for the old fluid type key. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static DeferredRegister create(ResourceKey key, String namespace) {
        return KEY.equals(key) ? new LegacyFluidTypeRegister(namespace) : DeferredRegister.create(key, namespace);
    }

    /** {@code DeferredRegister.create(registry, namespace)}: the same for the old fluid type registry. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static DeferredRegister create(Registry registry, String namespace) {
        return isFluidTypeRegistry(registry) ? new LegacyFluidTypeRegister(namespace) : DeferredRegister.create(registry, namespace);
    }

    // Only a registry fluidTypeRegistry() built can be the old one, so a mod with no fluid types never builds it.
    private static synchronized boolean isFluidTypeRegistry(Object candidate) {
        return registry != null && candidate == registry;
    }

    /** {@code SoundActions.BUCKET_FILL}: 26.4 keeps the fill sound as the fluid's pickup sound. */
    public static SoundAction bucketFill() {
        return BUCKET_FILL;
    }

    /** {@code fluid.getFluidType()}: an old fluid's own type, or one read from a host fluid's settings. */
    public static LegacyFluidType forFluid(Fluid fluid) {
        if ((Object) fluid instanceof LegacyFlowingFluid legacy) return legacy.getFluidType();
        if (ownGetter(fluid.getClass()) != null) {
            LegacyFluidType own = ownType(fluid);
            // A getter that failed may answer later, so its fallback is not kept.
            return own != null ? own : readHostType(fluid);
        }
        synchronized (HOST_TYPES) {
            return HOST_TYPES.computeIfAbsent(fluid, LegacyFluidTypes::readHostType);
        }
    }

    /** The type a fluid's own getFluidType() answers, which it then joins, or null. */
    static LegacyFluidType ownType(Fluid fluid) {
        Method getter = ownGetter(fluid.getClass());
        if (getter == null || ASKING.get() == fluid) return null;
        Object previous = ASKING.get();
        ASKING.set(fluid);
        try {
            if (!(getter.invoke(fluid) instanceof LegacyFluidType type)) return null;
            type.addFluid(fluid);
            return type;
        } catch (ReflectiveOperationException | RuntimeException failed) {
            LegacyLog.warnOnce("own fluid type " + fluid.getClass().getName(), "Retromod could not read the fluid type "
                    + fluid.getClass().getName() + " gives itself, so it reads the fluid's 26.4 settings instead: " + failed);
            return null;
        } finally {
            ASKING.set(previous);
        }
    }

    private static Method ownGetter(Class<?> type) {
        return OWN_GETTERS.computeIfAbsent(type, LegacyFluidTypes::findOwnGetter).orElse(null);
    }

    // A public getFluidType() returning this jar's type; another mod's copy of the stand-in is a different class.
    private static Optional<Method> findOwnGetter(Class<?> type) {
        try {
            Method getter = type.getMethod("getFluidType");
            if (Modifier.isStatic(getter.getModifiers()) || !LegacyFluidType.class.isAssignableFrom(getter.getReturnType())) {
                return Optional.empty();
            }
            // The getter of a class in this mod is in this mod's module, so it can be opened here.
            getter.trySetAccessible();
            return Optional.of(getter);
        } catch (NoSuchMethodException | SecurityException absent) {
            return Optional.empty();
        }
    }

    /** Ties every registered fluid whose own getFluidType() answers a type to it; scans again only after more fluids register. */
    static void bindOwnFluids() {
        Registry<Fluid> fluids = BuiltInRegistries.FLUID;
        if (fluids == null) return;
        synchronized (LegacyFluidTypes.class) {
            int size = fluids.size();
            if (size == scannedFluids) return;
            scannedFluids = size;
        }
        try {
            for (Fluid fluid : fluids) {
                if (ownGetter(fluid.getClass()) != null) ownType(fluid);
            }
        } catch (RuntimeException unreadable) {
            LegacyLog.warnOnce("own fluid types", "Retromod could not list the fluids that give themselves an old fluid type: "
                    + unreadable);
        }
    }

    /** {@code state.getFluidType()}. */
    public static LegacyFluidType forState(FluidState state) {
        return forFluid(state.getType());
    }

    /** {@code stack.getFluidType()}. */
    public static LegacyFluidType forStack(FluidStack stack) {
        return forFluid(stack.getFluid());
    }

    /** {@code NeoForgeMod.WATER_TYPE}. */
    public static synchronized DeferredHolder<Object, Object> waterType() {
        if (water == null) water = holder("water");
        return water;
    }

    /** {@code NeoForgeMod.LAVA_TYPE}. */
    public static synchronized DeferredHolder<Object, Object> lavaType() {
        if (lava == null) lava = holder("lava");
        return lava;
    }

    /** {@code NeoForgeMod.EMPTY_TYPE}. */
    public static synchronized DeferredHolder<Object, Object> emptyType() {
        if (empty == null) empty = holder("empty");
        return empty;
    }

    // The host fluid's type, under the minecraft id NeoForge 26.3 registered it with.
    private static DeferredHolder<Object, Object> holder(String name) {
        Identifier id = Identifier.withDefaultNamespace(name);
        Fluid fluid = name.equals("empty") ? Fluids.EMPTY : BuiltInRegistries.FLUID.getValue(id);
        LegacyFluidType type = forFluid(fluid);
        added(id, type);
        return LegacyFluidTypeHolder.of(KEY, id, type);
    }

    /** The fluid a 26.4 hook names for an old type: its first fluid, or the empty fluid. */
    public static Fluid fluidOf(LegacyFluidType type) {
        return firstFluid(type);
    }

    /** The same as a holder, as 26.4's dismount hook takes it. */
    public static Holder<Fluid> holderOf(LegacyFluidType type) {
        return BuiltInRegistries.FLUID.wrapAsHolder(firstFluid(type));
    }

    /** The old type of the fluid a 26.4 hook names by holder. */
    public static LegacyFluidType forHolder(Holder<Fluid> fluid) {
        return forFluid(fluid.value());
    }

    /** {@code FluidInteractionRegistry.addInteraction(type, interaction)}: one interaction for each fluid of the type. */
    public static void addInteraction(LegacyFluidType type, FluidInteractionRegistry.InteractionInformation interaction) {
        for (Fluid fluid : type.fluids()) FluidInteractionRegistry.addInteraction(fluid, interaction);
    }

    /** {@code new InteractionInformation(type, state)}: the type's first fluid stands for it. */
    public static FluidInteractionRegistry.InteractionInformation interaction(LegacyFluidType type, BlockState state) {
        return new FluidInteractionRegistry.InteractionInformation(firstFluid(type), state);
    }

    /** {@code new InteractionInformation(type, function)}. */
    public static FluidInteractionRegistry.InteractionInformation interaction(LegacyFluidType type,
            Function<FluidState, BlockState> state) {
        return new FluidInteractionRegistry.InteractionInformation(firstFluid(type), state);
    }

    /** {@code entity.canSwimInFluidType(type)}: 26.4 dropped it, and 26.3 answered it from the type. */
    public static boolean canSwimInFluidType(Entity entity, LegacyFluidType type) {
        return type.canSwim(entity);
    }

    /** {@code entity.isEyeInFluidType(type)}: whether the eyes are in any fluid of the type. */
    public static boolean isEyeInFluidType(Entity entity, LegacyFluidType type) {
        for (Fluid fluid : type.fluids()) {
            if (((IEntityExtension) (Object) entity).isEyeInFluid(fluid)) return true;
        }
        return false;
    }

    /** {@code entity.getFluidTypeHeight(type)}: the highest any fluid of the type reaches on the entity. */
    public static double getFluidTypeHeight(Entity entity, LegacyFluidType type) {
        double height = 0;
        for (Fluid fluid : type.fluids()) height = Math.max(height, ((IEntityExtension) (Object) entity).getFluidHeight(fluid));
        return height;
    }

    /** {@code entity.getFluidMotionScale(type)}. */
    public static double getFluidMotionScale(Entity entity, LegacyFluidType type) {
        return ((IEntityExtension) (Object) entity).getFluidMotionScale(firstFluid(type));
    }

    /** {@code super.getFluidMotionScale(type)}: the fluid hook adapter turns this into a super call of 26.4's hook. */
    public static double superGetFluidMotionScale(Entity entity, LegacyFluidType type) {
        return getFluidMotionScale(entity, type);
    }

    /** {@code entity.isInFluidType()}: whether any fluid reaches the entity. */
    public static boolean isInFluidType(Entity entity) {
        return ((IEntityExtension) (Object) entity).isInFluidMatching((touching, fluid, height) -> height > 0
                && fluid.value() != Fluids.EMPTY);
    }

    /** {@code entity.isInFluidType(type)}: whether any fluid of the type reaches the entity. */
    public static boolean isInFluidType(Entity entity, LegacyFluidType type) {
        return getFluidTypeHeight(entity, type) > 0;
    }

    /** {@code entity.isInFluidType(state)}: the same for the state's type. */
    public static boolean isInFluidType(Entity entity, FluidState state) {
        return isInFluidType(entity, forState(state));
    }

    /** {@code entity.isPushedByFluid(type)}: 26.4 asks it per fluid. */
    public static boolean isPushedByFluid(Entity entity, LegacyFluidType type) {
        return ((IEntityExtension) (Object) entity).isPushedByFluid(firstFluid(type));
    }

    /** {@code super.isPushedByFluid(type)}, for the fluid hook adapter. */
    public static boolean superIsPushedByFluid(Entity entity, LegacyFluidType type) {
        return isPushedByFluid(entity, type);
    }

    /** {@code vehicle.canBeRiddenUnderFluidType(type, rider)}: 26.4 asks the opposite, whether the rider dismounts. */
    public static boolean canBeRiddenUnderFluidType(Entity vehicle, LegacyFluidType type, Entity rider) {
        return !((IEntityExtension) (Object) vehicle).dismountsUnderFluid(holderOf(type), rider);
    }

    /** {@code super.canBeRiddenUnderFluidType(type, rider)}, for the fluid hook adapter. */
    public static boolean superCanBeRiddenUnderFluidType(Entity vehicle, LegacyFluidType type, Entity rider) {
        return canBeRiddenUnderFluidType(vehicle, type, rider);
    }

    /** {@code entity.getEyeInFluidType()}: the type of the first fluid at the entity's eyes, or the empty type. */
    public static LegacyFluidType getEyeInFluidType(Entity entity) {
        Fluid fluid = ((IEntityExtension) (Object) entity).getFirstEyeInFluid();
        return forFluid(fluid == null ? Fluids.EMPTY : fluid);
    }

    /** {@code entity.canDrownInFluidType(type)}: the type drowns and 26.4's breathing hook does not say otherwise. */
    public static boolean canDrownInFluidType(LivingEntity entity, LegacyFluidType type) {
        return type.canDrownIn(entity) && !((ILivingEntityExtension) (Object) entity).canBreatheUnderFluid(firstFluid(type));
    }

    static Fluid firstFluid(LegacyFluidType type) {
        return type.fluids().isEmpty() ? Fluids.EMPTY : type.fluids().get(0);
    }

    // A type that answers what the host fluid's 26.4 settings say, for fluids no old type built.
    private static LegacyFluidType readHostType(Fluid fluid) {
        LegacyFluidType.Properties values = LegacyFluidType.Properties.create();
        Identifier id = BuiltInRegistries.FLUID.getKey(fluid);
        try {
            ExtendedFluidProperties settings = ((IFluidExtension) (Object) fluid).getExtendedProperties();
            values.descriptionId(settings.getDescriptionId()).canPushEntity(settings.canPushEntity()).canDrown(settings.canDrown())
                    .canExtinguish(settings.canExtinguish()).supportsBoating(settings.supportsBoating())
                    .pathType(settings.getBlockPathType()).adjacentPathType(settings.getAdjacentBlockPathType())
                    .canHydrate(settings.canHydrate()).lightLevel(settings.getLightEmission()).rarity(settings.getRarity());
            for (SoundAction action : new SoundAction[] {SoundActions.BUCKET_EMPTY, SoundActions.FLUID_VAPORIZE}) {
                if (settings.getSound(action) != null) values.sound(action, settings.getSound(action));
            }
        } catch (RuntimeException | LinkageError unreadable) {
            LegacyLog.warnOnce("host fluid type " + id, "Retromod read default settings for the fluid " + id + ": " + unreadable);
        }
        fluid.getPickupSound().ifPresent(sound -> values.sound(BUCKET_FILL, sound));
        // Lava's numbers are the ones NeoForge 26.3 gave its lava type; 26.4 no longer keeps them.
        if (id != null && id.getNamespace().equals("minecraft")) {
            values.vanilla = true;
            if (id.getPath().equals("lava")) values.density(3000).viscosity(6000).temperature(1300);
            if (id.getPath().equals("empty")) values.density(0).viscosity(0).temperature(0);
        }
        LegacyFluidType type = new LegacyFluidType(values, fluid);
        if (id != null) type.bindId(id);
        return type;
    }
}
