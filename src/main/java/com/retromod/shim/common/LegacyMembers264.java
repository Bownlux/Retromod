/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;

import static org.objectweb.asm.Opcodes.*;

/** The 26.4 member changes with a direct equivalent: renamed, retyped, moved, or given a default argument. */
public final class LegacyMembers264 {

    static final String HELPER = "com/retromod/generated/LegacyMembers264";
    static final String CONSTANT_FUNCTION = "com/retromod/generated/LegacyConstantFunction264";
    private static final String RENDER_SETUP = "net/minecraft/client/renderer/rendertype/RenderSetup";
    private static final String SETUP_BUILDER = RENDER_SETUP + "$RenderSetupBuilder";
    private static final String SOURCE_STACK = "net/minecraft/commands/CommandSourceStack";
    private static final String FRIENDLY_BUF = "net/minecraft/network/RegistryFriendlyByteBuf";
    static final String MOUSE = RebuiltApiClasses.ROOT + "minecraft/client/LegacyMouse";
    private static final String COMMANDS = "net/minecraft/commands/Commands";
    private static final String FORMATTED_TEXT = "net/minecraft/network/chat/FormattedText";
    private static final String CYCLE_BUILDER = "net/minecraft/client/gui/components/CycleButton$Builder";
    private static final String ABSTRACT_CYCLE = "net/minecraft/client/gui/components/AbstractCycleButton";
    private static final String ARGUMENT_TYPE = "Lcom/mojang/brigadier/arguments/ArgumentType;";
    private static final String SOUND_INSTANCE = "net/minecraft/client/resources/sounds/SimpleSoundInstance";
    private static final String SOUND_EVENT = "net/minecraft/sounds/SoundEvent";
    private static final String HOLDER = "net/minecraft/core/Holder";

    // The argument factories 26.4 retyped to return the brigadier ArgumentType, read from the 26.3 and 26.4 jars.
    // They now return a wrapper, not their own class, so a call site keeps the ArgumentType uncast.
    static final String[][] ARGUMENT_FACTORIES = {
        {"AngleArgument", "angle", "()Lnet/minecraft/commands/arguments/AngleArgument;"},
        {"CompoundTagArgument", "compoundTag", "()Lnet/minecraft/commands/arguments/CompoundTagArgument;"},
        {"DimensionArgument", "dimension", "()Lnet/minecraft/commands/arguments/DimensionArgument;"},
        {"EntityAnchorArgument", "anchor", "()Lnet/minecraft/commands/arguments/EntityAnchorArgument;"},
        {"EntityArgument", "entities", "()Lnet/minecraft/commands/arguments/EntityArgument;"},
        {"EntityArgument", "entity", "()Lnet/minecraft/commands/arguments/EntityArgument;"},
        {"EntityArgument", "player", "()Lnet/minecraft/commands/arguments/EntityArgument;"},
        {"EntityArgument", "players", "()Lnet/minecraft/commands/arguments/EntityArgument;"},
        {"GameModeArgument", "gameMode", "()Lnet/minecraft/commands/arguments/GameModeArgument;"},
        {"GameProfileArgument", "gameProfile", "()Lnet/minecraft/commands/arguments/GameProfileArgument;"},
        {"HeightmapTypeArgument", "heightmap", "()Lnet/minecraft/commands/arguments/HeightmapTypeArgument;"},
        {"HexColorArgument", "hexColor", "()Lnet/minecraft/commands/arguments/HexColorArgument;"},
        {"IdentifierArgument", "id", "()Lnet/minecraft/commands/arguments/IdentifierArgument;"},
        {"MessageArgument", "message", "()Lnet/minecraft/commands/arguments/MessageArgument;"},
        {"NbtPathArgument", "nbtPath", "()Lnet/minecraft/commands/arguments/NbtPathArgument;"},
        {"NbtTagArgument", "nbtTag", "()Lnet/minecraft/commands/arguments/NbtTagArgument;"},
        {"ObjectiveArgument", "objective", "()Lnet/minecraft/commands/arguments/ObjectiveArgument;"},
        {"ObjectiveCriteriaArgument", "criteria", "()Lnet/minecraft/commands/arguments/ObjectiveCriteriaArgument;"},
        {"OperationArgument", "operation", "()Lnet/minecraft/commands/arguments/OperationArgument;"},
        {"RangeArgument", "floatRange", "()Lnet/minecraft/commands/arguments/RangeArgument$Floats;"},
        {"RangeArgument", "intRange", "()Lnet/minecraft/commands/arguments/RangeArgument$Ints;"},
        {"ScoreHolderArgument", "scoreHolder", "()Lnet/minecraft/commands/arguments/ScoreHolderArgument;"},
        {"ScoreHolderArgument", "scoreHolders", "()Lnet/minecraft/commands/arguments/ScoreHolderArgument;"},
        {"ScoreboardSlotArgument", "displaySlot", "()Lnet/minecraft/commands/arguments/ScoreboardSlotArgument;"},
        {"SlotArgument", "slot", "()Lnet/minecraft/commands/arguments/SlotArgument;"},
        {"SlotsArgument", "slots", "()Lnet/minecraft/commands/arguments/SlotsArgument;"},
        {"SwingAnimationArgument", "swingAnimationType", "()Lnet/minecraft/commands/arguments/SwingAnimationArgument;"},
        {"TeamArgument", "team", "()Lnet/minecraft/commands/arguments/TeamArgument;"},
        {"TeamColorArgument", "teamColor", "()Lnet/minecraft/commands/arguments/TeamColorArgument;"},
        {"TemplateMirrorArgument", "templateMirror", "()Lnet/minecraft/commands/arguments/StringRepresentableArgument;"},
        {"TemplateRotationArgument", "templateRotation", "()Lnet/minecraft/commands/arguments/TemplateRotationArgument;"},
        {"TimeArgument", "time", "(I)Lnet/minecraft/commands/arguments/TimeArgument;"},
        {"UuidArgument", "uuid", "()Lnet/minecraft/commands/arguments/UuidArgument;"},
        {"coordinates/BlockPosArgument", "blockPos", "()Lnet/minecraft/commands/arguments/coordinates/BlockPosArgument;"},
        {"coordinates/ColumnPosArgument", "columnPos", "()Lnet/minecraft/commands/arguments/coordinates/ColumnPosArgument;"},
        {"coordinates/RotationArgument", "rotation", "()Lnet/minecraft/commands/arguments/coordinates/RotationArgument;"},
        {"coordinates/SwizzleArgument", "swizzle", "()Lnet/minecraft/commands/arguments/coordinates/SwizzleArgument;"},
        {"coordinates/Vec2Argument", "vec2", "()Lnet/minecraft/commands/arguments/coordinates/Vec2Argument;"},
        {"coordinates/Vec2Argument", "vec2", "(Z)Lnet/minecraft/commands/arguments/coordinates/Vec2Argument;"},
        {"coordinates/Vec3Argument", "vec3", "()Lnet/minecraft/commands/arguments/coordinates/Vec3Argument;"},
        {"coordinates/Vec3Argument", "vec3", "(Z)Lnet/minecraft/commands/arguments/coordinates/Vec3Argument;"},
        {"item/FunctionArgument", "functions", "()Lnet/minecraft/commands/arguments/item/FunctionArgument;"},
    };

    // CycleButton.Builder inherits these from AbstractCycleButton.Builder, which returns its own type.
    private static final String[][] CYCLE_METHODS = {
        {"withValues", "Ljava/util/Collection;"},
        {"withValues", "[Ljava/lang/Object;"},
        {"withValues", "Ljava/util/List;Ljava/util/List;"},
        {"withValues", "Ljava/util/function/BooleanSupplier;Ljava/util/List;Ljava/util/List;"},
        {"withValues", "L" + ABSTRACT_CYCLE + "$ValueListSupplier;"},
        {"withTooltip", "Lnet/minecraft/client/OptionInstance$TooltipSupplier;"},
    };

    private LegacyMembers264() {}

    public static void register(RetromodTransformer t) {
        t.registerSyntheticClass(HELPER, generateHelper());
        t.registerSyntheticClass(CONSTANT_FUNCTION, generateConstantFunction());
        // A render setup takes a pipeline per transparency stage; an old setup uses its one pipeline for every stage.
        for (String pipeline : new String[] {"Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;",
                "Lcom/mojang/blaze3d/pipeline/RenderPipeline;"}) {
            t.registerMethodRedirect(RENDER_SETUP, "builder", "(" + pipeline + ")L" + SETUP_BUILDER + ";", HELPER, "renderSetup",
                    "(Lcom/mojang/blaze3d/pipeline/RenderPipeline;)L" + SETUP_BUILDER + ";");
        }
        // The permission levels moved to their own class with the same names.
        for (String level : new String[] {"LEVEL_ALL", "LEVEL_MODERATORS", "LEVEL_GAMEMASTERS", "LEVEL_ADMINS", "LEVEL_OWNERS"}) {
            t.registerFieldRedirect(COMMANDS, level, "net/minecraft/commands/CommandPermissionLevels", level);
        }
        registerText(t);
        // MouseHandler kept its position fields and dropped their getters.
        RebuiltApiClasses.registerTree(t, MOUSE);
        for (String axis : new String[] {"xpos", "ypos"}) {
            t.registerMethodRedirect("net/minecraft/client/MouseHandler", axis, "()D", MOUSE, axis, "(Ljava/lang/Object;)D", true);
        }
        // KeyEvent records whether the press repeats; an old event is a first press.
        t.registerSuperConstructorRedirect("net/minecraft/client/input/KeyEvent", "(III)V", "(IIIZ)V");
        // A slot names the screen section it belongs to; an old slot is a container slot.
        String slotSection = "net/minecraft/world/inventory/Slot$Section";
        t.registerSuperConstructorRedirect("net/minecraft/world/inventory/Slot", "(Lnet/minecraft/world/Container;III)V",
                "(Lnet/minecraft/world/Container;IIIL" + slotSection + ";)V", slotSection, "CONTAINER", "L" + slotSection + ";");
        registerCycleButtons(t);
        registerUiSounds(t);
        // Command sources and network buffers lost registryAccess(); the server and the buffer still hold one.
        String registryAccess = "Lnet/minecraft/core/RegistryAccess;";
        t.registerMethodRedirect(SOURCE_STACK, "registryAccess", "()" + registryAccess, HELPER, "registryAccess",
                "(L" + SOURCE_STACK + ";)" + registryAccess, true);
        t.registerMethodRedirect(FRIENDLY_BUF, "registryAccess", "()" + registryAccess, HELPER, "registryAccess",
                "(L" + FRIENDLY_BUF + ";)" + registryAccess, true);
        // A tooltip's title flag became a count of title lines; a JVM boolean is already the int 0 or 1.
        String gui = "net/minecraft/client/gui/GuiGraphicsExtractor";
        String tooltipArgs = "Lnet/minecraft/client/gui/Font;Ljava/util/List;II"
                + "Lnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipPositioner;Lnet/minecraft/resources/Identifier;";
        t.registerMethodRedirect(gui, "tooltip", "(" + tooltipArgs + "Z)V", gui, "tooltip", "(" + tooltipArgs + "I)V");
        // The suggestion helpers moved with their interface; the command source no longer implements it.
        String suggestions = "net/minecraft/commands/suggestions/SuggestionContext";
        t.registerClassRedirect("net/minecraft/commands/SharedSuggestionProvider", suggestions);
        t.registerClassRedirect("net/minecraft/commands/SharedSuggestionProvider$ElementSuggestionType",
                suggestions + "$ElementSuggestionType");
        t.registerClassRedirect("net/minecraft/commands/SharedSuggestionProvider$TextCoordinates", suggestions + "$TextCoordinates");
        t.registerClassRedirect("net/minecraft/client/multiplayer/ClientSuggestionProvider",
                "net/minecraft/client/multiplayer/ClientSuggestionContext");
        // A fluid's source and flowing forms are one fluid now, so two fluids are the same only when they are one.
        String fluid = "net/minecraft/world/level/material/Fluid";
        t.registerMethodRedirect(fluid, "isSame", "(L" + fluid + ";)Z", HELPER, "isSame",
                "(L" + fluid + ";L" + fluid + ";)Z", true);
        // A mod fluid's own isSame, such as one that pairs its source and flowing forms, still answers.
        t.routeOwnOverrides(HELPER, "isSame", "(L" + fluid + ";L" + fluid + ";)Z");
        for (String[] factory : ARGUMENT_FACTORIES) {
            String owner = "net/minecraft/commands/arguments/" + factory[0];
            String newDesc = factory[2].substring(0, factory[2].indexOf(')') + 1) + ARGUMENT_TYPE;
            t.registerUncastReturnRedirect(owner, factory[1], factory[2], newDesc);
        }
        // Where a mod uses a factory's result as the argument class itself, it gets that class back.
        LegacyRetypedValues264.register(t);
    }

    // FormattedText's unbounded getString and visit methods took a limit or a new name.
    private static void registerText(RetromodTransformer t) {
        t.registerMethodRedirect(FORMATTED_TEXT, "getString", "()Ljava/lang/String;", HELPER, "getString",
                "(L" + FORMATTED_TEXT + ";)Ljava/lang/String;", true);
        String content = "(L" + FORMATTED_TEXT + "$ContentConsumer;)Ljava/util/Optional;";
        String styled = "(L" + FORMATTED_TEXT + "$StyledContentConsumer;Lnet/minecraft/network/chat/Style;)Ljava/util/Optional;";
        for (String owner : new String[] {FORMATTED_TEXT, "net/minecraft/network/chat/Component",
                "net/minecraft/network/chat/MutableComponent"}) {
            t.registerMethodRedirect(owner, "visit", content, owner, "visitUnbounded", content);
            t.registerMethodRedirect(owner, "visit", styled, owner, "visitUnbounded", styled);
        }
    }

    // forUI keeps only the holder forms: the pitch-only ones default the volume to 0.25, as 26.3 did.
    private static void registerUiSounds(RetromodTransformer t) {
        String instance = "L" + SOUND_INSTANCE + ";";
        t.registerMethodRedirect(SOUND_INSTANCE, "forUI", "(L" + HOLDER + ";F)" + instance, HELPER, "forUI",
                "(L" + HOLDER + ";F)" + instance);
        t.registerMethodRedirect(SOUND_INSTANCE, "forUI", "(L" + SOUND_EVENT + ";F)" + instance, HELPER, "forUI",
                "(L" + SOUND_EVENT + ";F)" + instance);
        t.registerMethodRedirect(SOUND_INSTANCE, "forUI", "(L" + SOUND_EVENT + ";FF)" + instance, HELPER, "forUI",
                "(L" + SOUND_EVENT + ";FF)" + instance);
    }

    private static void registerCycleButtons(RetromodTransformer t) {
        String cycle = "net/minecraft/client/gui/components/CycleButton";
        t.registerClassRedirect(cycle + "$OnValueChange", ABSTRACT_CYCLE + "$OnValueChange");
        t.registerClassRedirect(cycle + "$ValueListSupplier", ABSTRACT_CYCLE + "$ValueListSupplier");
        // The callback takes the abstract button; an old lambda keeps its CycleButton parameter, which the metafactory casts.
        String oldSam = "(L" + cycle + ";Ljava/lang/Object;)V";
        String newSam = "(L" + ABSTRACT_CYCLE + ";Ljava/lang/Object;)V";
        for (String callback : new String[] {cycle + "$OnValueChange", ABSTRACT_CYCLE + "$OnValueChange"}) {
            t.registerLambdaSamRetype(callback, "onValueChange", oldSam, newSam);
        }
        for (String[] method : CYCLE_METHODS) {
            String helperDesc = "(L" + CYCLE_BUILDER + ";" + method[1] + ")L" + CYCLE_BUILDER + ";";
            String oldDesc = "(" + method[1] + ")L" + CYCLE_BUILDER + ";";
            t.registerMethodRedirect(CYCLE_BUILDER, method[0], oldDesc, HELPER, method[0], helperDesc, true);
            // A call compiled against 26.3 names the old supplier type until the class move rewrites it.
            String oldSupplier = oldDesc.replace(ABSTRACT_CYCLE + "$ValueListSupplier", cycle + "$ValueListSupplier");
            if (!oldSupplier.equals(oldDesc)) {
                t.registerMethodRedirect(CYCLE_BUILDER, method[0], oldSupplier, HELPER, method[0], helperDesc, true);
            }
        }
    }

    // forUI(holder, pitch), forUI(sound, pitch) and forUI(sound, pitch, volume), on 26.4's forUI(holder, pitch, volume).
    private static void generateUiSounds(ClassWriter cw) {
        String instance = "L" + SOUND_INSTANCE + ";";
        String target = "(L" + HOLDER + ";FF)" + instance;
        String[] olds = {"(L" + HOLDER + ";F)", "(L" + SOUND_EVENT + ";F)", "(L" + SOUND_EVENT + ";FF)"};
        for (String old : olds) {
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "forUI", old + instance, null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            if (old.contains(SOUND_EVENT)) {
                mv.visitMethodInsn(INVOKESTATIC, HOLDER, "direct", "(Ljava/lang/Object;)L" + HOLDER + ";", true);
            }
            mv.visitVarInsn(FLOAD, 1);
            if (old.endsWith("FF)")) {
                mv.visitVarInsn(FLOAD, 2);
            } else {
                mv.visitLdcInsn(0.25f);
            }
            mv.visitMethodInsn(INVOKESTATIC, SOUND_INSTANCE, "forUI", target, false);
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
    }

    /** A Function that returns the value it was made with, whatever it is given. */
    public static byte[] generateConstantFunction() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, CONSTANT_FUNCTION, null, "java/lang/Object",
                new String[] {"java/util/function/Function"});
        cw.visitField(ACC_PRIVATE | ACC_FINAL, "value", "Ljava/lang/Object;", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "(Ljava/lang/Object;)V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(ALOAD, 0);
        init.visitVarInsn(ALOAD, 1);
        init.visitFieldInsn(PUTFIELD, CONSTANT_FUNCTION, "value", "Ljava/lang/Object;");
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor apply = cw.visitMethod(ACC_PUBLIC, "apply", "(Ljava/lang/Object;)Ljava/lang/Object;", null, null);
        apply.visitCode();
        apply.visitVarInsn(ALOAD, 0);
        apply.visitFieldInsn(GETFIELD, CONSTANT_FUNCTION, "value", "Ljava/lang/Object;");
        apply.visitInsn(ARETURN);
        apply.visitMaxs(0, 0);
        apply.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** The bodies behind the redirects above that need more than a new owner or descriptor. */
    public static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, HELPER, null, "java/lang/Object", null);
        MethodVisitor text = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "getString", "(L" + FORMATTED_TEXT + ";)Ljava/lang/String;",
                null, null);
        text.visitCode();
        text.visitVarInsn(ALOAD, 0);
        text.visitFieldInsn(GETSTATIC, FORMATTED_TEXT, "DEFAULT_MAX_ITERATION", "I");
        text.visitMethodInsn(INVOKEINTERFACE, FORMATTED_TEXT, "getString", "(I)Ljava/lang/String;", true);
        text.visitInsn(ARETURN);
        text.visitMaxs(0, 0);
        text.visitEnd();
        generateUiSounds(cw);
        // 26.3 answered with the server's registries, which the source still reaches.
        MethodVisitor source = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "registryAccess",
                "(L" + SOURCE_STACK + ";)Lnet/minecraft/core/RegistryAccess;", null, null);
        source.visitCode();
        source.visitVarInsn(ALOAD, 0);
        source.visitMethodInsn(INVOKEVIRTUAL, SOURCE_STACK, "getServer", "()Lnet/minecraft/server/MinecraftServer;", false);
        source.visitMethodInsn(INVOKEVIRTUAL, "net/minecraft/server/MinecraftServer", "registryAccess",
                "()Lnet/minecraft/core/RegistryAccess$Frozen;", false);
        source.visitInsn(ARETURN);
        source.visitMaxs(0, 0);
        source.visitEnd();
        // The game builds its buffers from a RegistryAccess, which 26.4 hands back as the wider provider type.
        MethodVisitor buffer = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "registryAccess",
                "(L" + FRIENDLY_BUF + ";)Lnet/minecraft/core/RegistryAccess;", null, null);
        buffer.visitCode();
        buffer.visitVarInsn(ALOAD, 0);
        buffer.visitMethodInsn(INVOKEVIRTUAL, FRIENDLY_BUF, "registries", "()Lnet/minecraft/core/HolderGetter$Provider;", false);
        buffer.visitTypeInsn(CHECKCAST, "net/minecraft/core/RegistryAccess");
        buffer.visitInsn(ARETURN);
        buffer.visitMaxs(0, 0);
        buffer.visitEnd();
        MethodVisitor setup = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "renderSetup",
                "(Lcom/mojang/blaze3d/pipeline/RenderPipeline;)L" + SETUP_BUILDER + ";", null, null);
        setup.visitCode();
        setup.visitTypeInsn(NEW, CONSTANT_FUNCTION);
        setup.visitInsn(DUP);
        setup.visitVarInsn(ALOAD, 0);
        setup.visitMethodInsn(INVOKESPECIAL, CONSTANT_FUNCTION, "<init>", "(Ljava/lang/Object;)V", false);
        setup.visitMethodInsn(INVOKESTATIC, RENDER_SETUP, "builder", "(Ljava/util/function/Function;)L" + SETUP_BUILDER + ";", false);
        setup.visitInsn(ARETURN);
        setup.visitMaxs(0, 0);
        setup.visitEnd();
        String fluid = "net/minecraft/world/level/material/Fluid";
        MethodVisitor same = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "isSame", "(L" + fluid + ";L" + fluid + ";)Z", null, null);
        same.visitCode();
        Label different = new Label();
        same.visitVarInsn(ALOAD, 0);
        same.visitVarInsn(ALOAD, 1);
        same.visitJumpInsn(IF_ACMPNE, different);
        same.visitInsn(ICONST_1);
        same.visitInsn(IRETURN);
        same.visitLabel(different);
        same.visitFrame(F_SAME, 0, null, 0, null);
        same.visitInsn(ICONST_0);
        same.visitInsn(IRETURN);
        same.visitMaxs(0, 0);
        same.visitEnd();
        for (String[] method : CYCLE_METHODS) {
            String helperDesc = "(L" + CYCLE_BUILDER + ";" + method[1] + ")L" + CYCLE_BUILDER + ";";
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, method[0], helperDesc, null, null);
            mv.visitCode();
            int slot = 0;
            for (Type arg : Type.getArgumentTypes(helperDesc)) {
                mv.visitVarInsn(arg.getOpcode(ILOAD), slot);
                slot += arg.getSize();
            }
            mv.visitMethodInsn(INVOKEVIRTUAL, CYCLE_BUILDER, method[0],
                    "(" + method[1] + ")L" + ABSTRACT_CYCLE + "$Builder;", false);
            mv.visitTypeInsn(CHECKCAST, CYCLE_BUILDER);
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }
}
