/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.util.SafeClassWriter;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Gives old particle classes the particle group and quad layer that 1.21.9 made abstract, and keeps old render types loading. */
public final class LegacyParticleRenderTypeAdapter {

    private LegacyParticleRenderTypeAdapter() {}

    static final String RENDER_TYPE = "net/minecraft/client/particle/ParticleRenderType";
    static final String RENDER_TYPE_DESC = "L" + RENDER_TYPE + ";";
    static final String SINGLE_QUAD = "net/minecraft/client/particle/SingleQuadParticle";
    static final String LAYER = SINGLE_QUAD + "$Layer";
    static final String LAYER_DESC = "L" + LAYER + ";";
    public static final String POLY = "com/retromod/polyfill/minecraft/RetroParticleCompat";
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";

    /** The particle classes and members a host names, in Mojang or Fabric intermediary names. */
    record Names(String particle, String quad, String rising, String waterDrop, String portal, String oldSheetParticle,
                 String renderType, String layer,
                 String sprite, String spriteField, String getGroup, String getLayer, String pickSprite,
                 String singleQuads, String noRender, String level, String spriteSet, String firstSprite,
                 String spriteAt, List<String> colorFields, String setColor, String setAlpha,
                 Map<String, String> oldConstants) {

        static final Names MOJANG = new Names("net/minecraft/client/particle/Particle", SINGLE_QUAD,
                "net/minecraft/client/particle/RisingParticle", "net/minecraft/client/particle/WaterDropParticle",
                "net/minecraft/client/particle/PortalParticle", "net/minecraft/client/particle/TextureSheetParticle", RENDER_TYPE, LAYER,
                "net/minecraft/client/renderer/texture/TextureAtlasSprite", "sprite", "getGroup", "getLayer", "pickSprite",
                "SINGLE_QUADS", "NO_RENDER", "net/minecraft/client/multiplayer/ClientLevel",
                "net/minecraft/client/particle/SpriteSet", "first", "get",
                List.of("rCol", "gCol", "bCol", "alpha", "roll", "oRoll"), "setColor", "setAlpha",
                Map.of("TERRAIN_SHEET", "SINGLE_QUADS", "PARTICLE_SHEET_OPAQUE", "SINGLE_QUADS",
                        "PARTICLE_SHEET_TRANSLUCENT", "SINGLE_QUADS", "PARTICLE_SHEET_LIT", "SINGLE_QUADS",
                        "CUSTOM", "ITEM_PICKUP"));

        // Fabric's ids: class_703 Particle, class_3940 SingleQuadParticle, class_4955 RisingParticle, class_740
        // WaterDropParticle, class_709 PortalParticle, class_4003 TextureSheetParticle, class_3999 ParticleRenderType.
        static final Names INTERMEDIARY = new Names("net/minecraft/class_703", "net/minecraft/class_3940",
                "net/minecraft/class_4955", "net/minecraft/class_740", "net/minecraft/class_709", "net/minecraft/class_4003", "net/minecraft/class_3999", "net/minecraft/class_3940$class_11941",
                "net/minecraft/class_1058", "field_62632", "method_74274", "method_74255", "method_18140",
                "field_62622", "field_17832", "net/minecraft/class_638", "net/minecraft/class_4002",
                "method_74304", "method_18138",
                List.of("field_62633", "field_62634", "field_62635", "field_62636", "field_62637", "field_62638"),
                "method_74305", "method_74308",
                Map.of("field_17827", "field_62622", "field_17828", "field_62622", "field_17829", "field_62622",
                        "field_17830", "field_62622", "field_17831", "field_62623"));

        String renderTypeDesc() {
            return "L" + renderType + ";";
        }

        String layerDesc() {
            return "L" + layer + ";";
        }

        String spriteDesc() {
            return "L" + sprite + ";";
        }
    }

    /** Where the host stands on the 1.21.9 particle rework, which decides the names and layers the added methods use. */
    public enum Host {
        // NeoForge and Forge on 1.21.9 to 1.21.11: Mojang names, layers TERRAIN, OPAQUE and TRANSLUCENT, no Layer.bySprite.
        MOJANG_1_21_9(Names.MOJANG, "TERRAIN", "OPAQUE", "TRANSLUCENT"),
        // Fabric on 1.21.9 to 1.21.11 runs intermediary names for the same layers.
        INTERMEDIARY_1_21_9(Names.INTERMEDIARY, "field_62639", "field_62640", "field_62641"),
        // 26.1 and newer on every loader: Layer.bySprite picks the atlas and translucency from the sprite.
        MOJANG_26_1(Names.MOJANG, null, "OPAQUE", "TRANSLUCENT");

        final Names names;
        final String terrainLayer;
        final String opaqueLayer;
        final String translucentLayer;

        Host(Names names, String terrainLayer, String opaqueLayer, String translucentLayer) {
            this.names = names;
            this.terrainLayer = terrainLayer;
            this.opaqueLayer = opaqueLayer;
            this.translucentLayer = translucentLayer;
        }

        /** The post-process flag that turns the class repair on for this host. */
        public String flag() {
            return "particle-groups:" + name();
        }

        boolean bySprite() {
            return terrainLayer == null;
        }
    }

    /** What an old particle's own render type asked for, weakest first: a stronger read wins where branches differ. */
    public enum OldSheet { NO_RENDER, CUSTOM, OPAQUE, TERRAIN, TRANSLUCENT }

    /** Old render type constants in every naming a mod may carry: Mojang, Fabric intermediary and Forge SRG. */
    private static final Map<String, OldSheet> OLD_SHEET_NAMES = Map.ofEntries(
            Map.entry("TERRAIN_SHEET", OldSheet.TERRAIN), Map.entry("field_17827", OldSheet.TERRAIN),
            Map.entry("f_107429_", OldSheet.TERRAIN), Map.entry("field_217601_a", OldSheet.TERRAIN),
            Map.entry("PARTICLE_SHEET_OPAQUE", OldSheet.OPAQUE), Map.entry("field_17828", OldSheet.OPAQUE),
            Map.entry("f_107430_", OldSheet.OPAQUE), Map.entry("field_217602_b", OldSheet.OPAQUE),
            Map.entry("PARTICLE_SHEET_TRANSLUCENT", OldSheet.TRANSLUCENT), Map.entry("field_17829", OldSheet.TRANSLUCENT),
            Map.entry("f_107431_", OldSheet.TRANSLUCENT), Map.entry("field_217603_c", OldSheet.TRANSLUCENT),
            Map.entry("PARTICLE_SHEET_LIT", OldSheet.OPAQUE), Map.entry("field_17830", OldSheet.OPAQUE),
            Map.entry("f_107432_", OldSheet.OPAQUE), Map.entry("field_217604_d", OldSheet.OPAQUE),
            Map.entry("CUSTOM", OldSheet.CUSTOM), Map.entry("field_17831", OldSheet.CUSTOM),
            Map.entry("f_107433_", OldSheet.CUSTOM), Map.entry("field_217605_e", OldSheet.CUSTOM),
            Map.entry("NO_RENDER", OldSheet.NO_RENDER), Map.entry("field_17832", OldSheet.NO_RENDER),
            Map.entry("f_107434_", OldSheet.NO_RENDER), Map.entry("field_217606_f", OldSheet.NO_RENDER));
    private static final Set<String> OLD_RENDER_TYPE_DESCS = Set.of(RENDER_TYPE_DESC, "Lnet/minecraft/class_3999;");

    /** Intermediary ids 1.21.9 gave the members it moved from Particle and TextureSheetParticle to SingleQuadParticle. */
    private static final Map<String, String> MOVED_INTERMEDIARY_FIELDS = Map.of(
            "field_3861", "field_62633", "field_3842", "field_62634", "field_3859", "field_62635",
            "field_3841", "field_62636", "field_3839", "field_62637", "field_3857", "field_62638",
            "field_17886", "field_62632");
    private static final Map<String, String> MOVED_INTERMEDIARY_METHODS = Map.of(
            "method_3084(FFF)V", "method_74305", "method_3083(F)V", "method_74308",
            "method_18141(Lnet/minecraft/class_1058;)V", "method_74307",
            "method_18142(Lnet/minecraft/class_4002;)V", "method_74306");

    // A class can read a moved member through a mod's own particle base and name no particle class at all.
    private static final List<byte[]> MOVED_ID_MARKERS = java.util.stream.Stream.concat(MOVED_INTERMEDIARY_FIELDS.keySet().stream(),
                    MOVED_INTERMEDIARY_METHODS.keySet().stream().map(method -> method.substring(0, method.indexOf('('))))
            .map(id -> id.getBytes(StandardCharsets.UTF_8)).toList();

    // Every Mojang-named particle class lives in one package; Fabric's intermediary ids are listed one by one.
    private static final List<byte[]> MARKERS = java.util.stream.Stream.of("net/minecraft/client/particle/",
                    "net/minecraft/class_703", "net/minecraft/class_3940", "net/minecraft/class_4955",
                    "net/minecraft/class_3999", "net/minecraft/class_4002")
            .map(marker -> marker.getBytes(StandardCharsets.UTF_8)).toList();

    /** Registers the 26.1 constant redirects. The class repair runs from the transformer's post pass. */
    public static void register(RetromodTransformer transformer) {
        registerConstants(transformer, Names.MOJANG);
    }

    /** Sends each removed render type constant to the group that takes its particles now. */
    static void registerConstants(RetromodTransformer transformer, Names names) {
        // CUSTOM goes to ITEM_PICKUP, the first custom-drawn group in the render order, so a mod that
        // inserts its own type next to CUSTOM still finds an anchor (NexusLib does, in a static-init mixin).
        String desc = names.renderTypeDesc();
        names.oldConstants().forEach((oldName, newName) ->
                transformer.registerFieldRedirect(names.renderType(), oldName, desc, names.renderType(), newName, desc));
    }

    /** Registers the 1.21.9 particle rework for one host shape; the class repair then runs from the transformer's post pass. */
    public static void registerRework(RetromodTransformer transformer, Host host) {
        Names names = host.names;
        Common_1_21_11_to_26_1_ClassMoves.ensureSyntheticRegistered(transformer, POLY);
        // TextureSheetParticle went into SingleQuadParticle, which has the same fields and helpers.
        transformer.registerSuperclassRebase(names.oldSheetParticle(), names.quad());
        transformer.registerClassRedirect(names.oldSheetParticle(), names.quad());
        String level = "L" + names.level() + ";";
        for (String owner : new String[]{names.oldSheetParticle(), names.quad()}) {
            // The constructors gained a trailing sprite. The old flow set it afterwards, so a subclass passes none.
            transformer.registerSuperConstructorRedirect(owner,
                    "(" + level + "DDD)V", "(" + level + "DDD" + names.spriteDesc() + ")V");
            transformer.registerSuperConstructorRedirect(owner,
                    "(" + level + "DDDDDD)V", "(" + level + "DDDDDD" + names.spriteDesc() + ")V");
            // pickSprite did not survive. A provider names the particle's own class, as Lootr's chest particles do.
            transformer.registerInheritedMethodRedirect(owner, names.pickSprite(), "(L" + names.spriteSet() + ";)V",
                    POLY, "pickSprite", "(Ljava/lang/Object;Ljava/lang/Object;)V");
        }
        // RisingParticle, the one vanilla quad base that leaves the layer abstract, and the other quad bases a mod can
        // extend took their sprite when built as well.
        for (String[] base : new String[][]{{names.rising(), "DDDDDD"}, {names.waterDrop(), "DDD"}, {names.portal(), "DDDDDD"}}) {
            transformer.registerSuperConstructorRedirect(base[0],
                    "(" + level + base[1] + ")V", "(" + level + base[1] + names.spriteDesc() + ")V");
        }
        // Particle's color and alpha setters moved to SingleQuadParticle, so a call that names Particle, as on a provider's
        // result, reaches the particle's own setter. A super call in an override keeps its INVOKESPECIAL, or it would loop.
        boolean intermediary = names == Names.INTERMEDIARY;
        transformer.registerWrappingMethodRedirect(names.particle(), intermediary ? "method_3084" : "setColor", "(FFF)V",
                POLY, "setColor", "(Ljava/lang/Object;FFF)V");
        transformer.registerWrappingMethodRedirect(names.particle(), intermediary ? "method_3083" : "setAlpha", "(F)V",
                POLY, "setAlpha", "(Ljava/lang/Object;F)V");
        registerConstants(transformer, names);
        transformer.enablePostProcess(host.flag());
    }

    /** The newest particle rework whose post-process flag is on, or null where none is. */
    public static Host registeredHost(java.util.function.Predicate<String> enabled) {
        for (int i = Host.values().length - 1; i >= 0; i--) {
            if (enabled.test(Host.values()[i].flag())) return Host.values()[i];
        }
        return null;
    }

    /** Reads which sheet an old particle's own render type method returned, before any pass rewrites its constant; null when it has none. */
    public static OldSheet oldSheet(byte[] originalBytes) {
        if (originalBytes == null || !mentionsAny(originalBytes)) return null;
        ClassNode cn = new ClassNode();
        try {
            new ClassReader(originalBytes).accept(cn, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        } catch (RuntimeException unreadable) {
            return null;
        }
        OldSheet found = null;
        for (MethodNode method : cn.methods) {
            // getRenderType() in any naming: an instance method with no arguments that returns the old type.
            if ((method.access & Opcodes.ACC_STATIC) != 0 || method.instructions == null
                    || !method.desc.startsWith("()") || !OLD_RENDER_TYPE_DESCS.contains(method.desc.substring(2))) {
                continue;
            }
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof FieldInsnNode read && read.getOpcode() == Opcodes.GETSTATIC
                        && OLD_RENDER_TYPE_DESCS.contains(read.desc)) {
                    OldSheet sheet = OLD_SHEET_NAMES.get(read.name);
                    if (sheet != null && (found == null || sheet.compareTo(found) > 0)) found = sheet;
                }
            }
        }
        return found;
    }

    /** The 26.1 repair, for callers that only know that shape. */
    public static byte[] apply(byte[] classBytes) {
        return apply(classBytes, Host.MOJANG_26_1, null);
    }

    /** Repairs one class for the host's shape; returns the same array when nothing in it needed a repair. */
    public static byte[] apply(byte[] classBytes, Host host, OldSheet oldSheet) {
        if (classBytes == null || host == null) return classBytes;
        boolean movedIds = host == Host.INTERMEDIARY_1_21_9 && mentionsAny(classBytes, MOVED_ID_MARKERS);
        if (!movedIds && !mentionsAny(classBytes)) return classBytes;
        ClassNode cn = new ClassNode();
        try {
            new ClassReader(classBytes).accept(cn, 0);
        } catch (RuntimeException unreadable) {
            return classBytes;
        }
        Names names = host.names;

        // A class may not implement the final record the old interface became; it would fail to load.
        boolean changed = cn.interfaces.remove(names.renderType());
        for (MethodNode method : cn.methods) {
            changed |= wrapLegacyConstruction(method, names);
            if (host == Host.INTERMEDIARY_1_21_9) changed |= renameMovedMembers(method, names.particle());
        }
        // A mixin's methods merge into its target, which has its own group and layer.
        if (!isMixin(cn)) {
            if (host == Host.INTERMEDIARY_1_21_9) changed |= renameMovedOverrides(cn);
            // Before the group is added, since a particle that names its own group is left as it is.
            changed |= addMovedColorMembers(cn, names);
            changed |= addMissingGroup(cn, names, oldSheet);
            changed |= addMissingLayer(cn, host, oldSheet);
            changed |= addMissingFirstSprite(cn, names);
        }
        if (!changed) return classBytes;

        try {
            SafeClassWriter cw = new SafeClassWriter(new ClassReader(classBytes),
                    ClassWriter.COMPUTE_FRAMES);
            cn.accept(cw);
            return cw.toByteArray();
        } catch (RuntimeException failed) {
            return classBytes; // never ship a half-rewritten class
        }
    }

    /** Converts a freshly built legacy implementation into a render type record. */
    private static boolean wrapLegacyConstruction(MethodNode method, Names names) {
        if (method.instructions == null) return false;
        // Nothing can be a subtype of the final record, so an object built by new and stored straight into a render
        // type field or returned as one can only be an old implementation.
        String renderTypeDesc = names.renderTypeDesc();
        boolean returnsRenderType = Type.getReturnType(method.desc).getDescriptor().equals(renderTypeDesc);
        List<MethodInsnNode> sites = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (!(insn instanceof MethodInsnNode call)
                    || call.getOpcode() != Opcodes.INVOKESPECIAL
                    || !call.name.equals("<init>")
                    || call.owner.equals(names.renderType())) {
                continue;
            }
            AbstractInsnNode next = nextReal(call);
            if (next == null) continue;
            boolean storesRenderType = next instanceof FieldInsnNode field
                    && (field.getOpcode() == Opcodes.PUTSTATIC
                            || field.getOpcode() == Opcodes.PUTFIELD)
                    && field.desc.equals(renderTypeDesc);
            boolean returnsIt = returnsRenderType && next.getOpcode() == Opcodes.ARETURN;
            if (storesRenderType || returnsIt) sites.add(call);
        }
        // The record is named after its toString(). No particle is filed under it, so its slot in the render order
        // stays empty and its own drawing code never runs.
        for (MethodInsnNode site : sites) {
            InsnList convert = new InsnList();
            convert.add(new MethodInsnNode(Opcodes.INVOKESTATIC, POLY, "renderTypeFor",
                    "(Ljava/lang/Object;)Ljava/lang/Object;", false));
            convert.add(new TypeInsnNode(Opcodes.CHECKCAST, names.renderType()));
            method.instructions.insert(site, convert);
        }
        return !sites.isEmpty();
    }

    /** Points the members 1.21.9 moved to SingleQuadParticle at their new intermediary ids. */
    private static boolean renameMovedMembers(MethodNode method, String particle) {
        if (method.instructions == null) return false;
        boolean changed = false;
        // The JVM finds a renamed member from the mod's own class up. An access that names Particle itself is left
        // alone, since Particle has neither id; the call bridges in registerRework take its setters.
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof FieldInsnNode field && !field.owner.equals(particle)
                    && MOVED_INTERMEDIARY_FIELDS.containsKey(field.name)) {
                field.name = MOVED_INTERMEDIARY_FIELDS.get(field.name);
                changed = true;
            } else if (insn instanceof MethodInsnNode call && !call.owner.equals(particle)
                    && MOVED_INTERMEDIARY_METHODS.containsKey(call.name + call.desc)) {
                call.name = MOVED_INTERMEDIARY_METHODS.get(call.name + call.desc);
                changed = true;
            }
        }
        return changed;
    }

    /** Renames a particle's override of a setter 1.21.9 moved, so it overrides the moved one and the renamed calls reach it. */
    private static boolean renameMovedOverrides(ClassNode cn) {
        boolean changed = false;
        for (MethodNode method : cn.methods) {
            // Loom gives a mod method a vanilla id only when it overrides that method, so the old id proves an override.
            String renamed = MOVED_INTERMEDIARY_METHODS.get(method.name + method.desc);
            if (renamed != null && (method.access & Opcodes.ACC_STATIC) == 0 && !declares(cn, renamed, method.desc)) {
                method.name = renamed;
                changed = true;
            }
        }
        return changed;
    }

    /** Adds the particle group the engine asks for when it files a particle. */
    private static boolean addMissingGroup(ClassNode cn, Names names, OldSheet oldSheet) {
        // A direct Particle subclass drew itself through the old render(VertexConsumer, ...), which the engine no
        // longer calls, and only quad particles fit the quad group, so it gets the no-render group: it ticks and
        // expires, but draws nothing.
        boolean direct = names.particle().equals(cn.superName);
        boolean quadDrawingItself = (names.quad().equals(cn.superName) || names.rising().equals(cn.superName))
                && (oldSheet == OldSheet.CUSTOM || oldSheet == OldSheet.NO_RENDER);
        if (!direct && !quadDrawingItself) return false;
        String desc = "()" + names.renderTypeDesc();
        if (declares(cn, names.getGroup(), desc)) return false;

        MethodNode getGroup = new MethodNode(Opcodes.ACC_PUBLIC, names.getGroup(), desc, null, null);
        InsnList code = getGroup.instructions;
        // A quad particle whose old type was NO_RENDER keeps drawing nothing. One whose old type was CUSTOM drew
        // itself, so it is drawn as a quad only when it has a sprite by the time the engine files it.
        if (quadDrawingItself && oldSheet == OldSheet.CUSTOM) {
            LabelNode noSprite = new LabelNode(new Label());
            code.add(new VarInsnNode(Opcodes.ALOAD, 0));
            code.add(new FieldInsnNode(Opcodes.GETFIELD, names.quad(), names.spriteField(), names.spriteDesc()));
            code.add(new JumpInsnNode(Opcodes.IFNULL, noSprite));
            code.add(new FieldInsnNode(Opcodes.GETSTATIC, names.renderType(), names.singleQuads(), names.renderTypeDesc()));
            code.add(new InsnNode(Opcodes.ARETURN));
            code.add(noSprite);
        }
        code.add(new FieldInsnNode(Opcodes.GETSTATIC, names.renderType(), names.noRender(), names.renderTypeDesc()));
        code.add(new InsnNode(Opcodes.ARETURN));
        getGroup.maxStack = 1;
        getGroup.maxLocals = 1;
        cn.methods.add(getGroup);
        return true;
    }

    /** Gives a direct Particle subclass the color, alpha and roll members 1.21.9 moved to SingleQuadParticle, as its own. */
    private static boolean addMovedColorMembers(ClassNode cn, Names names) {
        // Such a particle draws nothing on these hosts, but its constructor and tick still set and read them, as
        // Cataclysm's trails and Create's train cubes do, which failed with NoSuchFieldError when the particle was built.
        // A particle that names its own group was built for 1.21.9 or newer and never had these members.
        if (!names.particle().equals(cn.superName) || (cn.access & Opcodes.ACC_INTERFACE) != 0
                || declares(cn, names.getGroup(), "()" + names.renderTypeDesc())) {
            return false;
        }
        List<String> added = new ArrayList<>();
        for (String field : names.colorFields()) {
            if (cn.fields.stream().noneMatch(f -> f.name.equals(field))) {
                cn.fields.add(new org.objectweb.asm.tree.FieldNode(Opcodes.ACC_PROTECTED, field, "F", null, null));
                added.add(field);
            }
        }
        // The old Particle started opaque white: red, green, blue and alpha at 1, roll at 0.
        for (MethodNode init : cn.methods) {
            if (!init.name.equals("<init>")) continue;
            MethodInsnNode superCall = superConstructorCall(init, cn.superName);
            if (superCall == null) continue;
            InsnList defaults = new InsnList();
            for (String field : names.colorFields().subList(0, 4)) {
                if (!added.contains(field)) continue;
                defaults.add(new VarInsnNode(Opcodes.ALOAD, 0));
                defaults.add(new InsnNode(Opcodes.FCONST_1));
                defaults.add(new FieldInsnNode(Opcodes.PUTFIELD, cn.name, field, "F"));
            }
            init.instructions.insert(superCall, defaults);
        }
        boolean setters = addSetter(cn, names.setColor(), "(FFF)V", names.colorFields().subList(0, 3));
        setters |= addSetter(cn, names.setAlpha(), "(F)V", names.colorFields().subList(3, 4));
        return !added.isEmpty() || setters;
    }

    /** A protected setter that stores each float argument in the matching field, unless the class has the method already. */
    private static boolean addSetter(ClassNode cn, String name, String desc, List<String> fields) {
        if (declares(cn, name, desc)) return false;
        MethodNode setter = new MethodNode(Opcodes.ACC_PROTECTED, name, desc, null, null);
        for (int i = 0; i < fields.size(); i++) {
            setter.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
            setter.instructions.add(new VarInsnNode(Opcodes.FLOAD, i + 1));
            setter.instructions.add(new FieldInsnNode(Opcodes.PUTFIELD, cn.name, fields.get(i), "F"));
        }
        setter.instructions.add(new InsnNode(Opcodes.RETURN));
        setter.maxStack = 2;
        setter.maxLocals = fields.size() + 1;
        cn.methods.add(setter);
        return true;
    }

    /** The constructor's call to its superclass constructor, not to another constructor of its own class. */
    private static MethodInsnNode superConstructorCall(MethodNode init, String superName) {
        for (AbstractInsnNode insn : init.instructions) {
            if (insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESPECIAL
                    && call.name.equals("<init>") && call.owner.equals(superName)) {
                return call;
            }
        }
        return null;
    }

    /** Adds {@code getLayer()} to a subclass of a quad base that leaves it abstract; one that declares its own keeps it. */
    private static boolean addMissingLayer(ClassNode cn, Host host, OldSheet oldSheet) {
        Names names = host.names;
        if (!names.quad().equals(cn.superName) && !names.rising().equals(cn.superName)) return false;
        String desc = "()" + names.layerDesc();
        if (declares(cn, names.getLayer(), desc)) return false;

        MethodNode getLayer = new MethodNode(Opcodes.ACC_PROTECTED, names.getLayer(), desc, null, null);
        InsnList code = getLayer.instructions;
        boolean translucent = oldSheet == OldSheet.TRANSLUCENT;
        if (host.bySprite()) {
            addLayerBySprite(code, names, translucent);
        } else if (oldSheet == OldSheet.TERRAIN) {
            // The old terrain sheet was the block atlas, which also held item sprites until 1.21.11 gave items
            // their own atlas and layer, so the sprite's own atlas picks between them.
            code.add(new VarInsnNode(Opcodes.ALOAD, 0));
            code.add(new FieldInsnNode(Opcodes.GETFIELD, names.quad(), names.spriteField(), names.spriteDesc()));
            code.add(new FieldInsnNode(Opcodes.GETSTATIC, names.layer(), host.terrainLayer, names.layerDesc()));
            code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, POLY, "atlasLayer",
                    "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", false));
            code.add(new TypeInsnNode(Opcodes.CHECKCAST, names.layer()));
            code.add(new InsnNode(Opcodes.ARETURN));
        } else {
            // Before 26.1 a layer is one atlas sheet, which is what the old render type named.
            String layer = translucent ? host.translucentLayer : host.opaqueLayer;
            code.add(new FieldInsnNode(Opcodes.GETSTATIC, names.layer(), layer, names.layerDesc()));
            code.add(new InsnNode(Opcodes.ARETURN));
        }
        getLayer.maxStack = 2;
        getLayer.maxLocals = 1;
        cn.methods.add(getLayer);
        return true;
    }

    /** {@code sprite == null ? OPAQUE : Layer.bySprite(sprite)}, the way vanilla picks a layer from 26.1. */
    private static void addLayerBySprite(InsnList code, Names names, boolean translucent) {
        String layerDesc = names.layerDesc();
        LabelNode noSprite = new LabelNode(new Label());
        LabelNode picked = new LabelNode(new Label());
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new FieldInsnNode(Opcodes.GETFIELD, names.quad(), names.spriteField(), names.spriteDesc()));
        code.add(new InsnNode(Opcodes.DUP));
        code.add(new JumpInsnNode(Opcodes.IFNULL, noSprite));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, names.layer(), "bySprite",
                "(" + names.spriteDesc() + ")" + layerDesc, false));
        code.add(new JumpInsnNode(Opcodes.GOTO, picked));
        code.add(noSprite);
        code.add(new InsnNode(Opcodes.POP));
        code.add(new FieldInsnNode(Opcodes.GETSTATIC, names.layer(), "OPAQUE", layerDesc));
        code.add(picked);
        // A particle whose old type was translucent faded through its alpha even with an opaque sprite, so it takes
        // the translucent layer of the same atlas.
        if (translucent) {
            for (String[] pair : new String[][]{{"OPAQUE_TERRAIN", "TRANSLUCENT_TERRAIN"},
                    {"OPAQUE_ITEMS", "TRANSLUCENT_ITEMS"}, {"OPAQUE", "TRANSLUCENT"}}) {
                LabelNode other = new LabelNode(new Label());
                code.add(new InsnNode(Opcodes.DUP));
                code.add(new FieldInsnNode(Opcodes.GETSTATIC, names.layer(), pair[0], layerDesc));
                code.add(new JumpInsnNode(Opcodes.IF_ACMPNE, other));
                code.add(new InsnNode(Opcodes.POP));
                code.add(new FieldInsnNode(Opcodes.GETSTATIC, names.layer(), pair[1], layerDesc));
                code.add(new InsnNode(Opcodes.ARETURN));
                code.add(other);
            }
        }
        code.add(new InsnNode(Opcodes.ARETURN));
    }

    /** Adds the {@code first()} 1.21.9 gave a sprite set to a mod's own set: its sprite for the first moment of a life. */
    private static boolean addMissingFirstSprite(ClassNode cn, Names names) {
        // Only a class with the age form of get can be an old sprite set, which keeps the interface walk rare.
        String desc = "()" + names.spriteDesc();
        if ((cn.access & Opcodes.ACC_INTERFACE) != 0 || !declares(cn, names.spriteAt(), "(II)" + names.spriteDesc())
                || declares(cn, names.firstSprite(), desc)
                || cn.interfaces.stream().noneMatch(iface -> extendsInterface(iface, names.spriteSet(), 0))) {
            return false;
        }
        MethodNode first = new MethodNode(Opcodes.ACC_PUBLIC, names.firstSprite(), desc, null, null);
        first.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        first.instructions.add(new InsnNode(Opcodes.ICONST_0));
        first.instructions.add(new InsnNode(Opcodes.ICONST_1));
        first.instructions.add(new MethodInsnNode(Opcodes.INVOKEINTERFACE, names.spriteSet(), names.spriteAt(),
                "(II)" + names.spriteDesc(), true));
        first.instructions.add(new InsnNode(Opcodes.ARETURN));
        first.maxStack = 3;
        first.maxLocals = 1;
        cn.methods.add(first);
        return true;
    }

    /** The interface itself, or one the mod's jar defines that extends it, as Architectury's extended sprite set does. */
    static boolean extendsInterface(String iface, String target, int depth) {
        if (iface.equals(target)) return true;
        if (depth > 3) return false;
        ClassNode shape = RetromodTransformer.readCurrentJarClassShapeForAdapter(iface);
        return shape != null && shape.interfaces.stream().anyMatch(parent -> extendsInterface(parent, target, depth + 1));
    }

    private static boolean declares(ClassNode cn, String name, String desc) {
        for (MethodNode m : cn.methods) {
            if (m.name.equals(name) && m.desc.equals(desc)) return true;
        }
        return false;
    }

    private static boolean isMixin(ClassNode cn) {
        for (List<AnnotationNode> annotations : Arrays.asList(cn.invisibleAnnotations, cn.visibleAnnotations)) {
            if (annotations == null) continue;
            for (AnnotationNode annotation : annotations) {
                if (MIXIN.equals(annotation.desc)) return true;
            }
        }
        return false;
    }

    private static AbstractInsnNode nextReal(AbstractInsnNode insn) {
        AbstractInsnNode next = insn.getNext();
        while (next != null && next.getOpcode() < 0) next = next.getNext();
        return next;
    }

    private static boolean mentionsAny(byte[] classBytes) {
        return mentionsAny(classBytes, MARKERS);
    }

    private static boolean mentionsAny(byte[] classBytes, List<byte[]> markers) {
        for (byte[] marker : markers) {
            if (indexOf(classBytes, marker) >= 0) return true;
        }
        return false;
    }

    private static int indexOf(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) continue outer;
            }
            return i;
        }
        return -1;
    }
}
