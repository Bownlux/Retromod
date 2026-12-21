/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.loaderapi.LoaderApiRegistration;
import com.retromod.loaderapi.fabric.v26.synth.HostSamSpec;
import com.retromod.loaderapi.fabric.v26.synth.SamBridgeSpec;
import com.retromod.shim.common.RebuiltApiClasses;

import java.util.List;

/** Batches T1 to T3: what the rename table cannot say, such as implementations, reshaped callbacks and implements lists. */
public final class TransferBiomeTagRows {

    private static final String API = "net/fabricmc/fabric/api/";
    static final String EVENT_CALLS = RebuiltApiClasses.ROOT + "fabric/event/LegacyEventCalls";
    static final String ATTRIBUTE_HANDLER = API + "transfer/v1/fluid/FluidVariantAttributeHandler";
    static final String LEGACY_ATTRIBUTE_HANDLER = RebuiltApiClasses.ROOT + "fabric/transfer/LegacyFluidAttributeHandler";
    static final String SERIALIZER = API + "recipe/v1/ingredient/CustomIngredientSerializer";
    static final String LEGACY_SERIALIZER = RebuiltApiClasses.ROOT + "fabric/recipe/LegacyIngredientSerializer";

    private static final String MOB = "Lnet/minecraft/world/entity/Mob;";
    private static final String CONVERSION = API + "entity/event/v1/ServerLivingEntityEvents$MobConversion";
    private static final String KILLED = API + "entity/event/v1/ServerEntityCombatEvents$AfterKilledOtherEntity";
    private static final String KILLED_ARGS = "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Entity;"
            + "Lnet/minecraft/world/entity/LivingEntity;";
    private static final String PARTICLE_EVENTS = API + "client/particle/v1/ParticleRenderEvents";
    private static final String TINT_DESC = "(Lnet/minecraft/world/level/block/state/BlockState;"
            + "Lnet/minecraft/client/multiplayer/ClientLevel;Lnet/minecraft/core/BlockPos;)Z";

    /** 1.20.1 conversion callbacks took a keep equipment flag where 26.x passes the conversion's parameters. */
    static final HostSamSpec MOB_CONVERSION = new HostSamSpec(List.of(CONVERSION), CONVERSION, "onConversion",
            "(" + MOB + MOB + "Z)V", "onConversion", "(" + MOB + MOB + "Lnet/minecraft/world/entity/ConversionParams;)V",
            List.of(new SamBridgeSpec.HostArg(0), new SamBridgeSpec.HostArg(1), new SamBridgeSpec.ConvertedArg(2,
                    EVENT_CALLS, "keepEquipment", "(Lnet/minecraft/world/entity/ConversionParams;)Z", false)),
            "com/retromod/generated/fabric/MobConversionBridge",
            new HostSamSpec.Target(EVENT_CALLS, "onConversion", "(L" + CONVERSION + ";" + MOB + MOB + "Z)V"));

    /** 1.20.1 kill callbacks had no damage source, which 26.x passes last. */
    static final HostSamSpec AFTER_KILLED = new HostSamSpec(List.of(KILLED), KILLED, "afterKilledOtherEntity",
            KILLED_ARGS + ")V", "afterKilledOtherEntity", KILLED_ARGS + "Lnet/minecraft/world/damagesource/DamageSource;)V",
            SamBridgeSpec.passThrough(KILLED_ARGS + ")V"), "com/retromod/generated/fabric/AfterKilledOtherEntityBridge",
            new HostSamSpec.Target(EVENT_CALLS, "afterKilledOtherEntity", "(L" + KILLED + ";" + KILLED_ARGS.substring(1) + ")V"));

    /** 26.1 renamed the block dust tint callback, which takes the same arguments, to the terrain particle tint. */
    static final HostSamSpec TERRAIN_PARTICLE_TINT = new HostSamSpec(List.of(PARTICLE_EVENTS + "$AllowBlockDustTint"),
            PARTICLE_EVENTS + "$AllowTerrainParticleTint", "allowBlockDustTint", TINT_DESC, "allowTerrainParticleTint",
            TINT_DESC, SamBridgeSpec.passThrough(TINT_DESC), "com/retromod/generated/fabric/TerrainParticleTintBridge", null);

    private TransferBiomeTagRows() {}

    /** Registers after the table, whose rows claim the keys some of these build on. */
    public static void register(LoaderApiRegistration registration) {
        // A fluid attribute handler written for 1.21.1 or older still names its light level getLuminance, which
        // the host never calls; the table's row renames the calls, and the bridge answers the host's method.
        registration.replaceImplementedInterfaceForModsBefore(ATTRIBUTE_HANDLER, LEGACY_ATTRIBUTE_HANDLER, "26.1");
        FabricApi26Rows.shipRebuilt(registration, LEGACY_ATTRIBUTE_HANDLER);

        for (HostSamSpec spec : List.of(MOB_CONVERSION, AFTER_KILLED, TERRAIN_PARTICLE_TINT)) spec.register(registration);
        FabricApi26Rows.shipRebuilt(registration, EVENT_CALLS);

        // Old serializers keep the methods their Fabric API had, from 1.20.1's JSON reads to 1.21.11's packet codec, and
        // get the 26.x codecs from them. This replaces the codec-only bridge Retromod's 26.1 shim gives the same mods.
        registration.replaceImplementedInterfaceForModsBefore(SERIALIZER, LEGACY_SERIALIZER, "26.1");
        FabricApi26Rows.shipRebuilt(registration, LEGACY_SERIALIZER);
    }
}
