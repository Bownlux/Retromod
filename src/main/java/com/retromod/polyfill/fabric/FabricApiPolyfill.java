/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux
 */
package com.retromod.polyfill.fabric;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.polyfill.PolyfillProvider;
import com.retromod.util.McReflect;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Polyfill for removed Fabric API classes.
 *
 * The Fabric API has deprecated and removed several builder and
 * registry classes across versions. This provider registers stub
 * implementations so older mods referencing these classes do not
 * crash with ClassNotFoundException at startup.
 *
 * Covered removals:
 * - FabricItemGroupBuilder (replaced by ItemGroup.Builder in newer Fabric API)
 * - FabricBlockEntityTypeBuilder (moved/renamed in newer Fabric API)
 * - BlockEntityRendererRegistry / EntityRendererRegistry (registration API changes)
 * - FabricDimensions (dimension API overhaul)
 * - MaterialFinder / RenderMaterial (rendering API changes)
 * - LootTableLoadingCallback (loot table API rework)
 * - FabricItemSettings (replaced by Item.Settings in newer Fabric API)
 * - FabricMineableTags (fabric-mining-level-api-v1 removed in 26.1)
 */
public class FabricApiPolyfill implements PolyfillProvider {

    @Override
    public String getName() {
        return "Fabric API Removed Classes";
    }

    @Override
    public String getCategory() {
        return "fabric_api";
    }

    @Override
    public String[] getRemovedClasses() {
        return new String[]{
            "net/fabricmc/fabric/api/itemgroup/v1/FabricItemGroupBuilder",
            "net/fabricmc/fabric/api/object/builder/v1/block/entity/FabricBlockEntityTypeBuilder",
            "net/fabricmc/fabric/api/client/rendering/v1/BlockEntityRendererRegistry",
            "net/fabricmc/fabric/api/client/rendering/v1/EntityRendererRegistry",
            "net/fabricmc/fabric/api/dimension/v1/FabricDimensions",
            "net/fabricmc/fabric/api/renderer/v1/material/MaterialFinder",
            "net/fabricmc/fabric/api/renderer/v1/material/RenderMaterial",
            "net/fabricmc/fabric/api/loot/v2/LootTableLoadingCallback",
            "net/fabricmc/fabric/api/item/v1/FabricItemSettings",
            // Removed in 26.1: fabric-mining-level-api-v1 deprecated and removed
            "net/fabricmc/fabric/api/mininglevel/v1/FabricMineableTags"
        };
    }

    @Override
    public String[] getPolyfillClasses() {
        // Stubs removed from net.fabricmc.* packages to avoid JPMS
        // split-package conflicts. Fabric API classes are handled via
        // class redirects to embedded shims in com.retromod.shim.api.fabric.embedded/
        return new String[]{
            "com.retromod.shim.api.fabric.embedded.FabricItemGroupBuilderShim",
            "com.retromod.shim.api.fabric.embedded.TextShim",
            "com.retromod.shim.api.fabric.embedded.ScreenEventsShim"
        };
    }

    @Override
    public void registerPolyfills(RetromodTransformer transformer) {
        // Register class redirects from removed Fabric API classes to our shims.
        // The bytecode transformer rewrites old mod references before loading.
        transformer.registerClassRedirect(
            "net/fabricmc/fabric/api/client/itemgroup/FabricItemGroupBuilder",
            "com/retromod/shim/api/fabric/embedded/FabricItemGroupBuilderShim"
        );
        // FabricItemSettings was the host's item settings with Fabric's extras, which the host's own class has now.
        if (itemSettingsRemoved()) {
            transformer.registerClassRedirect(FABRIC_ITEM_SETTINGS, hostItemSettings());
            registerItemSettingsBuilders(transformer, hostItemSettings());
        } else if (!forgeFamilyHost()) {
            // Fabric API for 1.19.3 to 1.20.4 keeps FabricItemSettings but dropped its group call with the old tabs.
            com.retromod.shim.common.LegacyItemCategoryBridge.registerFabricItemSettings(transformer, null);
        }

        // FabricMineableTags: generate class with ASM (needs TagKey-typed fields
        // that can't be compiled from Java source since MC isn't on the classpath).
        // NO class redirect needed: the synthetic class uses the original class name.
        byte[] mineableTagsBytes = generateFabricMineableTagsClass();
        transformer.registerSyntheticClass(
            "net/fabricmc/fabric/api/mininglevel/v1/FabricMineableTags",
            mineableTagsBytes);

        for (String cls : getPolyfillClasses()) {
            transformer.registerEmbeddedShim(cls);
        }
    }

    static final String FABRIC_ITEM_SETTINGS = "net/fabricmc/fabric/api/item/v1/FabricItemSettings";
    /** Whether Retromod translates for Forge or NeoForge, whose mods never name FabricItemSettings. */
    private static boolean forgeFamilyHost() {
        return McReflect.isNeoForge() || McReflect.isForge() || McReflect.isForgeTarget();
    }

    /** A Fabric API item class every version ships, which shows whether Fabric API can be read at all. */
    private static final String FABRIC_ITEM = "net/fabricmc/fabric/api/item/v1/FabricItem";

    /** Whether the installed Fabric API lacks FabricItemSettings; with none to read, whether the target is 1.20.5 or newer. */
    static boolean itemSettingsRemoved() {
        // Fabric API for 1.20.5 and newer has no FabricItemSettings, and 1.20.4's has; offline only the version tells.
        if (!ClassResourceInspector.exists(FABRIC_ITEM)) {
            return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "1.20.5") >= 0;
        }
        return !ClassResourceInspector.exists(FABRIC_ITEM_SETTINGS);
    }

    /** FabricItemSettings' own builder methods, which kept their Yarn names: name, parameters, intermediary and Mojang host name. */
    static final String[][] ITEM_SETTINGS_BUILDERS = {
            {"maxCount", "I", "I", "method_7889", "stacksTo"},
            {"maxDamage", "I", "I", "method_7895", "durability"},
            {"recipeRemainder", "Lnet/minecraft/class_1792;", "Lnet/minecraft/world/item/Item;", "method_7896", "craftRemainder"},
            {"rarity", "Lnet/minecraft/class_1814;", "Lnet/minecraft/world/item/Rarity;", "method_7894", "rarity"},
            {"fireproof", "", "", "method_24359", "fireResistant"},
            {"food", "Lnet/minecraft/class_4174;", "Lnet/minecraft/world/food/FoodProperties;", "method_19265", "food"},
            {"requires", "[Lnet/minecraft/class_7696;", "[Lnet/minecraft/world/flag/FeatureFlag;", "method_45434", "requiredFeatures"},
    };

    /** Sends each builder call, which names the host settings once the class is redirected, to the host's method. */
    static void registerItemSettingsBuilders(RetromodTransformer transformer, String settings) {
        boolean intermediary = settings.startsWith("net/minecraft/class_");
        for (String[] builder : ITEM_SETTINGS_BUILDERS) {
            String desc = "(" + (intermediary ? builder[1] : builder[2]) + ")L" + settings + ";";
            String hostName = intermediary ? builder[3] : builder[4];
            // Rarity and food kept their names under Mojang's mappings, so those calls link as written.
            if (!hostName.equals(builder[0])) transformer.registerMethodRedirect(settings, builder[0], desc, settings, hostName, desc);
        }
        // Fabric API's group and durability calls go to the old creative tab bridge, where the host's shim registered it.
        com.retromod.shim.common.LegacyItemCategoryBridge.registerFabricItemSettings(transformer, settings);
    }

    /** The host's item settings class: intermediary on a Fabric host before 26.1, Mojang everywhere else. */
    static String hostItemSettings() {
        boolean forgeFamily = McReflect.isForge() || McReflect.isNeoForge() || McReflect.isForgeTarget();
        boolean intermediary = !forgeFamily && !RetromodVersion.isUnobfuscatedTarget(RetromodVersion.TARGET_MC_VERSION);
        return intermediary ? "net/minecraft/class_1792$class_1793" : "net/minecraft/world/item/Item$Properties";
    }

    /**
     * Generate the FabricMineableTags class using ASM.
     *
     * This class has public static final TagKey<Block> fields for each mineable tag.
     * We must generate it with ASM because the field type (TagKey) is an MC class
     * not available at compile time.
     *
     * The static initializer creates each TagKey via:
     *   TagKey.create(Registries.BLOCK, Identifier.of(namespace, path))
     */
    private static byte[] generateFabricMineableTagsClass() {
        String className = "net/fabricmc/fabric/api/mininglevel/v1/FabricMineableTags";
        String tagKeyDesc = "Lnet/minecraft/tags/TagKey;";
        String tagKeyInternal = "net/minecraft/tags/TagKey";
        String resourceKeyInternal = "net/minecraft/resources/ResourceKey";
        String identifierInternal = "net/minecraft/resources/Identifier";
        String registriesInternal = "net/minecraft/core/registries/Registries";

        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER,
            className, null, "java/lang/Object", null);

        // Tag fields: SWORD_MINEABLE, AXE_MINEABLE, HOE_MINEABLE, etc.
        String[][] tags = {
            {"SWORD_MINEABLE",   "minecraft", "mineable/sword"},
            {"AXE_MINEABLE",     "minecraft", "mineable/axe"},
            {"HOE_MINEABLE",     "minecraft", "mineable/hoe"},
            {"PICKAXE_MINEABLE", "minecraft", "mineable/pickaxe"},
            {"SHOVEL_MINEABLE",  "minecraft", "mineable/shovel"},
            {"SHEARS_MINEABLE",  "fabric",    "mineable/shears"},
        };

        for (String[] tag : tags) {
            cw.visitField(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                tag[0], tagKeyDesc, null, null
            ).visitEnd();
        }

        // Static initializer: create TagKey instances
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
        mv.visitCode();

        for (String[] tag : tags) {
            // Registries.BLOCK (ResourceKey<Registry<Block>>)
            mv.visitFieldInsn(Opcodes.GETSTATIC, registriesInternal, "BLOCK",
                "L" + resourceKeyInternal + ";");

            // Identifier.fromNamespaceAndPath(namespace, path)
            mv.visitLdcInsn(tag[1]);  // namespace
            mv.visitLdcInsn(tag[2]);  // path
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, identifierInternal, "fromNamespaceAndPath",
                "(Ljava/lang/String;Ljava/lang/String;)L" + identifierInternal + ";", false);

            // TagKey.create(ResourceKey, Identifier) -> TagKey
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, tagKeyInternal, "create",
                "(L" + resourceKeyInternal + ";L" + identifierInternal + ";)L" + tagKeyInternal + ";",
                false);

            // Store to static field
            mv.visitFieldInsn(Opcodes.PUTSTATIC, className, tag[0], tagKeyDesc);
        }

        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(3, 0);
        mv.visitEnd();

        // Default constructor
        MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PRIVATE, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(1, 1);
        ctor.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }
}
