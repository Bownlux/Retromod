/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.render;

import com.retromod.loaderapi.fabric.v26.HostEvents;
import com.retromod.loaderapi.fabric.v26.HostLink.Member;
import com.retromod.loaderapi.fabric.v26.render.shared.LegacySpriteRegistry;
import com.retromod.loaderapi.fabric.v26.render.shared.LegacySpriteRegistryCallback;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** The old textures v0 atlas events on 26.x, which builds atlases from resource files instead. */
public final class LegacySprites {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod-LoaderApi");
    private static final String EVENT_DESC = "L" + HostEvents.EVENT + ";";
    static final Member CREATE_EVENT = Member.staticMethod("net/fabricmc/fabric/api/event/EventFactory",
            "createArrayBacked", "(Ljava/lang/Class;Ljava/util/function/Function;)" + EVENT_DESC);
    static final Member INVOKER = Member.virtual(HostEvents.EVENT, "invoker", "()Ljava/lang/Object;");
    static final Member REGISTER = Member.virtual(HostEvents.EVENT, "register", "(Ljava/lang/Object;)V");
    static final String LIFECYCLE = "net/fabricmc/fabric/api/client/event/lifecycle/v1/ClientLifecycleEvents";
    static final String BLOCK_ATLAS = "minecraft:textures/atlas/blocks.png";

    // One event per old atlas id, in the order mods first asked for them.
    private static final Map<String, Object> EVENTS = new ConcurrentHashMap<>();
    private static final List<String> ORDER = new ArrayList<>();

    private LegacySprites() {}

    /** Old {@code ClientSpriteRegistryCallback.event(Identifier)}: the event for one old atlas id. */
    public static Object event(Object atlasId) {
        return eventFor(atlasId.toString());
    }

    /** Old {@code ClientSpriteRegistryCallback.EVENT}: the block atlas event. */
    public static Object blockAtlasEvent() {
        return eventFor(BLOCK_ATLAS);
    }

    /** Old {@code ClientSpriteRegistryCallback.registerBlockAtlas(callback)}. */
    public static void registerBlockAtlas(Object callback) {
        HostEvents.call(REGISTER, blockAtlasEvent(), callback);
    }

    private static synchronized Object eventFor(String atlas) {
        Object event = EVENTS.get(atlas);
        if (event != null) return event;
        Function<LegacySpriteRegistryCallback[], LegacySpriteRegistryCallback> invoker =
                callbacks -> (atlasTexture, registry) -> runEach(callbacks, atlasTexture, registry);
        event = HostEvents.call(CREATE_EVENT, LegacySpriteRegistryCallback.class, invoker);
        // The first old atlas event asks the client to run them all once it has started.
        if (EVENTS.isEmpty()) {
            try {
                HostEvents.listen(LIFECYCLE, "CLIENT_STARTED", LIFECYCLE + "$ClientStarted",
                        "old atlas sprite callbacks", args -> {
                            fireAll();
                            return null;
                        });
            } catch (IllegalStateException noClient) {
                // A dedicated server has no client lifecycle and no atlases; the event still takes callbacks.
                LOGGER.debug("Old atlas sprite callbacks will not run here: {}", noClient.getMessage());
            }
        }
        EVENTS.put(atlas, event);
        ORDER.add(atlas);
        return event;
    }

    /** Runs each old callback on its own, so one that fails does not stop the others. */
    private static void runEach(LegacySpriteRegistryCallback[] callbacks, Object atlasTexture, Object registry) {
        for (LegacySpriteRegistryCallback callback : callbacks) {
            try {
                callback.registerLegacySprites(atlasTexture, registry);
            } catch (RuntimeException | LinkageError e) {
                LOGGER.warn("An old atlas sprite callback ({}) failed: {}", callback.getClass().getName(), e.toString());
            }
        }
    }

    /** Runs every old atlas callback once, with no atlas object, and reports the sprites 26.x will not stitch. */
    static synchronized void fireAll() {
        // 26.x lists each atlas's sprites in its resource files, so only the folders those name are
        // included, such as block/ for the block atlas and particle/ for particles.
        for (String atlas : List.copyOf(ORDER)) {
            List<String> asked = new ArrayList<>();
            LegacySpriteRegistry registry = new LegacySpriteRegistry(Map.of(), id -> asked.add(String.valueOf(id)));
            LegacySpriteRegistryCallback invoker = (LegacySpriteRegistryCallback) HostEvents.call(INVOKER, EVENTS.get(atlas));
            invoker.registerLegacySprites(null, registry);
            List<String> missed = new ArrayList<>();
            for (String id : asked) {
                if (!includedByDefault(atlas, id)) missed.add(id);
            }
            if (!missed.isEmpty()) {
                LOGGER.info("Old mods asked atlas {} for {} sprites that Minecraft 26.x does not stitch into it, "
                        + "because 26.x atlases list their sprites in resource files: {}", atlas, missed.size(),
                        missed.size() > 10 ? missed.subList(0, 10) + " and more" : missed);
            }
        }
    }

    /** Whether 26.x's own atlas files already include {@code id} in {@code atlas}. */
    static boolean includedByDefault(String atlas, String id) {
        String path = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        if (atlas.endsWith("/blocks.png")) return path.startsWith("block/");
        if (atlas.endsWith("/particles.png")) return path.startsWith("particle/");
        return false;
    }
}
