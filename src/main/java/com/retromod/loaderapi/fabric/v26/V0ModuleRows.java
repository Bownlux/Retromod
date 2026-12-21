/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.core.RedirectKey;
import com.retromod.loaderapi.LoaderApiRegistration;
import com.retromod.loaderapi.fabric.v26.synth.BoundaryTypeSpec;
import com.retromod.loaderapi.fabric.v26.synth.HostSamSpec;
import com.retromod.loaderapi.fabric.v26.synth.SamBridgeSpec;

import java.util.List;

/** Registers batches V1 to V4: the deprecated v0 and v1 Fabric API modules, mapped onto the modules 26.x still has. */
public final class V0ModuleRows {

    private static final String API = "net/fabricmc/fabric/api/";
    private static final String V26 = "com/retromod/loaderapi/fabric/v26/";
    private static final String NET = V26 + "net/";
    private static final String RENDER = V26 + "render/";
    private static final String BRIDGES = V26 + "synth/";
    private static final String OBJECT = "Ljava/lang/Object;";
    private static final String SERVER = "(Lnet/minecraft/server/MinecraftServer;)V";
    private static final String LIFECYCLE = API + "event/lifecycle/v1/";
    private static final String RENDERING = API + "client/rendering/v1/";

    /** Old callback types a library can name in a signature, each mapped to one shared interface. */
    public static final List<BoundaryTypeSpec> SHARED_TYPES = List.of(
            new BoundaryTypeSpec(API + "network/PacketConsumer", NET + "shared/LegacyPacketConsumer", "accept",
                    "(L" + NET + "shared/LegacyPacketContext;Lnet/minecraft/network/FriendlyByteBuf;)V",
                    "acceptLegacyV0Packet", "(" + OBJECT + OBJECT + ")V", BRIDGES + "PacketConsumerBridge"),
            new BoundaryTypeSpec(API + "event/client/ClientSpriteRegistryCallback",
                    RENDER + "shared/LegacySpriteRegistryCallback", "registerSprites",
                    "(Lnet/minecraft/client/renderer/texture/TextureAtlas;L" + RENDER + "shared/LegacySpriteRegistry;)V",
                    "registerLegacySprites", "(" + OBJECT + OBJECT + ")V", BRIDGES + "SpriteRegistryCallbackBridge"),
            new BoundaryTypeSpec(API + "client/rendereregistry/v1/EntityRendererRegistry$Factory",
                    RENDER + "shared/LegacyEntityRendererFactory", "create",
                    "(Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;L" + RENDER
                            + "shared/LegacyEntityRendererContext;)Lnet/minecraft/client/renderer/entity/EntityRenderer;",
                    "createLegacyEntityRenderer", "(" + OBJECT + OBJECT + ")" + OBJECT,
                    BRIDGES + "EntityRendererFactoryBridge"));

    /** Old callbacks the host still serves through its own interface, renamed or narrowed. */
    public static final List<HostSamSpec> HOST_TYPES = List.of(
            sameShape(API + "event/server/ServerStartCallback", LIFECYCLE + "ServerLifecycleEvents$ServerStarted",
                    "onStartServer", "onServerStarted", SERVER, "ServerStartCallbackBridge"),
            sameShape(API + "event/server/ServerStopCallback", LIFECYCLE + "ServerLifecycleEvents$ServerStopping",
                    "onStopServer", "onServerStopping", SERVER, "ServerStopCallbackBridge"),
            sameShape(API + "event/server/ServerTickCallback", LIFECYCLE + "ServerTickEvents$EndTick",
                    "tick", "onEndTick", SERVER, "ServerTickCallbackBridge"),
            // The old callback took any level; the host's takes the server level it ticked.
            new HostSamSpec(List.of(API + "event/world/WorldTickCallback"), LIFECYCLE + "ServerTickEvents$EndLevelTick",
                    "tick", "(Lnet/minecraft/world/level/Level;)V", "onEndTick",
                    "(Lnet/minecraft/server/level/ServerLevel;)V", List.of(new SamBridgeSpec.HostArg(0)),
                    BRIDGES + "WorldTickCallbackBridge", new HostSamSpec.Target(V26 + "lifecycle/LegacyLifecycleCalls",
                            "worldTick", "(" + OBJECT + OBJECT + ")V")),
            sameShape(API + "client/rendereregistry/v1/EntityModelLayerRegistry$TexturedModelDataProvider",
                    RENDERING + "ModelLayerRegistry$TexturedLayerDefinitionProvider", "createModelData",
                    "createLayerDefinition", "()Lnet/minecraft/client/model/geom/builders/LayerDefinition;",
                    "TexturedModelDataProviderBridge"),
            sameShape(API + "client/rendereregistry/v1/LivingEntityFeatureRendererRegistrationCallback",
                    RENDERING + "LivingEntityRenderLayerRegistrationCallback", "registerRenderers", "registerLayers",
                    "(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;L"
                            + RENDERING + "LivingEntityRenderLayerRegistrationCallback$RegistrationHelper;"
                            + "Lnet/minecraft/client/renderer/entity/EntityRendererProvider$Context;)V",
                    "LivingEntityFeatureRendererCallbackBridge"));

    /** Compiled helpers that redirected calls land on. */
    public static final List<String> HELPERS = List.of(
            NET + "LegacyV0Networking",
            NET + "LegacyPlayerStreams",
            V26 + "command/LegacyClientCommands",
            V26 + "command/LegacyServerCommands",
            V26 + "lifecycle/LegacyLifecycleCalls",
            RENDER + "LegacySprites",
            RENDER + "LegacyRendererRegistriesV1",
            V26 + "content/LegacyBlockEntitySync",
            V26 + "content/LegacyMiningLevels");

    /** Shared types the rename table sends old types to; they keep their own kind. */
    public static final List<String> SHARED_TARGETS = List.of(
            NET + "shared/LegacyPacketContext",
            NET + "shared/LegacyPacketRegistry",
            NET + "shared/LegacyClientSidePacketRegistry",
            NET + "shared/LegacyServerSidePacketRegistry",
            RENDER + "shared/LegacySpriteRegistry",
            RENDER + "shared/LegacyEntityRendererContext",
            V26 + "content/shared/LegacyBlockEntityClientSerializable");

    private V0ModuleRows() {}

    /** Registers the shared types, host callback bridges and helper owners; the call rows come from the rename table after this. */
    public static void register(LoaderApiRegistration registration) {
        // The old names are Fabric API's, so the runtime takes them from the older stand-ins.
        for (BoundaryTypeSpec spec : SHARED_TYPES) {
            registration.claim(RedirectKey.type(spec.oldName()));
            spec.register(registration);
        }
        for (HostSamSpec spec : HOST_TYPES) spec.register(registration);
        // A helper is a class, so an interface-static call sent to it must lose its interface flag.
        for (String helper : HELPERS) {
            registration.claim(RedirectKey.type(helper));
            registration.transformer().registerClassOwner(helper);
        }
        for (String target : SHARED_TARGETS) registration.claim(RedirectKey.type(target));
    }

    /** An old callback the host serves under another name with the same arguments. */
    private static HostSamSpec sameShape(String oldName, String hostName, String oldSam, String hostSam,
            String desc, String bridge) {
        return new HostSamSpec(List.of(oldName), hostName, oldSam, desc, hostSam, desc,
                SamBridgeSpec.passThrough(desc), BRIDGES + bridge, null);
    }
}
