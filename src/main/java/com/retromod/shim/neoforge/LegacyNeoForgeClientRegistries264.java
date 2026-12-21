/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.common.RebuiltApiClasses;
import com.retromod.shim.forge.ModConstructorHooks;
import com.retromod.util.McReflect;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Rebuilds the client registration events (particles, renderers, menu screens, item model types and more) that NeoForge 26.4 replaced with client registries. */
public final class LegacyNeoForgeClientRegistries264 {

    static final String NEO_EVENT = "net/neoforged/neoforge/client/event/";
    static final String FORGE_EVENT = "net/minecraftforge/client/event/";
    static final String ROOT = RebuiltApiClasses.ROOT + "neoforge/client/registries/";
    /** The rebuilt class whose {@code install()} posts this jar's stand-ins while NeoForge fills its client registries. */
    public static final String INSTALLER = ROOT + "LegacyClientRegistrations";
    static final String PARTICLES = ROOT + "LegacyParticleProvidersEvent";
    static final String RENDERERS = ROOT + "LegacyRenderersEvent";
    static final String MENU_SCREENS = ROOT + "LegacyMenuScreensEvent";
    /** Each removed event by its name under the loader's event package, and the stand-in it becomes. */
    static final Map<String, String> EVENTS = events();
    // Every NeoForge host ships this class, so reading it tells a running NeoForge host from an offline run.
    static final String ANCHOR = "net/neoforged/neoforge/common/NeoForge";
    static final String CLIENT_REGISTRIES = "net/minecraft/client/core/registries/ClientRegistries";
    /** The first NeoForge host that keeps particle providers, renderers and menu screens in client registries. */
    public static final String FIRST_HOST = "26.4";
    static final String HOOK_KEY = "legacy-client-registries-neoforge";
    private static final ModConstructorHooks.Call INSTALL =
            new ModConstructorHooks.Call(ModConstructorHooks.Position.HEAD, INSTALLER, "install", "()V", List.of());

    private LegacyNeoForgeClientRegistries264() {}

    private static Map<String, String> events() {
        Map<String, String> events = new LinkedHashMap<>();
        events.put("RegisterParticleProvidersEvent", PARTICLES);
        events.put("EntityRenderersEvent$RegisterRenderers", RENDERERS);
        events.put("RegisterMenuScreensEvent", MENU_SCREENS);
        // NeoForge 26.1 to 26.3 events whose types 26.4 also moved into client registries.
        events.put("RegisterItemModelsEvent", ROOT + "LegacyItemModelsEvent");
        events.put("RegisterColorHandlersEvent$ItemTintSources", ROOT + "LegacyItemTintSourcesEvent");
        events.put("RegisterConditionalItemModelPropertyEvent", ROOT + "LegacyConditionalPropertiesEvent");
        events.put("RegisterRangeSelectItemModelPropertyEvent", ROOT + "LegacyRangeSelectPropertiesEvent");
        events.put("RegisterSelectItemModelPropertyEvent", ROOT + "LegacySelectPropertiesEvent");
        events.put("RegisterSpecialModelRendererEvent", ROOT + "LegacySpecialModelRenderersEvent");
        events.put("RegisterSpriteSourcesEvent", ROOT + "LegacySpriteSourcesEvent");
        events.put("ModelEvent$RegisterLoaders", ROOT + "LegacyModelLoadersEvent");
        events.put("RegisterBlockStateModels", ROOT + "LegacyBlockStateModelsEvent");
        events.put("RegisterDebugEntriesEvent", ROOT + "LegacyDebugEntriesEvent");
        events.put("RegisterCustomEnvironmentEffectRendererEvent", ROOT + "LegacyEnvironmentRenderersEvent");
        return events;
    }

    /** The NeoForge 26.4 shim calls this; it registers where the host has the client registries and not the old events. */
    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        if (!McReflect.isNeoForge() || !hostTakesBridge(host)) return;
        RebuiltApiClasses.registerTree(t, INSTALLER);
        // A subscriber class that names a missing event loses every listener it has, so each old event resolves to a
        // stand-in that @SubscribeEvent methods and addListener method references subscribe to on NeoForge's bus.
        // A Forge mod's names reach NeoForge's through the event renames; both register for the offline Forge chain.
        for (Map.Entry<String, String> event : EVENTS.entrySet()) {
            t.registerClassRedirect(NEO_EVENT + event.getKey(), event.getValue());
            t.registerClassRedirect(FORGE_EVENT + event.getKey(), event.getValue());
        }
        // Each jar's copy posts its own stand-ins, set up while its mods construct.
        ModConstructorHooks.register(t, HOOK_KEY, LegacyNeoForgeClientRegistries264::plan);
    }

    /** Whether the host fills client registries instead of posting the old events; offline or on a server, by version. */
    static boolean hostTakesBridge(Function<String, ClassNode> host) {
        // Offline the CLI reads only the vanilla jar, so the target version stands in for the host.
        if (host.apply(ANCHOR) == null) return fromFirstHost();
        if (host.apply(NEO_EVENT + "RegisterParticleProvidersEvent") != null) return false;
        // A dedicated server has no client classes, and its old client subscribers keep the same names as a client's.
        ClassNode registries = host.apply(CLIENT_REGISTRIES);
        if (registries == null) return fromFirstHost();
        return hasFields(registries, "PARTICLE_PROVIDER", "ENTITY_RENDERER", "BLOCK_ENTITY_RENDERER", "MENU_SCREEN");
    }

    private static boolean fromFirstHost() {
        return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, FIRST_HOST) >= 0;
    }

    private static boolean hasFields(ClassNode owner, String... names) {
        List<String> missing = new ArrayList<>(List.of(names));
        for (FieldNode field : owner.fields) missing.remove(field.name);
        return missing.isEmpty();
    }

    /** The install call in each {@code @Mod} constructor of a jar whose original classes name an old event, or null. */
    static ModConstructorHooks.JarPlan plan(Map<String, byte[]> classes, Map<String, String> modIds) {
        for (byte[] original : classes.values()) {
            String text = new String(original, StandardCharsets.ISO_8859_1);
            for (String event : EVENTS.keySet()) {
                if (namesClass(text, NEO_EVENT + event) || namesClass(text, FORGE_EVENT + event)) {
                    return (modClass, modId) -> List.of(INSTALL);
                }
            }
        }
        return null;
    }

    // The exact class name: a nested class such as RegisterRenderers$Inner or a longer name does not count.
    private static boolean namesClass(String text, String name) {
        int from = 0;
        while (true) {
            int at = text.indexOf(name, from);
            if (at < 0) return false;
            int next = at + name.length();
            if (next == text.length() || !isNamePart(text.charAt(next))) return true;
            from = at + 1;
        }
    }

    // A class name goes on with a letter, digit, '_' or '$'; a descriptor's ';' or the next constant's tag ends it.
    private static boolean isNamePart(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '$';
    }
}
