/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.screen;

import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.fabric.v26.HostLink.Member;
import com.retromod.loaderapi.fabric.v26.HostSurface;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Every host member the old screen input and 26.4 render event helpers call exists on each 26.x host they serve. */
class ScreenInputMembersTest {

    /** The 26.4 members, which the helpers call on 26.4 and newer only. */
    private static final Set<Member> FROM_264 = Set.of(LegacyScreenInput.BEFORE_EXTRACT_264,
            LegacyScreenInput.AFTER_EXTRACT_264, LegacyScreenInput.AFTER_BACKGROUND_264,
            LegacyScreenInput.AFTER_FOREGROUND_264, LegacyScreenInput.NEW_KEY_EVENT_264, HostGui.GRAPHICS_MOUSE_X,
            HostGui.GRAPHICS_MOUSE_Y, HostGui.GRAPHICS_PARTIAL_TICKS);
    /** The member 26.4 replaced, which the helpers call before 26.4 only. */
    private static final Set<Member> BEFORE_264 = Set.of(LegacyScreenInput.NEW_KEY_EVENT);

    private static List<Member> members() throws IllegalAccessException {
        List<Member> members = new ArrayList<>(LegacyScreenInput.HOST_CALLBACKS.values());
        for (Field field : LegacyScreenInput.class.getDeclaredFields()) {
            if (field.getType() == Member.class && Modifier.isStatic(field.getModifiers())) {
                field.setAccessible(true);
                members.add((Member) field.get(null));
            }
        }
        members.addAll(List.of(HostGui.GRAPHICS_MOUSE_X, HostGui.GRAPHICS_MOUSE_Y, HostGui.GRAPHICS_PARTIAL_TICKS));
        return members;
    }

    private static boolean calledOn(Member member, String host) {
        boolean from264 = RetromodVersion.compareMcVersions(host, "26.4") >= 0;
        return from264 ? !BEFORE_264.contains(member) : !FROM_264.contains(member);
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.1", "26.2", "26.3", "26.4"})
    @DisplayName("The Fabric API callbacks the screen input helpers call are on every indexed host")
    void fabricMembersExist(String line) throws Exception {
        HostSurface surface = HostSurface.forLine(line);
        List<String> missing = new ArrayList<>();
        int checked = 0;
        for (Member member : members()) {
            if (!member.owner().startsWith("net/fabricmc/fabric/") || !calledOn(member, line)) continue;
            checked++;
            if (surface.member(member.owner(), member.name(), member.desc()) == HostSurface.Presence.MISSING) {
                missing.add(member.owner() + "." + member.name() + member.desc());
            }
        }
        assertTrue(checked >= 16, "the member list lost its Fabric API members");
        assertEquals(List.of(), missing, "on " + line);
    }

    @ParameterizedTest(name = "in {0}")
    @CsvSource({"minecraft-26.1.2-client.jar, 26.1.2", "minecraft-26.3-client.jar, 26.3",
            "minecraft-26.4-client.jar, 26.4"})
    @DisplayName("The Minecraft members the screen input helpers call on each host are in its local client jar")
    void minecraftMembersExist(String jarName, String host) throws Exception {
        Path jar = Path.of("test-jars-mixin", jarName);
        assumeTrue(Files.exists(jar), jar + " is local test material and is not checked in");
        List<String> missing = new ArrayList<>();
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (Member member : members()) {
                if (!member.owner().startsWith("net/minecraft/") || !calledOn(member, host)) continue;
                var entry = zip.getEntry(member.owner() + ".class");
                ClassNode node = new ClassNode();
                if (entry != null) {
                    new ClassReader(zip.getInputStream(entry).readAllBytes()).accept(node, ClassReader.SKIP_CODE);
                }
                if (entry == null || node.methods.stream().noneMatch(m -> m.name.equals(member.name())
                        && m.desc.equals(member.desc()))) {
                    missing.add(member.owner() + "." + member.name() + member.desc());
                }
            }
        }
        assertEquals(List.of(), missing, "in " + jarName);
    }
}
