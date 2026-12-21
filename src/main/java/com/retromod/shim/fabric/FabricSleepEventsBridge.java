/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.fabric;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.fabric.v26.synth.HostSamSpec;
import com.retromod.loaderapi.fabric.v26.synth.SamBridgeSpec;
import com.retromod.shim.common.RebuiltApiClasses;
import org.objectweb.asm.tree.ClassNode;

import java.util.ArrayList;
import java.util.List;

/** Old sleep callbacks that answer with an InteractionResult, on hosts whose Fabric API asks for an EventResult. */
public final class FabricSleepEventsBridge {

    static final String EVENTS = "net/fabricmc/fabric/api/entity/event/v1/EntitySleepEvents";
    static final String RESULTS = RebuiltApiClasses.ROOT + "fabric/entity/LegacyEventResults";
    static final String SLEEP_TIME_EVENTS = RebuiltApiClasses.ROOT + "fabric/entity/LegacySleepTimeEvents";
    private static final String EVENT = "Lnet/fabricmc/fabric/api/event/Event;";
    private static final String INTERACTION_RESULT = "Lnet/minecraft/world/InteractionResult;";
    private static final String EVENT_RESULT = "Lnet/fabricmc/fabric/api/util/EventResult;";
    private static final String BED_ARGS = "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/core/BlockPos;"
            + "Lnet/minecraft/world/level/block/state/BlockState;Z)";
    private static final String MONSTER_ARGS = "(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;Z)";

    /** The old result becomes the host's: PASS passes, FAIL denies, and one that consumes the action allows. */
    static final SamBridgeSpec.Converter FROM_INTERACTION = new SamBridgeSpec.Converter(RESULTS, "fromInteraction",
            "(" + INTERACTION_RESULT + ")" + EVENT_RESULT);

    // A sleeping entity asks the bed callbacks every tick, so an old handler stops the server the first night. Every
    // build needs the bridge, so it is a plain bridge rather than part of the loader API runtime.
    static final HostSamSpec ALLOW_BED = spec("AllowBed", "allowBed", BED_ARGS);
    static final HostSamSpec ALLOW_NEARBY_MONSTERS = spec("AllowNearbyMonsters", "allowNearbyMonsters", MONSTER_ARGS);
    static final HostSamSpec ALLOW_SLEEP_TIME = spec("AllowSleepTime", "allowSleepTime", MONSTER_ARGS);

    private FabricSleepEventsBridge() {}

    /** Registers each callback whose host method answers with an EventResult. */
    public static void register(RetromodTransformer transformer) {
        List<HostSamSpec> served = served();
        if (served.isEmpty()) return;
        RebuiltApiClasses.registerTree(transformer, RESULTS);
        for (HostSamSpec spec : served) spec.registerAlwaysOn(transformer);
        // Fabric API 26.1 kept the sleep time callback but dropped its event; a rebuilt one asks it when a player tries to sleep.
        if (served.contains(ALLOW_SLEEP_TIME) && !hostHasSleepTimeEvent()) {
            RebuiltApiClasses.registerTree(transformer, SLEEP_TIME_EVENTS);
            transformer.registerFieldRedirect(EVENTS, "ALLOW_SLEEP_TIME", EVENT, SLEEP_TIME_EVENTS, "ALLOW_SLEEP_TIME", EVENT);
        }
    }

    /** Whether the host still has {@code ALLOW_SLEEP_TIME}; offline, no 26.x host does. */
    static boolean hostHasSleepTimeEvent() {
        ClassNode events = ClassResourceInspector.read(EVENTS);
        return events != null && events.fields.stream().anyMatch(field -> field.name.equals("ALLOW_SLEEP_TIME"));
    }

    /** The callbacks the host serves in the EventResult shape; a host that kept the old shape needs no bridge. */
    static List<HostSamSpec> served() {
        List<HostSamSpec> served = new ArrayList<>();
        for (HostSamSpec spec : List.of(ALLOW_BED, ALLOW_NEARBY_MONSTERS, ALLOW_SLEEP_TIME)) {
            ClassNode callback = ClassResourceInspector.read(spec.hostName());
            // Offline the host classes are not readable, so the host version decides: Fabric API 26.1 changed the result.
            boolean eventResult = callback == null
                    ? RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "26.1") >= 0
                    : callback.methods.stream().anyMatch(m -> m.name.equals(spec.hostSam()) && m.desc.equals(spec.hostDesc()));
            if (eventResult) served.add(spec);
        }
        return served;
    }

    private static HostSamSpec spec(String type, String sam, String args) {
        String owner = EVENTS + "$" + type;
        String oldDesc = args + INTERACTION_RESULT;
        // An old call passes the callback first, and the helper turns the host's answer back into the old one.
        String helperDesc = "(L" + owner + ";" + args.substring(1) + INTERACTION_RESULT;
        return new HostSamSpec(List.of(owner), owner, sam, oldDesc, sam, args + EVENT_RESULT,
                SamBridgeSpec.passThrough(oldDesc), "com/retromod/generated/fabric/Sleep" + type + "Bridge",
                new HostSamSpec.Target(RESULTS, sam, helperDesc), FROM_INTERACTION);
    }
}
