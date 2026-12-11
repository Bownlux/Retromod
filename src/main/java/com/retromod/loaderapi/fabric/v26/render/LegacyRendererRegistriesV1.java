/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.render;

import com.retromod.loaderapi.fabric.v26.HostEvents;
import com.retromod.loaderapi.fabric.v26.HostLink;
import com.retromod.loaderapi.fabric.v26.HostLink.Member;
import com.retromod.loaderapi.fabric.v26.render.shared.LegacyEntityRendererContext;
import com.retromod.loaderapi.fabric.v26.render.shared.LegacyEntityRendererFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** The old renderer registries v1 ({@code client.rendereregistry.v1}) on 26.x, through the renderer registries each host has. */
public final class LegacyRendererRegistriesV1 {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod-LoaderApi");
    private static final Set<String> REPORTED = ConcurrentHashMap.newKeySet();

    private static final String RENDERING = "net/fabricmc/fabric/api/client/rendering/v1/";
    private static final String ENTITY_PROVIDER = "net/minecraft/client/renderer/entity/EntityRendererProvider";
    private static final String BLOCK_ENTITY_PROVIDER = "net/minecraft/client/renderer/blockentity/BlockEntityRendererProvider";
    static final Member ENTITY_REGISTER = Member.staticMethod(RENDERING + "EntityRendererRegistry", "register",
            "(Lnet/minecraft/world/entity/EntityType;L" + ENTITY_PROVIDER + ";)V");
    static final Member BLOCK_ENTITY_REGISTER = Member.staticMethod(RENDERING + "BlockEntityRendererRegistry",
            "register", "(Lnet/minecraft/world/level/block/entity/BlockEntityType;L" + BLOCK_ENTITY_PROVIDER + ";)V");
    static final Member ENTITY_DISPATCHER = Member.virtual(ENTITY_PROVIDER + "$Context", "getEntityRenderDispatcher",
            "()Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;");
    static final Member RESOURCES = Member.virtual("net/minecraft/client/Minecraft", "getResourceManager",
            "()Lnet/minecraft/server/packs/resources/ResourceManager;");
    static final Member BLOCK_ENTITY_DISPATCHER = Member.virtual(BLOCK_ENTITY_PROVIDER + "$Context",
            "blockEntityRenderDispatcher", "()Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;");
    static final Member CLIENT = Member.staticMethod("net/minecraft/client/Minecraft", "getInstance",
            "()Lnet/minecraft/client/Minecraft;");
    static final Member TEXTURES = Member.virtual("net/minecraft/client/Minecraft", "getTextureManager",
            "()Lnet/minecraft/client/renderer/texture/TextureManager;");

    // 26.4 keeps renderer providers in client registries; the 26.4 runtime batch registers into them.
    private static final String CLIENT_REGISTRIES = "com.retromod.loaderapi.fabric.v26.render.LegacyRendererRegistries";

    /** The old {@code INSTANCE} of both registries; the calls on it do not read it. */
    public static final LegacyRendererRegistriesV1 INSTANCE = new LegacyRendererRegistriesV1();

    private LegacyRendererRegistriesV1() {}

    /** Old 1.17 to 1.21.1 {@code EntityRendererRegistry.INSTANCE.register(EntityType, EntityRendererProvider)}. */
    public static void registerEntityRenderer(Object registry, Object type, Object provider) {
        registerEntity(type, provider);
    }

    /** Old 1.16 {@code register(EntityType, Factory)}: the factory gets the host's dispatcher and an old context. */
    public static void registerEntityFactory(Object registry, Object type, Object factory) {
        LegacyEntityRendererFactory typed = (LegacyEntityRendererFactory) factory;
        Object provider = provider(ENTITY_PROVIDER, "old entity renderer factory", context -> typed
                .createLegacyEntityRenderer(HostEvents.call(ENTITY_DISPATCHER, context), new Context(context)));
        registerEntity(type, provider);
    }

    /** Old 1.17 to 1.21.1 {@code BlockEntityRendererRegistry.INSTANCE.register(BlockEntityType, BlockEntityRendererProvider)}. */
    public static void registerBlockEntityRenderer(Object registry, Object type, Object provider) {
        registerBlockEntity(type, provider);
    }

    /** Old 1.16 {@code register(BlockEntityType, Function)}: the function gets the host's block entity dispatcher. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void registerBlockEntityFunction(Object registry, Object type, Function function) {
        Object provider = provider(BLOCK_ENTITY_PROVIDER, "old block entity renderer function",
                context -> function.apply(HostEvents.call(BLOCK_ENTITY_DISPATCHER, context)));
        registerBlockEntity(type, provider);
    }

    private static void registerEntity(Object type, Object provider) {
        if (HostLink.handle(ENTITY_REGISTER).isPresent()) {
            HostEvents.call(ENTITY_REGISTER, type, provider);
        } else {
            registerInClientRegistry("registerEntityRenderer", type, provider);
        }
    }

    private static void registerBlockEntity(Object type, Object provider) {
        if (HostLink.handle(BLOCK_ENTITY_REGISTER).isPresent()) {
            HostEvents.call(BLOCK_ENTITY_REGISTER, type, provider);
        } else {
            registerInClientRegistry("registerBlockEntityRenderer", type, provider);
        }
    }

    /** Registers through Retromod's 26.4 batch, because Fabric API 26.4 removed both registries. */
    private static void registerInClientRegistry(String method, Object type, Object provider) {
        Method register;
        try {
            register = Class.forName(CLIENT_REGISTRIES, true, LegacyRendererRegistriesV1.class.getClassLoader())
                    .getMethod(method, Object.class, Object.class);
        } catch (ClassNotFoundException | NoSuchMethodException e) {
            // Without the 26.4 batch there is nowhere to register, which is the same for every renderer.
            if (REPORTED.add(method)) {
                LOGGER.warn("This host has no renderer registry an old mod's renderer for {} can go to, so it and "
                        + "later ones were not registered: {}", type, e.toString());
            }
            return;
        }
        try {
            register.invoke(null, type, provider);
        } catch (InvocationTargetException e) {
            // A failure inside the registry belongs to this renderer alone, so each one is reported.
            LOGGER.warn("Could not register an old mod's renderer for {}", type, e.getCause());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot call " + CLIENT_REGISTRIES + "." + method, e);
        }
    }

    /** A host provider whose {@code create(Context)} runs {@code body}. */
    private static Object provider(String type, String label, Function<Object, Object> body) {
        Class<?> providerType = HostLink.type(type).orElseThrow(() -> new IllegalStateException(
                "This Minecraft host has no " + type + ". The loader API runtime cannot bridge this call here."));
        return Proxy.newProxyInstance(providerType.getClassLoader(), new Class<?>[]{providerType},
                (proxy, method, args) -> switch (method.getName()) {
                    case "create" -> body.apply(args[0]);
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> label;
                    default -> java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args);
                });
    }

    /** The old factory context; its resource manager is the client's reloadable one, which the old return type names. */
    private record Context(Object hostContext) implements LegacyEntityRendererContext {

        @Override
        public Object legacyResourceManager() {
            return HostEvents.call(RESOURCES, HostEvents.call(CLIENT));
        }

        @Override
        public Object legacyTextureManager() {
            return HostEvents.call(TEXTURES, HostEvents.call(CLIENT));
        }
    }
}
