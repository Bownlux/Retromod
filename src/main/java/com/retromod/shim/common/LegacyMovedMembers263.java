/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

/** Bridges the chat listener getter, tooltip call, tag slot display accessor, recipe map factory and JSON folder reader that 26.3 moved or reshaped. */
public final class LegacyMovedMembers263 {

    static final String HELPER = "com/retromod/generated/LegacyMovedMembers263";

    static final String MINECRAFT = "net/minecraft/client/Minecraft";
    static final String GUI = "net/minecraft/client/gui/Gui";
    static final String CHAT_LISTENER = "Lnet/minecraft/client/multiplayer/chat/ChatListener;";
    static final String EXTRACTOR = "net/minecraft/client/gui/GuiGraphicsExtractor";
    static final String TOOLTIP_ARGS = "Lnet/minecraft/client/gui/Font;Ljava/util/List;II"
            + "Lnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipPositioner;Lnet/minecraft/resources/Identifier;";
    static final String STACK = "Lnet/minecraft/world/item/ItemStack;";
    static final String OLD_TOOLTIP = "(" + TOOLTIP_ARGS + ")V";
    static final String OLD_STACK_TOOLTIP = "(" + TOOLTIP_ARGS + STACK + ")V";
    static final String TAG_DISPLAY = "net/minecraft/world/item/crafting/display/SlotDisplay$TagSlotDisplay";
    static final String HOLDER_SET = "net/minecraft/core/HolderSet";
    static final String TAG_KEY = "Lnet/minecraft/tags/TagKey;";
    static final String RECIPE_MAP = "net/minecraft/world/item/crafting/RecipeMap";
    static final String OLD_CREATE = "(Ljava/lang/Iterable;)L" + RECIPE_MAP + ";";
    static final String NEW_CREATE = "(Lnet/minecraft/core/HolderLookup;)L" + RECIPE_MAP + ";";
    static final String REFERENCE = "net/minecraft/core/Holder$Reference";
    static final String REFERENCE_CTOR = "(Lnet/minecraft/core/Holder$Reference$Type;Lnet/minecraft/core/HolderOwner;"
            + "Lnet/minecraft/resources/ResourceKey;Ljava/lang/Object;)V";
    static final String RECIPE_MAPS = RebuiltApiClasses.ROOT + "minecraft/world/item/crafting/LegacyRecipeMaps";
    static final String JSON_LISTENER = "net/minecraft/server/packs/resources/SimpleJsonResourceReloadListener";
    static final String JSON_DIRECTORIES = RebuiltApiClasses.ROOT + "minecraft/server/packs/resources/LegacyJsonDirectories";
    static final String SCAN_TAIL = "Lcom/mojang/serialization/DynamicOps;Lcom/mojang/serialization/Codec;Ljava/util/Map;)V";
    static final String SCAN_WITH_LISTER = "(Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/resources/FileToIdConverter;"
            + SCAN_TAIL;
    static final String SCAN_WITH_KEY = "(Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/resources/ResourceKey;"
            + SCAN_TAIL;

    /** Which members the host changed, and the type of the tooltip's new title argument: Z on 26.3, I from 26.4. */
    record Members(boolean chatListener, String titleType, boolean stackTooltip, boolean tagDisplay, boolean recipeMap,
            boolean scanDirectory) {
        /** Whether a generated helper method bridges any of them; the recipe map has a rebuilt class instead. */
        boolean needsHelper() {
            return chatListener || titleType != null || tagDisplay;
        }
    }

    private LegacyMovedMembers263() {}

    /** Registers a bridge for each member this host changed. */
    public static void register(RetromodTransformer t) {
        ClassNode minecraft = ClassResourceInspector.read(MINECRAFT);
        ClassNode gui = ClassResourceInspector.read(GUI);
        ClassNode extractor = ClassResourceInspector.read(EXTRACTOR);
        ClassNode display = ClassResourceInspector.read(TAG_DISPLAY);
        ClassNode recipeMap = ClassResourceInspector.read(RECIPE_MAP);
        ClassNode reference = ClassResourceInspector.read(REFERENCE);
        ClassNode jsonListener = ClassResourceInspector.read(JSON_LISTENER);
        register(t, new Members(chatListenerMoved(minecraft, gui), titleType(extractor), stackTooltip(extractor),
                tagDisplayHoldsSet(display), recipeMapTakesLookup(recipeMap, reference), lostScanDirectory(jsonListener)));
    }

    /** Unconditional registration for transform-shape tests. */
    static void register(RetromodTransformer t, Members members) {
        // RecipeMap.create(recipes) became create(lookup); the rebuilt factory lists the recipes as a lookup.
        if (members.recipeMap()) {
            RebuiltApiClasses.registerTree(t, RECIPE_MAPS);
            t.registerMethodRedirect(RECIPE_MAP, "create", OLD_CREATE, RECIPE_MAPS, "create", OLD_CREATE);
        }
        // SimpleJsonResourceReloadListener.scanDirectory folded into the listener's own preparation; the rebuilt one reads a folder.
        if (members.scanDirectory()) {
            RebuiltApiClasses.registerTree(t, JSON_DIRECTORIES);
            for (String desc : new String[] {SCAN_WITH_LISTER, SCAN_WITH_KEY}) {
                t.registerMethodRedirect(JSON_LISTENER, "scanDirectory", desc, JSON_DIRECTORIES, "scanDirectory", desc);
            }
        }
        if (!members.needsHelper()) return;
        t.registerSyntheticClass(HELPER, generateHelper(members));
        // Minecraft.getChatListener() became Gui.chatListener(), reached through the public gui field.
        if (members.chatListener()) {
            t.registerMethodRedirect(MINECRAFT, "getChatListener", "()" + CHAT_LISTENER, HELPER, "chatListener",
                    "(L" + MINECRAFT + ";)" + CHAT_LISTENER, true);
        }
        // The tooltip took a title argument. The old call put a gap after the first line, which the new one draws for 1.
        if (members.titleType() != null) {
            t.registerMethodRedirect(EXTRACTOR, "tooltip", OLD_TOOLTIP, HELPER, "tooltip", receiverFirst(OLD_TOOLTIP), true);
            // NeoForge's overload with the stack took the same argument before the stack.
            if (members.stackTooltip()) {
                t.registerMethodRedirect(EXTRACTOR, "tooltip", OLD_STACK_TOOLTIP, HELPER, "tooltip",
                        receiverFirst(OLD_STACK_TOOLTIP), true);
            }
        }
        // A tag slot display holds a holder set now; the tag it was built from is that set's key.
        if (members.tagDisplay()) {
            t.registerMethodRedirect(TAG_DISPLAY, "tag", "()" + TAG_KEY, HELPER, "tag", "(L" + TAG_DISPLAY + ";)" + TAG_KEY, true);
        }
    }

    /** Whether the host moved the chat listener getter to Gui; offline, a host from 26.3. */
    static boolean chatListenerMoved(ClassNode minecraft, ClassNode gui) {
        if (minecraft == null || gui == null) return !hostBefore("26.3");
        return !hasMethod(minecraft, "getChatListener", "()" + CHAT_LISTENER)
                && hasField(minecraft, "gui", "L" + GUI + ";") && hasMethod(gui, "chatListener", "()" + CHAT_LISTENER);
    }

    /** The type of the host tooltip's title argument, or null when the host still has the old tooltip. */
    static String titleType(ClassNode extractor) {
        if (extractor == null) return hostBefore("26.3") ? null : hostBefore("26.4") ? "Z" : "I";
        if (hasMethod(extractor, "tooltip", OLD_TOOLTIP)) return null;
        for (String type : new String[] {"Z", "I"}) {
            if (hasMethod(extractor, "tooltip", "(" + TOOLTIP_ARGS + type + ")V")) return type;
        }
        return null;
    }

    /** Whether the host has NeoForge's tooltip with the stack in its new form and not the old one; offline, never. */
    static boolean stackTooltip(ClassNode extractor) {
        String title = extractor == null ? null : titleType(extractor);
        return title != null && !hasMethod(extractor, "tooltip", OLD_STACK_TOOLTIP)
                && hasMethod(extractor, "tooltip", "(" + TOOLTIP_ARGS + title + STACK + ")V");
    }

    /** Whether the host's tag slot display returns a holder set; offline, a host from 26.3. */
    static boolean tagDisplayHoldsSet(ClassNode display) {
        if (display == null) return !hostBefore("26.3");
        return hasMethod(display, "tag", "()L" + HOLDER_SET + ";");
    }

    /** Whether the host builds a recipe map only from a lookup and lets a subclass bind a holder's value; offline, a host from 26.3. */
    static boolean recipeMapTakesLookup(ClassNode recipeMap, ClassNode reference) {
        if (recipeMap == null || reference == null) return !hostBefore("26.3");
        return !hasMethod(recipeMap, "create", OLD_CREATE) && hasMethod(recipeMap, "create", NEW_CREATE)
                && hasMethod(reference, "<init>", REFERENCE_CTOR);
    }

    /** Whether the host's JSON reload listener has neither static scanDirectory; offline, a host from 26.3. */
    static boolean lostScanDirectory(ClassNode jsonListener) {
        if (jsonListener == null) return !hostBefore("26.3");
        return !hasMethod(jsonListener, "scanDirectory", SCAN_WITH_LISTER) && !hasMethod(jsonListener, "scanDirectory", SCAN_WITH_KEY);
    }

    /** Writes the helper with a static method for each bridged member. */
    static byte[] generateHelper(Members members) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, HELPER, null, "java/lang/Object", null);
        if (members.chatListener()) emitChatListener(cw);
        if (members.titleType() != null) {
            emitTooltip(cw, OLD_TOOLTIP, members.titleType());
            if (members.stackTooltip()) emitTooltip(cw, OLD_STACK_TOOLTIP, members.titleType());
        }
        if (members.tagDisplay()) emitTag(cw);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code chatListener(minecraft)}: {@code minecraft.gui.chatListener()}. */
    private static void emitChatListener(ClassWriter cw) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "chatListener",
                "(L" + MINECRAFT + ";)" + CHAT_LISTENER, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, MINECRAFT, "gui", "L" + GUI + ";");
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GUI, "chatListener", "()" + CHAT_LISTENER, false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** {@code tooltip(graphics, args...)}: the host tooltip with a title of 1 (true on 26.3) before any stack. */
    private static void emitTooltip(ClassWriter cw, String oldDesc, String titleType) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "tooltip", receiverFirst(oldDesc), null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        Type[] args = Type.getArgumentTypes(oldDesc);
        int slot = 1;
        // The title comes after the six shared arguments and before NeoForge's stack.
        for (int i = 0; i < 6; i++) {
            mv.visitVarInsn(args[i].getOpcode(Opcodes.ILOAD), slot);
            slot += args[i].getSize();
        }
        mv.visitInsn(Opcodes.ICONST_1);
        String rest = "";
        if (args.length > 6) {
            mv.visitVarInsn(Opcodes.ALOAD, slot);
            rest = STACK;
        }
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, EXTRACTOR, "tooltip", "(" + TOOLTIP_ARGS + titleType + rest + ")V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** {@code tag(display)}: {@code display.tag().unwrapKey().orElse(null)}. */
    private static void emitTag(ClassWriter cw) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "tag", "(L" + TAG_DISPLAY + ";)" + TAG_KEY,
                null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, TAG_DISPLAY, "tag", "()L" + HOLDER_SET + ";", false);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, HOLDER_SET, "unwrapKey", "()Ljava/util/Optional;", true);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/util/Optional", "orElse", "(Ljava/lang/Object;)Ljava/lang/Object;", false);
        mv.visitTypeInsn(Opcodes.CHECKCAST, TAG_KEY.substring(1, TAG_KEY.length() - 1));
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static boolean hostBefore(String version) {
        return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, version) < 0;
    }

    private static String receiverFirst(String desc) {
        return "(L" + EXTRACTOR + ";" + desc.substring(1);
    }

    private static boolean hasMethod(ClassNode owner, String name, String desc) {
        for (MethodNode method : owner.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return true;
        }
        return false;
    }

    private static boolean hasField(ClassNode owner, String name, String desc) {
        for (FieldNode field : owner.fields) {
            if (field.name.equals(name) && field.desc.equals(desc)) return true;
        }
        return false;
    }
}
