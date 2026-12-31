/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Calls a mod built for 26.3 makes into GL textures, texture reloads, particles, dispensers and retyped members reach 26.4's shapes. */
class LinkGaps264Test {

    private static final String GL = "com/mojang/renderpearl/backend/opengl/";
    private static final String GPU_TEXTURE = "Lcom/mojang/renderpearl/api/textures/GpuTexture;";
    private static final String VIEW = "Lcom/mojang/renderpearl/api/textures/GpuTextureView;";
    private static final String DEVICE = "com/mojang/renderpearl/api/device/GpuDevice";
    private static final String FORMAT = "Lcom/mojang/renderpearl/api/GpuFormat;";
    private static final String GL_CTOR = "(ILjava/lang/String;" + FORMAT + "IIIIIL" + GL + "FrameBufferCache;)V";
    private static final String TEXTURE = "net/minecraft/client/renderer/texture/";
    private static final String PARTICLE = "net/minecraft/client/particle/";
    private static final String ROOT = RebuiltApiClasses.ROOT;

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        ClassResourceInspector.setOfflineHost(null);
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.setModSourceVersion(null);
        t.clearRedirectsForTesting();
    }

    @Test
    void anOldPendingReloadLoadsThroughTheRebuiltOne() {
        RetromodTransformer t = registered();
        String resources = "Lnet/minecraft/server/packs/resources/ResourceManager;";
        String pending = "L" + TEXTURE + "TextureManager$PendingReload;";
        byte[] mod = probe("probe/Reloads", cw -> {
            staticCall(cw, "load", "(" + resources + "L" + TEXTURE + "ReloadableTexture;Ljava/util/concurrent/Executor;)" + pending,
                    Opcodes.INVOKESTATIC, TEXTURE + "TextureManager", "scheduleLoad", false);
            staticCall(cw, "texture", "(" + pending + ")L" + TEXTURE + "ReloadableTexture;",
                    Opcodes.INVOKEVIRTUAL, TEXTURE + "TextureManager$PendingReload", "texture", false);
        });
        ClassNode out = read(t.transformClass(mod, "probe/Reloads"));

        String rebuilt = LegacyLinkGaps264.PENDING;
        assertTrue(calls(method(out, "load"), rebuilt, "scheduleLoad",
                "(" + resources + "L" + ROOT + "minecraft/client/renderer/texture/LegacyReloadableTexture;Ljava/util/concurrent/Executor;)L"
                        + rebuilt + ";"), "26.4's texture manager has no scheduleLoad, so the rebuilt pending reload loads the contents");
        assertTrue(calls(method(out, "texture"), rebuilt, "texture", null), "the pending reload's reads go to the rebuilt record");
        assertNotNull(t.getSyntheticClasses().get(rebuilt), "the rebuilt pending reload is shipped with the mod");
        assertVerifies(t.transformClass(mod, "probe/Reloads"));
    }

    @Test
    void a26_1PendingReloadWithItsIdLoadsThroughTheRebuiltOne() {
        RetromodTransformer t = registered();
        String resources = "Lnet/minecraft/server/packs/resources/ResourceManager;";
        String id = "Lnet/minecraft/resources/Identifier;";
        String pending = "L" + TEXTURE + "TextureManager$PendingReload;";
        // rrls calls 26.1's private scheduleLoad, which its class tweaker opens.
        byte[] mod = probe("probe/Reloads261", cw -> staticCall(cw, "load",
                "(" + resources + id + "L" + TEXTURE + "ReloadableTexture;Ljava/util/concurrent/Executor;)" + pending,
                Opcodes.INVOKESTATIC, TEXTURE + "TextureManager", "scheduleLoad", false));
        ClassNode out = read(t.transformClass(mod, "probe/Reloads261"));

        String rebuilt = LegacyLinkGaps264.PENDING;
        assertTrue(calls(method(out, "load"), rebuilt, "scheduleLoad",
                "(" + resources + id + "L" + ROOT + "minecraft/client/renderer/texture/LegacyReloadableTexture;Ljava/util/concurrent/Executor;)L"
                        + rebuilt + ";"), "26.1's form, which also took the texture's id, reaches the rebuilt pending reload");
        assertVerifies(t.transformClass(mod, "probe/Reloads261"));
    }

    @Test
    void aGlTextureSubclassExtendsTheRebuiltTextureAndItsViewIsMadeOverTheBackendsOwn() {
        RetromodTransformer t = registered();
        byte[] borrowed = glSubclass("probe/Borrowed");
        ClassNode out = read(t.transformClass(borrowed, "probe/Borrowed"));

        assertEquals(LegacyGlTextures264.TEXTURE, out.superName, "26.4 made GlTexture private to its GL backend");
        assertTrue(calls(method(out, "<init>"), LegacyGlTextures264.TEXTURE, "<init>", GL_CTOR), "26.3's constructor stays");
        assertNotNull(method(out, "close", "()V"), "the mod's own close still overrides");

        byte[] calls = probe("probe/GlCalls", cw -> {
            staticCall(cw, "view", "(L" + DEVICE + ";" + GPU_TEXTURE + ")" + VIEW, Opcodes.INVOKEINTERFACE, DEVICE,
                    "createTextureView", true);
            MethodVisitor cache = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "cache", "()L" + GL + "FrameBufferCache;", null, null);
            cache.visitCode();
            cache.visitTypeInsn(Opcodes.NEW, GL + "FrameBufferCache");
            cache.visitInsn(Opcodes.DUP);
            cache.visitMethodInsn(Opcodes.INVOKESPECIAL, GL + "FrameBufferCache", "<init>", "()V", false);
            cache.visitInsn(Opcodes.ARETURN);
            cache.visitMaxs(0, 0);
            cache.visitEnd();
        });
        ClassNode callsOut = read(t.transformClass(calls, "probe/GlCalls"));
        assertTrue(calls(method(callsOut, "view"), LegacyGlTextures264.TEXTURES, "createTextureView",
                "(L" + DEVICE + ";" + GPU_TEXTURE + ")" + VIEW), "a view of an old texture is made over the backend's own texture");
        assertTrue(calls(method(callsOut, "cache"), LegacyGlTextures264.TEXTURES, "frameBufferCache", null),
                "26.4's cache takes the device's state manager, so the device's own cache stands in");
        assertVerifies(t.transformClass(calls, "probe/GlCalls"));
    }

    @Test
    void aCastToGlTextureAndAnInstanceofCheckAcceptTheGamesTexturesToo() {
        RetromodTransformer t = registered();
        byte[] mod = probe("probe/GlReads", cw -> {
            MethodVisitor id = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "id", "(Ljava/lang/Object;)I", null, null);
            id.visitCode();
            id.visitVarInsn(Opcodes.ALOAD, 0);
            id.visitTypeInsn(Opcodes.CHECKCAST, GL + "GlTexture");
            id.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GL + "GlTexture", "glId", "()I", false);
            id.visitInsn(Opcodes.IRETURN);
            id.visitMaxs(0, 0);
            id.visitEnd();
            MethodVisitor is = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "isGl", "(Ljava/lang/Object;)Z", null, null);
            is.visitCode();
            is.visitVarInsn(Opcodes.ALOAD, 0);
            is.visitTypeInsn(Opcodes.INSTANCEOF, GL + "GlTexture");
            is.visitInsn(Opcodes.IRETURN);
            is.visitMaxs(0, 0);
            is.visitEnd();
        });
        ClassNode out = read(t.transformClass(mod, "probe/GlReads"));

        MethodNode id = method(out, "id");
        assertTrue(calls(id, LegacyGlTextures264.TEXTURES, "asGlTexture", null), "the game's GlTexture is seen through the old class");
        assertFalse(casts(id, LegacyGlTextures264.TEXTURE), "a plain cast would reject the game's own textures");
        assertTrue(calls(id, LegacyGlTextures264.TEXTURE, "glId", "()I"), "the id comes from the rebuilt texture");
        assertTrue(calls(method(out, "isGl"), LegacyGlTextures264.TEXTURES, "isGlTexture", null),
                "instanceof also answers yes for the game's textures");
        assertVerifies(t.transformClass(mod, "probe/GlReads"));
    }

    @Test
    void aPatternBindingInstanceofThatAlsoCastsAcceptsTheGamesTexturesToo() {
        RetromodTransformer t = registered();
        byte[] mod = patternBinding("probe/GlPattern");
        ClassNode out = read(t.transformClass(mod, "probe/GlPattern"));

        MethodNode id = method(out, "id");
        assertFalse(checks(id, LegacyGlTextures264.TEXTURE), "an exact check would reject every game texture the cast now accepts");
        assertTrue(calls(id, LegacyGlTextures264.TEXTURES, "isGlTexture", "(Ljava/lang/Object;)Z"), "the check asks the helper");
        assertTrue(calls(id, LegacyGlTextures264.TEXTURES, "asGlTexture", null), "and the cast after it");
        assertVerifies(t.transformClass(mod, "probe/GlPattern"));
    }

    @Test
    void aGlViewsTextureIsSeenThroughTheOldClass() {
        RetromodTransformer t = registered();
        String view = GL + "GlTextureView";
        byte[] mod = probe("probe/GlViews", cw -> staticCall(cw, "texture", "(L" + view + ";)L" + GL + "GlTexture;",
                Opcodes.INVOKEVIRTUAL, view, "texture", false));
        ClassNode out = read(t.transformClass(mod, "probe/GlViews"));

        MethodNode texture = method(out, "texture");
        assertTrue(calls(texture, LegacyGlTextures264.TEXTURES, "viewTexture", "(" + VIEW + ")L" + LegacyGlTextures264.TEXTURE + ";"),
                "26.4's view returns its private GlTexture, which no call naming the rebuilt one can reach");
        assertFalse(calls(texture, view, "texture", null), "no host has texture() returning the rebuilt class");
        assertVerifies(t.transformClass(mod, "probe/GlViews"));
    }

    @Test
    void oldParticleRegistrationsAndReadsReachTheLiveLookupAndSpriteSets() {
        RetromodTransformer t = registered();
        String resources = PARTICLE + "ParticleResources";
        String type = "Lnet/minecraft/core/particles/ParticleType;";
        byte[] mod = probe("probe/Particles", cw -> {
            staticCall(cw, "register", "(L" + resources + ";" + type + "L" + PARTICLE + "ParticleProvider;)V", Opcodes.INVOKEVIRTUAL,
                    resources, "register", false);
            staticCall(cw, "registerSprites", "(L" + resources + ";" + type + "L" + resources + "$SpriteParticleRegistration;)V",
                    Opcodes.INVOKEVIRTUAL, resources, "register", false);
            staticCall(cw, "providers", "(L" + resources + ";)Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;", Opcodes.INVOKEVIRTUAL,
                    resources, "getProviders", false);
            MethodVisitor sets = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "sets", "(L" + resources + ";)Ljava/util/Map;", null, null);
            sets.visitCode();
            sets.visitVarInsn(Opcodes.ALOAD, 0);
            sets.visitFieldInsn(Opcodes.GETFIELD, resources, "spriteSets", "Ljava/util/Map;");
            sets.visitInsn(Opcodes.ARETURN);
            sets.visitMaxs(0, 0);
            sets.visitEnd();
        });
        ClassNode out = read(t.transformClass(mod, "probe/Particles"));

        String helper = LegacyLinkGaps264.PARTICLES;
        assertTrue(calls(method(out, "register"), helper, "register", null), "26.4 builds its lookup once, so the helper adds to it");
        assertTrue(calls(method(out, "registerSprites"), helper, "register", "(L" + resources + ";" + type + "Ljava/lang/Object;)V"),
                "the helper takes a sprite registration as an Object, since 26.4 keeps its interface package-private");
        assertTrue(calls(method(out, "providers"), helper, "getProviders", null), "the old lookup by id is a view of 26.4's by type");
        assertTrue(calls(method(out, "sets"), helper, "spriteSets", null), "26.4 keeps sprite sets in a static map by provider key");
        assertFalse(readsField(method(out, "sets"), resources, "spriteSets"), "the instance field is gone on 26.4");
        assertVerifies(t.transformClass(mod, "probe/Particles"));
    }

    @Test
    void aBubbleParticleSubclassPassesNoPopChance() {
        RetromodTransformer t = registered();
        String bubble = PARTICLE + "BubbleColumnUpParticle";
        String args = "(Lnet/minecraft/client/multiplayer/ClientLevel;DDDDDDL" + TEXTURE + "TextureAtlasSprite;";
        ClassWriter cw = writer("probe/EnderBubble", bubble);
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", args + ")V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        loadArguments(init, args + ")V", 1);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, bubble, "<init>", args + ")V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();
        ClassNode out = read(t.transformClass(cw.toByteArray(), "probe/EnderBubble"));

        MethodNode ctor = method(out, "<init>");
        assertTrue(calls(ctor, bubble, "<init>", args + "F)V"), "26.4's constructor takes a pop chance");
        MethodInsnNode superCall = firstCall(ctor, bubble, "<init>");
        assertEquals(Opcodes.FCONST_0, realBefore(superCall).getOpcode(), "26.3's bubble never popped");
    }

    @Test
    void oldPipelineCompilesRegionClearsAndSpriteTickersReachTheirHelpers() {
        RetromodTransformer t = registered();
        String encoder = "com/mojang/renderpearl/api/commands/CommandEncoder";
        String clearArgs = GPU_TEXTURE + "Lorg/joml/Vector4fc;" + GPU_TEXTURE + "DIIIII";
        byte[] mod = probe("probe/RenderCalls", cw -> {
            staticCall(cw, "compile", "(L" + DEVICE + ";Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;"
                    + "Lcom/mojang/renderpearl/api/pipeline/ShaderSource;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;",
                    Opcodes.INVOKEINTERFACE, DEVICE, "compilePipeline", true);
            staticCall(cw, "clear", "(L" + encoder + ";" + clearArgs + ")V", Opcodes.INVOKEINTERFACE, encoder,
                    "clearColorAndDepthTextures", true);
            staticCall(cw, "ticker", "(L" + TEXTURE + "TextureAtlasSprite;)L" + TEXTURE + "TickableTexture;", Opcodes.INVOKEVIRTUAL,
                    TEXTURE + "TextureAtlasSprite", "method_33443", false);
        });
        ClassNode out = read(t.transformClass(mod, "probe/RenderCalls"));

        assertTrue(calls(method(out, "compile"), ROOT + "minecraft/client/renderer/LegacyPipelineCompiles", "compilePipeline", null),
                "26.4 compiles from a create info, so the old compile takes the pending pipeline path");
        assertTrue(calls(method(out, "clear"), ROOT + "minecraft/client/renderer/LegacyRegionClears", "clearColorAndDepthTextures",
                "(L" + encoder + ";" + clearArgs + ")V"), "26.4 clears a region through a render pass over an area");
        assertTrue(calls(method(out, "ticker"), LegacyLinkGaps264.SPRITE_TICKERS, "animationTicker", null),
                "the 1.17 to 1.19.2 sprite ticker has no 26.x member");
        assertVerifies(t.transformClass(mod, "probe/RenderCalls"));
    }

    @Test
    void anOldDispenseMethodReadGetsTheItemsBehavior() {
        RetromodTransformer t = registered();
        String block = "net/minecraft/world/level/block/DispenserBlock";
        String stack = "Lnet/minecraft/world/item/ItemStack;";
        String behavior = "Lnet/minecraft/core/dispenser/DispenseItemBehavior;";
        byte[] mod = probe("probe/Dispense", cw -> {
            staticCall(cw, "withLevel", "(L" + block + ";Lnet/minecraft/world/level/Level;" + stack + ")" + behavior,
                    Opcodes.INVOKEVIRTUAL, block, "getDispenseMethod", false);
            staticCall(cw, "withoutLevel", "(L" + block + ";" + stack + ")" + behavior, Opcodes.INVOKEVIRTUAL, block,
                    "getDispenseMethod", false);
        });
        ClassNode out = read(t.transformClass(mod, "probe/Dispense"));

        assertTrue(calls(method(out, "withLevel"), LegacyLinkGaps264.DISPENSE_METHODS, "getDispenseMethod", null),
                "26.4 dispenses from behaviors set per item");
        assertTrue(calls(method(out, "withoutLevel"), LegacyLinkGaps264.DISPENSE_METHODS, "getDispenseMethod", null),
                "the 1.20 form without the level too");
        assertVerifies(t.transformClass(mod, "probe/Dispense"));
    }

    @Test
    void anOldGallopSoundOverrideAnswersTheSoundSetFormAndItsSuperCallConverts() {
        RetromodTransformer t = registered();
        String chested = "net/minecraft/world/entity/animal/equine/AbstractChestedHorse";
        String soundType = "Lnet/minecraft/world/level/block/SoundType;";
        ClassWriter cw = writer("probe/Zebra", chested);
        MethodVisitor gallop = cw.visitMethod(Opcodes.ACC_PROTECTED, "playGallopSound", "(" + soundType + ")V", null, null);
        gallop.visitCode();
        gallop.visitVarInsn(Opcodes.ALOAD, 0);
        gallop.visitVarInsn(Opcodes.ALOAD, 1);
        gallop.visitMethodInsn(Opcodes.INVOKESPECIAL, chested, "playGallopSound", "(" + soundType + ")V", false);
        gallop.visitInsn(Opcodes.RETURN);
        gallop.visitMaxs(0, 0);
        gallop.visitEnd();
        cw.visitEnd();
        byte[] out = t.transformClass(cw.toByteArray(), "probe/Zebra");
        ClassNode zebra = read(out);

        String legacyType = "L" + ROOT + "minecraft/world/level/block/LegacySoundType;";
        String set = "Lnet/minecraft/world/level/block/sounds/BlockSoundSet;";
        MethodNode old = method(zebra, "playGallopSound", "(" + legacyType + ")V");
        assertNotNull(old, "the mod's own override keeps the rebuilt type");
        assertTrue(calls(old, chested, "playGallopSound", "(" + set + ")V"), "its super call reaches 26.4's sound set form");
        MethodNode bridge = method(zebra, "playGallopSound", "(" + set + ")V");
        assertNotNull(bridge, "26.4's horse calls the sound set form, which the old override did not declare");
        assertTrue(calls(bridge, "probe/Zebra", "playGallopSound", "(" + legacyType + ")V"), "the bridge runs the old override");
        assertVerifies(out);
        // A second pass leaves the class as it is, so the bridge never calls itself.
        assertArrayEquals(out, LegacyRetypedMembers264.apply(out, flag -> true));
    }

    @Test
    void theRetypedMembersPassChangesNothingWhereTheShimDidNotTurnItOn() {
        byte[] zebra = writerWith("probe/Quiet", "playGallopSound",
                "(L" + ROOT + "minecraft/world/level/block/LegacySoundType;)V");
        assertArrayEquals(zebra, LegacyRetypedMembers264.apply(zebra, flag -> false), "a host before 26.4 keeps the old form");
    }

    @Test
    void theGlCastRepairLeavesClassesWithoutTheOldTextureAlone() {
        byte[] plain = writerWith("probe/Plain", "run", "()V");
        assertArrayEquals(plain, LegacyGlTextures264.applyCasts(plain));
    }

    private static RetromodTransformer registered() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        Mc26_3To26_4CoreMoves.register(t);
        return t;
    }

    // A GlTexture subclass that wraps an id it borrowed and keeps it open, as Better Clouds does.
    private static byte[] glSubclass(String name) {
        ClassWriter cw = writer(name, GL + "GlTexture");
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(I)V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitInsn(Opcodes.ICONST_4);
        init.visitLdcInsn("borrowed");
        init.visitInsn(Opcodes.ACONST_NULL);
        init.visitInsn(Opcodes.ICONST_1);
        init.visitInsn(Opcodes.ICONST_1);
        init.visitInsn(Opcodes.ICONST_1);
        init.visitInsn(Opcodes.ICONST_1);
        init.visitVarInsn(Opcodes.ILOAD, 1);
        init.visitInsn(Opcodes.ACONST_NULL);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, GL + "GlTexture", "<init>", GL_CTOR, false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor close = cw.visitMethod(Opcodes.ACC_PUBLIC, "close", "()V", null, null);
        close.visitCode();
        close.visitInsn(Opcodes.RETURN);
        close.visitMaxs(0, 0);
        close.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code static int id(Object o) { if (o instanceof GlTexture g) return g.glId(); return -1; }}, as javac compiles it. */
    static byte[] patternBinding(String name) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        MethodVisitor id = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "id", "(Ljava/lang/Object;)I", null, null);
        id.visitCode();
        Label notGl = new Label();
        id.visitVarInsn(Opcodes.ALOAD, 0);
        id.visitTypeInsn(Opcodes.INSTANCEOF, GL + "GlTexture");
        id.visitJumpInsn(Opcodes.IFEQ, notGl);
        id.visitVarInsn(Opcodes.ALOAD, 0);
        id.visitTypeInsn(Opcodes.CHECKCAST, GL + "GlTexture");
        id.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GL + "GlTexture", "glId", "()I", false);
        id.visitInsn(Opcodes.IRETURN);
        id.visitLabel(notGl);
        id.visitInsn(Opcodes.ICONST_M1);
        id.visitInsn(Opcodes.IRETURN);
        id.visitMaxs(0, 0);
        id.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] probe(String name, Consumer<ClassWriter> body) {
        ClassWriter cw = writer(name, "java/lang/Object");
        body.accept(cw);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] writerWith(String name, String method, String desc) {
        ClassWriter cw = writer(name, "java/lang/Object");
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, method, desc, null, null);
        mv.visitCode();
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassWriter writer(String name, String superName) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, superName, null);
        return cw;
    }

    /** A static method that passes its arguments straight to {@code owner.name} and returns what it returns. */
    private static void staticCall(ClassWriter cw, String method, String methodDesc, int opcode, String owner, String name, boolean itf) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, method, methodDesc, null, null);
        mv.visitCode();
        loadArguments(mv, methodDesc, 0);
        Type[] arguments = Type.getArgumentTypes(methodDesc);
        Type returned = Type.getReturnType(methodDesc);
        StringBuilder callDesc = new StringBuilder("(");
        for (int i = opcode == Opcodes.INVOKESTATIC ? 0 : 1; i < arguments.length; i++) callDesc.append(arguments[i].getDescriptor());
        callDesc.append(')').append(returned.getDescriptor());
        mv.visitMethodInsn(opcode, owner, name, callDesc.toString(), itf);
        mv.visitInsn(returned.getOpcode(Opcodes.IRETURN));
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void loadArguments(MethodVisitor mv, String desc, int firstSlot) {
        int slot = firstSlot;
        for (Type argument : Type.getArgumentTypes(desc)) {
            mv.visitVarInsn(argument.getOpcode(Opcodes.ILOAD), slot);
            slot += argument.getSize();
        }
    }

    private static void assertVerifies(byte[] bytes) {
        ClassNode node = read(bytes);
        for (MethodNode method : node.methods) {
            try {
                new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
            } catch (AnalyzerException e) {
                throw new AssertionError(node.name + "." + method.name + method.desc + ": " + e.getMessage(), e);
            }
        }
    }

    private static ClassNode read(byte[] bytes) {
        assertNotNull(bytes, "the class must be transformed");
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        MethodNode found = node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElse(null);
        assertNotNull(found, name + " must exist");
        return found;
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst().orElse(null);
    }

    /** Whether the method calls {@code owner.name}, with {@code desc} unless it is null. */
    private static boolean calls(MethodNode method, String owner, String name, String desc) {
        return firstCall(method, owner, name, desc) != null;
    }

    private static MethodInsnNode firstCall(MethodNode method, String owner, String name) {
        return firstCall(method, owner, name, null);
    }

    private static MethodInsnNode firstCall(MethodNode method, String owner, String name, String desc) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)
                    && (desc == null || call.desc.equals(desc))) {
                return call;
            }
        }
        return null;
    }

    private static boolean casts(MethodNode method, String type) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof TypeInsnNode cast && cast.getOpcode() == Opcodes.CHECKCAST && cast.desc.equals(type)) return true;
        }
        return false;
    }

    private static boolean checks(MethodNode method, String type) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof TypeInsnNode check && check.getOpcode() == Opcodes.INSTANCEOF && check.desc.equals(type)) return true;
        }
        return false;
    }

    private static boolean readsField(MethodNode method, String owner, String name) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof FieldInsnNode field && field.owner.equals(owner) && field.name.equals(name)) return true;
        }
        return false;
    }

    private static AbstractInsnNode realBefore(AbstractInsnNode insn) {
        assertNotNull(insn, "the call must exist");
        AbstractInsnNode previous = insn.getPrevious();
        while (previous != null && previous.getOpcode() < 0) previous = previous.getPrevious();
        assertNotNull(previous, "an instruction must come before the call");
        return previous;
    }
}
