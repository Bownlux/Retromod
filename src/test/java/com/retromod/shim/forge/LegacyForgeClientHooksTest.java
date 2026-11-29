/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.forge;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.retromod.shim.forge.LegacyForgeHooksBridge.*;
import static com.retromod.shim.forge.LoaderApiHostJars.mod;
import static com.retromod.shim.forge.LoaderApiHostJars.refs;
import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** A Forge 1.20.1 mod's ForgeHooksClient and moved ForgeHooks calls, from a plain class and a mixin, on NeoForge and Forge hosts. */
class LegacyForgeClientHooksTest {

    private static final String ENTITY = "Lnet/minecraft/world/entity/Entity;";
    private static final String NAMEPLATE_DESC = "(" + ENTITY + "D)Z";
    /** Forge 1.20.1's armor texture hook, which NeoForge reshaped. */
    private static final String OLD_ARMOR_TEXTURE = "(" + ENTITY + "Lnet/minecraft/world/item/ItemStack;Ljava/lang/String;"
            + "Lnet/minecraft/world/entity/EquipmentSlot;Ljava/lang/String;)Ljava/lang/String;";
    private static final String CLIENT_HOOKS_FAR_PLANE = CLIENT_HOOKS + "." + GUI_FAR_PLANE + GUI_FAR_PLANE_DESC;
    private static final String REBUILT_FAR_PLANE = CLIENT_HOOK_READS + "." + GUI_FAR_PLANE + GUI_FAR_PLANE_DESC;

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;
    private final boolean savedForge = McReflect.isForceForge();
    private final boolean savedNeoForge = McReflect.isForceNeoForge();
    private RetromodTransformer transformer;

    @BeforeEach
    void setUp() {
        transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        McReflect.setForceForge(savedForge);
        McReflect.setForceNeoForge(savedNeoForge);
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("NeoForge 1.21.1: a plain class's getGuiFarPlane call goes to ClientHooks.getGuiFarPlane")
    void plainClassOnNeoForge1211() {
        registerClientHooks(transformer, neoForgeHost(true));
        assertEquals(List.of(CLIENT_HOOKS_FAR_PLANE), refs(transformer.transformClass(farPlaneCaller(), "mod/Overlay")));
    }

    @Test
    @DisplayName("NeoForge 1.21.1: a mixin handler's getGuiFarPlane call goes to ClientHooks.getGuiFarPlane")
    void mixinOnNeoForge1211() {
        registerClientHooks(transformer, neoForgeHost(true));
        assertEquals(List.of(CLIENT_HOOKS_FAR_PLANE), refs(transformer.transformClass(farPlaneMixin(), "mod/mixin/GameRendererMixin")));
    }

    @Test
    @DisplayName("NeoForge 26.3 dropped getGuiFarPlane: plain and mixin calls go to the rebuilt read, which answers 11000")
    void rebuiltOnNeoForge263() throws Exception {
        registerClientHooks(transformer, neoForgeHost(false));
        assertEquals(List.of(REBUILT_FAR_PLANE), refs(transformer.transformClass(farPlaneCaller(), "mod/Overlay")));
        assertEquals(List.of(REBUILT_FAR_PLANE), refs(transformer.transformClass(farPlaneMixin(), "mod/mixin/GameRendererMixin")));
        assertEquals(11000.0F, rebuiltFarPlane(), "the GUI projection's far plane on 1.21.11 and 26.x");
    }

    @Test
    @DisplayName("A NeoForge 1.21.1 mod's ClientHooks.getGuiFarPlane goes to the rebuilt read only where the host dropped it")
    void neoForgeModsFarPlane() {
        McReflect.setForceForge(false);
        McReflect.setForceNeoForge(true);
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        ClassNode anchor = new ClassNode();
        anchor.name = "net/neoforged/neoforge/common/NeoForge";
        Map<String, ClassNode> dropped = Map.of(anchor.name, anchor, CLIENT_HOOKS, hostClass(CLIENT_HOOKS, "drawScreen", "()V"));
        com.retromod.shim.neoforge.LegacyNeoForgeClientApiBridgeTest.registerForTest(transformer, dropped::get);
        assertEquals(List.of(REBUILT_FAR_PLANE), refs(transformer.transformClass(neoForgeFarPlaneCaller(), "mod/Overlay")));

        transformer.clearRedirectsForTesting();
        Map<String, ClassNode> kept = Map.of(anchor.name, anchor, CLIENT_HOOKS, hostClass(CLIENT_HOOKS, GUI_FAR_PLANE, GUI_FAR_PLANE_DESC));
        com.retromod.shim.neoforge.LegacyNeoForgeClientApiBridgeTest.registerForTest(transformer, kept::get);
        assertEquals(List.of(CLIENT_HOOKS_FAR_PLANE), refs(transformer.transformClass(neoForgeFarPlaneCaller(), "mod/Overlay")));
    }

    @Test
    @DisplayName("A same-shape hook moves to ClientHooks; one the host reshaped keeps its old owner and fails visibly")
    void onlySameShapeHooksMove() {
        registerClientHooks(transformer, neoForgeHost(false));
        assertEquals(List.of(CLIENT_HOOKS + ".isNameplateInRenderDistance" + NAMEPLATE_DESC), refs(transformer.transformClass(nameplateCaller(), "mod/Seal")));

        // NeoForge 1.21.11 takes a LivingEntity there, so the old call matches nothing.
        transformer.clearRedirectsForTesting();
        ClassNode reshaped = new ClassNode();
        reshaped.name = CLIENT_HOOKS;
        reshaped.methods.add(new MethodNode(ACC_PUBLIC | ACC_STATIC, "isNameplateInRenderDistance",
                "(Lnet/minecraft/world/entity/LivingEntity;D)Z", null, null));
        registerClientHooks(transformer, name -> name.equals(CLIENT_HOOKS) ? reshaped : null);
        assertEquals(List.of(FORGE_HOOKS_CLIENT + ".isNameplateInRenderDistance" + NAMEPLATE_DESC), refs(transformer.transformClass(nameplateCaller(), "mod/Seal")));
    }

    @Test
    @DisplayName("The old armor texture hook goes to the rebuilt read that asks the item's own override")
    void oldArmorTextureHook() {
        registerClientHooks(transformer, neoForgeHost(true));
        byte[] out = transformer.transformClass(mod("mod/ArmorLayer", "(" + ENTITY + ")Ljava/lang/String;", mv -> {
            mv.visitVarInsn(ALOAD, 0);
            mv.visitInsn(ACONST_NULL);
            mv.visitInsn(ACONST_NULL);
            mv.visitInsn(ACONST_NULL);
            mv.visitInsn(ACONST_NULL);
            mv.visitMethodInsn(INVOKESTATIC, FORGE_HOOKS_CLIENT, "getArmorTexture", OLD_ARMOR_TEXTURE, false);
            mv.visitInsn(ARETURN);
        }), "mod/ArmorLayer");
        assertEquals(List.of(LegacyArmorHooksBridge.TEXTURES + ".hooksTexture" + OLD_ARMOR_TEXTURE), refs(out));
        assertTrue(transformer.getSyntheticClasses().containsKey(LegacyArmorHooksBridge.TEXTURES));
    }

    @Test
    @DisplayName("Moved hooks go to their new class or name where the host has them with the same descriptor")
    void movedHooks() {
        String fluidSprites = "net/neoforged/neoforge/client/textures/FluidSpriteCache";
        String spritesDesc = "(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;"
                + "Lnet/minecraft/world/level/material/FluidState;)[Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;";
        String cropDesc = "(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Z";
        Map<String, ClassNode> classes = Map.of(fluidSprites, hostClass(fluidSprites, "getFluidSprites", spritesDesc),
                COMMON_HOOKS, hostClass(COMMON_HOOKS, "canCropGrow", cropDesc));
        // The ForgeHooks rename comes first, as on a NeoForge host.
        LegacyForgeHooksBridge.register(transformer, name -> true);
        registerMovedHooks(transformer, classes::get);
        byte[] out = transformer.transformClass(mod("mod/Crops", "()V", mv -> {
            for (int i = 0; i < 3; i++) mv.visitInsn(ACONST_NULL);
            mv.visitMethodInsn(INVOKESTATIC, FORGE_HOOKS_CLIENT, "getFluidSprites", spritesDesc, false);
            mv.visitInsn(POP);
            for (int i = 0; i < 3; i++) mv.visitInsn(ACONST_NULL);
            mv.visitInsn(ICONST_1);
            mv.visitMethodInsn(INVOKESTATIC, FORGE_HOOKS, "onCropsGrowPre", cropDesc, false);
            mv.visitInsn(POP);
            mv.visitInsn(RETURN);
        }), "mod/Crops");
        assertEquals(List.of(fluidSprites + ".getFluidSprites" + spritesDesc, COMMON_HOOKS + ".canCropGrow" + cropDesc), refs(out));
    }

    @Test
    @DisplayName("Forge hosts keep ForgeHooksClient; Forge 26.2 sends only the dropped getGuiFarPlane to the rebuilt read")
    void forgeHostsKeepForgeHooksClient() {
        McReflect.setForceNeoForge(false);
        McReflect.setForceForge(true);
        // The NeoForge bridge never runs on a Forge host.
        ForgeNeoForgeApiBridge.register(transformer);
        // Forge 1.21.1 shape: the hook is still there, so nothing changes.
        RetromodVersion.TARGET_MC_VERSION = "1.21.1";
        registerForgeGuiFarPlane(transformer, forgeHost(true));
        assertEquals(List.of(FORGE_HOOKS_CLIENT + "." + GUI_FAR_PLANE + GUI_FAR_PLANE_DESC),
                refs(transformer.transformClass(farPlaneCaller(), "mod/Overlay")));

        transformer.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = "26.2";
        registerForgeGuiFarPlane(transformer, forgeHost(false));
        byte[] out = transformer.transformClass(mod("mod/Renderer", "(" + ENTITY + ")F", mv -> {
            mv.visitVarInsn(ALOAD, 0);
            mv.visitInsn(DCONST_0);
            mv.visitMethodInsn(INVOKESTATIC, FORGE_HOOKS_CLIENT, "isNameplateInRenderDistance", NAMEPLATE_DESC, false);
            mv.visitInsn(POP);
            mv.visitMethodInsn(INVOKESTATIC, FORGE_HOOKS_CLIENT, GUI_FAR_PLANE, GUI_FAR_PLANE_DESC, false);
            mv.visitInsn(FRETURN);
        }), "mod/Renderer");
        assertEquals(List.of(FORGE_HOOKS_CLIENT + ".isNameplateInRenderDistance" + NAMEPLATE_DESC, REBUILT_FAR_PLANE), refs(out));
    }

    /** NeoForge's ClientHooks with the nameplate hook, a private helper, and getGuiFarPlane only when {@code farPlane}. */
    private static Function<String, ClassNode> neoForgeHost(boolean farPlane) {
        ClassNode hooks = hooksClass(CLIENT_HOOKS, farPlane);
        return name -> name.equals(CLIENT_HOOKS) ? hooks : null;
    }

    /** A running Forge host whose ForgeHooksClient has getGuiFarPlane only when {@code farPlane}. */
    private static Function<String, ClassNode> forgeHost(boolean farPlane) {
        ClassNode anchor = new ClassNode();
        anchor.name = ForgeHostShape.ANCHOR;
        Map<String, ClassNode> classes = Map.of(ForgeHostShape.ANCHOR, anchor, FORGE_HOOKS_CLIENT, hooksClass(FORGE_HOOKS_CLIENT, farPlane));
        return classes::get;
    }

    private static ClassNode hooksClass(String name, boolean farPlane) {
        ClassNode hooks = new ClassNode();
        hooks.name = name;
        hooks.methods.add(new MethodNode(ACC_PUBLIC | ACC_STATIC, "isNameplateInRenderDistance", NAMEPLATE_DESC, null, null));
        hooks.methods.add(new MethodNode(ACC_PRIVATE | ACC_STATIC, "internalLayout", "()V", null, null));
        if (farPlane) hooks.methods.add(new MethodNode(ACC_PUBLIC | ACC_STATIC, GUI_FAR_PLANE, GUI_FAR_PLANE_DESC, null, null));
        return hooks;
    }

    private static ClassNode hostClass(String name, String method, String desc) {
        ClassNode node = new ClassNode();
        node.name = name;
        node.methods.add(new MethodNode(ACC_PUBLIC | ACC_STATIC, method, desc, null, null));
        return node;
    }

    private static byte[] nameplateCaller() {
        return mod("mod/Seal", "(" + ENTITY + ")Z", mv -> {
            mv.visitVarInsn(ALOAD, 0);
            mv.visitInsn(DCONST_0);
            mv.visitMethodInsn(INVOKESTATIC, FORGE_HOOKS_CLIENT, "isNameplateInRenderDistance", NAMEPLATE_DESC, false);
            mv.visitInsn(IRETURN);
        });
    }

    private static byte[] neoForgeFarPlaneCaller() {
        return mod("mod/Overlay", "()F", mv -> {
            mv.visitMethodInsn(INVOKESTATIC, CLIENT_HOOKS, GUI_FAR_PLANE, GUI_FAR_PLANE_DESC, false);
            mv.visitInsn(FRETURN);
        });
    }

    private static byte[] farPlaneCaller() {
        return mod("mod/Overlay", "()F", mv -> {
            mv.visitMethodInsn(INVOKESTATIC, FORGE_HOOKS_CLIENT, GUI_FAR_PLANE, GUI_FAR_PLANE_DESC, false);
            mv.visitInsn(FRETURN);
        });
    }

    /** Penumbra Phantasm's shape: a GameRenderer mixin whose injected handler sets up a GUI projection with the far plane. */
    private static byte[] farPlaneMixin() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER | ACC_ABSTRACT, "mod/mixin/GameRendererMixin", null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor targets = mixin.visitArray("value");
        targets.visit(null, Type.getObjectType("net/minecraft/client/renderer/GameRenderer"));
        targets.visitEnd();
        mixin.visitEnd();
        MethodVisitor mv = cw.visitMethod(ACC_PRIVATE, "renderDarknessOverlays",
                "(FJZLorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", null, null);
        AnnotationVisitor inject = mv.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
        AnnotationVisitor method = inject.visitArray("method");
        method.visit(null, "render");
        method.visitEnd();
        inject.visitEnd();
        mv.visitCode();
        mv.visitMethodInsn(INVOKESTATIC, FORGE_HOOKS_CLIENT, GUI_FAR_PLANE, GUI_FAR_PLANE_DESC, false);
        mv.visitInsn(POP);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Loads the rebuilt class registered for the mod and asks it for the far plane. */
    private float rebuiltFarPlane() throws Exception {
        byte[] bytes = transformer.getSyntheticClasses().get(CLIENT_HOOK_READS);
        assertNotNull(bytes, "the rebuilt read is added to the mod");
        Class<?> rebuilt = new ClassLoader(null) {
            Class<?> define() {
                return defineClass(CLIENT_HOOK_READS.replace('/', '.'), bytes, 0, bytes.length);
            }
        }.define();
        return (float) rebuilt.getMethod(GUI_FAR_PLANE).invoke(null);
    }
}
