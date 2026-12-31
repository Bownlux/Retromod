/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/** Bridges the small members 26.2 removed or reshaped, for mods built for 26.1 or older. */
public final class Legacy262MemberBridge {

    static final String HELPER = "com/retromod/generated/Legacy262Members";
    static final String I18N = "net/minecraft/client/resources/language/I18n";
    static final String LANGUAGE = "net/minecraft/locale/Language";
    static final String EXISTS_DESC = "(Ljava/lang/String;)Z";
    static final String SURFACE_RULES = "net/minecraft/world/level/levelgen/SurfaceRules";
    static final String SURFACE_CONTEXT = SURFACE_RULES + "$Context";
    static final String OLD_IS_BIOME = "([Lnet/minecraft/resources/ResourceKey;)L" + SURFACE_RULES + "$ConditionSource;";
    static final String MATERIAL_RULES = "net/minecraft/world/level/levelgen/material/MaterialRules";
    static final String RULES_HELPER = RebuiltApiClasses.ROOT + "minecraft/world/level/levelgen/LegacySurfaceRules";
    static final String SYSTEM_REPORT = "net/minecraft/SystemReport";
    static final String CRASH_DETAIL = "net/minecraft/CrashReportDetail";
    static final String SUPPLIER_DETAIL = "(Ljava/lang/String;Ljava/util/function/Supplier;)V";
    static final String HOST_DETAIL = "(Ljava/lang/String;L" + CRASH_DETAIL + ";)V";
    static final String SPRITE_BUTTON = "net/minecraft/client/gui/components/SpriteIconButton";
    static final String SPRITE_BUILDER = SPRITE_BUTTON + "$Builder";
    static final String SPRITE_BUILDER_ARGS = "(Lnet/minecraft/network/chat/Component;"
            + "Lnet/minecraft/client/gui/components/Button$OnPress;Z)";
    static final String WORLD_PRESETS = "net/minecraft/world/level/levelgen/presets/WorldPresets";
    static final String FLAT_DIMENSIONS = "(Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/world/level/levelgen/WorldDimensions;";
    static final String PRESETS_HELPER = RebuiltApiClasses.ROOT + "minecraft/world/level/levelgen/presets/LegacyWorldPresets";
    static final String ENTITY_TYPE = "net/minecraft/world/entity/EntityType";
    static final String CREATE_BY_REASON = "(Lnet/minecraft/world/level/storage/ValueInput;Lnet/minecraft/world/level/Level;"
            + "Lnet/minecraft/world/entity/EntitySpawnReason;)Ljava/util/Optional;";
    static final String SPAWN_REASONS = RebuiltApiClasses.ROOT + "minecraft/world/entity/LegacyEntitySpawnReasons";
    static final String LOAD_BY_REASON = "(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/world/level/Level;"
            + "Lnet/minecraft/world/entity/EntitySpawnReason;Lnet/minecraft/world/entity/EntityProcessor;)"
            + "Lnet/minecraft/world/entity/Entity;";
    static final String SETUP_BUILDER = "net/minecraft/client/renderer/rendertype/RenderSetup$RenderSetupBuilder";
    static final String SETUPS = RebuiltApiClasses.ROOT + "minecraft/client/renderer/rendertype/LegacyRenderSetups";
    static final String MINECRAFT = "net/minecraft/client/Minecraft";
    static final String FONTS = RebuiltApiClasses.ROOT + "minecraft/client/LegacyFonts";
    static final String FONT_ID = "Lnet/minecraft/resources/Identifier;";

    private Legacy262MemberBridge() {}

    /** Registers a bridge for each member this host lost. */
    public static void register(RetromodTransformer transformer) {
        if (lostI18nExists()) registerRedirects(transformer);
        ClassNode materialRules = ClassResourceInspector.read(MATERIAL_RULES);
        if (surfaceRulesTakeLookup(ClassResourceInspector.read(SURFACE_RULES), materialRules)) registerSurfaceRules(transformer);
        if (lostSupplierDetail(ClassResourceInspector.read(SYSTEM_REPORT))) registerSystemReport(transformer);
        if (privateSpriteBuilder(ClassResourceInspector.read(SPRITE_BUILDER))) registerSpriteBuilder(transformer);
        if (lostMember(ClassResourceInspector.read(WORLD_PRESETS), "createFlatWorldDimensions", FLAT_DIMENSIONS)) {
            registerFlatPreset(transformer);
        }
        ClassNode entityType = ClassResourceInspector.read(ENTITY_TYPE);
        if (lostMember(entityType, "create", CREATE_BY_REASON)) registerCreateByReason(transformer);
        if (lostMember(entityType, "loadEntityRecursive", LOAD_BY_REASON)) registerLoadByReason(transformer);
        if (lostMember(ClassResourceInspector.read(SETUP_BUILDER), "bufferSize", "(I)L" + SETUP_BUILDER + ";")) {
            registerBufferSize(transformer);
        }
        if (lostFontIds(ClassResourceInspector.read(MINECRAFT))) registerFontIds(transformer);
    }

    /** {@code Minecraft.UNIFORM_FONT} and {@code ALT_FONT}; Patchouli styles its book text with the uniform font. */
    static void registerFontIds(RetromodTransformer transformer) {
        RebuiltApiClasses.registerTree(transformer, FONTS);
        transformer.registerStaticFieldBridge(MINECRAFT, "UNIFORM_FONT", FONTS, "uniformFont", "()" + FONT_ID, null, null);
        transformer.registerStaticFieldBridge(MINECRAFT, "ALT_FONT", FONTS, "altFont", "()" + FONT_ID, null, null);
    }

    /** Whether the host's {@code Minecraft} lost the font ids; offline, and on a server without the client class, the version decides. */
    static boolean lostFontIds(ClassNode minecraft) {
        if (minecraft == null) return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "26.2") >= 0;
        return minecraft.fields.stream().noneMatch(field -> field.name.equals("UNIFORM_FONT"));
    }

    /** {@code WorldPresets.createFlatWorldDimensions(registries)}; Konkrete passes it on as a method reference. */
    static void registerFlatPreset(RetromodTransformer transformer) {
        RebuiltApiClasses.registerTree(transformer, PRESETS_HELPER);
        transformer.registerMethodRedirect(WORLD_PRESETS, "createFlatWorldDimensions", FLAT_DIMENSIONS, PRESETS_HELPER,
                "createFlatWorldDimensions", FLAT_DIMENSIONS);
    }

    /** {@code EntityType.create(input, level, reason)}, which 26.2 gave a spawn request; Carry On places a carried entity with it. */
    static void registerCreateByReason(RetromodTransformer transformer) {
        RebuiltApiClasses.registerTree(transformer, SPAWN_REASONS);
        transformer.registerMethodRedirect(ENTITY_TYPE, "create", CREATE_BY_REASON, SPAWN_REASONS, "create", CREATE_BY_REASON);
    }

    /** {@code EntityType.loadEntityRecursive(tag, level, reason, processor)}; Collective loads a schematic's entities with it. */
    static void registerLoadByReason(RetromodTransformer transformer) {
        RebuiltApiClasses.registerTree(transformer, SPAWN_REASONS);
        transformer.registerMethodRedirect(ENTITY_TYPE, "loadEntityRecursive", LOAD_BY_REASON, SPAWN_REASONS, "loadEntityRecursive",
                LOAD_BY_REASON);
    }

    /** {@code RenderSetupBuilder.bufferSize(size)}, which 26.2 dropped; Veinminer sets one on its highlight render type. */
    static void registerBufferSize(RetromodTransformer transformer) {
        RebuiltApiClasses.registerTree(transformer, SETUPS);
        String builder = "L" + SETUP_BUILDER + ";";
        transformer.registerMethodRedirect(SETUP_BUILDER, "bufferSize", "(I)" + builder, SETUPS, "bufferSize",
                "(" + builder + "I)" + builder, true);
    }

    /** Whether the host class lacks the member; offline the version decides. */
    static boolean lostMember(ClassNode owner, String name, String desc) {
        if (owner == null) return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "26.2") >= 0;
        for (MethodNode method : owner.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return false;
        }
        return true;
    }

    /** {@code new SpriteIconButton.Builder(message, onPress, iconOnly)}, whose constructor 26.2 made private. */
    static void registerSpriteBuilder(RetromodTransformer transformer) {
        // A settings screen that adds an icon button that way failed with IllegalAccessError when it opened.
        transformer.registerConstructorRedirect(SPRITE_BUILDER, SPRITE_BUILDER_ARGS + "V", SPRITE_BUTTON, "builder",
                SPRITE_BUILDER_ARGS + "L" + SPRITE_BUILDER + ";");
    }

    /** Whether the host's icon button builder constructor is no longer public; offline the version decides. */
    static boolean privateSpriteBuilder(ClassNode builder) {
        if (builder == null) return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "26.2") >= 0;
        for (MethodNode method : builder.methods) {
            if (method.name.equals("<init>") && method.desc.equals(SPRITE_BUILDER_ARGS + "V")) {
                return (method.access & Opcodes.ACC_PUBLIC) == 0;
            }
        }
        return false;
    }

    /** Unconditional registration for transform-shape tests. */
    static void registerRedirects(RetromodTransformer transformer) {
        transformer.registerSyntheticClass(HELPER, generateHelper());
        // I18n.exists(key) went away with I18n's own copy of the language. Tooltip and config
        // screens call it to decide whether a translation is there before showing it.
        transformer.registerMethodRedirect(I18N, "exists", EXISTS_DESC, HELPER, "exists", EXISTS_DESC);
    }

    /** 26.2's surface rule members: {@code isBiome(keys)} and the context's biome supplier. */
    static void registerSurfaceRules(RetromodTransformer transformer) {
        // isBiome took the biome lookup. Biomes O' Plenty builds its rules while blocks register and
        // TerraBlender while a world generates, so the rebuilt condition keeps the keys and finds the
        // holders in each world it is applied in.
        RebuiltApiClasses.registerTree(transformer, RULES_HELPER);
        transformer.registerMethodRedirect(SURFACE_RULES, "isBiome", OLD_IS_BIOME, RULES_HELPER, "isBiome", OLD_IS_BIOME);
        // The context's biome supplier became a holder that getBiome() fills in. Only the old Supplier
        // read is rewritten; the field was private, so nothing wrote it.
        transformer.registerExactFieldRedirect(SURFACE_CONTEXT, "biome", "Ljava/util/function/Supplier;",
                RULES_HELPER, "biome", "(Ljava/lang/Object;)Ljava/util/function/Supplier;");
    }

    /** {@code SystemReport.setDetail(name, supplier)}, which 26.2 replaced with a crash report detail form. */
    static void registerSystemReport(RetromodTransformer transformer) {
        // Patchouli adds a line to every system report this way, so the missing method hid the report's own error.
        transformer.registerSyntheticClass(HELPER, generateHelper());
        transformer.registerMethodRedirect(SYSTEM_REPORT, "setDetail", SUPPLIER_DETAIL, HELPER, "setDetail",
                "(L" + SYSTEM_REPORT + ";" + SUPPLIER_DETAIL.substring(1), true);
    }

    /** Whether the host has 26.2's surface rules, whose isBiome takes a lookup; offline, a 26.2 target. */
    static boolean surfaceRulesTakeLookup(ClassNode rules, ClassNode materialRules) {
        // 26.3 replaced surface rules with material rules, which this bridge does not reach.
        if (rules == null && materialRules != null) return false;
        if (rules == null) {
            return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "26.2") >= 0
                    && RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "26.3") < 0;
        }
        for (MethodNode method : rules.methods) {
            if (method.name.equals("isBiome") && method.desc.equals(OLD_IS_BIOME)) return false;
        }
        return true;
    }

    /** Whether the host's {@code SystemReport} lost {@code setDetail(String, Supplier)}; offline the version decides. */
    static boolean lostSupplierDetail(ClassNode report) {
        if (report == null) return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "26.2") >= 0;
        for (MethodNode method : report.methods) {
            if (method.name.equals("setDetail") && method.desc.equals(SUPPLIER_DETAIL)) return false;
        }
        return true;
    }

    /** Whether the host's {@code I18n} no longer has {@code exists(String)}. */
    static boolean lostI18nExists() {
        ClassNode i18n = ClassResourceInspector.read(I18N);
        // Offline the host classes are not readable, so the host version decides.
        if (i18n == null) return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "26.2") >= 0;
        return lostI18nExists(i18n);
    }

    static boolean lostI18nExists(ClassNode i18n) {
        for (MethodNode method : i18n.methods) {
            if (method.name.equals("exists") && method.desc.equals(EXISTS_DESC)) return false;
        }
        return true;
    }

    /** {@code exists(key)}, and {@code setDetail(report, name, supplier)}, which hands the host the supplier as a detail. */
    static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, HELPER, null,
                "java/lang/Object", null);
        // I18n read the language the client installed, which Language.getInstance() returns too.
        MethodVisitor exists = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "exists", EXISTS_DESC,
                null, null);
        exists.visitCode();
        exists.visitMethodInsn(Opcodes.INVOKESTATIC, LANGUAGE, "getInstance", "()L" + LANGUAGE + ";", false);
        exists.visitVarInsn(Opcodes.ALOAD, 0);
        exists.visitMethodInsn(Opcodes.INVOKEVIRTUAL, LANGUAGE, "has", EXISTS_DESC, false);
        exists.visitInsn(Opcodes.IRETURN);
        exists.visitMaxs(0, 0);
        exists.visitEnd();
        // The host reads the detail at once and records a failure in place of the value, as the
        // old method read the supplier at once and wrote ERR when it threw.
        MethodVisitor detail = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "setDetail",
                "(L" + SYSTEM_REPORT + ";" + SUPPLIER_DETAIL.substring(1), null, null);
        detail.visitCode();
        detail.visitVarInsn(Opcodes.ALOAD, 0);
        detail.visitVarInsn(Opcodes.ALOAD, 1);
        detail.visitVarInsn(Opcodes.ALOAD, 2);
        Type call = Type.getMethodType("()Ljava/lang/Object;");
        detail.visitInvokeDynamicInsn("call", "(Ljava/util/function/Supplier;)L" + CRASH_DETAIL + ";",
                new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                                + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                                + "Ljava/lang/invoke/CallSite;", false),
                call, new Handle(Opcodes.H_INVOKEINTERFACE, "java/util/function/Supplier", "get",
                        "()Ljava/lang/Object;", true), call);
        detail.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SYSTEM_REPORT, "setDetail", HOST_DETAIL, false);
        detail.visitInsn(Opcodes.RETURN);
        detail.visitMaxs(0, 0);
        detail.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
