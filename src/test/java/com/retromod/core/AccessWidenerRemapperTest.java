/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.mapping.IntermediaryToMojangMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * An intermediary access widener / classTweaker crashes Fabric's classTweaker reader on a 26.1+
 * (official-namespace) host before any mixin/mod construction (no crash-report). Retromod must remap
 * the header namespace to {@code official} and every {@code class_/method_/field_} token to Mojang.
 * Found via an in-game 26.2 Fabric launch: cloth-config (nested in AppleSkin) ships
 * {@code accessWidener v1 intermediary} and the OFFLINE batch path (unlike the runtime path) left it
 * unremapped, dying with {@code ClassTweakerFormatException: Namespace (intermediary) does not match
 * current runtime namespace (official)}.
 */
class AccessWidenerRemapperTest {

    private final IntermediaryToMojangMapper mapper = IntermediaryToMojangMapper.getInstance();
    private final RetromodTransformer transformer = RetromodTransformer.getInstance();

    @AfterEach
    void clearRedirects() {
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("header namespace intermediary -> official, and body tokens remap to Mojang")
    void remapsHeaderAndBody() {
        // class_310 -> net/minecraft/client/Minecraft (a stable, always-present mapping)
        String expectClass = mapper.mapClass("net/minecraft/class_310");
        assertEquals("net/minecraft/client/Minecraft", expectClass, "sanity: mapping data loaded");

        String aw = "accessWidener\tv1\tintermediary\n"
                + "accessible\tclass\tnet/minecraft/class_310\n"
                + "# a comment stays\n"
                + "\n"
                + "accessible\tfield\tnet/minecraft/class_310\tfield_1724\tLnet/minecraft/class_638;\n";
        String out = AccessWidenerRemapper.remapToOfficial(aw, mapper);

        String header = out.split("\n", 2)[0];
        assertTrue(header.contains("official") && !header.contains("intermediary"),
                "the header namespace must become official: [" + header + "]");
        assertTrue(out.contains("net/minecraft/client/Minecraft"),
                "class_310 must be remapped to its Mojang name in the body");
        assertFalse(out.contains("class_310"), "no intermediary class token should remain");
        assertTrue(out.contains("# a comment stays"), "comments are preserved");
    }

    @Test
    @DisplayName("a non-intermediary (already-official or named) AW is returned unchanged")
    void leavesNonIntermediaryAlone() {
        String named = "accessWidener\tv2\tnamed\naccessible\tclass\tnet/minecraft/client/Minecraft\n";
        assertEquals(named, AccessWidenerRemapper.remapToOfficial(named, mapper),
                "only intermediary AWs are remapped; a named/official one is untouched");
        assertNull(AccessWidenerRemapper.remapToOfficial(null, mapper), "null is tolerated");
    }

    @Test
    @DisplayName("an official classTweaker follows the class and field renames the shims register, as the mod's code does")
    void officialEntriesFollowRegisteredRenames() {
        String shaders = "net/minecraft/client/renderer/ShaderManager";
        transformer.registerClassRedirect(shaders + "$CompilationCache", shaders + "$PostChainCache");
        transformer.registerFieldRedirect(shaders, "compilationCache", shaders, "postChains");
        String tweaker = "classTweaker v1 official\n"
                + "accessible field " + shaders + " compilationCache L" + shaders + "$CompilationCache;\n"
                + "accessible field " + shaders + "$CompilationCache configs L" + shaders + "$Configs; # kept\n"
                + "accessible class " + shaders + "$CompilationCache\n"
                + "accessible field net/minecraft/client/Minecraft overlay Lnet/minecraft/client/gui/screens/Overlay;\n";

        String[] lines = AccessWidenerRemapper.remapToOfficial(tweaker, mapper).split("\n");

        assertEquals("accessible\tfield\t" + shaders + "\tpostChains\tL" + shaders + "$PostChainCache;", lines[1]);
        assertEquals("accessible\tfield\t" + shaders + "$PostChainCache\tconfigs\tL" + shaders + "$Configs; # kept", lines[2]);
        assertEquals("accessible\tclass\t" + shaders + "$PostChainCache", lines[3]);
        assertEquals("accessible field net/minecraft/client/Minecraft overlay Lnet/minecraft/client/gui/screens/Overlay;", lines[4],
                "an entry nothing renames stays byte for byte");
    }

    @Test
    @DisplayName("an entry is not moved onto a Retromod stand-in, which is not the host's class to open")
    void standInMovesAreNotOpened() {
        transformer.registerClassRedirect("net/minecraft/world/level/block/entity/FuelValues",
                "com/retromod/loaderapi/fabric/v26/content/shared/LegacyFuelValues");
        String tweaker = "accessWidener v2 official\naccessible class net/minecraft/world/level/block/entity/FuelValues\n";
        assertEquals(tweaker, AccessWidenerRemapper.remapToOfficial(tweaker, mapper));
    }
}
