/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/** Gives a mod's old beam color, liquid placement, drop, block sound and uncached biome overrides the 26.4 forms the game calls, and its calls and falling reads the new forms. */
public final class LegacyOverrides264Adapter {

    /** Post-process flag: the host has 26.4's forms of these members. */
    public static final String FLAG = "legacy-overrides-264";
    /** Post-process flag: the host's block extension asks a block for its sound set with the level (NeoForge 26.4). */
    public static final String LEVEL_SOUNDS_FLAG = "legacy-overrides-264-level-sounds";
    /** Post-process flag: Forge 26.4's block extension asks a block for its sound set or holder with the level. */
    public static final String FORGE_LEVEL_SOUNDS_FLAG = "legacy-overrides-264-forge-level-sounds";

    /** Which level-aware sound hook the host's blocks have. */
    enum LevelSounds { NONE, NEOFORGE, FORGE }

    static final String BEAM_COLORS = RebuiltApiClasses.ROOT + "minecraft/world/level/block/LegacyBeamColors264";
    static final String SOUND_TYPES = RebuiltApiClasses.ROOT + "minecraft/world/level/block/LegacySoundTypes264";
    /** The Forge 26.4 helper that reaches a block's level-aware sound hook; registered only by Forge's 26.4 step. */
    public static final String FORGE_SOUND_HOOKS = RebuiltApiClasses.ROOT + "forge/common/LegacyForgeSoundHooks264";
    private static final String LEGACY_SOUND = RebuiltApiClasses.ROOT + "minecraft/world/level/block/LegacySoundType";

    // getColor() gave the dye; 26.4 gives the beam color. Only a proven beam block counts, since the shape is common.
    static final String OLD_COLOR = "()Lnet/minecraft/world/item/DyeColor;";
    private static final String BEAM_BLOCK = "net/minecraft/world/level/block/BeaconBeamBlock";
    private static final Set<String> BEAM_OWNERS = Set.of(BEAM_BLOCK, "net/minecraft/world/level/block/StainedGlassBlock",
            "net/minecraft/world/level/block/StainedGlassPaneBlock", "net/minecraft/world/level/block/BeaconBlock");

    // canPlaceLiquid takes the fluid state now.
    private static final String FLUID = "net/minecraft/world/level/material/Fluid";
    private static final String FLUID_STATE = "net/minecraft/world/level/material/FluidState";
    private static final String LIQUID_HEAD = "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/BlockGetter;"
            + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;";
    static final String OLD_LIQUID = LIQUID_HEAD + "L" + FLUID + ";)Z";
    static final String NEW_LIQUID = LIQUID_HEAD + "L" + FLUID_STATE + ";)Z";

    // spawnAfterBreak names the entity that broke the block now, on the block and on the state.
    private static final String DROP_ARGS = "Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;"
            + "Lnet/minecraft/world/item/ItemStack;Z";
    static final String OLD_BLOCK_DROPS = "(Lnet/minecraft/world/level/block/state/BlockState;" + DROP_ARGS + ")V";
    static final String NEW_BLOCK_DROPS = OLD_BLOCK_DROPS.replace(")V", "Lnet/minecraft/world/entity/Entity;)V");
    static final String OLD_STATE_DROPS = "(" + DROP_ARGS + ")V";
    static final String NEW_STATE_DROPS = OLD_STATE_DROPS.replace(")V", "Lnet/minecraft/world/entity/Entity;)V");

    // A block's getSoundType(state) became getSounds(state), a sound set key; the rebuilt SoundType stands in for the old type.
    private static final String STATE = "Lnet/minecraft/world/level/block/state/BlockState;";
    static final String OLD_SOUND = "(" + STATE + ")L" + LEGACY_SOUND + ";";
    static final String NEW_SOUND = "(" + STATE + ")Ljava/util/Optional;";
    private static final String IN_LEVEL = "Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;";
    static final String OLD_SOUND_IN = "(" + STATE + IN_LEVEL + ")L" + LEGACY_SOUND + ";";
    static final String NEW_SOUND_IN = "(" + STATE + IN_LEVEL + ")Ljava/util/Optional;";
    private static final String SOUND_SET = "Lnet/minecraft/world/level/block/sounds/BlockSoundSet;";
    static final String FORGE_SOUND_SET_IN = "(" + STATE + IN_LEVEL + ")" + SOUND_SET;

    // A level's generator biome took block coordinates; 26.4's ServerLevel, ClientLevel and WorldGenRegion answer it themselves.
    static final String OLD_UNCACHED = "getUncachedNoiseBiome";
    static final String NEW_UNCACHED = "getUncachedBiome";
    static final String BIOME_AT = "(III)Lnet/minecraft/core/Holder;";
    private static final String QUART_POS = "net/minecraft/core/QuartPos";
    private static final Set<String> HOST_UNCACHED_LEVELS = Set.of("net/minecraft/server/level/ServerLevel",
            "net/minecraft/client/multiplayer/ClientLevel", "net/minecraft/server/level/WorldGenRegion");

    // FALLING is read through Retromod's stand-in, so state.getValue(FALLING) asks the state whether it falls.
    private static final String FALLING = RebuiltApiClasses.ROOT + "minecraft/world/level/material/LegacyFallingFluids264";
    private static final String FALLING_PROPERTY = "()Lnet/minecraft/world/level/block/state/properties/BooleanProperty;";
    private static final String GET_VALUE = "(Lnet/minecraft/world/level/block/state/properties/Property;)Ljava/lang/Comparable;";
    private static final String SET_VALUE = "(Lnet/minecraft/world/level/block/state/properties/Property;Ljava/lang/Comparable;)Ljava/lang/Object;";

    private LegacyOverrides264Adapter() {}

    /** Turns on the level-aware sound hook; the NeoForge 26.4 shim calls this, since only its block extension has the hook. */
    public static void registerLevelSounds(RetromodTransformer t) {
        t.enablePostProcess(LEVEL_SOUNDS_FLAG);
    }

    /** Turns on Forge 26.4's level-aware sound hooks; the Forge 26.4 shim calls this where the host has them. */
    public static void registerForgeLevelSounds(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, FORGE_SOUND_HOOKS);
        t.enablePostProcess(FORGE_LEVEL_SOUNDS_FLAG);
    }

    /** Post-remap pass with the hooks the enabled flags name; the original array when nothing changes. */
    public static byte[] apply(byte[] classBytes, Predicate<String> enabled, BiPredicate<String, String> inheritsFrom) {
        LevelSounds levelSounds = enabled.test(FORGE_LEVEL_SOUNDS_FLAG) ? LevelSounds.FORGE
                : enabled.test(LEVEL_SOUNDS_FLAG) ? LevelSounds.NEOFORGE : LevelSounds.NONE;
        return apply(classBytes, levelSounds, inheritsFrom);
    }

    /** Post-remap pass; the original array when nothing changes. {@code inheritsFrom} proves a class's ancestry. */
    public static byte[] apply(byte[] classBytes, boolean levelSounds, BiPredicate<String, String> inheritsFrom) {
        return apply(classBytes, levelSounds ? LevelSounds.NEOFORGE : LevelSounds.NONE, inheritsFrom);
    }

    private static byte[] apply(byte[] classBytes, LevelSounds levelSounds, BiPredicate<String, String> inheritsFrom) {
        if (classBytes == null || !namesAnOldForm(classBytes)) return classBytes;
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        int changes = convertCalls(node, levelSounds, inheritsFrom);
        // A mixin's members land on its target, which answers the new forms itself.
        if (!OldRenderShapes.isMixin(node)) changes += addBridges(node, levelSounds, inheritsFrom);
        if (changes == 0) return classBytes;
        // The added methods never branch and the converted calls keep straight-line code, so the frames stay right.
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    // Every old-form call takes the new form. A class that declares an old override gets a bridge below, so a
    // call through it, virtual or super, still reaches that override.
    private static int convertCalls(ClassNode node, LevelSounds levelSounds, BiPredicate<String, String> inheritsFrom) {
        int changes = 0;
        for (MethodNode method : node.methods) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn instanceof MethodInsnNode read && isFallingRead(read)) {
                    changes += convertFallingValue(method, read);
                    continue;
                }
                if (!(insn instanceof MethodInsnNode call) || call.getOpcode() == Opcodes.INVOKESTATIC) continue;
                InsnList after = new InsnList();
                AbstractInsnNode last = call;
                if (call.name.equals("getColor") && call.desc.equals(OLD_COLOR) && isBeamType(call.owner, inheritsFrom)) {
                    call.desc = "()I";
                    after.add(new MethodInsnNode(Opcodes.INVOKESTATIC, BEAM_COLORS, "dyeOf", "(I)Lnet/minecraft/world/item/DyeColor;", false));
                } else if (call.name.equals("canPlaceLiquid") && call.desc.equals(OLD_LIQUID)) {
                    method.instructions.insertBefore(call, new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FLUID, "defaultFluidState",
                            "()L" + FLUID_STATE + ";", false));
                    call.desc = NEW_LIQUID;
                } else if (call.name.equals("spawnAfterBreak") && (call.desc.equals(OLD_BLOCK_DROPS) || call.desc.equals(OLD_STATE_DROPS))) {
                    method.instructions.insertBefore(call, new InsnNode(Opcodes.ACONST_NULL));
                    call.desc = call.desc.equals(OLD_BLOCK_DROPS) ? NEW_BLOCK_DROPS : NEW_STATE_DROPS;
                } else if (call.name.equals("getSoundType") && call.desc.equals(OLD_SOUND)) {
                    last = convertSoundCall(method, call);
                    after.add(new MethodInsnNode(Opcodes.INVOKESTATIC, SOUND_TYPES, "fromSounds", "(Ljava/util/Optional;)L" + LEGACY_SOUND + ";", false));
                } else if (call.name.equals("getSoundType") && call.desc.equals(OLD_SOUND_IN) && levelSounds == LevelSounds.NEOFORGE) {
                    // NeoForge's level-aware form: the block's 26.4 hook, which reaches an old override through its bridge.
                    call.name = "getSounds";
                    call.desc = NEW_SOUND_IN;
                    after.add(new MethodInsnNode(Opcodes.INVOKESTATIC, SOUND_TYPES, "fromSounds", "(Ljava/util/Optional;)L" + LEGACY_SOUND + ";", false));
                } else if (call.name.equals("getSoundType") && call.desc.equals(OLD_SOUND_IN) && levelSounds == LevelSounds.FORGE
                        && call.getOpcode() == Opcodes.INVOKESPECIAL) {
                    // A super call asks the superclass's Forge 26.4 hook itself; through the block it would reach this override again.
                    call.name = "getSoundsAsHolder";
                    call.desc = NEW_SOUND_IN;
                    after.add(new MethodInsnNode(Opcodes.INVOKESTATIC, FORGE_SOUND_HOOKS, "fromHolder", "(Ljava/util/Optional;)L" + LEGACY_SOUND + ";", false));
                } else if (call.name.equals("getSoundType") && call.desc.equals(OLD_SOUND_IN)) {
                    // Forge 26.4's block answers through its own hook; a host without one answers from the state and the level.
                    String helper = levelSounds == LevelSounds.FORGE ? FORGE_SOUND_HOOKS : SOUND_TYPES;
                    method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, helper, "ofIn",
                            "(Ljava/lang/Object;" + OLD_SOUND_IN.substring(1), false));
                    changes++;
                    continue;
                } else {
                    continue;
                }
                method.instructions.insert(last, after);
                changes++;
            }
        }
        return changes;
    }

    private static boolean isFallingRead(MethodInsnNode call) {
        return call.getOpcode() == Opcodes.INVOKESTATIC && call.owner.equals(FALLING) && call.name.equals("falling");
    }

    // A read of FALLING passed straight to getValue becomes one question to the state; other reads keep the stand-in.
    private static int convertFallingValue(MethodNode method, MethodInsnNode read) {
        AbstractInsnNode next = nextReal(read);
        if (!(next instanceof MethodInsnNode getValue) || getValue.getOpcode() == Opcodes.INVOKESTATIC
                || !getValue.name.equals("getValue") || !getValue.desc.equals(GET_VALUE)) {
            return convertFallingSet(method, next);
        }
        method.instructions.remove(read);
        method.instructions.set(getValue, new MethodInsnNode(Opcodes.INVOKESTATIC, FALLING, "fallingValue",
                "(Ljava/lang/Object;)Ljava/lang/Comparable;", false));
        return 1;
    }

    // A fluid state's setValue(FALLING, value) would throw, since no 26.4 state has the property; the helper makes the
    // change 26.4 can. Only a value pushed in one step, or a boxed constant or local, is followed to its call.
    private static int convertFallingSet(MethodNode method, AbstractInsnNode value) {
        if (value == null) return 0;
        AbstractInsnNode last = value;
        int opcode = value.getOpcode();
        if (opcode == Opcodes.ICONST_0 || opcode == Opcodes.ICONST_1 || opcode == Opcodes.ILOAD) {
            last = nextReal(value);
            if (!(last instanceof MethodInsnNode box) || !box.owner.equals("java/lang/Boolean") || !box.name.equals("valueOf")) return 0;
        } else if (opcode != Opcodes.ALOAD && !(value instanceof FieldInsnNode constant && constant.owner.equals("java/lang/Boolean"))) {
            return 0;
        }
        if (!(nextReal(last) instanceof MethodInsnNode setValue) || setValue.getOpcode() != Opcodes.INVOKEVIRTUAL
                || !setValue.owner.equals(FLUID_STATE) || !setValue.name.equals("setValue") || !setValue.desc.equals(SET_VALUE)) {
            return 0;
        }
        method.instructions.set(setValue, new MethodInsnNode(Opcodes.INVOKESTATIC, FALLING, "withFalling",
                "(Ljava/lang/Object;" + SET_VALUE.substring(1), false));
        return 1;
    }

    private static AbstractInsnNode nextReal(AbstractInsnNode insn) {
        AbstractInsnNode next = insn.getNext();
        while (next != null && next.getOpcode() < 0) next = next.getNext();
        return next;
    }

    // A super call reads the superclass's sound set itself; any other call asks the state, whose getSounds() is public.
    // Returns the instruction that now ends the call.
    private static AbstractInsnNode convertSoundCall(MethodNode method, MethodInsnNode call) {
        if (call.getOpcode() == Opcodes.INVOKESPECIAL) {
            call.name = "getSounds";
            call.desc = NEW_SOUND;
            return call;
        }
        method.instructions.insertBefore(call, new InsnNode(Opcodes.SWAP));
        method.instructions.insertBefore(call, new InsnNode(Opcodes.POP));
        MethodInsnNode stateCall = new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "net/minecraft/world/level/block/state/BlockState",
                "getSounds", "()Ljava/util/Optional;", false);
        method.instructions.set(call, stateCall);
        return stateCall;
    }

    // Each bridge calls the class's own old method non-virtually, so a subclass override that calls super cannot loop.
    // An interface gets a default for the methods an interface declares; Block's own methods always win over a default.
    private static int addBridges(ClassNode node, LevelSounds levelSounds, BiPredicate<String, String> inheritsFrom) {
        boolean itf = (node.access & Opcodes.ACC_INTERFACE) != 0;
        int added = 0;
        if (declaresConcrete(node, "getColor", OLD_COLOR) && !declares(node, "getColor", "()I") && isBeamBlock(node, inheritsFrom)) {
            MethodNode method = bridge("getColor", "()I");
            method.visitVarInsn(Opcodes.ALOAD, 0);
            method.visitMethodInsn(Opcodes.INVOKESPECIAL, node.name, "getColor", OLD_COLOR, itf);
            method.visitMethodInsn(Opcodes.INVOKESTATIC, BEAM_COLORS, "beamColor", "(Lnet/minecraft/world/item/DyeColor;)I", false);
            node.methods.add(finish(method, Opcodes.IRETURN));
            added++;
        }
        if (declaresConcrete(node, "canPlaceLiquid", OLD_LIQUID) && !declares(node, "canPlaceLiquid", NEW_LIQUID)) {
            // The old override asked about the state's fluid.
            MethodNode method = bridge("canPlaceLiquid", NEW_LIQUID);
            for (int slot = 0; slot <= 4; slot++) method.visitVarInsn(Opcodes.ALOAD, slot);
            method.visitVarInsn(Opcodes.ALOAD, 5);
            method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, FLUID_STATE, "getType", "()L" + FLUID + ";", false);
            method.visitMethodInsn(Opcodes.INVOKESPECIAL, node.name, "canPlaceLiquid", OLD_LIQUID, itf);
            node.methods.add(finish(method, Opcodes.IRETURN));
            added++;
        }
        if (declaresConcrete(node, OLD_UNCACHED, BIOME_AT) && !declares(node, NEW_UNCACHED, BIOME_AT) && !inheritsHostUncached(node, inheritsFrom)) {
            // 26.4 made this the abstract read, so a mod's own level would have none; the old one took quart coordinates.
            MethodNode method = bridge(NEW_UNCACHED, BIOME_AT);
            method.visitVarInsn(Opcodes.ALOAD, 0);
            for (int slot = 1; slot <= 3; slot++) {
                method.visitVarInsn(Opcodes.ILOAD, slot);
                method.visitMethodInsn(Opcodes.INVOKESTATIC, QUART_POS, "fromBlock", "(I)I", false);
            }
            method.visitMethodInsn(Opcodes.INVOKESPECIAL, node.name, OLD_UNCACHED, BIOME_AT, itf);
            node.methods.add(finish(method, Opcodes.ARETURN));
            added++;
        }
        if (itf || node.superName == null) return added;
        if (declaresConcrete(node, "spawnAfterBreak", OLD_BLOCK_DROPS) && !declares(node, "spawnAfterBreak", NEW_BLOCK_DROPS)) {
            // The old override never knew who broke the block.
            MethodNode method = bridge("spawnAfterBreak", NEW_BLOCK_DROPS);
            for (int slot = 0; slot <= 4; slot++) method.visitVarInsn(Opcodes.ALOAD, slot);
            method.visitVarInsn(Opcodes.ILOAD, 5);
            method.visitMethodInsn(Opcodes.INVOKESPECIAL, node.name, "spawnAfterBreak", OLD_BLOCK_DROPS, false);
            node.methods.add(finish(method, Opcodes.RETURN));
            added++;
        }
        if (declaresConcrete(node, "getSoundType", OLD_SOUND) && !declares(node, "getSounds", NEW_SOUND)) {
            node.methods.add(soundBridge(node, "getSoundType", OLD_SOUND, NEW_SOUND, 1));
            added++;
        }
        if (levelSounds == LevelSounds.NEOFORGE && declaresConcrete(node, "getSoundType", OLD_SOUND_IN)
                && !declares(node, "getSounds", NEW_SOUND_IN)) {
            // NeoForge's level-aware override, which its 26.4 block extension asks as getSounds(state, level, pos, entity).
            node.methods.add(soundBridge(node, "getSoundType", OLD_SOUND_IN, NEW_SOUND_IN, 4));
            added++;
        }
        if (levelSounds == LevelSounds.FORGE && declaresConcrete(node, "getSoundType", OLD_SOUND_IN)) {
            // Forge's level-aware override, which Forge 26.4 asks for as a sound set and as a holder.
            if (!declares(node, "getSounds", FORGE_SOUND_SET_IN)) {
                node.methods.add(forgeSoundBridge(node, "getSounds", FORGE_SOUND_SET_IN, "toSet", SOUND_SET));
                added++;
            }
            if (!declares(node, "getSoundsAsHolder", NEW_SOUND_IN)) {
                node.methods.add(forgeSoundBridge(node, "getSoundsAsHolder", NEW_SOUND_IN, "toHolder", "Ljava/util/Optional;"));
                added++;
            }
        }
        return added;
    }

    // The old override's answer looked up in the level, or what the superclass answers when it names no set there.
    private static MethodNode forgeSoundBridge(ClassNode node, String name, String newDesc, String helper, String answer) {
        MethodNode method = bridge(name, newDesc);
        for (int slot = 0; slot <= 4; slot++) method.visitVarInsn(Opcodes.ALOAD, slot);
        method.visitMethodInsn(Opcodes.INVOKESPECIAL, node.name, "getSoundType", OLD_SOUND_IN, false);
        for (int slot = 0; slot <= 4; slot++) method.visitVarInsn(Opcodes.ALOAD, slot);
        method.visitMethodInsn(Opcodes.INVOKESPECIAL, node.superName, name, newDesc, false);
        method.visitVarInsn(Opcodes.ALOAD, 2);
        method.visitMethodInsn(Opcodes.INVOKESTATIC, FORGE_SOUND_HOOKS, helper,
                "(L" + LEGACY_SOUND + ";" + answer + "Lnet/minecraft/world/level/LevelReader;)" + answer, false);
        return finish(method, Opcodes.ARETURN);
    }

    // The old override's set; silence is none, and a sound no set matches keeps what the superclass answers.
    private static MethodNode soundBridge(ClassNode node, String oldName, String oldDesc, String newDesc, int args) {
        MethodNode method = bridge("getSounds", newDesc);
        for (int slot = 0; slot <= args; slot++) method.visitVarInsn(Opcodes.ALOAD, slot);
        method.visitMethodInsn(Opcodes.INVOKESPECIAL, node.name, oldName, oldDesc, false);
        for (int slot = 0; slot <= args; slot++) method.visitVarInsn(Opcodes.ALOAD, slot);
        method.visitMethodInsn(Opcodes.INVOKESPECIAL, node.superName, "getSounds", newDesc, false);
        method.visitMethodInsn(Opcodes.INVOKESTATIC, SOUND_TYPES, "toSounds",
                "(L" + LEGACY_SOUND + ";Ljava/util/Optional;)Ljava/util/Optional;", false);
        return finish(method, Opcodes.ARETURN);
    }

    private static MethodNode bridge(String name, String desc) {
        // Public overrides the game's protected methods as well as its public ones.
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC, name, desc, null, null);
        method.visitCode();
        return method;
    }

    private static MethodNode finish(MethodNode method, int returnOpcode) {
        method.visitInsn(returnOpcode);
        method.visitMaxs(0, 0);
        method.visitEnd();
        return method;
    }

    // A beam block at any depth, so a subclass of a mod's beam block gets its own bridge.
    private static boolean isBeamBlock(ClassNode node, BiPredicate<String, String> inheritsFrom) {
        if (node.superName != null && isBeamType(node.superName, inheritsFrom)) return true;
        return node.interfaces.stream().anyMatch(type -> isBeamType(type, inheritsFrom));
    }

    // The game's beam blocks by name; a mod type only when its ancestry proves it, since getColor()DyeColor is common.
    private static boolean isBeamType(String type, BiPredicate<String, String> inheritsFrom) {
        if (BEAM_OWNERS.contains(type)) return true;
        return !type.startsWith("net/minecraft/") && !type.startsWith("java/") && inheritsFrom.test(type, BEAM_BLOCK);
    }

    // A level under ServerLevel, ClientLevel or WorldGenRegion keeps their read; a bridge there could loop through a super call.
    private static boolean inheritsHostUncached(ClassNode node, BiPredicate<String, String> inheritsFrom) {
        String parent = node.superName;
        if (parent == null || parent.equals("java/lang/Object")) return false;
        return HOST_UNCACHED_LEVELS.stream().anyMatch(level -> parent.equals(level) || inheritsFrom.test(parent, level));
    }

    // A quick text check, so most classes are never parsed.
    private static boolean namesAnOldForm(byte[] bytes) {
        String text = new String(bytes, StandardCharsets.ISO_8859_1);
        return text.contains(OLD_COLOR) || text.contains(OLD_LIQUID) || text.contains(OLD_BLOCK_DROPS) || text.contains(OLD_STATE_DROPS)
                || text.contains(OLD_SOUND) || text.contains(OLD_SOUND_IN) || text.contains(FALLING) || text.contains(OLD_UNCACHED);
    }

    private static boolean declaresConcrete(ClassNode node, String name, String desc) {
        return node.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(desc)
                && (m.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_STATIC)) == 0);
    }

    private static boolean declares(ClassNode node, String name, String desc) {
        return node.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(desc));
    }
}
