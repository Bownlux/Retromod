/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.render;

import com.retromod.loaderapi.fabric.v26.HostLink;
import com.retromod.loaderapi.fabric.v26.HostLink.Member;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Serves the old entity and block entity renderer registries on 26.4, which keeps renderers in client registries. */
public final class LegacyRendererRegistries {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod-LoaderApi");
    private static final Set<String> REPORTED = ConcurrentHashMap.newKeySet();

    private static final String REGISTRY = "net/minecraft/core/Registry";
    private static final String L_REGISTRY = "L" + REGISTRY + ";";
    private static final String IDENTIFIER = "Lnet/minecraft/resources/Identifier;";

    // 26.4 registers each renderer provider under its type's id, and builds renderers from these registries.
    private static final String CLIENT_REGISTRIES = "net/minecraft/client/core/registries/BuiltInClientRegistries";
    static final Member ENTITY_RENDERER = new Member(CLIENT_REGISTRIES, "ENTITY_RENDERER", L_REGISTRY, true);
    static final Member BLOCK_ENTITY_RENDERER = new Member(CLIENT_REGISTRIES, "BLOCK_ENTITY_RENDERER", L_REGISTRY, true);
    private static final String REGISTRIES = "net/minecraft/core/registries/BuiltInRegistries";
    static final Member ENTITY_TYPE = new Member(REGISTRIES, "ENTITY_TYPE", "Lnet/minecraft/core/DefaultedRegistry;", true);
    static final Member BLOCK_ENTITY_TYPE = new Member(REGISTRIES, "BLOCK_ENTITY_TYPE", L_REGISTRY, true);
    static final Member RESOURCE_KEY_OF = Member.virtual(REGISTRY, "getResourceKey", "(Ljava/lang/Object;)Ljava/util/Optional;");
    static final Member KEY_ID = Member.virtual("net/minecraft/resources/ResourceKey", "identifier", "()" + IDENTIFIER);
    static final Member CONTAINS_KEY = Member.virtual(REGISTRY, "containsKey", "(" + IDENTIFIER + ")Z");
    static final Member REGISTER = Member.staticMethod(REGISTRY, "register",
            "(" + L_REGISTRY + IDENTIFIER + "Ljava/lang/Object;)Ljava/lang/Object;");

    private LegacyRendererRegistries() {}

    /** Old {@code EntityRendererRegistry.register(EntityType, EntityRendererProvider)}. */
    public static void registerEntityRenderer(Object entityType, Object provider) {
        register("entity", ENTITY_RENDERER, ENTITY_TYPE, entityType, provider);
    }

    /** Old {@code BlockEntityRendererRegistry.register(BlockEntityType, BlockEntityRendererProvider)}. */
    public static void registerBlockEntityRenderer(Object blockEntityType, Object provider) {
        register("block entity", BLOCK_ENTITY_RENDERER, BLOCK_ENTITY_TYPE, blockEntityType, provider);
    }

    private static void register(String what, Member renderers, Member types, Object type, Object provider) {
        Object rendererRegistry = call(HostLink.require(renderers));
        Object typeRegistry = call(HostLink.require(types));
        // The renderer goes under the type's own id, which a type not yet registered does not have.
        Optional<?> key = (Optional<?>) call(HostLink.require(RESOURCE_KEY_OF), typeRegistry, type);
        if (key.isEmpty()) {
            warnOnce(what + ":" + type, "A mod registered a " + what + " renderer for " + type + ", which is not "
                    + "in its registry yet. 26.4 files renderers under their type's id, so this one is skipped. "
                    + "Register the type before its renderer.");
            return;
        }
        Object id = call(HostLink.require(KEY_ID), key.get());
        // Old Fabric API let a later call replace a renderer; a 26.4 registry refuses a second entry.
        if ((boolean) call(HostLink.require(CONTAINS_KEY), rendererRegistry, id)) {
            warnOnce(what + ":" + id, "A mod registered a second " + what + " renderer for " + id + ". 26.4 keeps "
                    + "the first one, because its renderer registry cannot replace an entry.");
            return;
        }
        try {
            call(HostLink.require(REGISTER), rendererRegistry, id, provider);
        } catch (IllegalStateException e) {
            // A registry frozen after client setup refuses late registrations, which old Fabric API took.
            warnOnce(what + ":" + id, "A mod registered the " + what + " renderer for " + id + " after 26.4 "
                    + "closed its renderer registry, so it is skipped: " + e.getMessage());
        }
    }

    private static Object call(MethodHandle handle, Object... args) {
        try {
            return handle.invokeWithArguments(args);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }

    private static void warnOnce(String key, String message) {
        if (REPORTED.add(key)) LOGGER.warn(message);
    }
}
