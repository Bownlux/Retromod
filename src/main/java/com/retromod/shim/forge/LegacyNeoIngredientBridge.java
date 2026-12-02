/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.forge;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.SyntheticEmbedder;
import com.retromod.shim.common.RebuiltApiClasses;
import com.retromod.shim.common.embedded.LegacyLog;
import com.retromod.util.McReflect;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Keeps Forge 1.20.1 custom ingredients and their serializers working on NeoForge 1.21.11 and newer, where Ingredient is final. */
public final class LegacyNeoIngredientBridge {

    public static final String FLAG = "neoforge-legacy-ingredient-serializer";

    static final String OLD_SERIALIZER = "net/minecraftforge/common/crafting/IIngredientSerializer";
    static final String OLD_ABSTRACT = "net/minecraftforge/common/crafting/AbstractIngredient";
    static final String OLD_COMPOUND = "net/minecraftforge/common/crafting/CompoundIngredient";
    static final String NEO_COMPOUND = "net/neoforged/neoforge/common/crafting/CompoundIngredient";
    static final String INGREDIENT = "net/minecraft/world/item/crafting/Ingredient";
    static final String CUSTOM = "net/neoforged/neoforge/common/crafting/ICustomIngredient";
    static final String IDENTIFIER = "net/minecraft/resources/Identifier";
    // NeoForge 21.11 is the first host checked with the items() shape of custom ingredients, which 26.3 kept.
    static final String FIRST_CHECKED = "1.21.11";

    private static final String ROOT = RebuiltApiClasses.ROOT + "neoforge/crafting/";
    /** The rebuilt serializer the old interface becomes. */
    public static final String SERIALIZER = ROOT + "LegacyNeoIngredientSerializer";
    /** The rebuilt registration CraftingHelper's stand-in calls. */
    public static final String SERIALIZERS = ROOT + "LegacyNeoIngredientSerializers";
    /** The custom ingredient an old ingredient extends in place of the final Ingredient. */
    public static final String BASE = ROOT + "LegacyNeoCustomIngredient";
    static final String VALUE = ROOT + "LegacyNeoIngredientValue";
    static final String ITEM_VALUE = ROOT + "LegacyNeoItemValue";
    static final String TAG_VALUE = ROOT + "LegacyNeoTagValue";
    static final String COMPOUND = ROOT + "LegacyNeoCompoundIngredient";
    private static final String COMPOUND_OF = "([Lnet/minecraft/world/item/crafting/Ingredient;)Lnet/minecraft/world/item/crafting/Ingredient;";

    private static final String LEGACY_LOG = LegacyLog.class.getName().replace('.', '/');
    private static final ModConstructorHooks.Call WATCH =
            new ModConstructorHooks.Call(ModConstructorHooks.Position.HEAD, SERIALIZERS, "watch", "()V", List.of());
    private static final byte[] OLD_SERIALIZER_NAME = OLD_SERIALIZER.getBytes(StandardCharsets.ISO_8859_1);
    private static final byte[] SERIALIZER_NAME = SERIALIZER.getBytes(StandardCharsets.ISO_8859_1);
    private static final String OBJECT = "Ljava/lang/Object;";
    private static final String INGREDIENT_DESC = "L" + INGREDIENT + ";";

    private LegacyNeoIngredientBridge() {}

    /** Whether the target is NeoForge with the custom ingredient shape of 1.21.11 to 26.3. */
    public static boolean applies() {
        return applies(ClassResourceInspector::read);
    }

    static boolean applies(Function<String, ClassNode> host) {
        if (!McReflect.isNeoForge()) return false;
        ClassNode custom = host.apply(CUSTOM);
        if (custom == null) {
            return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, FIRST_CHECKED) >= 0;
        }
        // The rebuilt classes and CraftingHelper's stand-in name Identifier, which 1.21.11 renamed ResourceLocation to.
        return host.apply(IDENTIFIER) != null
                && custom.methods.stream().anyMatch(m -> m.name.equals("items") && m.desc.equals("()Ljava/util/stream/Stream;"));
    }

    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        if (!applies(host)) return;
        registerHelpers(t);
        RebuiltApiClasses.registerTree(t, BASE);
        // No NeoForge mod names Forge's serializer or AbstractIngredient, so every reference moves.
        t.registerClassRedirect(OLD_SERIALIZER, SERIALIZER);
        t.registerClassRedirect(OLD_ABSTRACT, BASE);
        // An old ingredient that extended Ingredient itself, which NeoForge made final, extends the same base.
        t.registerSuperclassRebaseSkippingMixins(INGREDIENT, BASE);
        // Forge's compound ingredient becomes a subclassable one on the same base. Its factory stays NeoForge's,
        // which ForgeNeoForgeApiBridge registers under the old name and this keeps under the new one.
        RebuiltApiClasses.registerTree(t, COMPOUND);
        t.registerClassRedirect(OLD_COMPOUND, COMPOUND);
        t.registerMethodRedirect(COMPOUND, "of", COMPOUND_OF, NEO_COMPOUND, "of", COMPOUND_OF);
        // 1.21.2 removed Ingredient.Value and its item and tag forms, which an old ingredient's values are built from.
        if (!hostHas(host, INGREDIENT + "$Value")) {
            for (String value : List.of(VALUE, ITEM_VALUE, TAG_VALUE)) RebuiltApiClasses.registerTree(t, value);
            t.registerClassRedirect(INGREDIENT + "$Value", VALUE);
            t.registerClassRedirect(INGREDIENT + "$ItemValue", ITEM_VALUE);
            t.registerClassRedirect(INGREDIENT + "$TagValue", TAG_VALUE);
        }
        // Each old @Mod constructor starts its jar's listener, before NeoForge registers ingredient types.
        ModConstructorHooks.register(t, "neoforge-legacy-ingredient-serializers", LegacyNeoIngredientBridge::plan);
        t.enablePostProcess(FLAG);
    }

    /** The rebuilt classes CraftingHelper's stand-in calls, and the log they write to. */
    static void registerHelpers(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, SERIALIZERS);
        SyntheticEmbedder.registerClassResource(t, LEGACY_LOG, LegacyLog.class);
    }

    // Offline with no host to read, the target is at least 1.21.11, which has no Ingredient.Value.
    private static boolean hostHas(Function<String, ClassNode> host, String name) {
        return host.apply(name) != null;
    }

    /** The listener start in each {@code @Mod} constructor of a jar that names the old serializer, or null. */
    static ModConstructorHooks.JarPlan plan(Map<String, byte[]> classes, Map<String, String> modIds) {
        for (byte[] original : classes.values()) {
            if (contains(original, OLD_SERIALIZER_NAME)) return (modClass, modId) -> List.of(WATCH);
        }
        return null;
    }

    /** Post-remap pass: retypes an old serializer's {@code Ingredient} bridge methods to the rebuilt interface's erasure. */
    public static byte[] apply(byte[] classBytes) {
        // The serializer's own ingredient is no longer an Ingredient, so javac's bridges for the old generic bound
        // must take and return Object, as the rebuilt interface declares them.
        if (classBytes == null || !contains(classBytes, SERIALIZER_NAME)) return classBytes;
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        if (node.interfaces == null || !node.interfaces.contains(SERIALIZER)) return classBytes;
        boolean changed = false;
        for (MethodNode method : node.methods) {
            String retyped = retyped(method.name, method.desc);
            if (retyped != null) {
                method.desc = retyped;
                method.signature = null;
                changed = true;
            }
            // A call to one of those methods on the class itself takes the new descriptor too.
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(node.name)) {
                    String target = retyped(call.name, call.desc);
                    if (target != null) {
                        call.desc = target;
                        changed = true;
                    }
                }
            }
        }
        if (!changed) return classBytes;
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    /** The old serializer method's descriptor with {@code Ingredient} as {@code Object}, or null when it is not one. */
    static String retyped(String name, String desc) {
        Type[] arguments = Type.getArgumentTypes(desc);
        Type returns = Type.getReturnType(desc);
        // parse(json or buffer) returning an Ingredient, and write(buffer, ingredient).
        boolean parse = name.equals("parse") && arguments.length == 1 && returns.getDescriptor().equals(INGREDIENT_DESC);
        boolean write = name.equals("write") && arguments.length == 2 && returns == Type.VOID_TYPE
                && arguments[1].getDescriptor().equals(INGREDIENT_DESC);
        return parse || write ? desc.replace(INGREDIENT_DESC, OBJECT) : null;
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
