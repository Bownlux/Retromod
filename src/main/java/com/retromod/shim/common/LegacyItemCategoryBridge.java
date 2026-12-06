/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.SyntheticEmbedder;
import com.retromod.shim.forge.embedded.LegacyCreativeTabContents;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.objectweb.asm.Opcodes.*;

/** Keeps the pre-1.19.3 vanilla creative tab constants and the item category calls working on 1.19.3 and newer hosts. */
public final class LegacyItemCategoryBridge {

    public static final String CALLS = "com/retromod/generated/LegacyCreativeTabCalls";
    // The tab contents helper Forge's tab bridge embeds too, so both bridges share one record per mod.
    private static final String CONTENTS = "com/retromod/shim/forge/embedded/LegacyCreativeTabContents";
    private static final String TAB = "net/minecraft/world/item/CreativeModeTab";
    private static final String L_TAB = "L" + TAB + ";";
    private static final String ITEM = "net/minecraft/world/item/Item";
    private static final String PROPERTIES = "net/minecraft/world/item/Item$Properties";
    private static final String L_PROPERTIES = "L" + PROPERTIES + ";";
    private static final String STACK = "net/minecraft/world/item/ItemStack";
    private static final String ITEM_LIKE = "net/minecraft/world/level/ItemLike";
    private static final String LIST = "net/minecraft/core/NonNullList";
    private static final String REGISTRY = "net/minecraft/core/Registry";
    private static final String BUILT_IN = "net/minecraft/core/registries/BuiltInRegistries";
    private static final String OBJ = "Ljava/lang/Object;";
    static final String FILL_DESC = "(" + L_TAB + "L" + LIST + ";)V";
    private static final String FILL_HELPER_DESC = "(" + OBJ + L_TAB + "L" + LIST + ";)V";

    /** An old constant, the vanilla tab that took its items in 1.19.3, and whether that tab lists items at all. */
    record OldTab(String constant, String path, String newConstant, boolean lists) {}

    // Mojang's 1.19.3 rework spread each old tab over the new ones; each constant goes to the tab most of its items
    // went to. Search, hotbar and inventory are built by the game itself, so nothing is added to them.
    static final List<OldTab> OLD_TABS = List.of(
            new OldTab("TAB_BUILDING_BLOCKS", "building_blocks", "BUILDING_BLOCKS", true),
            new OldTab("TAB_DECORATIONS", "functional_blocks", "FUNCTIONAL_BLOCKS", true),
            new OldTab("TAB_REDSTONE", "redstone_blocks", "REDSTONE_BLOCKS", true),
            new OldTab("TAB_TRANSPORTATION", "tools_and_utilities", "TOOLS_AND_UTILITIES", true),
            new OldTab("TAB_MISC", "ingredients", "INGREDIENTS", true),
            new OldTab("TAB_FOOD", "food_and_drinks", "FOOD_AND_DRINKS", true),
            new OldTab("TAB_TOOLS", "tools_and_utilities", "TOOLS_AND_UTILITIES", true),
            new OldTab("TAB_COMBAT", "combat", "COMBAT", true),
            new OldTab("TAB_BREWING", "food_and_drinks", "FOOD_AND_DRINKS", true),
            new OldTab("TAB_MATERIALS", "ingredients", "INGREDIENTS", true),
            new OldTab("TAB_SEARCH", "search", "SEARCH", false),
            new OldTab("TAB_HOTBAR", "hotbar", "HOTBAR", false),
            new OldTab("TAB_INVENTORY", "inventory", "INVENTORY", false));

    private LegacyItemCategoryBridge() {}

    /** Registers the vanilla tab constants and item category calls; {@code tagsProperties} also takes {@code Item.Properties.tab}. */
    public static void register(RetromodTransformer t, boolean tagsProperties) {
        // The vanilla tabs are registry entries from 1.20; a 1.19.3 or 1.19.4 host is left as it was.
        if (RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "1.20") < 0) return;
        SyntheticEmbedder.registerClassResource(t, CONTENTS, LegacyCreativeTabContents.class);
        t.registerSyntheticClass(CALLS, generateCalls(RetromodVersion.TARGET_MC_VERSION));
        // Exact descriptors: only a read typed as a tab is an old constant.
        for (OldTab old : OLD_TABS) {
            t.registerExactFieldRedirect(TAB, old.constant(), L_TAB, CALLS, old.constant(), "()" + L_TAB);
        }
        t.registerExactFieldRedirect(TAB, "TABS", "[" + L_TAB, CALLS, "TABS", "()[" + L_TAB);
        // Forge's own tab bridge already takes Item.Properties.tab on Forge and NeoForge.
        if (tagsProperties) {
            t.registerMethodRedirect(PROPERTIES, "tab", "(" + L_TAB + ")" + L_PROPERTIES,
                    CALLS, "tab", "(" + L_PROPERTIES + L_TAB + ")" + L_PROPERTIES, true);
        }
        // 1.20.5 turned the max damage into a component and dropped defaultDurability, which set a durability only while
        // the max damage was 0. The game's own durability calls are recorded too, so that rule still holds. The helpers
        // call durability on the receiver, so a super call stays a super call and apply records it instead.
        if (recordsDurability()) {
            String helper = "(" + L_PROPERTIES + "I)" + L_PROPERTIES;
            t.registerWrappingMethodRedirect(PROPERTIES, "durability", SET_DURABILITY, CALLS, "durability", helper);
            t.registerWrappingMethodRedirect(PROPERTIES, "defaultDurability", SET_DURABILITY, CALLS, "maxDamageIfAbsent", helper);
        }
        // A mod's own item class may name these, as long as no class on the way declares them.
        t.registerInheritedMethodRedirect(ITEM, "getItemCategory", "()" + L_TAB,
                CALLS, "getItemCategory", "(L" + ITEM + ";)" + L_TAB);
        // Mojang's names spelled it allowdedIn until 1.19 fixed the typo.
        for (String name : new String[]{"allowedIn", "allowdedIn"}) {
            t.registerInheritedMethodRedirect(ITEM, name, "(" + L_TAB + ")Z", CALLS, "allowedIn", "(L" + ITEM + ";" + L_TAB + ")Z");
        }
        t.registerInheritedMethodRedirect(TAB, "getId", "()I", CALLS, "getId", "(" + L_TAB + ")I");
        t.registerInheritedMethodRedirect(TAB, "getRecipeFolderName", "()Ljava/lang/String;",
                CALLS, "getRecipeFolderName", "(" + L_TAB + ")Ljava/lang/String;");
    }

    /** Whether the bridge is registered, which also turns on the post pass and the item claims. */
    public static boolean isRegistered(java.util.function.Predicate<String> synthetic) {
        return synthetic.test(CALLS);
    }

    /** Registers {@code FabricItemSettings}' old {@code group} and durability calls, which name the host's settings after the class redirect. */
    public static void registerFabricItemSettings(RetromodTransformer t, String settings) {
        if (!isRegistered(t.getSyntheticClasses()::containsKey) || !settings.equals(PROPERTIES)) return;
        String helper = "(" + L_PROPERTIES;
        // The class redirect may reach a call before or after this lookup, so both owners are keyed.
        for (String owner : new String[]{FABRIC_ITEM_SETTINGS, settings}) {
            String self = "L" + owner + ";";
            t.registerMethodRedirect(owner, "group", "(" + L_TAB + ")" + self, CALLS, "tab", helper + L_TAB + ")" + L_PROPERTIES, true);
            // A subclass's super call stays a super call (see apply), or the helper would run its override again.
            t.registerWrappingMethodRedirect(owner, "maxDamage", "(I)" + self, CALLS, "durability", helper + "I)" + L_PROPERTIES);
            t.registerWrappingMethodRedirect(owner, "maxDamageIfAbsent", "(I)" + self, CALLS, "maxDamageIfAbsent",
                    helper + "I)" + L_PROPERTIES);
        }
    }

    private static final String FABRIC_ITEM_SETTINGS = "net/fabricmc/fabric/api/item/v1/FabricItemSettings";

    // The old fillItemCategory on Item and Block; calls that name a vanilla class go to the generated helpers.
    private static final byte[] FILL_NAME = "fillItemCategory".getBytes(StandardCharsets.UTF_8);
    // The durability calls a settings subclass can make on its super class; maxDamage also finds maxDamageIfAbsent.
    private static final List<byte[]> DURABILITY_NAMES = List.of("maxDamage", "durability", "defaultDurability").stream()
            .map(name -> name.getBytes(StandardCharsets.UTF_8)).toList();
    private static final String SET_DURABILITY = "(I)" + L_PROPERTIES;
    private static final String RECORD_DESC = "(" + L_PROPERTIES + "I)V";
    private static final String IF_ABSENT_DESC = "(" + L_PROPERTIES + "I)I";

    /** Sends old {@code fillItemCategory} calls on a vanilla class to the helpers, and keeps durability super calls non-virtual. */
    public static byte[] apply(byte[] classBytes) {
        if (classBytes == null) return classBytes;
        boolean fills = contains(classBytes, FILL_NAME);
        boolean durability = DURABILITY_NAMES.stream().anyMatch(name -> contains(classBytes, name));
        if (!fills && !durability) return classBytes;
        ClassNode cn = new ClassNode();
        new ClassReader(classBytes).accept(cn, 0);
        if (SyntheticEmbedder.isRetromodClass(cn.name)) return classBytes;
        boolean changed = false;
        for (MethodNode method : cn.methods) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (!(insn instanceof MethodInsnNode call)) continue;
                if (fills && sendFillToHelper(call)) {
                    changed = true;
                } else if (durability && recordSuperDurability(method.instructions, call)) {
                    changed = true;
                }
            }
        }
        if (!changed) return classBytes;
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cn.accept(cw);
        return cw.toByteArray();
    }

    /** Sends one old {@code fillItemCategory} call on a vanilla class to a helper; false when it is not one. */
    private static boolean sendFillToHelper(MethodInsnNode call) {
        if (!call.name.equals("fillItemCategory") || !call.desc.equals(FILL_DESC) || declaredOnTheWay(call.owner)) {
            return false;
        }
        // The vanilla class no longer has the method, so the call runs it from the helper. A super call
        // from an override takes the old default, or the helper would run the override again.
        boolean superCall = call.getOpcode() == INVOKESPECIAL;
        if (!superCall && call.getOpcode() != INVOKEVIRTUAL) return false;
        call.setOpcode(INVOKESTATIC);
        call.owner = CALLS;
        call.name = superCall ? "fillItemCategory" : "fillItemCategoryVirtual";
        call.desc = FILL_HELPER_DESC;
        call.itf = false;
        return true;
    }

    /** Turns a super durability call into a record of it and the host's own {@code durability}, still non-virtual. */
    private static boolean recordSuperDurability(InsnList code, MethodInsnNode call) {
        // The registrations leave these super calls as written, since the helpers call durability virtually and
        // would run the subclass's override again, as owo-lib's OwoItemSettings does through its maxDamage bridge.
        if (call.getOpcode() != INVOKESPECIAL || !call.owner.equals(PROPERTIES) || !call.desc.equals(SET_DURABILITY)) {
            return false;
        }
        // Fabric API's names, which the game's settings class never had, or the game's own, redirected only from 1.20.5.
        boolean fabricName = call.name.equals("maxDamage") || call.name.equals("maxDamageIfAbsent");
        boolean gameName = call.name.equals("durability") || call.name.equals("defaultDurability");
        if (!fabricName && !(gameName && recordsDurability())) return false;
        if (recordedBefore(call)) return false;
        boolean ifAbsent = call.name.equals("maxDamageIfAbsent") || call.name.equals("defaultDurability");
        // The receiver and the durability stay on the stack for the super call; the copies go to the record.
        InsnList record = new InsnList();
        record.add(new InsnNode(DUP2));
        if (ifAbsent) {
            // The durability to set: the one already recorded, which setting again keeps, or this one.
            record.add(new MethodInsnNode(INVOKESTATIC, CALLS, "durabilityIfAbsent", IF_ABSENT_DESC, false));
            record.add(new InsnNode(SWAP));
            record.add(new InsnNode(POP));
        } else {
            record.add(new MethodInsnNode(INVOKESTATIC, CALLS, "recordDurability", RECORD_DESC, false));
        }
        code.insertBefore(call, record);
        call.name = "durability";
        return true;
    }

    /** Whether this pass already recorded the call, so a class transformed twice keeps one record. */
    private static boolean recordedBefore(MethodInsnNode call) {
        AbstractInsnNode previous = call.getPrevious();
        if (previous instanceof MethodInsnNode record && record.owner.equals(CALLS)) return true;
        // The if-absent form ends in SWAP and POP after its helper call.
        if (previous == null || previous.getOpcode() != POP) return false;
        AbstractInsnNode swap = previous.getPrevious();
        return swap != null && swap.getOpcode() == SWAP && swap.getPrevious() instanceof MethodInsnNode helper
                && helper.owner.equals(CALLS);
    }

    /** From 1.20.5 the max damage is a component and the game has no defaultDurability, so durability calls are recorded. */
    private static boolean recordsDurability() {
        return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "1.20.5") >= 0;
    }

    /** Whether a class from {@code owner} up to the first Minecraft class declares the old method; an unreadable class counts. */
    private static boolean declaredOnTheWay(String owner) {
        // javac names the direct superclass, often a mod's own base that never declared the method, as
        // Supplementaries' JarItem does with its AbstractMobContainerItem.
        String current = owner;
        for (int depth = 0; current != null && depth < 16; depth++) {
            if (current.startsWith("net/minecraft/")) return false;
            ClassNode shape = RetromodTransformer.readCurrentJarClassShapeForAdapter(current);
            if (shape == null) return true;
            if (shape.methods.stream().anyMatch(m -> m.name.equals("fillItemCategory") && m.desc.equals(FILL_DESC))) return true;
            current = shape.superName;
        }
        return true;
    }

    /** The generated calls for one host: tab lookups by id, the category answers and the old defaults. */
    static byte[] generateCalls(String host) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, CALLS, null, "java/lang/Object", null);
        String id = idClass(host);

        writeLookup(cw, host, id);
        for (OldTab old : OLD_TABS) writeOldTab(cw, old);
        writeTabs(cw);
        writeTag(cw);
        writeCategory(cw);
        writeAllowedIn(cw);
        writeFillDefault(cw);
        writeFillVirtual(cw);
        writeId(cw);
        writeRecipeFolderName(cw, id);
        writeDurability(cw);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code ResourceLocation} until 1.21.11 renamed it {@code Identifier}. */
    private static String idClass(String host) {
        return RetromodVersion.compareMcVersions(host, "1.21.11") >= 0
                ? "net/minecraft/resources/Identifier" : "net/minecraft/resources/ResourceLocation";
    }

    /** {@code static CreativeModeTab lookup(String path)}: the vanilla tab with that id on this host. */
    private static void writeLookup(ClassWriter cw, String host, String id) {
        MethodVisitor mv = cw.visitMethod(ACC_PRIVATE | ACC_STATIC, "lookup", "(Ljava/lang/String;)" + L_TAB, null, null);
        mv.visitCode();
        mv.visitFieldInsn(GETSTATIC, BUILT_IN, "CREATIVE_MODE_TAB", "L" + REGISTRY + ";");
        if (RetromodVersion.compareMcVersions(host, "1.21") >= 0) {
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKESTATIC, id, "withDefaultNamespace", "(Ljava/lang/String;)L" + id + ";", false);
        } else {
            // Before 1.21 the one-argument constructor read a bare path as Minecraft's own.
            mv.visitTypeInsn(NEW, id);
            mv.visitInsn(DUP);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKESPECIAL, id, "<init>", "(Ljava/lang/String;)V", false);
        }
        // 1.21.2 renamed the value lookup to getValue.
        String get = RetromodVersion.compareMcVersions(host, "1.21.2") >= 0 ? "getValue" : "get";
        mv.visitMethodInsn(INVOKEINTERFACE, REGISTRY, get, "(L" + id + ";)" + OBJ, true);
        mv.visitTypeInsn(CHECKCAST, TAB);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** {@code static CreativeModeTab TAB_X()}: the vanilla tab, which then lists the items tagged with it. */
    private static void writeOldTab(ClassWriter cw, OldTab old) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, old.constant(), "()" + L_TAB, null, null);
        mv.visitCode();
        mv.visitLdcInsn(old.path());
        mv.visitMethodInsn(INVOKESTATIC, CALLS, "lookup", "(Ljava/lang/String;)" + L_TAB, false);
        if (old.lists()) {
            mv.visitMethodInsn(INVOKESTATIC, CONTENTS, "vanilla", "(" + OBJ + ")" + OBJ, false);
            mv.visitTypeInsn(CHECKCAST, TAB);
        }
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** {@code static CreativeModeTab[] TABS()}: every registered tab, which the old array listed. */
    private static void writeTabs(ClassWriter cw) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "TABS", "()[" + L_TAB, null, null);
        mv.visitCode();
        mv.visitFieldInsn(GETSTATIC, BUILT_IN, "CREATIVE_MODE_TAB", "L" + REGISTRY + ";");
        mv.visitLdcInsn(Type.getObjectType(TAB));
        mv.visitMethodInsn(INVOKESTATIC, CONTENTS, "toArray", "(" + OBJ + "Ljava/lang/Class;)" + OBJ, false);
        mv.visitTypeInsn(CHECKCAST, "[" + L_TAB);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** {@code static Item.Properties tab(Item.Properties properties, CreativeModeTab tab)}: remembers the tab. */
    private static void writeTag(ClassWriter cw) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "tab", "(" + L_PROPERTIES + L_TAB + ")" + L_PROPERTIES, null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKESTATIC, CONTENTS, "tag", "(" + OBJ + OBJ + ")" + OBJ, false);
        mv.visitTypeInsn(CHECKCAST, PROPERTIES);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** {@code static CreativeModeTab getItemCategory(Item item)}: the tab the item asked for. */
    private static void writeCategory(ClassWriter cw) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "getItemCategory", "(L" + ITEM + ";)" + L_TAB, null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKESTATIC, CONTENTS, "categoryOf", "(" + OBJ + ")" + OBJ, false);
        mv.visitTypeInsn(CHECKCAST, TAB);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** {@code static boolean allowedIn(Item item, CreativeModeTab tab)}: its own tab, or search. */
    private static void writeAllowedIn(ClassWriter cw) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "allowedIn", "(L" + ITEM + ";" + L_TAB + ")Z", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitLdcInsn("search");
        mv.visitMethodInsn(INVOKESTATIC, CALLS, "lookup", "(Ljava/lang/String;)" + L_TAB, false);
        mv.visitMethodInsn(INVOKESTATIC, CONTENTS, "allowedIn", "(" + OBJ + OBJ + OBJ + ")Z", false);
        mv.visitInsn(IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** {@code static void fillItemCategory(Object receiver, CreativeModeTab tab, NonNullList list)}: the old default. */
    private static void writeFillDefault(ClassWriter cw) {
        // An item added itself to its own tab and to search; a block always added itself.
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "fillItemCategory", FILL_HELPER_DESC, null, null);
        mv.visitCode();
        Label notItem = new Label();
        Label add = new Label();
        Label done = new Label();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitTypeInsn(INSTANCEOF, ITEM);
        mv.visitJumpInsn(IFEQ, notItem);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitTypeInsn(CHECKCAST, ITEM);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKESTATIC, CALLS, "allowedIn", "(L" + ITEM + ";" + L_TAB + ")Z", false);
        mv.visitJumpInsn(IFEQ, done);
        mv.visitJumpInsn(GOTO, add);
        mv.visitLabel(notItem);
        mv.visitFrame(F_SAME, 0, null, 0, null);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitTypeInsn(INSTANCEOF, ITEM_LIKE);
        mv.visitJumpInsn(IFEQ, done);
        mv.visitLabel(add);
        mv.visitFrame(F_SAME, 0, null, 0, null);
        mv.visitVarInsn(ALOAD, 2);
        mv.visitTypeInsn(NEW, STACK);
        mv.visitInsn(DUP);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitTypeInsn(CHECKCAST, ITEM_LIKE);
        mv.visitMethodInsn(INVOKESPECIAL, STACK, "<init>", "(L" + ITEM_LIKE + ";)V", false);
        mv.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "add", "(" + OBJ + ")Z", true);
        mv.visitInsn(POP);
        mv.visitLabel(done);
        mv.visitFrame(F_SAME, 0, null, 0, null);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** The same call made on the receiver, which runs the receiver's own override when it has one. */
    private static void writeFillVirtual(ClassWriter cw) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "fillItemCategoryVirtual", FILL_HELPER_DESC, null, null);
        mv.visitCode();
        Label done = new Label();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitVarInsn(ALOAD, 2);
        mv.visitMethodInsn(INVOKESTATIC, CONTENTS, "fillOverride", "(" + OBJ + OBJ + OBJ + ")Z", false);
        mv.visitJumpInsn(IFNE, done);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitVarInsn(ALOAD, 2);
        mv.visitMethodInsn(INVOKESTATIC, CALLS, "fillItemCategory", FILL_HELPER_DESC, false);
        mv.visitLabel(done);
        mv.visitFrame(F_SAME, 0, null, 0, null);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** {@code static int getId(CreativeModeTab tab)}: the tab's number in the registry, which the old index became. */
    private static void writeId(ClassWriter cw) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "getId", "(" + L_TAB + ")I", null, null);
        mv.visitCode();
        mv.visitFieldInsn(GETSTATIC, BUILT_IN, "CREATIVE_MODE_TAB", "L" + REGISTRY + ";");
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKEINTERFACE, REGISTRY, "getId", "(" + OBJ + ")I", true);
        mv.visitInsn(IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** {@code static String getRecipeFolderName(CreativeModeTab tab)}: the path of the tab's id. */
    private static void writeRecipeFolderName(ClassWriter cw, String id) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "getRecipeFolderName", "(" + L_TAB + ")Ljava/lang/String;", null, null);
        mv.visitCode();
        mv.visitFieldInsn(GETSTATIC, BUILT_IN, "CREATIVE_MODE_TAB", "L" + REGISTRY + ";");
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKEINTERFACE, REGISTRY, "getKey", "(" + OBJ + ")L" + id + ";", true);
        mv.visitMethodInsn(INVOKESTATIC, CONTENTS, "path", "(" + OBJ + ")Ljava/lang/String;", false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** The old {@code maxDamage} calls and {@code maxDamageIfAbsent}, which sets a durability only while the max damage is 0. */
    private static void writeDurability(ClassWriter cw) {
        // The max damage an old call gave each properties object, when not 0; weak, since the properties are dropped
        // once the item exists.
        cw.visitField(ACC_PRIVATE | ACC_STATIC | ACC_FINAL, "DURABLE", "Ljava/util/Map;", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
        init.visitCode();
        init.visitTypeInsn(NEW, "java/util/WeakHashMap");
        init.visitInsn(DUP);
        init.visitMethodInsn(INVOKESPECIAL, "java/util/WeakHashMap", "<init>", "()V", false);
        init.visitMethodInsn(INVOKESTATIC, "java/util/Collections", "synchronizedMap", "(Ljava/util/Map;)Ljava/util/Map;", false);
        init.visitFieldInsn(PUTSTATIC, CALLS, "DURABLE", "Ljava/util/Map;");
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        MethodVisitor record = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "recordDurability", RECORD_DESC, null, null);
        record.visitCode();
        Label zero = new Label();
        record.visitVarInsn(ILOAD, 1);
        record.visitJumpInsn(IFEQ, zero);
        record.visitFieldInsn(GETSTATIC, CALLS, "DURABLE", "Ljava/util/Map;");
        record.visitVarInsn(ALOAD, 0);
        record.visitVarInsn(ILOAD, 1);
        record.visitMethodInsn(INVOKESTATIC, "java/lang/Integer", "valueOf", "(I)Ljava/lang/Integer;", false);
        record.visitMethodInsn(INVOKEINTERFACE, "java/util/Map", "put", "(" + OBJ + OBJ + ")" + OBJ, true);
        record.visitInsn(POP);
        record.visitInsn(RETURN);
        // A max damage of 0 is no durability, which a later maxDamageIfAbsent still sets.
        record.visitLabel(zero);
        record.visitFrame(F_SAME, 0, null, 0, null);
        record.visitFieldInsn(GETSTATIC, CALLS, "DURABLE", "Ljava/util/Map;");
        record.visitVarInsn(ALOAD, 0);
        record.visitMethodInsn(INVOKEINTERFACE, "java/util/Map", "remove", "(" + OBJ + ")" + OBJ, true);
        record.visitInsn(POP);
        record.visitInsn(RETURN);
        record.visitMaxs(0, 0);
        record.visitEnd();

        // A call on the receiver runs a subclass's own override, as the old virtual call did.
        String desc = "(" + L_PROPERTIES + "I)" + L_PROPERTIES;
        MethodVisitor set = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "durability", desc, null, null);
        set.visitCode();
        set.visitVarInsn(ALOAD, 0);
        set.visitVarInsn(ILOAD, 1);
        set.visitMethodInsn(INVOKESTATIC, CALLS, "recordDurability", RECORD_DESC, false);
        set.visitVarInsn(ALOAD, 0);
        set.visitVarInsn(ILOAD, 1);
        set.visitMethodInsn(INVOKEVIRTUAL, PROPERTIES, "durability", SET_DURABILITY, false);
        set.visitInsn(ARETURN);
        set.visitMaxs(0, 0);
        set.visitEnd();

        MethodVisitor ifAbsent = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "maxDamageIfAbsent", desc, null, null);
        ifAbsent.visitCode();
        Label absent = new Label();
        ifAbsent.visitFieldInsn(GETSTATIC, CALLS, "DURABLE", "Ljava/util/Map;");
        ifAbsent.visitVarInsn(ALOAD, 0);
        ifAbsent.visitMethodInsn(INVOKEINTERFACE, "java/util/Map", "containsKey", "(" + OBJ + ")Z", true);
        ifAbsent.visitJumpInsn(IFEQ, absent);
        ifAbsent.visitVarInsn(ALOAD, 0);
        ifAbsent.visitInsn(ARETURN);
        ifAbsent.visitLabel(absent);
        ifAbsent.visitFrame(F_SAME, 0, null, 0, null);
        ifAbsent.visitVarInsn(ALOAD, 0);
        ifAbsent.visitVarInsn(ILOAD, 1);
        ifAbsent.visitMethodInsn(INVOKESTATIC, CALLS, "durability", desc, false);
        ifAbsent.visitInsn(ARETURN);
        ifAbsent.visitMaxs(0, 0);
        ifAbsent.visitEnd();

        // A super call's form, which has to call durability itself: the durability already recorded, or this one.
        MethodVisitor toSet = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "durabilityIfAbsent", IF_ABSENT_DESC, null, null);
        toSet.visitCode();
        Label none = new Label();
        toSet.visitFieldInsn(GETSTATIC, CALLS, "DURABLE", "Ljava/util/Map;");
        toSet.visitVarInsn(ALOAD, 0);
        toSet.visitMethodInsn(INVOKEINTERFACE, "java/util/Map", "get", "(" + OBJ + ")" + OBJ, true);
        toSet.visitInsn(DUP);
        toSet.visitJumpInsn(IFNULL, none);
        toSet.visitTypeInsn(CHECKCAST, "java/lang/Integer");
        toSet.visitMethodInsn(INVOKEVIRTUAL, "java/lang/Integer", "intValue", "()I", false);
        toSet.visitInsn(IRETURN);
        toSet.visitLabel(none);
        toSet.visitFrame(F_SAME1, 0, null, 1, new Object[]{"java/lang/Object"});
        toSet.visitInsn(POP);
        toSet.visitVarInsn(ALOAD, 0);
        toSet.visitVarInsn(ILOAD, 1);
        toSet.visitMethodInsn(INVOKESTATIC, CALLS, "recordDurability", RECORD_DESC, false);
        toSet.visitVarInsn(ILOAD, 1);
        toSet.visitInsn(IRETURN);
        toSet.visitMaxs(0, 0);
        toSet.visitEnd();
    }

    private static boolean contains(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) continue outer;
            }
            return true;
        }
        return false;
    }
}
