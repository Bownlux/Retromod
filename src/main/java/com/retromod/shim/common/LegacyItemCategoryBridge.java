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
import java.util.Map;

import static org.objectweb.asm.Opcodes.*;

/** Keeps the pre-1.19.3 vanilla creative tab constants and the item category calls working on 1.19.3 and newer hosts. */
public final class LegacyItemCategoryBridge {

    public static final String CALLS = "com/retromod/generated/LegacyCreativeTabCalls";
    // The tab contents helper Forge's tab bridge embeds too, so both bridges share one record per mod.
    private static final String CONTENTS = "com/retromod/shim/forge/embedded/LegacyCreativeTabContents";
    private static final String TAB = "net/minecraft/world/item/CreativeModeTab";
    private static final String ITEM = "net/minecraft/world/item/Item";
    private static final String PROPERTIES = "net/minecraft/world/item/Item$Properties";
    private static final String STACK = "net/minecraft/world/item/ItemStack";
    private static final String ITEM_LIKE = "net/minecraft/world/level/ItemLike";
    private static final String LIST = "net/minecraft/core/NonNullList";
    private static final String REGISTRY = "net/minecraft/core/Registry";
    private static final String BUILT_IN = "net/minecraft/core/registries/BuiltInRegistries";
    private static final String OBJ = "Ljava/lang/Object;";

    /** An old constant and its intermediary field, the vanilla tab that took its items in 1.19.3, and whether that tab lists items. */
    record OldTab(String constant, String field, String path, boolean lists) {}

    // Mojang's 1.19.3 rework spread each old tab over the new ones; each constant goes to the tab most of its items
    // went to. Search, hotbar and inventory are built by the game itself, so nothing is added to them.
    static final List<OldTab> OLD_TABS = List.of(
            new OldTab("TAB_BUILDING_BLOCKS", "field_7931", "building_blocks", true),
            new OldTab("TAB_DECORATIONS", "field_7928", "functional_blocks", true),
            new OldTab("TAB_REDSTONE", "field_7914", "redstone_blocks", true),
            new OldTab("TAB_TRANSPORTATION", "field_7923", "tools_and_utilities", true),
            new OldTab("TAB_MISC", "field_7932", "ingredients", true),
            new OldTab("TAB_FOOD", "field_7922", "food_and_drinks", true),
            new OldTab("TAB_TOOLS", "field_7930", "tools_and_utilities", true),
            new OldTab("TAB_COMBAT", "field_7916", "combat", true),
            new OldTab("TAB_BREWING", "field_7924", "food_and_drinks", true),
            new OldTab("TAB_MATERIALS", "field_7929", "ingredients", true),
            new OldTab("TAB_SEARCH", "field_7915", "search", false),
            new OldTab("TAB_HOTBAR", "field_7925", "hotbar", false),
            new OldTab("TAB_INVENTORY", "field_7918", "inventory", false));

    /** The class and member names one host runs with, looked up by their Mojang names; Mojang's own stay as they are. */
    public record Names(boolean intermediary, Map<String, String> classes, Map<String, String> members) {
        String cls(String mojang) {
            return classes.getOrDefault(mojang, mojang);
        }

        String type(String mojang) {
            return "L" + cls(mojang) + ";";
        }

        String member(String mojangOwner, String name) {
            return members.getOrDefault(mojangOwner + "." + name, name);
        }

        /** The id class: {@code ResourceLocation} until 1.21.11 renamed it {@code Identifier}, one class under intermediary. */
        String id(String host) {
            if (intermediary) return INTERMEDIARY_ID;
            return RetromodVersion.compareMcVersions(host, "1.21.11") >= 0
                    ? "net/minecraft/resources/Identifier" : "net/minecraft/resources/ResourceLocation";
        }

        /** The registry's value lookup by id, which 1.21.2 renamed to getValue and gave a new intermediary id. */
        String registryGet(String host) {
            boolean value = RetromodVersion.compareMcVersions(host, "1.21.2") >= 0;
            if (intermediary) return value ? "method_63535" : "method_10223";
            return value ? "getValue" : "get";
        }

        /** The old fillItemCategory names a call can carry: Item's and Block's, which share one name under Mojang's. */
        List<String> fillNames() {
            return intermediary ? List.of("method_7850", "method_9578") : List.of("fillItemCategory");
        }

        /** The old allowedIn names: Mojang spelled it allowdedIn until 1.19 fixed the typo; intermediary has one id. */
        List<String> allowedInNames() {
            return intermediary ? List.of("method_7877") : List.of("allowedIn", "allowdedIn");
        }

        String constant(OldTab old) {
            return intermediary ? old.field() : old.constant();
        }

        String fillDesc() {
            return "(" + type(TAB) + type(LIST) + ")V";
        }
    }

    public static final Names MOJANG = new Names(false, Map.of(), Map.of());
    private static final String INTERMEDIARY_ID = "net/minecraft/class_2960";
    /** Fabric hosts before 26.1 run intermediary names; the old members carry their 1.19.2 ids. */
    public static final Names INTERMEDIARY = new Names(true, Map.of(
            TAB, "net/minecraft/class_1761",
            ITEM, "net/minecraft/class_1792",
            PROPERTIES, "net/minecraft/class_1792$class_1793",
            STACK, "net/minecraft/class_1799",
            ITEM_LIKE, "net/minecraft/class_1935",
            LIST, "net/minecraft/class_2371",
            REGISTRY, "net/minecraft/class_2378",
            BUILT_IN, "net/minecraft/class_7923"), Map.ofEntries(
            Map.entry(TAB + ".TABS", "field_7921"),
            Map.entry(TAB + ".getId", "method_7741"),
            Map.entry(TAB + ".getRecipeFolderName", "method_7751"),
            Map.entry(ITEM + ".getItemCategory", "method_7859"),
            Map.entry(PROPERTIES + ".tab", "method_7892"),
            Map.entry(PROPERTIES + ".durability", "method_7895"),
            Map.entry(PROPERTIES + ".defaultDurability", "method_7898"),
            Map.entry(BUILT_IN + ".CREATIVE_MODE_TAB", "field_44687"),
            Map.entry(REGISTRY + ".getId", "method_10206"),
            Map.entry(REGISTRY + ".getKey", "method_10221"),
            Map.entry(INTERMEDIARY_ID + ".withDefaultNamespace", "method_60656")));

    // Turns the post pass to intermediary names; register sets it on a Fabric host before 26.1.
    public static final String INTERMEDIARY_FLAG = "legacy-item-category-intermediary";

    private LegacyItemCategoryBridge() {}

    /** Registers the bridge in Mojang's names; {@code tagsProperties} also takes {@code Item.Properties.tab}. */
    public static void register(RetromodTransformer t, boolean tagsProperties) {
        register(t, MOJANG, tagsProperties);
    }

    /** Registers the vanilla tab constants and item category calls in {@code n}'s names. */
    public static void register(RetromodTransformer t, Names n, boolean tagsProperties) {
        // The vanilla tabs are registry entries from 1.20; a 1.19.3 or 1.19.4 host is left as it was.
        if (RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "1.20") < 0) return;
        SyntheticEmbedder.registerClassResource(t, CONTENTS, LegacyCreativeTabContents.class);
        t.registerSyntheticClass(CALLS, generateCalls(RetromodVersion.TARGET_MC_VERSION, n));
        if (n.intermediary()) t.enablePostProcess(INTERMEDIARY_FLAG);
        String tab = n.cls(TAB);
        String lTab = n.type(TAB);
        String item = n.cls(ITEM);
        String properties = n.cls(PROPERTIES);
        String lProperties = n.type(PROPERTIES);
        // Exact descriptors: only a read typed as a tab is an old constant.
        for (OldTab old : OLD_TABS) {
            t.registerExactFieldRedirect(tab, n.constant(old), lTab, CALLS, old.constant(), "()" + lTab);
        }
        t.registerExactFieldRedirect(tab, n.member(TAB, "TABS"), "[" + lTab, CALLS, "TABS", "()[" + lTab);
        // Forge's own tab bridge already takes Item.Properties.tab on Forge and NeoForge.
        if (tagsProperties) {
            t.registerMethodRedirect(properties, n.member(PROPERTIES, "tab"), "(" + lTab + ")" + lProperties,
                    CALLS, "tab", "(" + lProperties + lTab + ")" + lProperties, true);
        }
        // 1.20.5 turned the max damage into a component and dropped defaultDurability, which set a durability only while
        // the max damage was 0. The game's own durability calls are recorded too, so that rule still holds. The helpers
        // call durability on the receiver, so a super call stays a super call and apply records it instead.
        if (recordsDurability()) {
            String helper = "(" + lProperties + "I)" + lProperties;
            String set = "(I)" + lProperties;
            t.registerWrappingMethodRedirect(properties, n.member(PROPERTIES, "durability"), set, CALLS, "durability", helper);
            t.registerWrappingMethodRedirect(properties, n.member(PROPERTIES, "defaultDurability"), set,
                    CALLS, "maxDamageIfAbsent", helper);
        }
        // A mod's own item class may name these, as long as no class on the way declares them.
        t.registerInheritedMethodRedirect(item, n.member(ITEM, "getItemCategory"), "()" + lTab,
                CALLS, "getItemCategory", "(L" + item + ";)" + lTab);
        for (String name : n.allowedInNames()) {
            t.registerInheritedMethodRedirect(item, name, "(" + lTab + ")Z", CALLS, "allowedIn", "(L" + item + ";" + lTab + ")Z");
        }
        t.registerInheritedMethodRedirect(tab, n.member(TAB, "getId"), "()I", CALLS, "getId", "(" + lTab + ")I");
        t.registerInheritedMethodRedirect(tab, n.member(TAB, "getRecipeFolderName"), "()Ljava/lang/String;",
                CALLS, "getRecipeFolderName", "(" + lTab + ")Ljava/lang/String;");
    }

    /** Whether the bridge is registered, which also turns on the post pass and the item claims. */
    public static boolean isRegistered(java.util.function.Predicate<String> synthetic) {
        return synthetic.test(CALLS);
    }

    /** The names the registered bridge uses on this transformer's host. */
    public static Names registeredNames(RetromodTransformer t) {
        return t.isPostProcessEnabled(INTERMEDIARY_FLAG) ? INTERMEDIARY : MOJANG;
    }

    /**
     * Registers {@code FabricItemSettings}' old {@code group} and durability calls. {@code settings} is the host's settings
     * class when Fabric API removed FabricItemSettings, which a class redirect then sends there, or null while it exists.
     */
    public static void registerFabricItemSettings(RetromodTransformer t, String settings) {
        if (!isRegistered(t.getSyntheticClasses()::containsKey)) return;
        Names n = registeredNames(t);
        String lTab = n.type(TAB);
        String lProperties = n.type(PROPERTIES);
        if (settings != null && !settings.equals(n.cls(PROPERTIES))) return;
        String helper = "(" + lProperties;
        String[] owners = settings == null ? new String[]{FABRIC_ITEM_SETTINGS} : new String[]{FABRIC_ITEM_SETTINGS, settings};
        // The class redirect may reach a call before or after this lookup, so both owners are keyed.
        for (String owner : owners) {
            String self = "L" + owner + ";";
            t.registerMethodRedirect(owner, "group", "(" + lTab + ")" + self, CALLS, "tab", helper + lTab + ")" + lProperties, true);
            // While FabricItemSettings exists, through 1.20.4, it keeps its own durability calls.
            if (settings == null) continue;
            // A subclass's super call stays a super call (see apply), or the helper would run its override again.
            t.registerWrappingMethodRedirect(owner, "maxDamage", "(I)" + self, CALLS, "durability", helper + "I)" + lProperties);
            t.registerWrappingMethodRedirect(owner, "maxDamageIfAbsent", "(I)" + self, CALLS, "maxDamageIfAbsent",
                    helper + "I)" + lProperties);
        }
    }

    private static final String FABRIC_ITEM_SETTINGS = "net/fabricmc/fabric/api/item/v1/FabricItemSettings";

    // The durability calls a settings subclass can make on its super class; maxDamage also finds maxDamageIfAbsent.
    private static final List<byte[]> MOJANG_DURABILITY_NAMES = needles("maxDamage", "durability", "defaultDurability");
    private static final List<byte[]> INTERMEDIARY_DURABILITY_NAMES = needles("maxDamage", "method_7895", "method_7898");

    /** Sends old {@code fillItemCategory} calls on a vanilla class to the helpers, and keeps durability super calls non-virtual. */
    public static byte[] apply(byte[] classBytes) {
        return apply(classBytes, MOJANG);
    }

    /** {@link #apply(byte[])} for a host that runs {@code n}'s names. */
    public static byte[] apply(byte[] classBytes, Names n) {
        if (classBytes == null) return classBytes;
        boolean fills = n.fillNames().stream().anyMatch(name -> contains(classBytes, name.getBytes(StandardCharsets.UTF_8)));
        boolean durability = (n.intermediary() ? INTERMEDIARY_DURABILITY_NAMES : MOJANG_DURABILITY_NAMES).stream()
                .anyMatch(name -> contains(classBytes, name));
        if (!fills && !durability) return classBytes;
        ClassNode cn = new ClassNode();
        new ClassReader(classBytes).accept(cn, 0);
        if (SyntheticEmbedder.isRetromodClass(cn.name)) return classBytes;
        boolean changed = false;
        for (MethodNode method : cn.methods) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (!(insn instanceof MethodInsnNode call)) continue;
                if (fills && sendFillToHelper(call, n)) {
                    changed = true;
                } else if (durability && recordSuperDurability(method.instructions, call, n)) {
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
    private static boolean sendFillToHelper(MethodInsnNode call, Names n) {
        if (!n.fillNames().contains(call.name) || !call.desc.equals(n.fillDesc())
                || declaredOnTheWay(call.owner, call.name, n)) {
            return false;
        }
        // The vanilla class no longer has the method, so the call runs it from the helper. A super call
        // from an override takes the old default, or the helper would run the override again.
        boolean superCall = call.getOpcode() == INVOKESPECIAL;
        if (!superCall && call.getOpcode() != INVOKEVIRTUAL) return false;
        call.setOpcode(INVOKESTATIC);
        call.owner = CALLS;
        call.name = superCall ? "fillItemCategory" : "fillItemCategoryVirtual";
        call.desc = "(" + OBJ + n.type(TAB) + n.type(LIST) + ")V";
        call.itf = false;
        return true;
    }

    /** Turns a super durability call into a record of it and the host's own {@code durability}, still non-virtual. */
    private static boolean recordSuperDurability(InsnList code, MethodInsnNode call, Names n) {
        // The registrations leave these super calls as written, since the helpers call durability virtually and
        // would run the subclass's override again, as owo-lib's OwoItemSettings does through its maxDamage bridge.
        String lProperties = n.type(PROPERTIES);
        if (call.getOpcode() != INVOKESPECIAL || !call.owner.equals(n.cls(PROPERTIES))
                || !call.desc.equals("(I)" + lProperties)) {
            return false;
        }
        String durability = n.member(PROPERTIES, "durability");
        String defaultDurability = n.member(PROPERTIES, "defaultDurability");
        // Fabric API's names, which the game's settings class never had, or the game's own, redirected only from 1.20.5.
        boolean fabricName = call.name.equals("maxDamage") || call.name.equals("maxDamageIfAbsent");
        boolean gameName = call.name.equals(durability) || call.name.equals(defaultDurability);
        if (!fabricName && !(gameName && recordsDurability())) return false;
        if (recordedBefore(call)) return false;
        boolean ifAbsent = call.name.equals("maxDamageIfAbsent") || call.name.equals(defaultDurability);
        // The receiver and the durability stay on the stack for the super call; the copies go to the record.
        InsnList record = new InsnList();
        record.add(new InsnNode(DUP2));
        if (ifAbsent) {
            // The durability to set: the one already recorded, which setting again keeps, or this one.
            record.add(new MethodInsnNode(INVOKESTATIC, CALLS, "durabilityIfAbsent", "(" + lProperties + "I)I", false));
            record.add(new InsnNode(SWAP));
            record.add(new InsnNode(POP));
        } else {
            record.add(new MethodInsnNode(INVOKESTATIC, CALLS, "recordDurability", "(" + lProperties + "I)V", false));
        }
        code.insertBefore(call, record);
        call.name = durability;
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
    private static boolean declaredOnTheWay(String owner, String name, Names n) {
        // javac names the direct superclass, often a mod's own base that never declared the method, as
        // Supplementaries' JarItem does with its AbstractMobContainerItem.
        String desc = n.fillDesc();
        String current = owner;
        for (int depth = 0; current != null && depth < 16; depth++) {
            if (current.startsWith("net/minecraft/")) return false;
            ClassNode shape = RetromodTransformer.readCurrentJarClassShapeForAdapter(current);
            if (shape == null) return true;
            if (shape.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(desc))) return true;
            current = shape.superName;
        }
        return true;
    }

    /** The generated calls for one host in Mojang's names. */
    static byte[] generateCalls(String host) {
        return generateCalls(host, MOJANG);
    }

    /** The class and member names one generated class uses, for one host. */
    private record Gen(Names n, String host, String tab, String lTab, String item, String properties,
            String lProperties, String stack, String itemLike, String list, String registry, String builtIn,
            String tabRegistry, String id) {
        static Gen of(Names n, String host) {
            return new Gen(n, host, n.cls(TAB), n.type(TAB), n.cls(ITEM), n.cls(PROPERTIES), n.type(PROPERTIES),
                    n.cls(STACK), n.cls(ITEM_LIKE), n.cls(LIST), n.cls(REGISTRY), n.cls(BUILT_IN),
                    n.member(BUILT_IN, "CREATIVE_MODE_TAB"), n.id(host));
        }

        String fillHelperDesc() {
            return "(" + OBJ + lTab + "L" + list + ";)V";
        }

        String recordDesc() {
            return "(" + lProperties + "I)V";
        }
    }

    /** The generated calls for one host: tab lookups by id, the category answers and the old defaults. */
    static byte[] generateCalls(String host, Names n) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, CALLS, null, "java/lang/Object", null);
        Gen g = Gen.of(n, host);

        writeLookup(cw, g);
        for (OldTab old : OLD_TABS) writeOldTab(cw, g, old);
        writeTabs(cw, g);
        writeTag(cw, g);
        writeCategory(cw, g);
        writeAllowedIn(cw, g);
        writeFillDefault(cw, g);
        writeFillVirtual(cw, g);
        writeId(cw, g);
        writeRecipeFolderName(cw, g);
        writeDurability(cw, g);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code static CreativeModeTab lookup(String path)}: the vanilla tab with that id on this host. */
    private static void writeLookup(ClassWriter cw, Gen g) {
        MethodVisitor mv = cw.visitMethod(ACC_PRIVATE | ACC_STATIC, "lookup", "(Ljava/lang/String;)" + g.lTab(), null, null);
        mv.visitCode();
        mv.visitFieldInsn(GETSTATIC, g.builtIn(), g.tabRegistry(), "L" + g.registry() + ";");
        String id = g.id();
        if (RetromodVersion.compareMcVersions(g.host(), "1.21") >= 0) {
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKESTATIC, id, g.n().member(id, "withDefaultNamespace"),
                    "(Ljava/lang/String;)L" + id + ";", false);
        } else {
            // Before 1.21 the one-argument constructor read a bare path as Minecraft's own.
            mv.visitTypeInsn(NEW, id);
            mv.visitInsn(DUP);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKESPECIAL, id, "<init>", "(Ljava/lang/String;)V", false);
        }
        mv.visitMethodInsn(INVOKEINTERFACE, g.registry(), g.n().registryGet(g.host()), "(L" + id + ";)" + OBJ, true);
        mv.visitTypeInsn(CHECKCAST, g.tab());
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** {@code static CreativeModeTab TAB_X()}: the vanilla tab, which then lists the items tagged with it. */
    private static void writeOldTab(ClassWriter cw, Gen g, OldTab old) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, old.constant(), "()" + g.lTab(), null, null);
        mv.visitCode();
        mv.visitLdcInsn(old.path());
        mv.visitMethodInsn(INVOKESTATIC, CALLS, "lookup", "(Ljava/lang/String;)" + g.lTab(), false);
        if (old.lists()) {
            mv.visitMethodInsn(INVOKESTATIC, CONTENTS, "vanilla", "(" + OBJ + ")" + OBJ, false);
            mv.visitTypeInsn(CHECKCAST, g.tab());
        }
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** {@code static CreativeModeTab[] TABS()}: every registered tab, which the old array listed. */
    private static void writeTabs(ClassWriter cw, Gen g) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "TABS", "()[" + g.lTab(), null, null);
        mv.visitCode();
        mv.visitFieldInsn(GETSTATIC, g.builtIn(), g.tabRegistry(), "L" + g.registry() + ";");
        mv.visitLdcInsn(Type.getObjectType(g.tab()));
        mv.visitMethodInsn(INVOKESTATIC, CONTENTS, "toArray", "(" + OBJ + "Ljava/lang/Class;)" + OBJ, false);
        mv.visitTypeInsn(CHECKCAST, "[" + g.lTab());
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** {@code static Item.Properties tab(Item.Properties properties, CreativeModeTab tab)}: remembers the tab. */
    private static void writeTag(ClassWriter cw, Gen g) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "tab",
                "(" + g.lProperties() + g.lTab() + ")" + g.lProperties(), null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKESTATIC, CONTENTS, "tag", "(" + OBJ + OBJ + ")" + OBJ, false);
        mv.visitTypeInsn(CHECKCAST, g.properties());
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** {@code static CreativeModeTab getItemCategory(Item item)}: the tab the item asked for. */
    private static void writeCategory(ClassWriter cw, Gen g) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "getItemCategory", "(L" + g.item() + ";)" + g.lTab(), null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKESTATIC, CONTENTS, "categoryOf", "(" + OBJ + ")" + OBJ, false);
        mv.visitTypeInsn(CHECKCAST, g.tab());
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** {@code static boolean allowedIn(Item item, CreativeModeTab tab)}: its own tab, or search. */
    private static void writeAllowedIn(ClassWriter cw, Gen g) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "allowedIn", "(L" + g.item() + ";" + g.lTab() + ")Z", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitLdcInsn("search");
        mv.visitMethodInsn(INVOKESTATIC, CALLS, "lookup", "(Ljava/lang/String;)" + g.lTab(), false);
        mv.visitMethodInsn(INVOKESTATIC, CONTENTS, "allowedIn", "(" + OBJ + OBJ + OBJ + ")Z", false);
        mv.visitInsn(IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** {@code static void fillItemCategory(Object receiver, CreativeModeTab tab, NonNullList list)}: the old default. */
    private static void writeFillDefault(ClassWriter cw, Gen g) {
        // An item added itself to its own tab and to search; a block always added itself.
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "fillItemCategory", g.fillHelperDesc(), null, null);
        mv.visitCode();
        Label notItem = new Label();
        Label add = new Label();
        Label done = new Label();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitTypeInsn(INSTANCEOF, g.item());
        mv.visitJumpInsn(IFEQ, notItem);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitTypeInsn(CHECKCAST, g.item());
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKESTATIC, CALLS, "allowedIn", "(L" + g.item() + ";" + g.lTab() + ")Z", false);
        mv.visitJumpInsn(IFEQ, done);
        mv.visitJumpInsn(GOTO, add);
        mv.visitLabel(notItem);
        mv.visitFrame(F_SAME, 0, null, 0, null);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitTypeInsn(INSTANCEOF, g.itemLike());
        mv.visitJumpInsn(IFEQ, done);
        mv.visitLabel(add);
        mv.visitFrame(F_SAME, 0, null, 0, null);
        mv.visitVarInsn(ALOAD, 2);
        mv.visitTypeInsn(NEW, g.stack());
        mv.visitInsn(DUP);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitTypeInsn(CHECKCAST, g.itemLike());
        mv.visitMethodInsn(INVOKESPECIAL, g.stack(), "<init>", "(L" + g.itemLike() + ";)V", false);
        mv.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "add", "(" + OBJ + ")Z", true);
        mv.visitInsn(POP);
        mv.visitLabel(done);
        mv.visitFrame(F_SAME, 0, null, 0, null);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** The same call made on the receiver, which runs the receiver's own override when it has one. */
    private static void writeFillVirtual(ClassWriter cw, Gen g) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "fillItemCategoryVirtual", g.fillHelperDesc(), null, null);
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
        mv.visitMethodInsn(INVOKESTATIC, CALLS, "fillItemCategory", g.fillHelperDesc(), false);
        mv.visitLabel(done);
        mv.visitFrame(F_SAME, 0, null, 0, null);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** {@code static int getId(CreativeModeTab tab)}: the tab's number in the registry, which the old index became. */
    private static void writeId(ClassWriter cw, Gen g) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "getId", "(" + g.lTab() + ")I", null, null);
        mv.visitCode();
        mv.visitFieldInsn(GETSTATIC, g.builtIn(), g.tabRegistry(), "L" + g.registry() + ";");
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKEINTERFACE, g.registry(), g.n().member(REGISTRY, "getId"), "(" + OBJ + ")I", true);
        mv.visitInsn(IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** {@code static String getRecipeFolderName(CreativeModeTab tab)}: the path of the tab's id. */
    private static void writeRecipeFolderName(ClassWriter cw, Gen g) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "getRecipeFolderName",
                "(" + g.lTab() + ")Ljava/lang/String;", null, null);
        mv.visitCode();
        mv.visitFieldInsn(GETSTATIC, g.builtIn(), g.tabRegistry(), "L" + g.registry() + ";");
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKEINTERFACE, g.registry(), g.n().member(REGISTRY, "getKey"), "(" + OBJ + ")L" + g.id() + ";", true);
        mv.visitMethodInsn(INVOKESTATIC, CONTENTS, "path", "(" + OBJ + ")Ljava/lang/String;", false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** The old {@code maxDamage} calls and {@code maxDamageIfAbsent}, which sets a durability only while the max damage is 0. */
    private static void writeDurability(ClassWriter cw, Gen g) {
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

        MethodVisitor record = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "recordDurability", g.recordDesc(), null, null);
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
        String desc = "(" + g.lProperties() + "I)" + g.lProperties();
        MethodVisitor set = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "durability", desc, null, null);
        set.visitCode();
        set.visitVarInsn(ALOAD, 0);
        set.visitVarInsn(ILOAD, 1);
        set.visitMethodInsn(INVOKESTATIC, CALLS, "recordDurability", g.recordDesc(), false);
        set.visitVarInsn(ALOAD, 0);
        set.visitVarInsn(ILOAD, 1);
        set.visitMethodInsn(INVOKEVIRTUAL, g.properties(), g.n().member(PROPERTIES, "durability"), "(I)" + g.lProperties(), false);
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
        MethodVisitor toSet = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "durabilityIfAbsent", "(" + g.lProperties() + "I)I", null, null);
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
        toSet.visitMethodInsn(INVOKESTATIC, CALLS, "recordDurability", g.recordDesc(), false);
        toSet.visitVarInsn(ILOAD, 1);
        toSet.visitInsn(IRETURN);
        toSet.visitMaxs(0, 0);
        toSet.visitEnd();
    }

    private static List<byte[]> needles(String... names) {
        return java.util.Arrays.stream(names).map(name -> name.getBytes(StandardCharsets.UTF_8)).toList();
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
