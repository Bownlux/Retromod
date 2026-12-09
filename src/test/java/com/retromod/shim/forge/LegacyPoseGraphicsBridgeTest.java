/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.forge;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.polyfill.minecraft.rendering.RenderingPolyfill;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** Where the pose stack GUI bridge registers, how it names host methods, and what it leaves alone. */
class LegacyPoseGraphicsBridgeTest {

    private static final String POSE = "Lcom/mojang/blaze3d/vertex/PoseStack;";
    private static final String GUI_COMPONENT = "net/minecraft/client/gui/GuiComponent";
    private static final String SHIM = "com/retromod/polyfill/minecraft/rendering/embedded/GuiComponentShim";
    private static final String[] HOSTS = {"1.19.4", "1.20", "1.20.1", "1.20.2", "1.20.4", "1.20.6", "1.21", "1.21.1",
            "1.21.2", "1.21.4", "1.21.11", "26.1", "26.3"};

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedHost = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void tearDown() {
        McReflect.setForceForge(false);
        McReflect.setForceNeoForge(false);
        transformer.setModSourceVersion(null);
        transformer.clearRedirectsForTesting();
        transformer.clearJarClassBytesProvider();
        RetromodVersion.TARGET_MC_VERSION = savedHost;
    }

    /** The registrations a host and loader get from the polyfill and the 1.20 Forge shim. */
    private void registerFor(String host, String loader) {
        transformer.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = host;
        McReflect.setForceForge(loader.equals("forge"));
        McReflect.setForceNeoForge(loader.equals("neoforge"));
        new RenderingPolyfill().registerPolyfills(transformer);
        if (!loader.equals("fabric")) new Forge_1_19_4_to_1_20().registerRedirects(transformer);
    }

    private boolean redirects(String owner, String name, String desc, String targetOwner) {
        RetromodTransformer.MethodTarget target = transformer.getMethodRedirects()
                .get(new RetromodTransformer.MethodKey(owner, name, desc));
        return target != null && target.owner().equals(targetOwner);
    }

    @Test
    @DisplayName("each host and loader registers exactly one GuiComponent draw path, and only Forge-family 1.20 to 1.21.1 takes the new one")
    void exactlyOnePathPerHost() {
        for (String loader : new String[] {"forge", "neoforge", "fabric"}) {
            for (String host : HOSTS) {
                registerFor(host, loader);
                boolean covered = !loader.equals("fabric") && RetromodVersion.compareMcVersions(host, "1.20") >= 0
                        && RetromodVersion.compareMcVersions(host, "1.21.2") < 0;
                boolean mine = transformer.getSyntheticClasses().containsKey(LegacyPoseGraphicsBridge.HELPER);
                boolean shim = redirects(GUI_COMPONENT, "fill", "(" + POSE + "IIIII)V", SHIM);
                boolean quads = redirects(GUI_COMPONENT, "blit", LegacyGuiComponentBridge.BLIT_UV_DESC, LegacyGuiComponentBridge.GENERATED);
                String where = loader + " " + host;
                assertEquals(covered, LegacyPoseGraphicsBridge.covers(host), where);
                assertEquals(covered, mine, "the GuiGraphics bridge on " + where);
                // The older paths stay exactly where they were: the shim before 26.1, the quads on Forge-family 1.20.x.
                assertEquals(!covered && RetromodVersion.compareMcVersions(host, "26.1") < 0, shim, "the reflective shim on " + where);
                assertEquals(!covered && !loader.equals("fabric") && RetromodVersion.compareMcVersions(host, "1.20") >= 0
                        && RetromodVersion.compareMcVersions(host, "1.21") < 0, quads, "the 1.20 quads on " + where);
                if (covered) {
                    assertTrue(redirects(GUI_COMPONENT, "fill", "(" + POSE + "IIIII)V", LegacyPoseGraphicsBridge.HELPER), where);
                    // The failure guard that links there: the shared builder's batch before 1.21, the tesselator memory from 1.21.
                    boolean memory = RetromodVersion.compareMcVersions(host, "1.21") >= 0;
                    assertTrue(transformer.getSyntheticClasses().containsKey(memory ? LegacyPoseGraphicsBridge.GUARD_121
                            : LegacyPoseGraphicsBridge.GUARD_120), "the guard on " + where);
                    assertFalse(transformer.getSyntheticClasses().containsKey(memory ? LegacyPoseGraphicsBridge.GUARD_120
                            : LegacyPoseGraphicsBridge.GUARD_121), "only one guard on " + where);
                }
            }
        }
    }

    @Test
    @DisplayName("the armor layer constructor of the 1.20 bridge stays on covered hosts, where only its draws moved")
    void armorLayerStays() {
        registerFor("1.20.1", "forge");
        String armor = "net/minecraft/client/renderer/entity/layers/HumanoidArmorLayer";
        String parent = "Lnet/minecraft/client/renderer/entity/RenderLayerParent;";
        String model = "Lnet/minecraft/client/model/HumanoidModel;";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "mod/Layers", null, "java/lang/Object", null);
        MethodVisitor layer = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "layer", "(" + parent + model + model + ")Ljava/lang/Object;", null, null);
        layer.visitCode();
        layer.visitTypeInsn(NEW, armor);
        layer.visitInsn(DUP);
        layer.visitVarInsn(ALOAD, 0);
        layer.visitVarInsn(ALOAD, 1);
        layer.visitVarInsn(ALOAD, 2);
        layer.visitMethodInsn(INVOKESPECIAL, armor, "<init>", "(" + parent + model + model + ")V", false);
        layer.visitInsn(ARETURN);
        layer.visitMaxs(0, 0);
        layer.visitEnd();
        cw.visitEnd();
        ClassNode out = node(transformer.transformClass(cw.toByteArray(), "mod/Layers"));
        assertTrue(calls(out.methods.stream().filter(m -> m.name.equals("layer")).findFirst().orElseThrow()).stream()
                .anyMatch(c -> c.startsWith(LegacyGuiComponentBridge.GENERATED + ".armorLayer")), "the armor layer still gets its model manager");
        assertFalse(redirects("net/minecraftforge/client/event/RenderGuiEvent$Pre", "getPoseStack", "()" + POSE,
                LegacyGuiComponentBridge.GENERATED));
        assertTrue(redirects("net/minecraftforge/client/event/RenderGuiEvent$Pre", "getPoseStack", "()" + POSE,
                LegacyPoseGraphicsBridge.EVENTS), "the event getter records the frame's GuiGraphics for the old draws");
    }

    @Test
    @DisplayName("calls on a tooltip component, a recipe book or a key list the old code held reach the frame's GuiGraphics")
    void heldComponentCalls() {
        registerFor("1.21.1", "neoforge");
        String component = "net/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipComponent";
        String book = "net/minecraft/client/gui/screens/recipebook/RecipeBookComponent";
        String image = "(Lnet/minecraft/client/gui/Font;II" + POSE + "Lnet/minecraft/client/renderer/entity/ItemRenderer;I)V";
        assertTrue(redirects(component, "renderImage", image, LegacyPoseGraphicsBridge.HELPER));
        assertTrue(redirects(book, "renderGhostRecipe", "(" + POSE + "IIZF)V", LegacyPoseGraphicsBridge.HELPER));
        assertTrue(redirects(book, "render", "(" + POSE + "IIF)V", LegacyPoseGraphicsBridge.HELPER));
        assertTrue(redirects("net/minecraft/client/gui/screens/options/controls/KeyBindsList", "render", "(" + POSE + "IIF)V",
                LegacyPoseGraphicsBridge.HELPER));
    }

    @Test
    @DisplayName("only a mod known to be from before 1.20 takes the screen bridges")
    void onlyKnownOldMods() {
        assertTrue(LegacyPoseGraphicsBridge.oldMod("1.18.2"));
        assertTrue(LegacyPoseGraphicsBridge.oldMod("1.16.5"));
        assertFalse(LegacyPoseGraphicsBridge.oldMod("1.20"));
        assertFalse(LegacyPoseGraphicsBridge.oldMod("1.21.1"));
        assertFalse(LegacyPoseGraphicsBridge.oldMod(null), "a mod of unknown version keeps its methods as they are");
    }

    // ---- host names --------------------------------------------------------------------------

    private static final Map<String, String> SRG = Map.of(
            "net/minecraft/client/gui/screens/Screen.render(Lnet/minecraft/client/gui/GuiGraphics;IIF)V", "m_88315_",
            "net/minecraft/client/gui/screens/inventory/AbstractContainerScreen.renderBg(Lnet/minecraft/client/gui/GuiGraphics;FII)V", "m_7286_");

    private static LegacyPoseGraphicsAdapter.Lookup lookup(String host, Map<String, ClassNode> jar, Set<String> screens) {
        return new LegacyPoseGraphicsAdapter.Lookup(
                (child, ancestor) -> ancestor.equals(LegacyPoseGraphicsAdapter.SCREEN) && screens.contains(child)
                        || ancestor.equals(LegacyPoseGraphicsAdapter.CONTAINER) && child.contains("Container"),
                jar::get, name -> null, (owner, name, desc) -> SRG.getOrDefault(owner + "." + name + desc, name), host);
    }

    /** {@code class name extends superName} with an old {@code render(PoseStack, ...)} that calls the super one. */
    private static byte[] oldScreen(String name, String superName) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, name, null, superName, null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "render", "(" + POSE + "IIF)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitVarInsn(ILOAD, 2);
        mv.visitVarInsn(ILOAD, 3);
        mv.visitVarInsn(FLOAD, 4);
        mv.visitMethodInsn(INVOKESPECIAL, superName, "render", "(" + POSE + "IIF)V", false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        if (name.contains("Container")) {
            MethodVisitor bg = cw.visitMethod(ACC_PROTECTED, "renderBg", "(" + POSE + "FII)V", null, null);
            bg.visitCode();
            bg.visitInsn(RETURN);
            bg.visitMaxs(0, 0);
            bg.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static List<String> calls(MethodNode method) {
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name + call.desc);
        }
        return calls;
    }

    @Test
    @DisplayName("on an SRG host the bridge and its super calls take the host's SRG names")
    void srgNames() {
        String screen = "mod/OldContainerScreen";
        String container = LegacyPoseGraphicsAdapter.CONTAINER;
        byte[] out = LegacyPoseGraphicsAdapter.apply(oldScreen(screen, container),
                lookup("1.20.1", Map.of(), Set.of(screen)));
        ClassNode node = node(out);
        MethodNode render = node.methods.stream().filter(m -> m.name.equals("m_88315_")).findFirst().orElseThrow();
        assertEquals("(Lnet/minecraft/client/gui/GuiGraphics;IIF)V", render.desc);
        assertTrue(node.methods.stream().anyMatch(m -> m.name.equals("m_7286_")), "renderBg takes its SRG name");
        MethodNode old = node.methods.stream().filter(m -> m.name.equals("render")).findFirst().orElseThrow();
        assertTrue(calls(old).contains(container + ".m_88315_(Lnet/minecraft/client/gui/GuiGraphics;IIF)V"),
                "the old render's super call reaches the host's render under its SRG name: " + calls(old));
        assertEquals(Set.of("render(" + POSE + "IIF)V", "renderBg(" + POSE + "FII)V"),
                LegacyPoseGraphicsAdapter.bridgedOldMethods(node), "the guards leave exactly the bridged old methods alone");
    }

    @Test
    @DisplayName("a super call that the jar's own base screen answers keeps calling that render")
    void jarBaseSuperCallIsKept() {
        String base = "mod/BaseScreen";
        String child = "mod/ChildScreen";
        Map<String, ClassNode> jar = new HashMap<>();
        jar.put(base, node(oldScreen(base, LegacyPoseGraphicsAdapter.SCREEN)));
        ClassNode out = node(LegacyPoseGraphicsAdapter.apply(oldScreen(child, base), lookup("1.20.1", jar, Set.of(base, child))));
        MethodNode old = out.methods.stream().filter(m -> m.name.equals("render") && m.desc.startsWith("(" + POSE)).findFirst().orElseThrow();
        assertTrue(calls(old).contains(base + ".render(" + POSE + "IIF)V"), calls(old).toString());
    }

    @Test
    @DisplayName("a mixin and a class outside the screen hierarchy are left alone")
    void mixinsAndOtherClassesUntouched() {
        byte[] plain = oldScreen("mod/NotAScreen", "java/lang/Object");
        assertSame(plain, LegacyPoseGraphicsAdapter.apply(plain, lookup("1.20.1", Map.of(), Set.of())));
        ClassWriter cw = new ClassWriter(0);
        new ClassReader(oldScreen("mod/ScreenMixin", LegacyPoseGraphicsAdapter.SCREEN)).accept(new org.objectweb.asm.ClassVisitor(ASM9, cw) {
            @Override
            public void visitEnd() {
                visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false).visitEnd();
                super.visitEnd();
            }
        }, 0);
        byte[] mixin = cw.toByteArray();
        assertSame(mixin, LegacyPoseGraphicsAdapter.apply(mixin, lookup("1.20.1", Map.of(), Set.of("mod/ScreenMixin"))));
    }

    // ---- the rebuilt base ----------------------------------------------------------------------

    /** {@code class OldHud extends GuiComponent} with a field, its own method, and an instance blit. */
    private static byte[] oldHud(String name, String superName, boolean mixin) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, name, null, superName, null);
        if (mixin) {
            cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false).visitEnd();
        }
        cw.visitField(ACC_PRIVATE, "ticks", "I", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, superName, "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor draw = cw.visitMethod(ACC_PUBLIC, "draw", "(" + POSE + ")V", null, null);
        draw.visitCode();
        draw.visitVarInsn(ALOAD, 0);
        draw.visitVarInsn(ALOAD, 1);
        for (int i = 0; i < 6; i++) draw.visitInsn(ICONST_0);
        draw.visitMethodInsn(INVOKEVIRTUAL, name, "blit", "(" + POSE + "IIIIII)V", false);
        draw.visitInsn(RETURN);
        draw.visitMaxs(0, 0);
        draw.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    @Test
    @DisplayName("a class that extended GuiComponent extends the rebuilt base and keeps its own fields and methods; a mixin keeps its superclass")
    void rebaseKeepsLayout() {
        registerFor("1.20.1", "forge");
        transformer.setModSourceVersion("1.18.2");
        String hud = "mod/OldHud";
        String mixin = "othermod/OldHudMixin";
        Map<String, byte[]> jar = Map.of(hud, oldHud(hud, GUI_COMPONENT, false), mixin, oldHud(mixin, GUI_COMPONENT, true));
        ClassNode before = node(jar.get(hud));
        ClassNode after;
        byte[] mixinOut;
        // A scope on this thread, closed again so the next test class on the thread sees no leftover jar.
        try (var scope = transformer.pushJarClassBytesProvider(jar::get)) {
            after = node(transformer.transformClass(jar.get(hud), hud));
            mixinOut = transformer.transformClass(jar.get(mixin), mixin);
        }
        assertEquals(LegacyPoseGraphicsBridge.BASE, after.superName);
        assertEquals(names(before.fields), names(after.fields), "the class keeps exactly its own fields");
        assertEquals(methods(before), methods(after), "and exactly its own methods, so a mixin into it finds the same members");
        assertTrue(calls(after.methods.stream().filter(m -> m.name.equals("<init>")).findFirst().orElseThrow())
                .contains(LegacyPoseGraphicsBridge.BASE + ".<init>()V"));
        ClassNode base = node(transformer.getSyntheticClasses().get(LegacyPoseGraphicsBridge.BASE));
        assertTrue(base.fields.stream().allMatch(f -> (f.access & ACC_STATIC) != 0 && (f.access & ACC_FINAL) != 0),
                "the rebuilt base adds no instance state to the classes built on it");
        assertTrue(base.methods.stream().anyMatch(m -> m.name.equals("blit") && m.desc.equals("(" + POSE + "IIIIII)V")),
                "the old instance blit an inherited call or a mixin's shadow names is there");
        assertEquals(GUI_COMPONENT, node(mixinOut).superName,
                "Mixin checks a mixin's superclass against its target, so a mixin keeps the one it was written with");
    }

    private static List<String> names(List<FieldNode> fields) {
        return fields.stream().map(f -> f.name + ":" + f.desc + ":" + f.access).toList();
    }

    private static List<String> methods(ClassNode node) {
        return node.methods.stream().map(m -> m.name + m.desc + ":" + m.access).toList();
    }

    @Test
    @DisplayName("a 1.16.5 class that extended AbstractGui, which the MCP table moves onto GuiGraphics, extends the rebuilt base")
    void abstractGuiSubclass() {
        transformer.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = "1.20.1";
        McReflect.setForceForge(true);
        new Forge_1_16_5_to_1_17().registerRedirects(transformer);
        new Forge_1_19_4_to_1_20().registerRedirects(transformer);
        transformer.setModSourceVersion("1.16.5");
        String name = "mod/OldOverlay";
        String matrix = "Lcom/mojang/blaze3d/matrix/MatrixStack;";
        String abstractGui = "net/minecraft/client/gui/AbstractGui";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V1_8, ACC_PUBLIC | ACC_SUPER, name, null, abstractGui, null);
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, abstractGui, "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor draw = cw.visitMethod(ACC_PUBLIC, "draw", "(" + matrix + ")V", null, null);
        draw.visitCode();
        draw.visitVarInsn(ALOAD, 1);
        for (int i = 0; i < 5; i++) draw.visitInsn(ICONST_0);
        draw.visitMethodInsn(INVOKESTATIC, abstractGui, "fill", "(" + matrix + "IIIII)V", false);
        draw.visitInsn(RETURN);
        draw.visitMaxs(0, 0);
        draw.visitEnd();
        cw.visitEnd();
        byte[] bytes = cw.toByteArray();
        ClassNode out;
        try (var scope = transformer.pushJarClassBytesProvider(Map.of(name, bytes)::get)) {
            out = node(transformer.transformClass(bytes, name));
        }
        assertEquals(LegacyPoseGraphicsBridge.BASE, out.superName);
        List<String> drawCalls = calls(out.methods.stream().filter(m -> m.name.equals("draw")).findFirst().orElseThrow());
        assertEquals(List.of(LegacyPoseGraphicsBridge.HELPER + ".fill(" + POSE + "IIIII)V"), drawCalls);
        assertTrue(calls(out.methods.stream().filter(m -> m.name.equals("<init>")).findFirst().orElseThrow())
                .contains(LegacyPoseGraphicsBridge.BASE + ".<init>()V"));
    }
}
