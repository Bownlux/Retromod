/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.common.LegacyParticleRenderTypeAdapter.Host;
import com.retromod.shim.common.LegacyParticleRenderTypeAdapter.OldSheet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 1.21.9 made {@code Particle.getGroup()} and {@code SingleQuadParticle.getLayer()} abstract and folded
 * {@code TextureSheetParticle} into {@code SingleQuadParticle}. Shimmer's flame wrapper extends Particle
 * directly and would end in {@code AbstractMethodError} the first time a torch flame spawned (#451).
 */
class LegacyParticleGroupTest {

    private static final String MOJANG_PARTICLE = "net/minecraft/client/particle/Particle";
    private static final String MOJANG_RENDER_TYPE = LegacyParticleRenderTypeAdapter.RENDER_TYPE;
    private static final String MOJANG_SHEET = "net/minecraft/client/particle/TextureSheetParticle";
    private static final String INTERMEDIARY_PARTICLE = "net/minecraft/class_703";
    private static final String INTERMEDIARY_QUAD = "net/minecraft/class_3940";
    private static final String INTERMEDIARY_RENDER_TYPE = "net/minecraft/class_3999";

    private String savedTarget;
    private RetromodTransformer transformer;

    @BeforeEach
    void setUp() {
        savedTarget = RetromodVersion.TARGET_MC_VERSION;
        transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
    }

    @AfterEach
    void tearDown() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
    }

    @ParameterizedTest
    @EnumSource(Host.class)
    @DisplayName("a particle that extends Particle directly gets the no-render group on every host shape")
    void directParticleGetsTheNoRenderGroup(Host host) throws Exception {
        LegacyParticleRenderTypeAdapter.Names names = host.names;
        byte[] wrapper = particle("test/mod/PostParticle", names.particle(), names.renderType(), "CUSTOM", false);

        ClassNode out = read(LegacyParticleRenderTypeAdapter.apply(wrapper, host, OldSheet.CUSTOM));

        MethodNode group = method(out, names.getGroup(), "()" + names.renderTypeDesc());
        assertEquals(List.of(names.noRender()), fieldReads(group),
                "the engine casts every member of the quad group to SingleQuadParticle, which a direct subclass is not");
        verify(out);
    }

    @ParameterizedTest
    @EnumSource(value = Host.class, names = {"INTERMEDIARY_1_21_9", "MOJANG_26_1"})
    @DisplayName("a particle that extends Particle directly keeps the colors 1.21.9 moved to quad particles, as its own")
    void directParticleKeepsItsColors(Host host) throws Exception {
        LegacyParticleRenderTypeAdapter.Names names = host.names;
        ClassNode out = read(LegacyParticleRenderTypeAdapter.apply(
                particle("test/mod/LightningParticle", names.particle(), names.renderType(), null, false), host, null));

        for (String field : names.colorFields()) {
            assertTrue(out.fields.stream().anyMatch(f -> f.name.equals(field) && f.desc.equals("F")),
                    field + ": Cataclysm's lightning sets its color in its constructor, which failed with NoSuchFieldError");
        }
        method(out, names.setColor(), "(FFF)V");
        method(out, names.setAlpha(), "(F)V");
        String level = host == Host.INTERMEDIARY_1_21_9 ? "Lnet/minecraft/class_638;" : "Lnet/minecraft/client/multiplayer/ClientLevel;";
        assertEquals(names.colorFields().subList(0, 4), fieldReads(method(out, "<init>", "(" + level + "DDD)V")),
                "the old Particle started opaque white");
        verify(out);
    }

    @Test
    @DisplayName("a particle that already names its group keeps it")
    void ownGroupIsKept() {
        byte[] particle = particle("test/mod/Modern", MOJANG_PARTICLE, MOJANG_RENDER_TYPE, "NO_RENDER", true);
        assertSame(particle, LegacyParticleRenderTypeAdapter.apply(particle, Host.MOJANG_1_21_9, null));
    }

    @Test
    @DisplayName("a mixin that extends a particle base is left alone, since its methods would replace its target's")
    void mixinIsLeftAlone() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "test/mod/FlameMixin", null, MOJANG_PARTICLE, null);
        cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false).visitEnd();
        cw.visitEnd();
        byte[] mixin = cw.toByteArray();
        assertSame(mixin, LegacyParticleRenderTypeAdapter.apply(mixin, Host.MOJANG_26_1, null));
    }

    @Test
    @DisplayName("before 26.1 a quad particle takes the atlas sheet its old render type named, terrain by its sprite's atlas")
    void layerFollowsTheOldSheetBefore26_1() {
        // 1.21.11 moved item sprites off the block atlas, so the sprite picks terrain or items at run time.
        assertEquals(List.of("sprite", "TERRAIN"), layerReads(Host.MOJANG_1_21_9, OldSheet.TERRAIN));
        assertEquals(List.of("atlasLayer"), calls(method(read(LegacyParticleRenderTypeAdapter.apply(quad(Host.MOJANG_1_21_9),
                Host.MOJANG_1_21_9, OldSheet.TERRAIN)), "getLayer", "()" + LegacyParticleRenderTypeAdapter.LAYER_DESC)));
        assertEquals(List.of("TRANSLUCENT"), layerReads(Host.MOJANG_1_21_9, OldSheet.TRANSLUCENT));
        assertEquals(List.of("OPAQUE"), layerReads(Host.MOJANG_1_21_9, null));
        // Fabric's 1.21.9 to 1.21.11 ids for the sprite, TERRAIN, TRANSLUCENT and OPAQUE.
        assertEquals(List.of("field_62632", "field_62639"), layerReads(Host.INTERMEDIARY_1_21_9, OldSheet.TERRAIN));
        assertEquals(List.of("field_62641"), layerReads(Host.INTERMEDIARY_1_21_9, OldSheet.TRANSLUCENT));
        assertEquals(List.of("field_62640"), layerReads(Host.INTERMEDIARY_1_21_9, OldSheet.OPAQUE));
    }

    @Test
    @DisplayName("from 26.1 the sprite picks the atlas, and an old translucent particle keeps fading")
    void layerBySpriteKeepsTranslucency() throws Exception {
        ClassNode opaque = read(LegacyParticleRenderTypeAdapter.apply(quad(Host.MOJANG_26_1), Host.MOJANG_26_1, OldSheet.OPAQUE));
        ClassNode translucent = read(LegacyParticleRenderTypeAdapter.apply(quad(Host.MOJANG_26_1), Host.MOJANG_26_1,
                OldSheet.TRANSLUCENT));

        MethodNode plain = method(opaque, "getLayer", "()" + LegacyParticleRenderTypeAdapter.LAYER_DESC);
        assertTrue(calls(plain).contains("bySprite"));
        assertFalse(fieldReads(plain).contains("TRANSLUCENT"), "an opaque old type keeps the sprite's own answer");
        MethodNode faded = method(translucent, "getLayer", "()" + LegacyParticleRenderTypeAdapter.LAYER_DESC);
        assertTrue(fieldReads(faded).containsAll(List.of("TRANSLUCENT_TERRAIN", "TRANSLUCENT_ITEMS", "TRANSLUCENT")),
                "an opaque sprite in a translucent old type faded through its alpha, which the opaque layer drops");
        verify(opaque);
        verify(translucent);
    }

    @Test
    @DisplayName("a quad particle whose old type drew it some other way is drawn as a quad only with a sprite")
    void customQuadParticleNeedsASprite() throws Exception {
        ClassNode out = read(LegacyParticleRenderTypeAdapter.apply(quad(Host.MOJANG_26_1), Host.MOJANG_26_1, OldSheet.CUSTOM));
        MethodNode group = method(out, "getGroup", "()" + LegacyParticleRenderTypeAdapter.RENDER_TYPE_DESC);
        assertEquals(List.of("sprite", "SINGLE_QUADS", "NO_RENDER"), fieldReads(group),
                "the quad path reads the sprite's coordinates, so a particle without one would throw while drawn");
        verify(out);
    }

    @Test
    @DisplayName("the old sheet is read from the original class in Mojang, intermediary and SRG names")
    void oldSheetIsReadInEveryNaming() {
        assertEquals(OldSheet.TRANSLUCENT, LegacyParticleRenderTypeAdapter.oldSheet(
                particle("test/A", INTERMEDIARY_QUAD, INTERMEDIARY_RENDER_TYPE, "field_17829", false)));
        assertEquals(OldSheet.TERRAIN, LegacyParticleRenderTypeAdapter.oldSheet(
                particle("test/B", MOJANG_SHEET, MOJANG_RENDER_TYPE, "f_107429_", false)));
        assertEquals(OldSheet.CUSTOM, LegacyParticleRenderTypeAdapter.oldSheet(
                particle("test/C", MOJANG_PARTICLE, MOJANG_RENDER_TYPE, "CUSTOM", false)));
        assertNull(LegacyParticleRenderTypeAdapter.oldSheet(
                particle("test/D", MOJANG_PARTICLE, MOJANG_RENDER_TYPE, null, false)));
    }

    @Test
    @DisplayName("on Fabric 1.21.9 to 1.21.11 the members that moved to SingleQuadParticle take their new ids")
    void intermediaryMovedMembersAreRenamed() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/mod/Spark", null, INTERMEDIARY_QUAD, null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "tint", "(Lnet/minecraft/class_1058;)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitLdcInsn(0.5f);
        mv.visitFieldInsn(Opcodes.PUTFIELD, "test/mod/Spark", "field_3861", "F");
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "test/mod/Spark", "method_18141", "(Lnet/minecraft/class_1058;)V", false);
        // A read through Particle itself stays as written: Particle has neither id, so a rename would only move the failure.
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, INTERMEDIARY_PARTICLE, "field_3841", "F");
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        // The spark's own setColor override, which Loom named after the method it overrode.
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "method_3084", "(FFF)V", null, null);
        mv.visitCode();
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        ClassNode out = read(LegacyParticleRenderTypeAdapter.apply(cw.toByteArray(), Host.INTERMEDIARY_1_21_9, null));
        MethodNode tint = method(out, "tint", "(Lnet/minecraft/class_1058;)V");
        assertEquals(List.of("field_62633", "field_3841"), fieldReads(tint), "rCol moved from Particle and took a new id");
        assertEquals(List.of("method_74307"), calls(tint), "setSprite moved from TextureSheetParticle and took a new id");
        method(out, "method_74305", "(FFF)V");
        assertTrue(out.methods.stream().noneMatch(m -> m.name.equals("method_3084")),
                "the override keeps overriding setColor, which the renamed calls now name");
    }

    @Test
    @DisplayName("a class that reads a moved member through a mod's own particle base, and names no particle class, takes the new id too")
    void movedMembersAreRenamedWithoutAParticleName() {
        // Particle Rain's BlockDisplayParticle extends the mod's CustomParticle and reads roll through its own name.
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/mod/BlockDisplayParticle", null, "test/mod/CustomParticle", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "updateDisplay", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, "test/mod/BlockDisplayParticle", "field_3839", "F");
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        byte[] original = cw.toByteArray();

        ClassNode out = read(LegacyParticleRenderTypeAdapter.apply(original, Host.INTERMEDIARY_1_21_9, null));
        assertEquals(List.of("field_62637"), fieldReads(method(out, "updateDisplay", "()V")),
                "roll moved to SingleQuadParticle; the old id failed with NoSuchFieldError when the particle was built");
        assertSame(original, LegacyParticleRenderTypeAdapter.apply(original, Host.MOJANG_26_1, null),
                "a 26.x host maps the old ids by name, so its shape leaves such a class to the remap");
    }

    @Test
    @DisplayName("Fabric's 1.21.9 shim rebases an old intermediary particle and gives it a layer on a 1.21.11 host")
    void fabricShimRepairsAnIntermediaryParticle() throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "1.21.11";
        new com.retromod.shim.fabric.Fabric_1_21_8_to_1_21_9().registerRedirects(transformer);
        assertEquals(Host.INTERMEDIARY_1_21_9, LegacyParticleRenderTypeAdapter.registeredHost(transformer::isPostProcessEnabled));

        ClassNode out = read(transformer.transformClass(
                particle("test/mod/Leaf", "net/minecraft/class_4003", INTERMEDIARY_RENDER_TYPE, "field_17829", false), "test/mod/Leaf"));

        assertEquals(INTERMEDIARY_QUAD, out.superName, "TextureSheetParticle is gone from 1.21.9");
        assertEquals(List.of("field_62641"), fieldReads(method(out, "method_74255", "()Lnet/minecraft/class_3940$class_11941;")),
                "the leaf's old translucent sheet is the translucent layer");
        MethodInsnNode superCall = null;
        for (AbstractInsnNode insn : method(out, "<init>", "(Lnet/minecraft/class_638;DDD)V").instructions) {
            if (insn instanceof MethodInsnNode call && call.name.equals("<init>")) superCall = call;
        }
        assertNotNull(superCall);
        assertEquals("(Lnet/minecraft/class_638;DDDLnet/minecraft/class_1058;)V", superCall.desc,
                "the quad base takes its sprite when built; the old flow set it afterwards, so none is passed");
        verify(out);
    }

    @Test
    @DisplayName("NeoForge's and Forge's 1.21.9 shims register the Mojang shape only before 26.1, where the 26.1 shape takes over")
    void mojangShimsFollowTheHost() {
        RetromodVersion.TARGET_MC_VERSION = "1.21.11";
        new com.retromod.shim.neoforge.NeoForge_1_21_8_to_1_21_9().registerRedirects(transformer);
        assertEquals(Host.MOJANG_1_21_9, LegacyParticleRenderTypeAdapter.registeredHost(transformer::isPostProcessEnabled));

        transformer.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        new com.retromod.shim.forge.Forge_1_21_8_to_1_21_9().registerRedirects(transformer);
        assertNull(LegacyParticleRenderTypeAdapter.registeredHost(transformer::isPostProcessEnabled));
    }

    @Test
    @DisplayName("NeoForge's and Forge's sprite particle factory moves to ParticleResources from 1.21.9, on 26.x too")
    void spriteParticleFactoryMovesFrom1_21_9() {
        String old = "net/minecraft/client/particle/ParticleEngine$SpriteParticleRegistration";
        String moved = "net/minecraft/client/particle/ParticleResources$SpriteParticleRegistration";
        RetromodVersion.TARGET_MC_VERSION = "1.21.11";
        new com.retromod.shim.neoforge.NeoForge_1_21_8_to_1_21_9().registerRedirects(transformer);
        assertEquals(moved, transformer.getClassRedirects().get(old),
                "NeoForge 1.21.11's registerSpriteSet takes the moved type, so an old call failed with NoSuchMethodError");

        transformer.clearRedirectsForTesting();
        new com.retromod.shim.forge.Forge_1_21_8_to_1_21_9().registerRedirects(transformer);
        assertEquals(moved, transformer.getClassRedirects().get(old));

        transformer.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        new com.retromod.shim.neoforge.NeoForge_1_21_11_to_26_1().registerRedirects(transformer);
        assertEquals(moved, transformer.getClassRedirects().get(old), "the 26.1 step keeps the move on 26.x hosts");
    }

    @ParameterizedTest
    @EnumSource(value = Host.class, names = {"INTERMEDIARY_1_21_9", "MOJANG_26_1"})
    @DisplayName("a mod's own sprite set gains the first() 1.21.9 added, which answers its first sprite")
    void ownSpriteSetGainsFirst(Host host) throws Exception {
        LegacyParticleRenderTypeAdapter.Names names = host.names;
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/mod/MutableSpriteSet", null, "java/lang/Object",
                new String[]{names.spriteSet()});
        MethodVisitor byAge = cw.visitMethod(Opcodes.ACC_PUBLIC, names.spriteAt(), "(II)" + names.spriteDesc(), null, null);
        byAge.visitCode();
        byAge.visitInsn(Opcodes.ACONST_NULL);
        byAge.visitInsn(Opcodes.ARETURN);
        byAge.visitMaxs(0, 0);
        byAge.visitEnd();
        cw.visitEnd();

        ClassNode out = read(LegacyParticleRenderTypeAdapter.apply(cw.toByteArray(), host, null));
        MethodNode first = method(out, names.firstSprite(), "()" + names.spriteDesc());
        assertEquals(List.of(names.spriteAt()), calls(first), "amendments' and Watut's sets had only the age and random forms");
        verify(out);
    }

    @Test
    @DisplayName("a subclass of RisingParticle, the other quad base that leaves the layer abstract, gets one too")
    void risingParticleSubclassGetsALayer() throws Exception {
        byte[] feather = particle("test/mod/Feather", "net/minecraft/class_4955", INTERMEDIARY_RENDER_TYPE, "field_17828", false);
        ClassNode out = read(LegacyParticleRenderTypeAdapter.apply(feather, Host.INTERMEDIARY_1_21_9, OldSheet.OPAQUE));
        assertEquals(List.of("field_62640"), fieldReads(method(out, "method_74255", "()Lnet/minecraft/class_3940$class_11941;")),
                "Visuality's feathers extend RisingParticle and had no layer on 1.21.9 and newer");
        verify(out);
    }

    @Test
    @DisplayName("a provider that implements the mod's own sub-interface of ParticleProvider gains the new form as well")
    void providerThroughOwnInterfaceGainsTheRandomSourceForm() {
        ClassWriter iface = new ClassWriter(0);
        iface.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE, "test/mod/Factory", null,
                "java/lang/Object", new String[]{"net/minecraft/client/particle/ParticleProvider"});
        iface.visitEnd();
        byte[] ifaceBytes = iface.toByteArray();
        String particleDesc = "Lnet/minecraft/client/particle/Particle;";
        String oldDesc = "(Lnet/minecraft/core/particles/ParticleOptions;Lnet/minecraft/client/multiplayer/ClientLevel;DDDDDD)" + particleDesc;
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/mod/CustomParticleType", null, "java/lang/Object", new String[]{"test/mod/Factory"});
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "createParticle", oldDesc, null, null);
        mv.visitCode();
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        byte[] out;
        try (RetromodTransformer.JarClassBytesScope scope = transformer.pushJarClassBytesProvider(
                name -> name.equals("test/mod/Factory") ? ifaceBytes : null)) {
            out = LegacyParticleProviderAdapter.apply(cw.toByteArray(), Host.MOJANG_1_21_9);
        }
        method(read(out), "createParticle", LegacyParticleProviderAdapter.NEW_DESC);
    }

    @Test
    @DisplayName("a mod's provider interface whose default holds the old createParticle gains a default for the new one")
    void providerInterfaceDefaultGainsTheRandomSourceForm() throws Exception {
        String particleDesc = "Lnet/minecraft/client/particle/Particle;";
        String oldDesc = "(Lnet/minecraft/core/particles/ParticleOptions;Lnet/minecraft/client/multiplayer/ClientLevel;DDDDDD)" + particleDesc;
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE, "test/mod/CustomParticleFactory", null,
                "java/lang/Object", new String[]{"net/minecraft/client/particle/ParticleProvider"});
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "createParticle", oldDesc, null, null);
        mv.visitCode();
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        ClassNode out = read(LegacyParticleProviderAdapter.apply(cw.toByteArray(), Host.MOJANG_26_1));
        MethodNode bridge = method(out, "createParticle", LegacyParticleProviderAdapter.NEW_DESC);
        assertEquals(0, bridge.access & Opcodes.ACC_ABSTRACT, "Polytone's particle types inherit it, so it must be a default");
        verify(out);
    }

    @Test
    @DisplayName("a provider interface that names neither form gets the old one back, so calls through it still link")
    void bareProviderInterfaceGetsBothForms() throws Exception {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE, "test/mod/ICustomParticleFactory", null,
                "java/lang/Object", new String[]{"net/minecraft/client/particle/ParticleProvider"});
        cw.visitEnd();

        ClassNode out = read(LegacyParticleProviderAdapter.apply(cw.toByteArray(), Host.MOJANG_26_1));
        MethodNode old = method(out, "createParticle", "(Lnet/minecraft/core/particles/ParticleOptions;"
                + "Lnet/minecraft/client/multiplayer/ClientLevel;DDDDDD)Lnet/minecraft/client/particle/Particle;");
        assertNotEquals(0, old.access & Opcodes.ACC_ABSTRACT, "Polytone's classes implement the old form; the interface only names it");
        method(out, "createParticle", LegacyParticleProviderAdapter.NEW_DESC);
        verify(out);
    }

    @Test
    @DisplayName("a subclass of WaterDropParticle passes no sprite to the constructor that 1.21.9 gave one")
    void waterDropSubclassReachesTheSpriteConstructor() {
        RetromodVersion.TARGET_MC_VERSION = "1.21.11";
        new com.retromod.shim.neoforge.NeoForge_1_21_8_to_1_21_9().registerRedirects(transformer);
        String drop = "net/minecraft/client/particle/WaterDropParticle";
        ClassNode out = read(transformer.transformClass(particle("test/mod/AcidDrop", drop, MOJANG_RENDER_TYPE, null, false),
                "test/mod/AcidDrop"));
        MethodInsnNode superCall = null;
        for (AbstractInsnNode insn : method(out, "<init>", "(Lnet/minecraft/client/multiplayer/ClientLevel;DDD)V").instructions) {
            if (insn instanceof MethodInsnNode call && call.name.equals("<init>")) superCall = call;
        }
        assertNotNull(superCall);
        assertEquals("(Lnet/minecraft/client/multiplayer/ClientLevel;DDDLnet/minecraft/client/renderer/texture/TextureAtlasSprite;)V",
                superCall.desc, "the old constructor is gone from 1.21.9, so building the drop failed with NoSuchMethodError");
    }

    @Test
    @DisplayName("an old intermediary particle provider gains the createParticle that takes a RandomSource")
    void intermediaryProviderGainsTheRandomSourceForm() {
        String particle = "Lnet/minecraft/class_703;";
        String oldDesc = "(Lnet/minecraft/class_2394;Lnet/minecraft/class_638;DDDDDD)" + particle;
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/mod/Provider", null, "java/lang/Object", new String[]{"net/minecraft/class_707"});
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "method_3090", oldDesc, null, null);
        mv.visitCode();
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        ClassNode out = read(LegacyParticleProviderAdapter.apply(cw.toByteArray(), Host.INTERMEDIARY_1_21_9));
        method(out, "method_3090", "(Lnet/minecraft/class_2394;Lnet/minecraft/class_638;DDDDDDLnet/minecraft/class_5819;)" + particle);
    }

    @Test
    @DisplayName("an old call of a vanilla provider gets a random source, and Particle.setColor on its result reaches the particle")
    void oldCallsOfVanillaProvidersAreBridged() throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        LegacyParticleRenderTypeAdapter.registerRework(transformer, Host.MOJANG_26_1);
        String vanilla = "net/minecraft/client/particle/SnowflakeParticle$Provider";
        String type = "Lnet/minecraft/core/particles/SimpleParticleType;";
        String oldDesc = "(" + type + "Lnet/minecraft/client/multiplayer/ClientLevel;DDDDDD)L" + MOJANG_PARTICLE + ";";

        // Supplementaries' ash factory: a vanilla provider whose override calls the old super form, then tints the result.
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/mod/AshFactory", null, vanilla, null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "createParticle", oldDesc, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        for (int slot = 3; slot < 15; slot += 2) mv.visitVarInsn(Opcodes.DLOAD, slot);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, vanilla, "createParticle", oldDesc, false);
        mv.visitInsn(Opcodes.DUP);
        mv.visitInsn(Opcodes.FCONST_1);
        mv.visitInsn(Opcodes.FCONST_0);
        mv.visitInsn(Opcodes.FCONST_0);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, MOJANG_PARTICLE, "setColor", "(FFF)V", false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        ClassNode out = read(transformer.transformClass(cw.toByteArray(), "test/mod/AshFactory"));
        MethodNode create = method(out, "createParticle", oldDesc);
        List<String> owners = new ArrayList<>();
        for (AbstractInsnNode insn : create.instructions) {
            if (insn instanceof MethodInsnNode call) owners.add(call.owner + "." + call.name + call.desc);
        }
        String random = "Lnet/minecraft/util/RandomSource;";
        assertEquals(List.of(LegacyParticleRenderTypeAdapter.POLY + ".randomSource()Ljava/lang/Object;",
                vanilla + ".createParticle" + oldDesc.replace(")L", random + ")L"),
                LegacyParticleRenderTypeAdapter.POLY + ".setColor(Ljava/lang/Object;FFF)V"), owners,
                "26.3's provider has only the form with a random source, and Particle no longer has setColor");
        method(out, "createParticle", LegacyParticleProviderAdapter.NEW_DESC);
        verify(out);
    }

    @Test
    @DisplayName("on Fabric 1.21.9 to 1.21.11 a super call of a vanilla provider's typed form gets a random source where the host declares it")
    void intermediaryTypedProviderCallGetsARandomSource() throws Exception {
        String provider = "net/minecraft/class_719$class_720";
        String oldDesc = "(Lnet/minecraft/class_2400;Lnet/minecraft/class_638;DDDDDD)Lnet/minecraft/class_703;";
        String newDesc = oldDesc.replace(")L", "Lnet/minecraft/class_5819;)L");
        // Supplementaries' colored splash: a subclass of SplashParticle.Provider whose override super-calls its typed form.
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/mod/ColoredSplash", null, provider, null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "method_3102", oldDesc, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        for (int slot = 3; slot < 15; slot += 2) mv.visitVarInsn(Opcodes.DLOAD, slot);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, provider, "method_3102", oldDesc, false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        // The erased bridge javac wrote for the old ParticleProvider method, which the new form would call.
        String erasedOld = "(Lnet/minecraft/class_2394;Lnet/minecraft/class_638;DDDDDD)Lnet/minecraft/class_703;";
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_BRIDGE | Opcodes.ACC_SYNTHETIC, "method_3090", erasedOld, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitTypeInsn(Opcodes.CHECKCAST, "net/minecraft/class_2400");
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        for (int slot = 3; slot < 15; slot += 2) mv.visitVarInsn(Opcodes.DLOAD, slot);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "test/mod/ColoredSplash", "method_3102", oldDesc, false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        byte[] splash = cw.toByteArray();
        String newForm = erasedOld.replace(")L", "Lnet/minecraft/class_5819;)L");

        // The 1.21.11 host's provider, which kept the id and gained the random source.
        ClassWriter host = new ClassWriter(0);
        host.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, provider, null, "java/lang/Object", null);
        host.visitMethod(Opcodes.ACC_PUBLIC, "method_3102", newDesc, null, null).visitEnd();
        host.visitEnd();
        byte[] hostBytes = host.toByteArray();
        com.retromod.core.ClassResourceInspector.setOfflineHost(new ClassLoader(null) {
            @Override
            public java.io.InputStream getResourceAsStream(String name) {
                return name.equals(provider + ".class") ? new java.io.ByteArrayInputStream(hostBytes) : null;
            }
        });
        try {
            ClassNode out = read(LegacyParticleProviderAdapter.apply(splash, Host.INTERMEDIARY_1_21_9));
            MethodInsnNode superCall = null;
            for (AbstractInsnNode insn : method(out, "method_3102", oldDesc).instructions) {
                if (insn instanceof MethodInsnNode m && m.getOpcode() == Opcodes.INVOKESPECIAL) superCall = m;
            }
            assertNotNull(superCall);
            assertEquals(newDesc, superCall.desc, "the old descriptor failed with NoSuchMethodError when the splash spawned");
            method(out, "method_3090", newForm);
            verify(out);
        } finally {
            com.retromod.core.ClassResourceInspector.setOfflineHost(null);
        }
        // Without the host, as offline with no host jar, the call stays as written, and the class gets no bridge that
        // would make the engine run it: the vanilla provider's own method keeps drawing the plain particle.
        ClassNode unread = read(LegacyParticleProviderAdapter.apply(splash, Host.INTERMEDIARY_1_21_9));
        assertTrue(calls(method(unread, "method_3102", oldDesc)).stream().noneMatch(name -> name.equals("randomSource")),
                "without the host to show the new form, the call is left as written");
        assertTrue(unread.methods.stream().noneMatch(m -> m.name.equals("method_3090") && m.desc.equals(newForm)),
                "a new-form bridge in front of the old super call would throw NoSuchMethodError when the particle spawns");
    }

    @Test
    @DisplayName("Fabric's 1.21.9 shim moves the sprite particle factory under its intermediary ids, and 26.x leaves it to the remap")
    void fabricSpriteParticleFactoryMoves() {
        String old = "net/minecraft/class_702$class_4091";
        RetromodVersion.TARGET_MC_VERSION = "1.21.11";
        new com.retromod.shim.fabric.Fabric_1_21_8_to_1_21_9().registerRedirects(transformer);
        assertEquals("net/minecraft/class_11939$class_4091", transformer.getClassRedirects().get(old),
                "GlitchCore and Puzzles Lib register sprite particles through the old class");

        transformer.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        new com.retromod.shim.fabric.Fabric_1_21_8_to_1_21_9().registerRedirects(transformer);
        assertNull(transformer.getClassRedirects().get(old), "on 26.x the remap gives the class its Mojang name first");
    }

    @Test
    @DisplayName("on Fabric 1.21.9 to 1.21.11 an old call through the provider interface gets a random source too")
    void intermediaryProviderCallGetsARandomSource() throws Exception {
        String provider = "net/minecraft/class_707";
        String oldDesc = "(Lnet/minecraft/class_2394;Lnet/minecraft/class_638;DDDDDD)Lnet/minecraft/class_703;";
        // Falling Leaves' LeafUtil spawns its leaves through the provider it looked up.
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/mod/LeafUtil", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "spawn",
                "(L" + provider + ";Lnet/minecraft/class_2394;Lnet/minecraft/class_638;)Lnet/minecraft/class_703;", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        for (int i = 0; i < 6; i++) mv.visitInsn(Opcodes.DCONST_0);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, provider, "method_3090", oldDesc, true);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        ClassNode out = read(LegacyParticleProviderAdapter.apply(cw.toByteArray(), Host.INTERMEDIARY_1_21_9));
        MethodNode spawn = out.methods.stream().filter(m -> m.name.equals("spawn")).findFirst().orElseThrow();
        MethodInsnNode call = null;
        for (AbstractInsnNode insn : spawn.instructions) {
            if (insn instanceof MethodInsnNode m && m.name.equals("method_3090")) call = m;
        }
        assertNotNull(call);
        assertEquals(oldDesc.replace(")L", "Lnet/minecraft/class_5819;)L"), call.desc);
        verify(out);
    }

    /** A particle class with a constructor and, when {@code sheet} is set, an old render type method returning that constant. */
    private static byte[] particle(String name, String superName, String renderType, String sheet, boolean declaresGroup) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, superName, null);
        String level = superName.startsWith("net/minecraft/class_") ? "Lnet/minecraft/class_638;"
                : "Lnet/minecraft/client/multiplayer/ClientLevel;";
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + level + "DDD)V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 1);
        init.visitVarInsn(Opcodes.DLOAD, 2);
        init.visitVarInsn(Opcodes.DLOAD, 4);
        init.visitVarInsn(Opcodes.DLOAD, 6);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "(" + level + "DDD)V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        String renderTypeDesc = "L" + renderType + ";";
        if (sheet != null) {
            String oldName = renderType.startsWith("net/minecraft/class_") ? "method_18122" : "getRenderType";
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, oldName, "()" + renderTypeDesc, null, null);
            mv.visitCode();
            mv.visitFieldInsn(Opcodes.GETSTATIC, renderType, sheet, renderTypeDesc);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        if (declaresGroup) {
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "getGroup", "()" + renderTypeDesc, null, null);
            mv.visitCode();
            mv.visitFieldInsn(Opcodes.GETSTATIC, renderType, "NO_RENDER", renderTypeDesc);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] quad(Host host) {
        return particle("test/mod/Dust", host.names.quad(), host.names.renderType(), null, false);
    }

    private static List<String> layerReads(Host host, OldSheet sheet) {
        ClassNode out = read(LegacyParticleRenderTypeAdapter.apply(quad(host), host, sheet));
        return fieldReads(method(out, host.names.getLayer(), "()" + host.names.layerDesc()));
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst()
                .orElseThrow(() -> new AssertionError("no " + name + desc + " in " + node.name));
    }

    private static List<String> fieldReads(MethodNode method) {
        List<String> names = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof FieldInsnNode field) names.add(field.name);
        }
        return names;
    }

    private static List<String> calls(MethodNode method) {
        List<String> names = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) names.add(call.name);
        }
        return names;
    }

    private static void verify(ClassNode node) throws Exception {
        for (MethodNode method : node.methods) new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
    }
}
