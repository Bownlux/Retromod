/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A 26.3 mod's overrides of members whose registry provider 26.4 widened still answer the game on 26.4. */
class HostCode264ETest {

    private static final String OLD = "HolderLookup.Provider";
    private static final String NEW = "HolderGetter.Provider";
    private static final String SYNC = "net/minecraft/network/Sync";
    private static final String CHEST = "net/minecraft/world/level/block/entity/ChestBlockEntity";
    private static final String SIGN = "net/minecraft/world/level/block/entity/SignBlockEntity";
    private static final String TAG_INPUT = "net/minecraft/world/level/storage/TagValueInput";
    private static final String CONTEXT = RebuiltApiClasses.ROOT + "minecraft/core/LegacyRegistryContext";
    private static final String OLD_UPDATE_TAG = "(Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/nbt/CompoundTag;";
    private static final String NEW_UPDATE_TAG = "(Lnet/minecraft/core/HolderGetter$Provider;)Lnet/minecraft/nbt/CompoundTag;";
    private static final String SHADOW = "Lorg/spongepowered/asm/mixin/Shadow;";
    private static final String OVERWRITE = "Lorg/spongepowered/asm/mixin/Overwrite;";
    private static final String UNIQUE = "Lorg/spongepowered/asm/mixin/Unique;";
    // The no-argument form 1.20.5 replaced, kept in the old host so a mod from before 1.20.5 compiles against it.
    private static final String BEFORE_1205_UPDATE_TAG = "public CompoundTag getUpdateTag() { return new CompoundTag(\"old\"); }";

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().setModSourceVersion(null);
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("The game's update tag call reaches an old override, whose super call through a vanilla subclass reaches vanilla")
    void updateTagReachesOldOverride(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object access = run.call(SYNC, "access");
        assertEquals("vanilla+sign:Access", run.call(SYNC, "send", run.call("mod/Calls", "sign"), access));
        assertEquals("vanilla", run.call("mod/Calls", "chest", access), "an old call on a vanilla subclass");
    }

    @Test
    @DisplayName("An override in a mod base answers for its subclass, and the mod's own call on the subclass still reaches it")
    void modBaseAnswersForItsSubclass(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object access = run.call(SYNC, "access");
        assertEquals("base", run.call(SYNC, "send", run.call("mod/Calls", "child"), access));
        assertEquals("base", run.call("mod/Calls", "own", access));
    }

    @Test
    @DisplayName("A block entity from before 1.20.5 syncs through the provider override its old getUpdateTag() gets first")
    void pre1205UpdateTagReachesThroughBothOverrides(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host(NEW));
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", t -> {
            LegacyRegistryNbtBridge.registerValueIoRedirects(t, false);
            LegacyHostMembers264.register(t);
            LegacyProviderOverride264Adapter.register(t);
            t.setModSourceVersion("1.20.1");
        }, BridgeHarness.only(BridgeHarness.compile(dir.resolve("old"), oldWorld()), "mod/"), host);
        BridgeHarness.Run run = new BridgeHarness.Run(host, mod);
        assertEquals("vanilla+old", run.call(SYNC, "send", run.call("mod/Calls", "oldSign"), run.call(SYNC, "access")));
    }

    @Test
    @DisplayName("A provider that cannot list registries gets the registries of the save in progress, else an error naming the call")
    void placeholderProvider(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object sign = run.call("mod/Calls", "sign");
        Object placeholder = run.call(SYNC, "placeholder");
        Object previous = run.call(CONTEXT, "enter", run.call(SYNC, "access"));
        try {
            assertEquals("vanilla+sign:Access", run.call(SYNC, "send", sign, placeholder));
        } finally {
            run.call(CONTEXT, "exit", previous);
        }
        IllegalStateException error = assertThrows(IllegalStateException.class, () -> run.call(SYNC, "send", sign, placeholder));
        assertTrue(error.getMessage().contains("BlockEntity.getUpdateTag"), error.getMessage());
    }

    @Test
    @DisplayName("A mod's ValueInput answers the 26.4 lookup, and an old lookup call still gets a lookup provider")
    void valueInputAnswersNewLookup(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object input = run.call("mod/Calls", "input");
        assertEquals("Access", run.call(SYNC, "lookupOf", input));
        assertEquals("Access", run.call("mod/Calls", "lookupName", input));
    }

    @Test
    @DisplayName("An old TagValueInput.lookup call gets a lookup provider, from a placeholder too while a save runs")
    void tagValueInputLookupStaysALookupProvider(@TempDir Path dir) throws Throwable {
        World world = world(dir);
        assertEquals(List.of(TAG_INPUT + ".lookup()Lnet/minecraft/core/HolderGetter$Provider;",
                        LegacyProviderOverride264Adapter.PROVIDERS + ".inputLookup(Lnet/minecraft/core/HolderGetter$Provider;)"
                                + "Lnet/minecraft/core/HolderLookup$Provider;"),
                lookupCalls(world.mod().get("mod/Calls")), "the 26.4 lookup, handed to the helper");
        BridgeHarness.Run run = new BridgeHarness.Run(world.host(), world.mod());
        assertEquals("Access", run.call("mod/Calls", "tagLookupName", run.call(SYNC, "tagInput", run.call(SYNC, "access"))));
        Object placeholderInput = run.call(SYNC, "tagInput", run.call(SYNC, "placeholder"));
        Object previous = run.call(CONTEXT, "enter", run.call(SYNC, "access"));
        try {
            assertEquals("Access", run.call("mod/Calls", "tagLookupName", placeholderInput));
        } finally {
            run.call(CONTEXT, "exit", previous);
        }
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> run.call("mod/Calls", "tagLookupName", placeholderInput));
        assertTrue(error.getMessage().contains("TagValueInput.lookup"), error.getMessage());
    }

    @Test
    @DisplayName("A class mixin's old override merged into a vanilla block entity answers the game, and a mod subclass's super call reaches it once")
    void classMixinOverrideAnswersTheGame(@TempDir Path dir) throws Throwable {
        World world = world(dir);
        MethodNode bridge = newUpdateTag(world.mod().get("mod/ChestMixin"));
        assertNotNull(bridge, "a class mixin carries the 26.4 form into its target");
        assertEquals(Opcodes.ACC_PUBLIC, bridge.access, "public and not synthetic, so Mixin merges it as it merged the old one");
        MethodInsnNode oldCall = oldCall(bridge);
        assertEquals("mod/ChestMixin", oldCall.owner, "the mixin's own old method, which Mixin points at the target");
        assertEquals(Opcodes.INVOKESPECIAL, oldCall.getOpcode(), "never a subclass override that calls super into it");

        Map<String, byte[]> host = merge(world.host(), world.mod().get("mod/ChestMixin"), CHEST);
        BridgeHarness.Run run = new BridgeHarness.Run(host, world.mod());
        Object access = run.call(SYNC, "access");
        assertEquals("vanilla+chest mixin:Access", run.call(SYNC, "send", run.call("mod/Calls", "chestEntity"), access));
        assertEquals("vanilla+chest mixin:Access+sign:Access", run.call(SYNC, "send", run.call("mod/Calls", "sign"), access),
                "a mod subclass's override runs the merged mixin method through its super call, as on 26.3");
    }

    @Test
    @DisplayName("A class mixin's old override replaces a vanilla class's own 26.4 form, as it replaced the old form on 26.3")
    void classMixinReplacesTheTargetsOwnForm(@TempDir Path dir) throws Throwable {
        World world = world(dir);
        BridgeHarness.Run vanilla = new BridgeHarness.Run(world.host(), world.mod());
        assertEquals("sign", vanilla.call(SYNC, "send", vanilla.call("mod/Calls", "signEntity"), vanilla.call(SYNC, "access")));
        BridgeHarness.Run run = new BridgeHarness.Run(merge(world.host(), world.mod().get("mod/SignMixin"), SIGN), world.mod());
        assertEquals("sign mixin:Access", run.call(SYNC, "send", run.call("mod/Calls", "signEntity"), run.call(SYNC, "access")));
    }

    @Test
    @DisplayName("An @Overwrite of the old form moves to the 26.4 form, so the mixin still applies and still replaces the method")
    void overwriteMovesToTheNewForm(@TempDir Path dir) throws Throwable {
        World world = world(dir);
        byte[] mixin = world.mod().get("mod/OverwriteSignMixin");
        assertNotNull(annotation(newUpdateTag(mixin), OVERWRITE), "the new form carries the @Overwrite");
        assertNull(annotation(method(mixin, OLD_UPDATE_TAG), OVERWRITE), "the old form, which 26.4 lacks, merges beside it");
        byte[] untouched = BridgeHarness.compile(dir.resolve("again"), oldWorld()).get("mod/OverwriteSignMixin");
        assertThrows(IllegalStateException.class, () -> merge(world.host(), untouched, SIGN),
                "left as it was, Mixin finds no old form to overwrite and the mixin fails");

        BridgeHarness.Run run = new BridgeHarness.Run(merge(world.host(), mixin, SIGN), world.mod());
        assertEquals("overwritten", run.call(SYNC, "send", run.call("mod/Calls", "signEntity"), run.call(SYNC, "access")));
    }

    @Test
    @DisplayName("A @Unique old method gives a @Unique 26.4 form, which Mixin drops where the target declares it, as on 26.3")
    void uniqueStaysUnique(@TempDir Path dir) throws Throwable {
        World world = world(dir);
        byte[] mixin = world.mod().get("mod/UniqueSignMixin");
        assertNotNull(annotation(newUpdateTag(mixin), UNIQUE));
        BridgeHarness.Run run = new BridgeHarness.Run(merge(world.host(), mixin, SIGN), world.mod());
        assertEquals("sign", run.call(SYNC, "send", run.call("mod/Calls", "signEntity"), run.call(SYNC, "access")));
    }

    @Test
    @DisplayName("A mixin into a mod class that declares the old form needs no new form: the class's own one reaches the merged method")
    void mixinIntoModClassUsesTheClassesOwnNewForm(@TempDir Path dir) throws Throwable {
        World world = world(dir);
        assertNull(newUpdateTag(world.mod().get("mod/BaseMixin")));
        Map<String, byte[]> mod = merge(world.mod(), world.mod().get("mod/BaseMixin"), "mod/Base");
        BridgeHarness.Run run = new BridgeHarness.Run(world.host(), mod);
        assertEquals("base mixin", run.call(SYNC, "send", run.call("mod/Calls", "child"), run.call(SYNC, "access")));
    }

    @Test
    @DisplayName("A class that is no block entity and a mod built for 26.4 get no new override")
    void unrelatedClassesAndNewerModsAreLeftAlone(@TempDir Path dir) throws Exception {
        World world = world(dir);
        assertNull(newUpdateTag(world.mod().get("mod/Packet")), "a getUpdateTag of a class that is no block entity");
        assertNotNull(newUpdateTag(world.mod().get("mod/Sign")));
        byte[] sign = BridgeHarness.compile(dir.resolve("again"), oldWorld()).get("mod/Sign");
        assertSame(sign, LegacyProviderOverride264Adapter.apply(sign, "26.4", (type, owner) -> true, name -> null),
                "a mod built for 26.4 already writes the new form");
    }

    @Test
    @DisplayName("A class mixin's old shadow of a vanilla method takes the 26.4 form, and its own calls and method references follow")
    void classMixinShadowTakesTheNewForm(@TempDir Path dir) throws Throwable {
        World world = world(dir);
        byte[] mixin = world.mod().get("mod/ShadowMixin");
        MethodNode shadow = newUpdateTag(mixin);
        assertNotNull(shadow, "the shadow names the form SignBlockEntity declares on 26.4");
        assertNotNull(annotation(shadow, SHADOW), "still a shadow, so Mixin attaches it and adds nothing");
        assertNull(method(mixin, OLD_UPDATE_TAG), "no old form is left for Mixin to look for");
        assertEquals(List.of("mod/ShadowMixin.getUpdateTag" + NEW_UPDATE_TAG),
                BridgeHarness.calls(mixin, "shadowedTag").stream().filter(call -> call.contains(".getUpdateTag(")).toList(),
                "the mixin's own call names the retyped shadow");
        byte[] untouched = BridgeHarness.compile(dir.resolve("again"), oldWorld()).get("mod/ShadowMixin");
        assertThrows(IllegalStateException.class, () -> merge(world.host(), untouched, SIGN),
                "left as it was, Mixin finds no old form to shadow and the mixin fails");

        BridgeHarness.Run run = new BridgeHarness.Run(merge(world.host(), mixin, SIGN), world.mod());
        assertEquals("sign+sign", callOn(run.call("mod/Calls", "signEntity"), "shadowedTag", run.call(SYNC, "access")),
                "the call and the method reference both reach the game's 26.4 method");
    }

    @Test
    @DisplayName("A shadow into a mod class with the old form, and a shadow of ValueInput.lookup, whose result widened, keep the old form")
    void modTargetAndWidenedResultShadowsKeepTheOldForm(@TempDir Path dir) throws Throwable {
        World world = world(dir);
        byte[] baseShadow = world.mod().get("mod/BaseShadowMixin");
        assertNotNull(annotation(method(baseShadow, OLD_UPDATE_TAG), SHADOW), "the mod class still declares the old form");
        assertNull(newUpdateTag(baseShadow), "no new form beside it");
        BridgeHarness.Run run = new BridgeHarness.Run(world.host(), merge(world.mod(), baseShadow, "mod/Base"));
        assertEquals("base", callOn(run.call("mod/Calls", "child"), "baseTag", run.call(SYNC, "access")));
        // A widened result would need each call's result adapted too, so this shadow still fails to apply on 26.4.
        assertEquals("()Lnet/minecraft/core/HolderLookup$Provider;",
                BridgeHarness.method(world.mod().get("mod/LookupShadowMixin"), "lookup").desc, "the old result stays");
    }

    @Test
    @DisplayName("The 26.4 member table turns the pass on")
    void memberTableTurnsThePassOn() {
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        assertFalse(t.isPostProcessEnabled(LegacyProviderOverride264Adapter.FLAG));
        LegacyHostMembers264.register(t);
        assertTrue(t.isPostProcessEnabled(LegacyProviderOverride264Adapter.FLAG));
    }

    /** The 26.4 host's stand-ins and the 26.3 mod translated for it. */
    private record World(Map<String, byte[]> host, Map<String, byte[]> mod) {}

    private static World world(Path dir) throws Exception {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host(NEW));
        return new World(host, transform(BridgeHarness.compile(dir.resolve("old"), oldWorld()), host));
    }

    private static BridgeHarness.Run run(Path dir) throws Exception {
        World world = world(dir);
        return new BridgeHarness.Run(world.host(), world.mod());
    }

    private static Map<String, byte[]> transform(Map<String, byte[]> old, Map<String, byte[]> host) {
        return BridgeHarness.transform("26.4", t -> {
            LegacyHostMembers264.register(t);
            LegacyProviderOverride264Adapter.register(t);
            t.setModSourceVersion("26.3");
        }, BridgeHarness.only(old, "mod/"), host);
    }

    // Merges a mixin into its target the way Mixin does for the methods here: a shadow stays out but fails when the
    // target does not declare it, a method the target lacks is added, a plain or @Overwrite one replaces the target's,
    // a @Unique or synthetic one the target has is dropped, an @Overwrite with nothing to replace fails, and the
    // mixin's own name becomes the target's.
    private static Map<String, byte[]> merge(Map<String, byte[]> classes, byte[] mixinBytes, String target) {
        ClassNode merged = new ClassNode();
        new ClassReader(classes.get(target)).accept(merged, 0);
        ClassNode mixin = new ClassNode();
        String mixinName = new ClassReader(mixinBytes).getClassName();
        new ClassReader(mixinBytes).accept(new ClassRemapper(mixin, new SimpleRemapper(Opcodes.ASM9, mixinName, target)), 0);
        for (MethodNode method : mixin.methods) {
            if (method.name.startsWith("<")) continue;
            MethodNode own = method(merged, method.desc, method.name);
            if (annotation(method, SHADOW) != null) {
                if (own == null) {
                    throw new IllegalStateException("Shadow method " + method.name + method.desc + " was not located in " + target);
                }
                continue;
            }
            boolean overwrite = annotation(method, OVERWRITE) != null;
            if (own == null && overwrite) {
                throw new IllegalStateException("Overwrite target " + method.name + method.desc + " was not located in " + target);
            }
            boolean unique = annotation(method, UNIQUE) != null || (method.access & Opcodes.ACC_SYNTHETIC) != 0;
            if (own != null && unique && !overwrite) continue;
            merged.methods.remove(own);
            merged.methods.add(method);
        }
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        merged.accept(writer);
        Map<String, byte[]> result = new HashMap<>(classes);
        result.put(target, writer.toByteArray());
        return result;
    }

    /** Calls the public instance method {@code name} of {@code target}, such as one a mixin merged into it. */
    private static Object callOn(Object target, String name, Object... args) throws Throwable {
        for (Method method : target.getClass().getMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == args.length) {
                try {
                    return method.invoke(target, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
        }
        throw new AssertionError("no method " + name + " on " + target.getClass().getName());
    }

    private static MethodNode newUpdateTag(byte[] bytes) {
        return method(bytes, NEW_UPDATE_TAG);
    }

    private static MethodNode method(byte[] bytes, String desc) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return method(node, desc, "getUpdateTag");
    }

    private static MethodNode method(ClassNode node, String desc, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst().orElse(null);
    }

    private static AnnotationNode annotation(MethodNode method, String desc) {
        if (method.visibleAnnotations == null) return null;
        return method.visibleAnnotations.stream().filter(a -> a.desc.equals(desc)).findFirst().orElse(null);
    }

    private static MethodInsnNode oldCall(MethodNode bridge) {
        for (var insn : bridge.instructions) {
            if (insn instanceof MethodInsnNode call && call.desc.equals(OLD_UPDATE_TAG)) return call;
        }
        throw new AssertionError("the new form makes no call to the old one");
    }

    private static List<String> lookupCalls(byte[] calls) {
        return BridgeHarness.calls(calls, "tagLookupName").stream()
                .filter(call -> call.contains(".lookup(") || call.contains(".inputLookup(")).toList();
    }

    // The host's shape around the widened provider: OLD for 26.3, NEW for 26.4. Sync stands in for the game's callers.
    private static Map<String, String> host(String provider) {
        Map<String, String> sources = new HashMap<>();
        sources.put("net/minecraft/core/HolderGetter.java",
                "package net.minecraft.core; public interface HolderGetter { interface Provider {} }");
        sources.put("net/minecraft/core/HolderLookup.java",
                "package net.minecraft.core; public interface HolderLookup { interface Provider extends HolderGetter.Provider {} }");
        sources.put("net/minecraft/nbt/CompoundTag.java", """
                package net.minecraft.nbt;
                public class CompoundTag {
                    public final String text;
                    public CompoundTag(String text) { this.text = text; }
                }""");
        sources.put("net/minecraft/world/level/block/entity/BlockEntity.java", """
                package net.minecraft.world.level.block.entity;
                import net.minecraft.core.*;
                import net.minecraft.nbt.CompoundTag;
                public class BlockEntity {
                    public CompoundTag getUpdateTag(%s registries) { return new CompoundTag("vanilla"); }
                    %s
                }""".formatted(provider, provider.equals(OLD) ? BEFORE_1205_UPDATE_TAG : ""));
        sources.put("net/minecraft/world/level/block/entity/ChestBlockEntity.java",
                "package net.minecraft.world.level.block.entity; public class ChestBlockEntity extends BlockEntity {}");
        // A vanilla block entity that declares its own update tag, in both releases.
        sources.put("net/minecraft/world/level/block/entity/SignBlockEntity.java", """
                package net.minecraft.world.level.block.entity;
                import net.minecraft.core.*;
                import net.minecraft.nbt.CompoundTag;
                public class SignBlockEntity extends BlockEntity {
                    @Override
                    public CompoundTag getUpdateTag(%s registries) { return new CompoundTag("sign"); }
                }""".formatted(provider));
        sources.put("net/minecraft/world/level/storage/ValueInput.java",
                "package net.minecraft.world.level.storage; import net.minecraft.core.*; public interface ValueInput { %s lookup(); }"
                        .formatted(provider));
        sources.put("net/minecraft/world/level/storage/TagValueInput.java", """
                package net.minecraft.world.level.storage;
                import net.minecraft.core.*;
                public class TagValueInput implements ValueInput {
                    private final %1$s registries;
                    public TagValueInput(%1$s registries) { this.registries = registries; }
                    @Override
                    public %1$s lookup() { return registries; }
                }""".formatted(provider));
        sources.put("net/minecraft/network/Sync.java", """
                package net.minecraft.network;
                import net.minecraft.core.*;
                import net.minecraft.world.level.block.entity.BlockEntity;
                import net.minecraft.world.level.storage.*;
                public final class Sync {
                    public static String send(BlockEntity entity, %1$s registries) { return entity.getUpdateTag(registries).text; }
                    public static String lookupOf(ValueInput input) { return input.lookup().getClass().getSimpleName(); }
                    public static TagValueInput tagInput(%1$s registries) { return new TagValueInput(registries); }
                    public static HolderLookup.Provider access() { return new Access(); }
                    public static HolderGetter.Provider placeholder() { return new Placeholder(); }
                    static final class Access implements HolderLookup.Provider {}
                    static final class Placeholder implements HolderGetter.Provider {}
                }""".formatted(provider));
        return sources;
    }

    // A 26.3 mod: block entities and mixins that override or call the old getUpdateTag, value inputs, and the classes left alone.
    private static Map<String, String> oldWorld() {
        Map<String, String> sources = host(OLD);
        String imports = """
                package mod;
                import net.minecraft.core.HolderLookup;
                import net.minecraft.nbt.CompoundTag;
                import net.minecraft.world.level.block.entity.*;
                import net.minecraft.world.level.storage.*;
                import org.spongepowered.asm.mixin.*;
                """;
        sources.put("org/spongepowered/asm/mixin/Mixin.java", """
                package org.spongepowered.asm.mixin;
                import java.lang.annotation.*;
                @Retention(RetentionPolicy.CLASS) @Target(ElementType.TYPE)
                public @interface Mixin { Class<?>[] value() default {}; String[] targets() default {}; }""");
        for (String name : List.of("Overwrite", "Unique", "Shadow")) {
            sources.put("org/spongepowered/asm/mixin/" + name + ".java", """
                    package org.spongepowered.asm.mixin;
                    import java.lang.annotation.*;
                    @Retention(RetentionPolicy.RUNTIME) @Target(ElementType.METHOD)
                    public @interface %s {}""".formatted(name));
        }
        sources.put("mod/Sign.java", imports + """
                public class Sign extends ChestBlockEntity {
                    @Override
                    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
                        return new CompoundTag(super.getUpdateTag(registries).text + "+sign:" + registries.getClass().getSimpleName());
                    }
                }""");
        sources.put("mod/Base.java", imports + """
                public class Base extends BlockEntity {
                    @Override
                    public CompoundTag getUpdateTag(HolderLookup.Provider registries) { return new CompoundTag("base"); }
                }""");
        sources.put("mod/Child.java", imports + "public class Child extends Base {}");
        sources.put("mod/OldSign.java", imports + """
                public class OldSign extends BlockEntity {
                    @Override
                    public CompoundTag getUpdateTag() { return new CompoundTag(super.getUpdateTag().text + "+old"); }
                }""");
        sources.put("mod/Input.java", imports + """
                public class Input implements ValueInput {
                    @Override
                    public HolderLookup.Provider lookup() { return net.minecraft.network.Sync.access(); }
                }""");
        sources.put("mod/Packet.java", imports + """
                public class Packet {
                    public CompoundTag getUpdateTag(HolderLookup.Provider registries) { return new CompoundTag("packet"); }
                }""");
        // Class mixins: one into a vanilla class that inherits the method, named by string as private targets are.
        sources.put("mod/ChestMixin.java", imports + """
                @Mixin(targets = "net.minecraft.world.level.block.entity.ChestBlockEntity")
                public abstract class ChestMixin extends BlockEntity {
                    @Override
                    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
                        return new CompoundTag(super.getUpdateTag(registries).text + "+chest mixin:" + registries.getClass().getSimpleName());
                    }
                }""");
        // Three into a vanilla class that declares the method: a plain replacement, an @Overwrite, and a @Unique one.
        sources.put("mod/SignMixin.java", imports + """
                @Mixin(SignBlockEntity.class)
                public abstract class SignMixin extends BlockEntity {
                    @Override
                    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
                        return new CompoundTag("sign mixin:" + registries.getClass().getSimpleName());
                    }
                }""");
        sources.put("mod/OverwriteSignMixin.java", imports + """
                @Mixin(SignBlockEntity.class)
                public abstract class OverwriteSignMixin extends BlockEntity {
                    @Overwrite
                    public CompoundTag getUpdateTag(HolderLookup.Provider registries) { return new CompoundTag("overwritten"); }
                }""");
        sources.put("mod/UniqueSignMixin.java", imports + """
                @Mixin(SignBlockEntity.class)
                public abstract class UniqueSignMixin extends BlockEntity {
                    @Unique
                    public CompoundTag getUpdateTag(HolderLookup.Provider registries) { return new CompoundTag("unique"); }
                }""");
        // One into a mod class that declares the old form.
        sources.put("mod/BaseMixin.java", imports + """
                @Mixin(Base.class)
                public abstract class BaseMixin extends BlockEntity {
                    @Override
                    public CompoundTag getUpdateTag(HolderLookup.Provider registries) { return new CompoundTag("base mixin"); }
                }""");
        // Shadows, which override nothing: of a vanilla class's own method, called directly and through a method
        // reference, of a mod class's method, and of ValueInput.lookup, whose result 26.4 widened.
        sources.put("mod/ShadowMixin.java", imports + """
                @Mixin(SignBlockEntity.class)
                public abstract class ShadowMixin {
                    @Shadow
                    public abstract CompoundTag getUpdateTag(HolderLookup.Provider registries);
                    @Unique
                    public String shadowedTag(HolderLookup.Provider registries) {
                        java.util.function.Function<HolderLookup.Provider, CompoundTag> tags = this::getUpdateTag;
                        return getUpdateTag(registries).text + "+" + tags.apply(registries).text;
                    }
                }""");
        sources.put("mod/BaseShadowMixin.java", imports + """
                @Mixin(Base.class)
                public abstract class BaseShadowMixin {
                    @Shadow
                    public abstract CompoundTag getUpdateTag(HolderLookup.Provider registries);
                    @Unique
                    public String baseTag(HolderLookup.Provider registries) { return getUpdateTag(registries).text; }
                }""");
        sources.put("mod/LookupShadowMixin.java", imports + """
                @Mixin(TagValueInput.class)
                public abstract class LookupShadowMixin {
                    @Shadow
                    public abstract HolderLookup.Provider lookup();
                }""");
        sources.put("mod/Calls.java", imports + """
                public final class Calls {
                    public static BlockEntity sign() { return new Sign(); }
                    public static BlockEntity child() { return new Child(); }
                    public static BlockEntity oldSign() { return new OldSign(); }
                    public static BlockEntity chestEntity() { return new ChestBlockEntity(); }
                    public static BlockEntity signEntity() { return new SignBlockEntity(); }
                    public static ValueInput input() { return new Input(); }
                    // Old calls no shared redirect names: one on a vanilla subclass, one on the mod's own subclass.
                    public static String chest(HolderLookup.Provider registries) { return new ChestBlockEntity().getUpdateTag(registries).text; }
                    public static String own(HolderLookup.Provider registries) { return new Child().getUpdateTag(registries).text; }
                    public static String lookupName(ValueInput input) { return input.lookup().getClass().getSimpleName(); }
                    public static String tagLookupName(TagValueInput input) { return input.lookup().getClass().getSimpleName(); }
                }""");
        return sources;
    }
}
