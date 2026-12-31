/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static com.retromod.shim.common.LegacyComposterBridge.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** On 26.3, which moved compost chances into an item component, an old mod's composter table is rebuilt inside it. */
class LegacyComposterBridgeTest {

    private static final String MOD = "mod/Compost";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @BeforeEach
    void clean() {
        transformer.clearRedirectsForTesting();
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("A read of the old table calls the copy rebuilt in the mod, and the map calls stay as they were")
    void oldReadTakesTheRebuiltTable() {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        LegacyComposterBridge.register(transformer, composter(false));

        ClassNode out = node(transformer.transformClass(modClass(), MOD + ".class"));

        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : method(out, "register").instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name + call.desc);
            if (insn instanceof FieldInsnNode field) calls.add("field " + field.owner + "." + field.name);
        }
        assertEquals(List.of(REBUILT + ".compostables()" + MAP,
                "it/unimi/dsi/fastutil/objects/Object2FloatMap.put(Ljava/lang/Object;F)F"), calls);
        assertTrue(transformer.getSyntheticClasses().containsKey(REBUILT), "the table is embedded into the mod");
    }

    @Test
    @DisplayName("A host that still has the table, and an offline target before 26.3, keep the old field")
    void hostsWithTheTableKeepIt() {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        LegacyComposterBridge.register(transformer, composter(true));
        assertFalse(transformer.getSyntheticClasses().containsKey(REBUILT), "26.2 and older keep their table");

        RetromodVersion.TARGET_MC_VERSION = "26.2";
        LegacyComposterBridge.register(transformer, name -> null);
        assertFalse(transformer.getSyntheticClasses().containsKey(REBUILT), "offline, 26.2");

        RetromodVersion.TARGET_MC_VERSION = "26.3";
        LegacyComposterBridge.register(transformer, name -> null);
        assertTrue(transformer.getSyntheticClasses().containsKey(REBUILT), "offline, 26.3");
    }

    @ParameterizedTest(name = "NeoForge's Minecraft {0}")
    @ValueSource(strings = {"21.11.42", "26.1.2.60-beta", "26.2.0.0-beta", "26.3.0.43-beta"})
    @DisplayName("The real client jars: 1.21.11 to 26.2 have the table, 26.3 does not")
    void realClientJars(String version) throws Exception {
        Path jar = Path.of(System.getProperty("user.home"), "Library", "Application Support", "PrismLauncher",
                "libraries", "net", "neoforged", "minecraft-client-patched", version,
                "minecraft-client-patched-" + version + ".jar");
        Assumptions.assumeTrue(Files.isRegularFile(jar), "no Minecraft " + version + " jar");
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            Function<String, ClassNode> host = name -> {
                ZipEntry entry = zip.getEntry(name + ".class");
                if (entry == null) return null;
                try (InputStream in = zip.getInputStream(entry)) {
                    return node(in.readAllBytes());
                } catch (IOException unreadable) {
                    return null;
                }
            };
            assertEquals(version.startsWith("26.3"), hostLacksTable(host), version);
        }
    }

    @Test
    @DisplayName("NeoForge's ComposterBlock.getValue(stack) reads the rebuilt table where the host dropped both")
    void neoForgeGetValueReadsTheRebuiltTable() {
        RetromodVersion.TARGET_MC_VERSION = "26.4.1";
        LegacyComposterBridge.register(transformer, composter(false));

        ClassNode out = node(transformer.transformClass(getValueCaller(), MOD + ".class"));

        MethodInsnNode call = onlyCall(method(out, "chance"));
        assertEquals(REBUILT + ".getValue" + GET_VALUE, call.owner + "." + call.name + call.desc,
                "the old static call goes to the table rebuilt in the mod");
        assertEquals(INVOKESTATIC, call.getOpcode());
    }

    @Test
    @DisplayName("A NeoForge host that still has getValue keeps the mod's call")
    void hostWithGetValueKeepsTheCall() {
        RetromodVersion.TARGET_MC_VERSION = "26.4.1";
        ClassNode node = new ClassNode();
        node.name = COMPOSTER;
        node.methods.add(new MethodNode(ACC_PUBLIC | ACC_STATIC, "getValue", GET_VALUE, null, null));
        LegacyComposterBridge.register(transformer, name -> name.equals(COMPOSTER) ? node : null);

        ClassNode out = node(transformer.transformClass(getValueCaller(), MOD + ".class"));

        MethodInsnNode call = onlyCall(method(out, "chance"));
        assertEquals(COMPOSTER + ".getValue", call.owner + "." + call.name);
    }

    @Test
    @DisplayName("The real NeoForge clients: 26.1.2 has getValue, 26.4.1 has neither it nor the table")
    void realNeoForgeClientsForGetValue() throws Exception {
        Path old = Path.of(System.getProperty("user.home"), "Library", "Application Support", "PrismLauncher", "libraries", "net",
                "neoforged", "minecraft-client-patched", "26.1.2.60-beta", "minecraft-client-patched-26.1.2.60-beta.jar");
        Path current = Path.of(System.getProperty("user.home"), "Development", "Minecraft", "RetroMod", ".retromod-work",
                "poc-changedb", "corpus-nf261", "hosts", "minecraft-client-patched-26.4.1.4-beta.jar");
        Assumptions.assumeTrue(Files.isRegularFile(old) && Files.isRegularFile(current), "no NeoForge 26.1.2 or 26.4.1 client jar");
        try (ZipFile oldZip = new ZipFile(old.toFile()); ZipFile currentZip = new ZipFile(current.toFile())) {
            assertFalse(hostLacksGetValue(reader(oldZip)), "NeoForge 26.1.2 declares getValue(stack)");
            assertTrue(hostLacksGetValue(reader(currentZip)) && hostLacksTable(reader(currentZip)),
                    "NeoForge 26.4.1 has neither getValue(stack) nor the table");
        }
    }

    @Test
    @DisplayName("The rebuilt getValue answers -1 for an item that does not compost, as NeoForge's did, and the chance of one that does")
    void rebuiltGetValueAnswersAsNeoForgeDid(@TempDir Path dir) throws Throwable {
        RetromodVersion.TARGET_MC_VERSION = "26.4.1";
        LegacyComposterBridge.register(transformer, composter(false));
        Map<String, byte[]> mod = Map.of(MOD, transformer.transformClass(getValueCaller(), MOD + ".class"));
        BridgeHarness.Run run = new BridgeHarness.Run(BridgeHarness.compile(dir, COMPOST_HOST), mod);

        assertEquals(-1f, (float) run.call(MOD, "chance", run.call("fixture/Compost", "stack", (Object) null)),
                "NeoForge 26.1.2 answered -1 for an item without a compost chance, and callers test for a chance above 0");
        assertEquals(0.65f, (float) run.call(MOD, "chance", run.call("fixture/Compost", "stack", "compostable/medium")),
                "an item whose component names vanilla's medium preset composts at 0.65, as in the old table");
    }

    /** Stand-ins for the host types the rebuilt table reads, and a fixture that builds a stack with or without a compost preset. */
    private static final Map<String, String> COMPOST_HOST = Map.ofEntries(
            Map.entry("it/unimi/dsi/fastutil/objects/Object2FloatMap.java",
                    "package it.unimi.dsi.fastutil.objects; public interface Object2FloatMap<K> {}"),
            Map.entry("it/unimi/dsi/fastutil/objects/Object2FloatOpenHashMap.java", """
                    package it.unimi.dsi.fastutil.objects;
                    public class Object2FloatOpenHashMap<K> implements Object2FloatMap<K> {
                        private final java.util.Map<Object, Float> values = new java.util.HashMap<>();
                        public float put(K key, float value) { Float old = values.put(key, value); return old == null ? 0f : old; }
                        public float getFloat(Object key) { return values.getOrDefault(key, 0f); }
                        public boolean containsKey(Object key) { return values.containsKey(key); }
                        public float removeFloat(Object key) { Float old = values.remove(key); return old == null ? 0f : old; }
                        public float defaultReturnValue() { return 0f; }
                    }"""),
            Map.entry("net/minecraft/world/level/ItemLike.java",
                    "package net.minecraft.world.level; public interface ItemLike { net.minecraft.world.item.Item asItem(); }"),
            Map.entry("net/minecraft/world/item/Item.java", """
                    package net.minecraft.world.item;
                    public class Item implements net.minecraft.world.level.ItemLike {
                        private final net.minecraft.core.Holder.Reference<Item> holder;
                        public Item(net.minecraft.core.Holder.Reference<Item> holder) { this.holder = holder; }
                        public Item asItem() { return this; }
                        public net.minecraft.core.Holder.Reference<Item> builtInRegistryHolder() { return holder; }
                    }"""),
            Map.entry("net/minecraft/world/item/ItemStack.java", """
                    package net.minecraft.world.item;
                    public final class ItemStack {
                        private final Item item;
                        public ItemStack(Item item) { this.item = item; }
                        public Item getItem() { return item; }
                    }"""),
            Map.entry("net/minecraft/core/Holder.java", """
                    package net.minecraft.core;
                    public interface Holder<T> {
                        class Reference<T> implements Holder<T> {
                            private final net.minecraft.core.component.DataComponentMap components;
                            public Reference(net.minecraft.core.component.DataComponentMap components) { this.components = components; }
                            public boolean areComponentsBound() { return true; }
                            public net.minecraft.core.component.DataComponentMap components() { return components; }
                        }
                    }"""),
            Map.entry("net/minecraft/core/component/DataComponentType.java",
                    "package net.minecraft.core.component; public class DataComponentType<T> {}"),
            Map.entry("net/minecraft/core/component/DataComponents.java", """
                    package net.minecraft.core.component;
                    public final class DataComponents {
                        public static final DataComponentType<net.minecraft.world.item.component.Compostable> COMPOSTABLE = new DataComponentType<>();
                    }"""),
            Map.entry("net/minecraft/core/component/DataComponentMap.java", """
                    package net.minecraft.core.component;
                    public interface DataComponentMap { <T> T get(DataComponentType<? extends T> type); }"""),
            Map.entry("net/minecraft/world/item/component/Compostable.java", """
                    package net.minecraft.world.item.component;
                    public record Compostable(net.minecraft.world.level.storage.loot.providers.number.ints.ResolvableInt layers) {}"""),
            Map.entry("net/minecraft/world/level/storage/loot/providers/number/ints/ResolvableInt.java", """
                    package net.minecraft.world.level.storage.loot.providers.number.ints;
                    public interface ResolvableInt {
                        record Reference(net.minecraft.resources.ResourceKey<?> key) implements ResolvableInt {}
                    }"""),
            Map.entry("net/minecraft/resources/ResourceKey.java",
                    "package net.minecraft.resources; public record ResourceKey<T>(Identifier identifier) {}"),
            Map.entry("net/minecraft/resources/Identifier.java", """
                    package net.minecraft.resources;
                    public final class Identifier {
                        private final String path;
                        public Identifier(String path) { this.path = path; }
                        public String getPath() { return path; }
                    }"""),
            Map.entry("fixture/Compost.java", """
                    package fixture;
                    import net.minecraft.core.Holder;
                    import net.minecraft.core.component.*;
                    import net.minecraft.resources.*;
                    import net.minecraft.world.item.*;
                    import net.minecraft.world.item.component.Compostable;
                    import net.minecraft.world.level.storage.loot.providers.number.ints.ResolvableInt;
                    public final class Compost {
                        /** A stack whose item's compostable component names {@code preset}, or that has none when it is null. */
                        public static ItemStack stack(String preset) {
                            Compostable compostable = preset == null ? null
                                    : new Compostable(new ResolvableInt.Reference(new ResourceKey<>(new Identifier(preset))));
                            DataComponentMap components = new DataComponentMap() {
                                @SuppressWarnings("unchecked")
                                public <T> T get(DataComponentType<? extends T> type) {
                                    return type == DataComponents.COMPOSTABLE ? (T) compostable : null;
                                }
                            };
                            return new ItemStack(new Item(new Holder.Reference<>(components)));
                        }
                    }"""));

    private static Function<String, ClassNode> reader(ZipFile zip) {
        return name -> {
            ZipEntry entry = zip.getEntry(name + ".class");
            if (entry == null) return null;
            try (InputStream in = zip.getInputStream(entry)) {
                return node(in.readAllBytes());
            } catch (IOException unreadable) {
                return null;
            }
        };
    }

    /** {@code static float chance(Object stack) { return ComposterBlock.getValue((ItemStack) stack); }} */
    private static byte[] getValueCaller() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, MOD, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "chance", "(Ljava/lang/Object;)F", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitTypeInsn(CHECKCAST, "net/minecraft/world/item/ItemStack");
        mv.visitMethodInsn(INVOKESTATIC, COMPOSTER, "getValue", GET_VALUE, false);
        mv.visitInsn(FRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static MethodInsnNode onlyCall(MethodNode method) {
        List<MethodInsnNode> calls = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) if (insn instanceof MethodInsnNode call) calls.add(call);
        assertEquals(1, calls.size(), "one call: " + calls);
        return calls.get(0);
    }

    /** {@code static void register(Object item) { ComposterBlock.COMPOSTABLES.put(item, 0.3f); }} */
    private static byte[] modClass() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, MOD, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "register", "(Ljava/lang/Object;)V", null, null);
        mv.visitCode();
        mv.visitFieldInsn(GETSTATIC, COMPOSTER, FIELD, MAP);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitLdcInsn(0.3f);
        mv.visitMethodInsn(INVOKEINTERFACE, "it/unimi/dsi/fastutil/objects/Object2FloatMap", "put",
                "(Ljava/lang/Object;F)F", true);
        mv.visitInsn(POP);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A host composter class, with or without the old table. */
    private static Function<String, ClassNode> composter(boolean withTable) {
        ClassNode node = new ClassNode();
        node.name = COMPOSTER;
        if (withTable) node.fields.add(new FieldNode(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, FIELD, MAP, null, null));
        return name -> name.equals(COMPOSTER) ? node : null;
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }
}
