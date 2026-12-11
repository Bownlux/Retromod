/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Every host member the batch T1 to T3 helpers call exists on each 26.x host that registers them. */
class TransferBiomeTagHostMembersTest {

    private static final String ROOT = "com/retromod/legacyapi/fabric/";
    /** The rebuilt classes batches T1 to T3 ship; every one is registered from 26.1. */
    private static final List<String> HELPERS = List.of("transfer/LegacyTransferCalls", "transfer/LegacySingleViewIterator",
            "transfer/LegacyFluidAttributeHandler", "biome/LegacyBiomeContexts", "recipe/LegacyIngredientSerializer", "recipe/LegacyIngredientCodecs",
            "recipe/LegacyIngredientCodecs$JsonMapCodec", "recipe/LegacyIngredientCalls", "registry/LegacyRegistryCalls",
            "registry/LegacyRegistryEntryRemovedCallback", "event/LegacyEventCalls", "pick/LegacyPickEvents",
            "pick/LegacyPickEvents$Gatherers", "pick/LegacyPickEvents$Appliers", "pick/LegacyPickEvents$Pickers",
            "pick/LegacyClientPickBlockGatherCallback", "pick/LegacyClientPickBlockApplyCallback",
            "pick/LegacyClientPickBlockCallback", "pick/LegacyEntityPickInteractionAware", "entity/LegacyEventResults",
            "entity/LegacySleepTimeEvents");

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.1", "26.2", "26.3", "26.4"})
    @DisplayName("The Fabric API members the helpers call are on every host surface")
    void fabricMembersExist(String line) throws IOException {
        HostSurface surface = HostSurface.forLine(line);
        List<String> missing = new ArrayList<>();
        int checked = 0;
        for (String[] member : members()) {
            if (!member[0].startsWith("net/fabricmc/fabric/")) continue;
            checked++;
            if (surface.member(member[0], member[1], member[2]) == HostSurface.Presence.MISSING) {
                missing.add(member[0] + "." + member[1] + member[2]);
            }
        }
        assertTrue(checked >= 20, "the helpers lost their Fabric API calls: " + checked);
        assertEquals(List.of(), missing, "on " + line);
    }

    @ParameterizedTest(name = "in {0}")
    @ValueSource(strings = {"26.3", "26.4"})
    @DisplayName("The Minecraft and library members the helpers call are in the local host jars")
    void minecraftMembersExist(String host) throws IOException {
        Path folder = hostFolder(host);
        assumeTrue(folder != null, "no local " + host + " host jars; they are local test material");
        List<ZipFile> jars = new ArrayList<>();
        try (Stream<Path> files = Files.list(folder)) {
            for (Path jar : files.filter(path -> path.toString().endsWith(".jar")).toList()) jars.add(new ZipFile(jar.toFile()));
        }
        Set<String> missing = new TreeSet<>();
        try {
            for (String[] member : members()) {
                boolean game = member[0].startsWith("net/minecraft/") || member[0].startsWith("com/mojang/");
                if (game && !declaredInHierarchy(jars, member[0], member[1], member[2])) {
                    missing.add(member[0] + "." + member[1] + member[2]);
                }
            }
        } finally {
            for (ZipFile jar : jars) jar.close();
        }
        assertEquals(Set.of(), missing, "in " + folder);
    }

    @ParameterizedTest(name = "in {0}")
    @ValueSource(strings = {"26.3", "26.4"})
    @DisplayName("The members the game rule helpers name, directly or by reflection on 26.4, are in the local host jars")
    void gameRuleMembersExist(String host) throws IOException {
        Path folder = hostFolder(host);
        assumeTrue(folder != null, "no local " + host + " host jars; they are local test material");
        String arguments = "net/minecraft/commands/arguments/";
        String brigadier = "com/mojang/brigadier/arguments/";
        List<String[]> members = new ArrayList<>(List.of(
                // LegacyFabricGameRuleApi.hasRegistration, on every 26.x host.
                new String[]{"net/minecraft/resources/Identifier", "tryParse", "(Ljava/lang/String;)Lnet/minecraft/resources/Identifier;"},
                new String[]{"net/minecraft/core/Registry", "containsKey", "(Lnet/minecraft/resources/Identifier;)Z"}));
        if (host.equals("26.4")) {
            // LegacyGameRuleArguments, whose rows start at 26.4.
            members.addAll(List.of(
                    new String[]{"net/fabricmc/fabric/api/gamerule/v1/GameRuleBuilder", "argumentType",
                            "(L" + arguments + "SerializableArgument$ContextFree;)Lnet/fabricmc/fabric/api/gamerule/v1/GameRuleBuilder;"},
                    new String[]{arguments + "SerializableArgument$BrigadierWrapper", "argument", "()L" + arguments + "SerializableArgument;"},
                    new String[]{arguments + "BooleanArgument", "bool", "()L" + brigadier + "ArgumentType;"},
                    new String[]{arguments + "IntegerArgument", "integer", "(II)L" + brigadier + "ArgumentType;"},
                    new String[]{arguments + "DoubleArgument", "doubleArg", "(DD)L" + brigadier + "ArgumentType;"},
                    new String[]{brigadier + "IntegerArgumentType", "getMinimum", "()I"},
                    new String[]{brigadier + "IntegerArgumentType", "getMaximum", "()I"},
                    new String[]{brigadier + "DoubleArgumentType", "getMinimum", "()D"},
                    new String[]{brigadier + "DoubleArgumentType", "getMaximum", "()D"}));
        }
        List<ZipFile> jars = new ArrayList<>();
        try (Stream<Path> files = Files.list(folder)) {
            for (Path jar : files.filter(path -> path.toString().endsWith(".jar")).toList()) jars.add(new ZipFile(jar.toFile()));
        }
        Set<String> missing = new TreeSet<>();
        try {
            for (String[] member : members) {
                if (!declaredInHierarchy(jars, member[0], member[1], member[2])) missing.add(member[0] + "." + member[1] + member[2]);
            }
            // The 26.4 wrappers hold the context-free argument a game rule builder takes.
            if (host.equals("26.4")) {
                assertTrue(isContextFree(jars, arguments + "IntegerArgument"), "IntegerArgument is a context-free argument");
                assertTrue(isContextFree(jars, arguments + "BooleanArgument"), "BooleanArgument is a context-free argument");
            }
        } finally {
            for (ZipFile jar : jars) jar.close();
        }
        assertEquals(Set.of(), missing, "in " + folder);
    }

    @ParameterizedTest(name = "in {0}")
    @ValueSource(strings = {"26.3", "26.4"})
    @DisplayName("The members the helpers find by name, because older 26.x hosts lack them, are in the local host jars")
    void membersFoundByNameExist(String host) throws IOException {
        Path folder = hostFolder(host);
        assumeTrue(folder != null, "no local " + host + " host jars; they are local test material");
        // LegacySleepTimeEvents asks a 26.3 bed block for its own rule, as a straw bed has.
        String[] bedRule = {"net/minecraft/world/level/block/AbstractBedBlock", "getBedRule",
                "(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/attribute/BedRule;"};
        List<ZipFile> jars = new ArrayList<>();
        try (Stream<Path> files = Files.list(folder)) {
            for (Path jar : files.filter(path -> path.toString().endsWith(".jar")).toList()) jars.add(new ZipFile(jar.toFile()));
        }
        try {
            assertTrue(declaredInHierarchy(jars, bedRule[0], bedRule[1], bedRule[2]), "AbstractBedBlock.getBedRule in " + folder);
        } finally {
            for (ZipFile jar : jars) jar.close();
        }
    }

    @Test
    @DisplayName("The transfer helper reads a variant's own patch, never getComponents, which builds an item stack")
    void transferHelperNeverBuildsAStack() throws IOException {
        ClassNode node = read(TransferBiomeTagHostMembersTest.class.getClassLoader(), ROOT + "transfer/LegacyTransferCalls");
        assertTrue(node != null, "the transfer helper is on the test class path");
        List<String> calls = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.name.equals("getComponents")) {
                    calls.add(method.name + " -> " + call.owner);
                }
            }
        }
        assertEquals(List.of(), calls, "26.1 and newer bind item components only once a world's data loads, after mod init");
    }

    /** Whether {@code name} implements {@code SerializableArgument$ContextFree}, through its supertypes. */
    private static boolean isContextFree(List<ZipFile> jars, String name) throws IOException {
        Deque<String> pending = new ArrayDeque<>(List.of(name));
        Set<String> seen = new HashSet<>();
        while (!pending.isEmpty()) {
            String current = pending.pop();
            if (current.equals("net/minecraft/commands/arguments/SerializableArgument$ContextFree")) return true;
            if (!seen.add(current)) continue;
            ClassNode node = readFrom(jars, current);
            if (node == null) continue;
            if (node.superName != null) pending.add(node.superName);
            pending.addAll(node.interfaces);
        }
        return false;
    }

    /** Every method and field the helpers call, as {owner, name, desc}. */
    private static List<String[]> members() throws IOException {
        List<String[]> members = new ArrayList<>();
        for (String helper : HELPERS) {
            ClassNode node = read(TransferBiomeTagHostMembersTest.class.getClassLoader(), ROOT + helper);
            assertTrue(node != null, "the rebuilt class " + helper + " is on the test class path");
            for (MethodNode method : node.methods) {
                for (AbstractInsnNode insn : method.instructions) {
                    if (insn instanceof MethodInsnNode call) members.add(new String[]{call.owner, call.name, call.desc});
                    if (insn instanceof FieldInsnNode field) members.add(new String[]{field.owner, field.name, field.desc});
                }
            }
        }
        return members;
    }

    /** Whether {@code owner} or a supertype in the jars declares the member; a JDK supertype is trusted. */
    private static boolean declaredInHierarchy(List<ZipFile> jars, String owner, String name, String desc) throws IOException {
        Deque<String> pending = new ArrayDeque<>(List.of(owner));
        Set<String> seen = new HashSet<>();
        while (!pending.isEmpty()) {
            String current = pending.pop();
            if (!seen.add(current)) continue;
            if (current.startsWith("java/")) return true;
            ClassNode node = readFrom(jars, current);
            if (node == null) continue;
            boolean method = desc.startsWith("(");
            if (method && node.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(desc))) return true;
            if (!method && node.fields.stream().anyMatch(f -> f.name.equals(name) && f.desc.equals(desc))) return true;
            if (node.superName != null) pending.add(node.superName);
            pending.addAll(node.interfaces);
        }
        return false;
    }

    private static ClassNode readFrom(List<ZipFile> jars, String name) throws IOException {
        for (ZipFile jar : jars) {
            var entry = jar.getEntry(name + ".class");
            if (entry == null) continue;
            try (InputStream in = jar.getInputStream(entry)) {
                ClassNode node = new ClassNode();
                new ClassReader(in).accept(node, ClassReader.SKIP_CODE);
                return node;
            }
        }
        return null;
    }

    private static ClassNode read(ClassLoader loader, String name) throws IOException {
        try (InputStream in = loader.getResourceAsStream(name + ".class")) {
            if (in == null) return null;
            ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, 0);
            return node;
        }
    }

    /** The folder of local host jars for {@code host}, beside the work tree, or null. */
    private static Path hostFolder(String host) {
        String name = "h" + host.replace(".", "") + "fab";
        for (String base : List.of("../../issuetest/v264", "../issuetest/v264")) {
            Path folder = Path.of(base, name);
            if (Files.isDirectory(folder)) return folder;
        }
        return null;
    }
}
