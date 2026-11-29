/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.forge;

import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.util.function.Predicate;

/**
 * Bridges Forge's static hook classes onto NeoForge's for Forge 1.20.1 mods.
 *
 * <p>NeoForge renamed {@code ForgeHooks} to {@code CommonHooks} and kept most members with the same
 * shape, so the class is renamed whole. {@code ForgeEventFactory} is renamed by
 * {@link LegacyForgeEventFactoryBridge}, which also owns its changed hooks.
 * The damage hooks changed with NeoForge's damage pipeline and go through a generated helper:
 * <ul>
 *   <li>{@code onLivingAttack} posts {@code LivingIncomingDamageEvent} and answers whether the
 *       attack may continue, as before.</li>
 *   <li>{@code onLivingHurt} returns the amount unchanged. NeoForge already posted the incoming
 *       damage event, which is where Forge's hurt listeners now run, from {@code hurt}.</li>
 *   <li>{@code onLivingDamage} posts {@code LivingDamageEvent.Pre} and returns the new damage.</li>
 *   <li>{@code onLivingDrops} drops the looting level NeoForge no longer passes.</li>
 * </ul>
 * {@code TierSortingRegistry.isCorrectTierForDrops} becomes the 1.20.5 tag check: a tier may mine
 * a block unless the block is in the tier's incorrect-for-drops tag. Forge's custom tier ordering
 * is gone with it. {@code getLootingLevel} has no counterpart and stays unbridged.
 */
public final class LegacyForgeHooksBridge {

    static final String HELPER = "com/retromod/generated/LegacyForgeHooks";

    static final String FORGE_HOOKS = "net/minecraftforge/common/ForgeHooks";
    static final String COMMON_HOOKS = "net/neoforged/neoforge/common/CommonHooks";
    static final String TIER_SORTING = "net/minecraftforge/common/TierSortingRegistry";
    static final String DAMAGE_CONTAINER = "net/neoforged/neoforge/common/damagesource/DamageContainer";

    private static final String LIVING = "Lnet/minecraft/world/entity/LivingEntity;";
    private static final String SOURCE = "Lnet/minecraft/world/damagesource/DamageSource;";
    private static final String TIER = "net/minecraft/world/item/Tier";
    private static final String STATE = "net/minecraft/world/level/block/state/BlockState";
    private static final String STATE_BASE = "net/minecraft/world/level/block/state/BlockBehaviour$BlockStateBase";
    private static final String TAG_KEY = "net/minecraft/tags/TagKey";

    static final String ATTACK_DESC = "(" + LIVING + SOURCE + "F)Z";
    static final String AMOUNT_DESC = "(" + LIVING + SOURCE + "F)F";
    static final String OLD_DROPS_DESC = "(" + LIVING + SOURCE + "Ljava/util/Collection;IZ)Z";
    static final String DROPS_DESC = "(" + LIVING + SOURCE + "Ljava/util/Collection;Z)Z";
    static final String TIER_DESC = "(L" + TIER + ";L" + STATE + ";)Z";

    private LegacyForgeHooksBridge() {}

    /** Registers what this host can take; each target class is checked first. */
    public static void register(RetromodTransformer transformer, Predicate<String> hostHasClass) {
        if (!hostHasClass.test(COMMON_HOOKS) || !hostHasClass.test(DAMAGE_CONTAINER)) return;
        // Tier itself was replaced by ToolMaterial in 1.21.2, so the tier check needs the 1.21.1 shape.
        registerRedirects(transformer, hostHasClass.test(TIER));
    }

    static final String FORGE_HOOKS_CLIENT = "net/minecraftforge/client/ForgeHooksClient";
    static final String CLIENT_HOOKS = "net/neoforged/neoforge/client/ClientHooks";
    static final String GUI_FAR_PLANE = "getGuiFarPlane";
    static final String GUI_FAR_PLANE_DESC = "()F";
    static final String CLIENT_HOOK_READS = com.retromod.shim.common.RebuiltApiClasses.ROOT + "forge/client/LegacyForgeClientHooks";
    private static final int PUBLIC_STATIC = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC;

    /** Sends each {@code ForgeHooksClient} call to the host's public static {@code ClientHooks} method of the same name and descriptor. */
    public static void registerClientHooks(RetromodTransformer transformer,
            java.util.function.Function<String, org.objectweb.asm.tree.ClassNode> host) {
        org.objectweb.asm.tree.ClassNode hooks = host.apply(CLIENT_HOOKS);
        if (hooks == null) return;
        boolean hasFarPlane = false;
        for (org.objectweb.asm.tree.MethodNode method : hooks.methods) {
            // NeoForge renamed the class and kept most hooks as they were. A reshaped hook, such as the armor texture one,
            // matches no old call here, so the class is not renamed whole.
            if ((method.access & PUBLIC_STATIC) != PUBLIC_STATIC) continue;
            transformer.registerMethodRedirect(FORGE_HOOKS_CLIENT, method.name, method.desc, CLIENT_HOOKS, method.name, method.desc);
            hasFarPlane |= method.name.equals(GUI_FAR_PLANE) && method.desc.equals(GUI_FAR_PLANE_DESC);
        }
        // NeoForge 1.21.11 and 26.x dropped the GUI far plane read, which old GUI and overlay code still calls.
        if (!hasFarPlane) registerRebuiltGuiFarPlane(transformer, FORGE_HOOKS_CLIENT);
        // The old armor texture hook asked the item's own override, then fell back; NeoForge's takes an armor layer instead.
        // The 26.x armor bridge uses the same rebuilt read, which names Identifier, so hosts before 1.21.11 get a renamed copy.
        com.retromod.shim.common.RebuiltApiClasses.registerTree(transformer, LegacyArmorHooksBridge.TEXTURES,
                com.retromod.shim.common.RebuiltApiClasses.idNames());
        transformer.registerMethodRedirect(FORGE_HOOKS_CLIENT, "getArmorTexture", LegacyArmorHooksBridge.OLD_HOOKS_TEXTURE,
                LegacyArmorHooksBridge.TEXTURES, "hooksTexture", LegacyArmorHooksBridge.OLD_HOOKS_TEXTURE);
    }

    /**
     * Forge hooks NeoForge kept with the same descriptor and meaning in another class or under another name:
     * old owner, old name, new owner, new name.
     */
    static final String[][] MOVED_HOOKS = {
            // A fluid's still, flowing and overlay sprites at a position; NeoForge 26.x has no sprite cache.
            {FORGE_HOOKS_CLIENT, "getFluidSprites", "net/neoforged/neoforge/client/textures/FluidSpriteCache", "getFluidSprites"},
            // Posts the creative tab contents event; NeoForge 26.x dropped the tab key, so only the old shape moves.
            {FORGE_HOOKS_CLIENT, "onCreativeModeTabBuildContents", "net/neoforged/neoforge/event/EventHooks", "onCreativeModeTabBuildContents"},
            // Whether a crop may grow, then the grown notice.
            {FORGE_HOOKS, "onCropsGrowPre", COMMON_HOOKS, "canCropGrow"},
            {FORGE_HOOKS, "onCropsGrowPost", COMMON_HOOKS, "fireCropGrowPost"},
    };

    /** Sends each moved hook to the public static method of its new name on this host, matched by the host's descriptor. */
    public static void registerMovedHooks(RetromodTransformer transformer,
            java.util.function.Function<String, org.objectweb.asm.tree.ClassNode> host) {
        for (String[] move : MOVED_HOOKS) {
            org.objectweb.asm.tree.ClassNode owner = host.apply(move[2]);
            if (owner == null) continue;
            for (org.objectweb.asm.tree.MethodNode method : owner.methods) {
                if ((method.access & PUBLIC_STATIC) != PUBLIC_STATIC || !method.name.equals(move[3])) continue;
                transformer.registerMethodRedirect(move[0], move[1], method.desc, move[2], move[3], method.desc);
            }
        }
    }

    /** Forge 26.2 and newer dropped {@code ForgeHooksClient.getGuiFarPlane()}, while the class itself stays. */
    public static void registerForgeGuiFarPlane(RetromodTransformer transformer) {
        registerForgeGuiFarPlane(transformer, com.retromod.core.ClassResourceInspector::read);
    }

    static void registerForgeGuiFarPlane(RetromodTransformer transformer,
            java.util.function.Function<String, org.objectweb.asm.tree.ClassNode> host) {
        if (ForgeHostMembers.lacksMethod(FORGE_HOOKS_CLIENT, GUI_FAR_PLANE, GUI_FAR_PLANE_DESC, ForgeHostShape.FIRST_CHECKED_VERSION, host)) {
            registerRebuiltGuiFarPlane(transformer, FORGE_HOOKS_CLIENT);
        }
    }

    /** Sends {@code owner.getGuiFarPlane()}, Forge's or NeoForge 1.21.1's, to the rebuilt read. */
    public static void registerRebuiltGuiFarPlane(RetromodTransformer transformer, String owner) {
        com.retromod.shim.common.RebuiltApiClasses.registerTree(transformer, CLIENT_HOOK_READS);
        transformer.registerMethodRedirect(owner, GUI_FAR_PLANE, GUI_FAR_PLANE_DESC, CLIENT_HOOK_READS, GUI_FAR_PLANE, GUI_FAR_PLANE_DESC);
    }

    static final String BURN_TIME_DESC = "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/crafting/RecipeType;)I";
    static final String FORGE_BURN_TIMES = com.retromod.shim.common.RebuiltApiClasses.ROOT + "forge/common/LegacyForgeBurnTimes";

    /** Forge 26.2 dropped {@code ForgeHooks.getBurnTime}; the fuel values' Forge-patched read does the same work. */
    public static void registerForgeBurnTime(RetromodTransformer transformer) {
        if (!ForgeHostMembers.lacksMethod(FORGE_HOOKS, "getBurnTime", BURN_TIME_DESC, ForgeHostShape.FIRST_CHECKED_VERSION)) return;
        // 26.3 moved fuel into an item component and dropped FuelValues, so the rebuilt read uses the component.
        boolean fuelValues = com.retromod.core.ClassResourceInspector.read(FORGE_HOOKS) != null
                ? com.retromod.core.ClassResourceInspector.exists("net/minecraft/world/level/block/entity/FuelValues")
                : com.retromod.core.RetromodVersion.compareMcVersions(com.retromod.core.RetromodVersion.TARGET_MC_VERSION, "26.3") < 0;
        if (!fuelValues) {
            registerStackBurnTime(transformer);
            return;
        }
        com.retromod.shim.common.RebuiltApiClasses.registerTree(transformer, FORGE_BURN_TIMES);
        transformer.registerMethodRedirect(FORGE_HOOKS, "getBurnTime", BURN_TIME_DESC, FORGE_BURN_TIMES, "getBurnTime", BURN_TIME_DESC);
    }

    static final String FORGE_STACK = "net/minecraftforge/common/extensions/IForgeItemStack";
    static final String COMPONENT_BURN_TIMES = com.retromod.shim.common.RebuiltApiClasses.ROOT + "forge/common/LegacyForgeComponentBurnTimes";

    /** Forge 26.3 keeps the item's own burn time behind {@code stack.getBurnTime(type)} and the rest in the fuel component. */
    static void registerStackBurnTime(RetromodTransformer transformer) {
        String read = "(Lnet/minecraft/world/item/crafting/RecipeType;)I";
        org.objectweb.asm.tree.ClassNode stack = com.retromod.core.ClassResourceInspector.read(FORGE_STACK);
        boolean hasRead = stack != null ? stack.methods.stream().anyMatch(m -> m.name.equals("getBurnTime") && m.desc.equals(read))
                : com.retromod.core.RetromodVersion.compareMcVersions(com.retromod.core.RetromodVersion.TARGET_MC_VERSION, "26.3") >= 0;
        if (!hasRead) return;
        com.retromod.shim.common.RebuiltApiClasses.registerTree(transformer, COMPONENT_BURN_TIMES);
        transformer.registerMethodRedirect(FORGE_HOOKS, "getBurnTime", BURN_TIME_DESC, COMPONENT_BURN_TIMES, "getBurnTime", BURN_TIME_DESC);
    }

    /** Unconditional registration for transform-shape tests. */
    static void registerRedirects(RetromodTransformer transformer, boolean tierCheck) {
        transformer.registerSyntheticClass(HELPER, generateHelper(tierCheck));
        // Class first, so the member redirects below also match the renamed owner.
        transformer.registerClassRedirect(FORGE_HOOKS, COMMON_HOOKS);
        transformer.registerMethodRedirect(FORGE_HOOKS, "onLivingAttack", ATTACK_DESC,
                HELPER, "onLivingAttack", ATTACK_DESC);
        transformer.registerMethodRedirect(FORGE_HOOKS, "onLivingHurt", AMOUNT_DESC,
                HELPER, "onLivingHurt", AMOUNT_DESC);
        transformer.registerMethodRedirect(FORGE_HOOKS, "onLivingDamage", AMOUNT_DESC,
                HELPER, "onLivingDamage", AMOUNT_DESC);
        transformer.registerMethodRedirect(FORGE_HOOKS, "onLivingDrops", OLD_DROPS_DESC,
                HELPER, "onLivingDrops", OLD_DROPS_DESC);
        if (tierCheck) {
            transformer.registerMethodRedirect(TIER_SORTING, "isCorrectTierForDrops", TIER_DESC,
                    HELPER, "isCorrectTierForDrops", TIER_DESC);
        }
    }

    static byte[] generateHelper() {
        return generateHelper(true);
    }

    static byte[] generateHelper(boolean tierCheck) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override
            protected String getCommonSuperClass(String first, String second) {
                // Minecraft is not on Retromod's classpath when this class is generated.
                return "java/lang/Object";
            }
        };
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER,
                HELPER, null, "java/lang/Object", null);

        MethodVisitor attack = begin(cw, "onLivingAttack", ATTACK_DESC);
        Label cancelled = new Label();
        attack.visitVarInsn(Opcodes.ALOAD, 0);
        newContainer(attack);
        attack.visitMethodInsn(Opcodes.INVOKESTATIC, COMMON_HOOKS, "onEntityIncomingDamage",
                "(" + LIVING + "L" + DAMAGE_CONTAINER + ";)Z", false);
        attack.visitJumpInsn(Opcodes.IFNE, cancelled);
        attack.visitInsn(Opcodes.ICONST_1);
        attack.visitInsn(Opcodes.IRETURN);
        attack.visitLabel(cancelled);
        attack.visitInsn(Opcodes.ICONST_0);
        attack.visitInsn(Opcodes.IRETURN);
        end(attack);

        MethodVisitor hurt = begin(cw, "onLivingHurt", AMOUNT_DESC);
        hurt.visitVarInsn(Opcodes.FLOAD, 2);
        hurt.visitInsn(Opcodes.FRETURN);
        end(hurt);

        MethodVisitor damage = begin(cw, "onLivingDamage", AMOUNT_DESC);
        damage.visitVarInsn(Opcodes.ALOAD, 0);
        newContainer(damage);
        damage.visitMethodInsn(Opcodes.INVOKESTATIC, COMMON_HOOKS, "onLivingDamagePre",
                "(" + LIVING + "L" + DAMAGE_CONTAINER + ";)F", false);
        damage.visitInsn(Opcodes.FRETURN);
        end(damage);

        MethodVisitor drops = begin(cw, "onLivingDrops", OLD_DROPS_DESC);
        drops.visitVarInsn(Opcodes.ALOAD, 0);
        drops.visitVarInsn(Opcodes.ALOAD, 1);
        drops.visitVarInsn(Opcodes.ALOAD, 2);
        drops.visitVarInsn(Opcodes.ILOAD, 4);
        drops.visitMethodInsn(Opcodes.INVOKESTATIC, COMMON_HOOKS, "onLivingDrops", DROPS_DESC, false);
        drops.visitInsn(Opcodes.IRETURN);
        end(drops);

        // Only a host that still has Tier gets the tier check; elsewhere Tier becomes ToolMaterial, which lacks the getter.
        if (tierCheck) emitTierCheck(cw);

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void emitTierCheck(ClassWriter cw) {
        MethodVisitor tier = begin(cw, "isCorrectTierForDrops", TIER_DESC);
        Label incorrect = new Label();
        tier.visitVarInsn(Opcodes.ALOAD, 1);
        tier.visitVarInsn(Opcodes.ALOAD, 0);
        tier.visitMethodInsn(Opcodes.INVOKEINTERFACE, TIER, "getIncorrectBlocksForDrops",
                "()L" + TAG_KEY + ";", true);
        tier.visitMethodInsn(Opcodes.INVOKEVIRTUAL, STATE_BASE, "is", "(L" + TAG_KEY + ";)Z", false);
        tier.visitJumpInsn(Opcodes.IFNE, incorrect);
        tier.visitInsn(Opcodes.ICONST_1);
        tier.visitInsn(Opcodes.IRETURN);
        tier.visitLabel(incorrect);
        tier.visitInsn(Opcodes.ICONST_0);
        tier.visitInsn(Opcodes.IRETURN);
        end(tier);
    }

    /** A fresh container for (source, amount) in slots 1 and 2. */
    private static void newContainer(MethodVisitor mv) {
        mv.visitTypeInsn(Opcodes.NEW, DAMAGE_CONTAINER);
        mv.visitInsn(Opcodes.DUP);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitVarInsn(Opcodes.FLOAD, 2);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, DAMAGE_CONTAINER, "<init>", "(" + SOURCE + "F)V", false);
    }

    private static MethodVisitor begin(ClassWriter cw, String name, String desc) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name, desc, null, null);
        mv.visitCode();
        return mv;
    }

    private static void end(MethodVisitor mv) {
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }
}
