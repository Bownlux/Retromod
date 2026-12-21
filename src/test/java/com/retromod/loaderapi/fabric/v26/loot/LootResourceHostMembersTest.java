/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.loot;

import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.fabric.v26.HostLink.Member;
import com.retromod.loaderapi.fabric.v26.HostSurface;
import com.retromod.loaderapi.fabric.v26.resource.LegacyConditionLookups;
import com.retromod.loaderapi.fabric.v26.resource.LegacyReloadKeys;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Every host member the loot and resource helpers call exists on each 26.x host that reaches it. */
class LootResourceHostMembersTest {

    /** Every {@link Member} constant of the loot and resource helpers, by {@code Class.FIELD}. */
    private static Map<String, Member> members() throws IllegalAccessException {
        Map<String, Member> members = new LinkedHashMap<>();
        for (Class<?> helper : List.of(LegacyLootBuilders.class, LegacyLootEvents.class, LegacyConditionLookups.class,
                LegacyReloadKeys.class)) {
            for (Field field : helper.getDeclaredFields()) {
                if (field.getType() == Member.class && Modifier.isStatic(field.getModifiers())) {
                    field.setAccessible(true);
                    members.put(helper.getSimpleName() + "." + field.getName(), (Member) field.get(null));
                }
            }
        }
        return members;
    }

    /** Whether the helpers call the member on {@code line}: the condition test took a new lookup type in 26.4. */
    private static boolean reachedOn(String label, String line) {
        boolean from264 = RetromodVersion.compareMcVersions(line, "26.4") >= 0;
        if (label.equals("LegacyConditionLookups.TEST_WITH_INFO_LOOKUP")) return !from264;
        if (label.equals("LegacyConditionLookups.TEST_WITH_GETTERS")) return from264;
        return true;
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.1", "26.2", "26.3", "26.4"})
    @DisplayName("The Fabric API members the loot and resource helpers call are on every host that reaches them")
    void fabricMembersExist(String line) throws Exception {
        HostSurface surface = HostSurface.forLine(line);
        List<String> missing = new ArrayList<>();
        int checked = 0;
        for (Map.Entry<String, Member> entry : members().entrySet()) {
            Member member = entry.getValue();
            if (!member.owner().startsWith("net/fabricmc/fabric/") || !reachedOn(entry.getKey(), line)) continue;
            checked++;
            if (surface.member(member.owner(), member.name(), member.desc()) == HostSurface.Presence.MISSING) {
                missing.add(entry.getKey() + " " + member.owner() + "." + member.name() + member.desc());
            }
        }
        assertTrue(checked >= 14, "the member list lost its Fabric API members on " + line + ": " + checked);
        assertEquals(List.of(), missing, "on " + line);
    }

    @ParameterizedTest(name = "in {0}")
    @ValueSource(strings = {"26.1.2", "26.2", "26.3", "26.4"})
    @DisplayName("The Minecraft members the loot and resource helpers call are in the local client jars")
    void minecraftMembersExist(String version) throws Exception {
        Path jar = releaseJar(version);
        assumeTrue(jar != null, "no local " + version + " release client jar; it is local test material");
        String line = version.chars().filter(c -> c == '.').count() > 1
                ? version.substring(0, version.lastIndexOf('.')) : version;
        List<String> missing = new ArrayList<>();
        int checked = 0;
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (Map.Entry<String, Member> entry : members().entrySet()) {
                Member member = entry.getValue();
                if (!member.owner().startsWith("net/minecraft/") || !reachedOn(entry.getKey(), line)) continue;
                checked++;
                if (!declaredInHierarchy(zip, member)) {
                    missing.add(entry.getKey() + " " + member.owner() + "." + member.name() + member.desc());
                }
            }
        }
        assertTrue(checked >= 6, "the member list lost its Minecraft members: " + checked);
        assertEquals(List.of(), missing, "in " + jar);
    }

    /** The release client jar for {@code version}, from the launcher's library or the test folder, or null. */
    private static Path releaseJar(String version) throws Exception {
        String name = "minecraft-" + version + "-client.jar";
        for (Path candidate : List.of(
                Path.of(System.getProperty("user.home"), "Library/Application Support/PrismLauncher/libraries",
                        "com/mojang/minecraft", version, name),
                Path.of("test-jars-mixin", name))) {
            if (!Files.exists(candidate)) continue;
            // A snapshot saved under the release name lacks members the release added.
            try (ZipFile zip = new ZipFile(candidate.toFile())) {
                var entry = zip.getEntry("version.json");
                String json = entry == null ? "" : new String(zip.getInputStream(entry).readAllBytes());
                if (json.contains("\"id\": \"" + version + "\"") || json.contains("\"id\":\"" + version + "\"")) {
                    return candidate;
                }
            }
        }
        return null;
    }

    /** Whether the owner or a supertype in the jar declares the member, as a handle lookup finds it. */
    private static boolean declaredInHierarchy(ZipFile zip, Member member) throws Exception {
        List<String> pending = new ArrayList<>(List.of(member.owner()));
        while (!pending.isEmpty()) {
            var entry = zip.getEntry(pending.remove(0) + ".class");
            if (entry == null) continue;
            ClassNode node = new ClassNode();
            new ClassReader(zip.getInputStream(entry).readAllBytes()).accept(node, ClassReader.SKIP_CODE);
            boolean found = member.desc().startsWith("(")
                    ? node.methods.stream().anyMatch(m -> m.name.equals(member.name()) && m.desc.equals(member.desc()))
                    : node.fields.stream().anyMatch(f -> f.name.equals(member.name()) && f.desc.equals(member.desc()));
            if (found) return true;
            if (node.superName != null) pending.add(node.superName);
            pending.addAll(node.interfaces);
        }
        return false;
    }
}
