/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.menu;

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
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Every host member LegacyMenus calls exists on each 26.x host it calls it on. */
class MenuHostMembersTest {

    /** Members 26.4 removed; LegacyMenus calls them before 26.4 only. */
    private static final Set<Member> BEFORE_264 = Set.of(LegacyMenus.REGISTER_SCREEN, LegacyMenus.BUF_REGISTRY_ACCESS);
    /** Members only 26.4 has; LegacyMenus calls them there only. */
    private static final Set<Member> FROM_264 = Set.of(LegacyMenus.REGISTER_SCREEN_264, LegacyMenus.MENU_SCREEN_REGISTRY,
            LegacyMenus.BUF_HOLDERS, LegacyMenus.BUF_IDS, LegacyMenus.NEW_REGISTRY_BUF_264);

    private static List<Member> members() throws IllegalAccessException {
        List<Member> members = new ArrayList<>();
        for (Field field : LegacyMenus.class.getDeclaredFields()) {
            if (field.getType() == Member.class && Modifier.isStatic(field.getModifiers())) {
                field.setAccessible(true);
                members.add((Member) field.get(null));
            }
        }
        return members;
    }

    private static boolean calledOn(Member member, String host) {
        boolean from264 = RetromodVersion.compareMcVersions(host, "26.4") >= 0;
        return from264 ? !BEFORE_264.contains(member) : !FROM_264.contains(member);
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.1", "26.2", "26.3", "26.4"})
    @DisplayName("The Fabric API members LegacyMenus calls are on every indexed host")
    void fabricMembersExist(String line) throws Exception {
        HostSurface surface = HostSurface.forLine(line);
        List<String> missing = new ArrayList<>();
        for (Member member : members()) {
            if (!member.owner().startsWith("net/fabricmc/fabric/")) continue;
            if (surface.member(member.owner(), member.name(), member.desc()) == HostSurface.Presence.MISSING) {
                missing.add(member.owner() + "." + member.name() + member.desc());
            }
        }
        assertEquals(List.of(), missing, "on " + line);
    }

    @ParameterizedTest(name = "in {0}")
    @CsvSource({"minecraft-26.1.2-client.jar, 26.1.2", "minecraft-26.3-client.jar, 26.3",
            "minecraft-26.4-client.jar, 26.4"})
    @DisplayName("The Minecraft members LegacyMenus calls on each host are in its local client jar")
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
                boolean found = entry != null && (member.desc().startsWith("(")
                        ? node.methods.stream().anyMatch(m -> m.name.equals(member.name()) && m.desc.equals(member.desc()))
                        : node.fields.stream().anyMatch(f -> f.name.equals(member.name()) && f.desc.equals(member.desc())));
                if (!found) missing.add(member.owner() + "." + member.name() + member.desc());
            }
        }
        assertEquals(List.of(), missing, "in " + jarName);
    }
}
