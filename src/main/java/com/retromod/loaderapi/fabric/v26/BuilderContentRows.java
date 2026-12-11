/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.core.RedirectKey;
import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.LoaderApiRegistration;
import com.retromod.loaderapi.fabric.v26.synth.BoundaryTypeSpec;
import com.retromod.loaderapi.fabric.v26.synth.HostSamSpec;
import com.retromod.loaderapi.fabric.v26.synth.SamBridgeSpec;

import java.util.List;

/** Registers batches E1, C3 and N2's callback types and class moves: block picks, 1.21 trades, attribute callbacks and login queries. */
public final class BuilderContentRows {

    private static final String API = "net/fabricmc/fabric/api/";
    private static final String CONTENT = "com/retromod/loaderapi/fabric/v26/content/";
    private static final String BRIDGES = "com/retromod/loaderapi/fabric/v26/synth/";
    private static final String OBJECT = "Ljava/lang/Object;";
    private static final String LOGIN_ARGS = "Lnet/minecraft/server/network/ServerLoginPacketListenerImpl;"
            + "Lnet/minecraft/server/MinecraftServer;";
    private static final String SYNCHRONIZER = "L" + API + "networking/v1/ServerLoginNetworking$LoginSynchronizer;";

    /** The old pick interface, which a block implements and Jade calls; 26.x picks on the server through an event. */
    public static final BoundaryTypeSpec PICK_AWARE = new BoundaryTypeSpec(API + "block/BlockPickInteractionAware",
            CONTENT + "shared/LegacyBlockPickInteractionAware", "getPickedStack",
            "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/BlockGetter;"
                    + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;"
                    + "Lnet/minecraft/world/phys/HitResult;)Lnet/minecraft/world/item/ItemStack;",
            "legacyPickedStack", "(" + OBJECT.repeat(5) + ")" + OBJECT, BRIDGES + "BlockPickInteractionAwareBridge");

    /** Fabric API 1.21's villager trade callback, which got the listing list and whether trades were rebalanced. */
    public static final BoundaryTypeSpec OFFERS_ADDER = new BoundaryTypeSpec(
            API + "object/builder/v1/trade/TradeOfferHelper$VillagerOffersAdder",
            CONTENT + "shared/LegacyVillagerOffersAdder", "onRegister", "(Ljava/util/List;Z)V",
            "legacyOnRegister", "(" + OBJECT + "Z)V", BRIDGES + "VillagerOffersAdderBridge");

    /** The 1.20.1 per-stack attribute callback; old libraries register on its event at startup. */
    public static final BoundaryTypeSpec ATTRIBUTE_MODIFIERS = new BoundaryTypeSpec(
            API + "item/v1/ModifyItemAttributeModifiersCallback",
            CONTENT + "shared/LegacyModifyItemAttributeModifiersCallback", "modifyAttributeModifiers",
            "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/EquipmentSlot;"
                    + "Lcom/google/common/collect/Multimap;)V",
            "legacyModifyAttributeModifiers", "(" + OBJECT.repeat(3) + ")V",
            BRIDGES + "ModifyItemAttributeModifiersBridge");

    /** 1.16.5 to 1.20.1 login query callbacks took a plain packet sender; 26.x passes a login packet sender. */
    public static final HostSamSpec LOGIN_QUERY_START = new HostSamSpec(
            List.of(API + "networking/v1/ServerLoginConnectionEvents$QueryStart"),
            API + "networking/v1/ServerLoginConnectionEvents$QueryStart", "onLoginStart",
            "(" + LOGIN_ARGS + "L" + API + "networking/v1/PacketSender;" + SYNCHRONIZER + ")V",
            "onLoginStart", "(" + LOGIN_ARGS + "L" + API + "networking/v1/LoginPacketSender;" + SYNCHRONIZER + ")V",
            List.of(new SamBridgeSpec.HostArg(0), new SamBridgeSpec.HostArg(1), new SamBridgeSpec.HostArg(2),
                    new SamBridgeSpec.HostArg(3)),
            BRIDGES + "LoginQueryStartBridge",
            new HostSamSpec.Target("com/retromod/loaderapi/fabric/v26/net/LegacyLoginQueries", "onLoginStart",
                    "(" + OBJECT.repeat(5) + ")V"));

    /** Compiled helpers that redirected calls land on. */
    public static final List<String> HELPERS = List.of(CONTENT + "LegacyPickBlocks",
            "com/retromod/loaderapi/fabric/v26/net/LegacyLoginQueries");

    private BuilderContentRows() {}

    /** Registers the shared types, the login query bridge, two class moves and the helper owners; the call rows come from the rename table. */
    public static void register(LoaderApiRegistration registration, String host) {
        // Class moves of owners whose C1 and C2 call rows sit earlier in the table: a type claim clears the members keyed
        // on it, so these come before the table. 26.x has no trade helper, and 26.3 removed the stripping registry.
        registration.redirectClass(API + "object/builder/v1/trade/TradeOfferHelper", CONTENT + "LegacyTrades");
        if (RetromodVersion.compareMcVersions(host, "26.3") >= 0) {
            registration.redirectClass(API + "registry/StrippableBlockRegistry", CONTENT + "LegacyContentRegistries");
        }
        PICK_AWARE.register(registration);
        OFFERS_ADDER.register(registration);
        ATTRIBUTE_MODIFIERS.register(registration);
        LOGIN_QUERY_START.register(registration);
        // A helper is a class, so an interface call sent to it must lose its interface flag.
        for (String helper : HELPERS) {
            registration.claim(RedirectKey.type(helper));
            registration.transformer().registerClassOwner(helper);
        }
    }
}
