/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.util.GeneratedLog;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;

import static org.objectweb.asm.Opcodes.*;

/**
 * Builds the items whose constructors 1.21.2 and later reshaped, from a 1.21.1 call.
 *
 * <p>A mod registers these items inside one registration method, so a single
 * {@code NoSuchMethodError} stops every later item, block entity, feature and trunk placer of the
 * mod from registering. The factories keep each item's meaning:
 *
 * <ul>
 *   <li>{@code SignItem(Properties, Block, Block)} takes its properties last on 26.1.</li>
 *   <li>{@code StandingAndWallBlockItem(Block, Block, Properties, Direction)} takes the attachment
 *       direction before the properties on 26.1.</li>
 *   <li>{@code Potion(MobEffectInstance...)} needs a name on 26.1. The name keys the potion's
 *       translation. Before 1.21.2 an unnamed potion used its registry path, which is not known
 *       while the potion is built, so the factory takes the first effect's path from its
 *       description id. Long and strong variants then share one key, as vanilla's long and strong
 *       swiftness share {@code swiftness}. A potion named differently from its effect gets the
 *       effect's key. A potion without effects is named {@code empty}, like vanilla's.</li>
 *   <li>{@code Boat.Type} was removed in 1.21.2, when each wood got its own boat entity type.
 *       Registering a new entity type needs a renderer and a model layer on the client, which a
 *       bytecode bridge cannot provide, so a modded boat type becomes a named stand-in and its
 *       boat item places the vanilla oak boat. The substitution is logged once per boat type.
 *       From 26.4 the boat item reads its entity from its properties, so the oak boat goes there.</li>
 * </ul>
 *
 * <p>The shapes were checked against the 26.1.2 and 1.21.11 jars. Before 26.1 each factory registers
 * only where the host shows its new shape. 26.3 removed {@code SignItem}; there {@link LegacyRemovedBlockItems}
 * rebuilds it with the old constructors.
 */
public final class LegacyItemConstructorBridge {

    private LegacyItemConstructorBridge() {}

    public static final String INTERNAL =
            "com/retromod/shim/common/embedded/LegacyItemConstructorBridge";
    public static final String BOAT_TYPE =
            "com/retromod/shim/common/embedded/LegacyBoatType";

    static final String BLOCK = "Lnet/minecraft/world/level/block/Block;";
    static final String ITEM_PROPS = "Lnet/minecraft/world/item/Item$Properties;";
    static final String DIRECTION = "Lnet/minecraft/core/Direction;";
    static final String SIGN_ITEM = "net/minecraft/world/item/SignItem";
    static final String STANDING_ITEM = "net/minecraft/world/item/StandingAndWallBlockItem";
    static final String POTION = "net/minecraft/world/item/alchemy/Potion";
    static final String EFFECT_INSTANCE = "net/minecraft/world/effect/MobEffectInstance";
    static final String EFFECTS_DESC = "[L" + EFFECT_INSTANCE + ";";
    static final String BOAT_ITEM = "net/minecraft/world/item/BoatItem";
    static final String OLD_BOAT_TYPE = "net/minecraft/world/entity/vehicle/Boat$Type";
    static final String ENTITY_TYPE = "net/minecraft/world/entity/EntityType";
    static final String ENTITY_TYPES = "net/minecraft/world/entity/EntityTypes";

    static final String OLD_SIGN_DESC = "(" + ITEM_PROPS + BLOCK + BLOCK + ")V";
    static final String NEW_SIGN_DESC = "(" + BLOCK + BLOCK + ITEM_PROPS + ")V";
    static final String OLD_STANDING_DESC = "(" + BLOCK + BLOCK + ITEM_PROPS + DIRECTION + ")V";
    static final String NEW_STANDING_DESC = "(" + BLOCK + BLOCK + DIRECTION + ITEM_PROPS + ")V";
    static final String OLD_POTION_DESC = "(" + EFFECTS_DESC + ")V";
    static final String NEW_POTION_DESC = "(Ljava/lang/String;" + EFFECTS_DESC + ")V";
    // The release that reshaped the sign item, the potion and the boat item.
    static final String FIRST_RESHAPED = "1.21.2";
    static final String OLD_BOAT_DESC = "(ZL" + OLD_BOAT_TYPE + ";" + ITEM_PROPS + ")V";
    static final String STAND_IN_BOAT_DESC = "(ZL" + BOAT_TYPE + ";" + ITEM_PROPS + ")V";
    static final String NEW_BOAT_DESC = "(L" + ENTITY_TYPE + ";" + ITEM_PROPS + ")V";
    // 26.4's BoatItem takes the properties alone and places the entity that Properties.spawns(type) put on them.
    static final String FIRST_BOAT_TYPE_ON_PROPERTIES = "26.4";
    static final String PROPERTIES_BOAT_DESC = "(" + ITEM_PROPS + ")V";
    static final String ITEM_PROPERTIES = "net/minecraft/world/item/Item$Properties";
    static final String SPAWNS_DESC = "(L" + ENTITY_TYPE + ";)" + ITEM_PROPS;
    /** The vanilla boat types, which the stand-in keeps as constants an old mod reads. */
    static final String[] VANILLA_BOAT_TYPES = {"OAK", "SPRUCE", "BIRCH", "JUNGLE", "ACACIA", "CHERRY", "DARK_OAK",
            "MANGROVE", "BAMBOO"};

    /** Registers the factories on 26.1 and newer hosts. */
    public static void register(RetromodTransformer transformer) {
        register(transformer, RetromodVersion.TARGET_MC_VERSION);
    }

    static void register(RetromodTransformer transformer, String hostVersion) {
        if (!RetromodVersion.isUnobfuscatedTarget(hostVersion)) {
            registerBefore261(transformer, hostVersion, com.retromod.core.ClassResourceInspector::read);
            return;
        }
        // From 26.3 the rebuilt SignItem keeps this constructor itself (LegacyRemovedBlockItems), and the
        // factory class must not name the removed class.
        boolean hostHasSignItem = !LegacyRemovedBlockItems.hostLacks(
                com.retromod.core.ClassResourceInspector::read, SIGN_ITEM, hostVersion);
        boolean boatTypeOnProperties = boatTypeOnProperties(hostVersion);
        if (!transformer.getSyntheticClasses().containsKey(INTERNAL)) {
            transformer.registerSyntheticClass(BOAT_TYPE, generateBoatType());
            transformer.registerSyntheticClass(INTERNAL, generate(hostHasSignItem, true, true, boatTypeOwner(
                    com.retromod.core.ClassResourceInspector.read(ENTITY_TYPES), hostVersion), boatTypeOnProperties));
        }
        if (hostHasSignItem) {
            transformer.registerConstructorRedirect(SIGN_ITEM, OLD_SIGN_DESC,
                    INTERNAL, "signItem", OLD_SIGN_DESC.replace(")V", ")L" + SIGN_ITEM + ";"));
        }
        registerStandingItem(transformer, INTERNAL);
        transformer.registerConstructorRedirect(POTION, OLD_POTION_DESC,
                INTERNAL, "potion", "(" + EFFECTS_DESC + ")L" + POTION + ";");
        registerBoatItem(transformer, boatTypeOnProperties);
    }

    /** Whether the host's boat item reads its entity from its properties, as 26.4 and newer do. */
    static boolean boatTypeOnProperties(String hostVersion) {
        return hostVersion != null && RetromodVersion.compareMcVersions(hostVersion, FIRST_BOAT_TYPE_ON_PROPERTIES) >= 0;
    }

    /** The factory class for the wall-standing item alone, on hosts before 26.1. */
    static final String STANDING_ONLY = "com/retromod/generated/LegacyStandingItems";

    /** Before 26.1: each factory where the host shows its new shape, from 1.21.2, and the wall-standing item from 1.21.11. */
    static void registerBefore261(RetromodTransformer transformer, String hostVersion,
            java.util.function.Function<String, org.objectweb.asm.tree.ClassNode> host) {
        boolean standing = standingItemReordered(host.apply(STANDING_ITEM), hostVersion);
        boolean sign = onlyNewConstructor(host.apply(SIGN_ITEM), NEW_SIGN_DESC, OLD_SIGN_DESC, hostVersion);
        boolean potion = onlyNewConstructor(host.apply(POTION), NEW_POTION_DESC, OLD_POTION_DESC, hostVersion);
        // The boat factory places the oak boat entity type, which came with the removal of Boat.Type.
        boolean boat = host.apply(OLD_BOAT_TYPE) == null && reshapedHost(host.apply(BOAT_ITEM), hostVersion);
        if (!sign && !potion && !boat) {
            if (standing) registerStandingItem(transformer, STANDING_ONLY);
            return;
        }
        if (!transformer.getSyntheticClasses().containsKey(INTERNAL)) {
            if (boat) transformer.registerSyntheticClass(BOAT_TYPE, generateBoatType());
            transformer.registerSyntheticClass(INTERNAL, generate(sign, standing, potion,
                    boat ? boatTypeOwner(host.apply(ENTITY_TYPES), hostVersion) : null));
        }
        if (sign) {
            transformer.registerConstructorRedirect(SIGN_ITEM, OLD_SIGN_DESC,
                    INTERNAL, "signItem", OLD_SIGN_DESC.replace(")V", ")L" + SIGN_ITEM + ";"));
        }
        if (standing) registerStandingItem(transformer, INTERNAL);
        if (potion) {
            transformer.registerConstructorRedirect(POTION, OLD_POTION_DESC,
                    INTERNAL, "potion", "(" + EFFECTS_DESC + ")L" + POTION + ";");
        }
        if (boat) registerBoatItem(transformer, false);
    }

    /** Whether the host class has the new constructor and not the old one; offline, from 1.21.2. */
    static boolean onlyNewConstructor(org.objectweb.asm.tree.ClassNode host, String newDesc, String oldDesc, String hostVersion) {
        if (host == null) return reshapedHost(null, hostVersion);
        boolean hasNew = host.methods.stream().anyMatch(m -> m.name.equals("<init>") && m.desc.equals(newDesc));
        boolean hasOld = host.methods.stream().anyMatch(m -> m.name.equals("<init>") && m.desc.equals(oldDesc));
        return hasNew && !hasOld;
    }

    /** A readable host class answers by being there; offline, the version decides. */
    private static boolean reshapedHost(org.objectweb.asm.tree.ClassNode host, String hostVersion) {
        if (host != null) return true;
        return hostVersion != null && RetromodVersion.compareMcVersions(hostVersion, FIRST_RESHAPED) >= 0;
    }

    private static void registerBoatItem(RetromodTransformer transformer, boolean typeOnProperties) {
        transformer.registerClassRedirect(OLD_BOAT_TYPE, BOAT_TYPE);
        // The class redirect can run before the call is matched, so both spellings are listed.
        for (String desc : new String[]{OLD_BOAT_DESC, STAND_IN_BOAT_DESC}) {
            transformer.registerConstructorRedirect(BOAT_ITEM, desc,
                    INTERNAL, "boatItem", STAND_IN_BOAT_DESC.replace(")V", ")L" + BOAT_ITEM + ";"));
            // A boat item subclass's super call takes the oak boat entity type in place of the chest flag and type.
            transformer.registerSuperConstructorAdapter(BOAT_ITEM, desc,
                    typeOnProperties ? PROPERTIES_BOAT_DESC : NEW_BOAT_DESC, mv -> {
                mv.visitInsn(SWAP);
                mv.visitInsn(POP);
                mv.visitInsn(SWAP);
                mv.visitMethodInsn(INVOKESTATIC, INTERNAL, "boatEntityType", "(Z)L" + ENTITY_TYPE + ";", false);
                // From 26.4 the type goes onto the properties, the only argument left.
                if (typeOnProperties) {
                    mv.visitMethodInsn(INVOKEVIRTUAL, ITEM_PROPERTIES, "spawns", SPAWNS_DESC, false);
                } else {
                    mv.visitInsn(SWAP);
                }
            });
        }
    }

    /** Whether the host's wall-standing item takes the direction before the properties; offline, from 1.21.11. */
    static boolean standingItemReordered(org.objectweb.asm.tree.ClassNode host, String hostVersion) {
        if (host == null) return hostVersion != null && RetromodVersion.compareMcVersions(hostVersion, "1.21.11") >= 0;
        boolean hasNew = host.methods.stream().anyMatch(m -> m.name.equals("<init>") && m.desc.equals(NEW_STANDING_DESC));
        boolean hasOld = host.methods.stream().anyMatch(m -> m.name.equals("<init>") && m.desc.equals(OLD_STANDING_DESC));
        return hasNew && !hasOld;
    }

    /** The class holding the oak boat entity types: 26.2 moved them from EntityType to EntityTypes; offline, the version decides. */
    static String boatTypeOwner(org.objectweb.asm.tree.ClassNode entityTypes, String hostVersion) {
        if (entityTypes != null) {
            return entityTypes.fields.stream().anyMatch(f -> f.name.equals("OAK_BOAT")) ? ENTITY_TYPES : ENTITY_TYPE;
        }
        if (com.retromod.core.ClassResourceInspector.read(ENTITY_TYPE) != null) return ENTITY_TYPE;
        return hostVersion != null && RetromodVersion.compareMcVersions(hostVersion, "26.2") >= 0 ? ENTITY_TYPES : ENTITY_TYPE;
    }

    private static void registerStandingItem(RetromodTransformer transformer, String factoryOwner) {
        if (factoryOwner.equals(STANDING_ONLY) && !transformer.getSyntheticClasses().containsKey(STANDING_ONLY)) {
            transformer.registerSyntheticClass(STANDING_ONLY, generateStandingOnly());
        }
        transformer.registerConstructorRedirect(STANDING_ITEM, OLD_STANDING_DESC,
                factoryOwner, "standingAndWallBlockItem",
                OLD_STANDING_DESC.replace(")V", ")L" + STANDING_ITEM + ";"));
        // A subclass's super call cannot go through the factory, so its last two arguments swap in place.
        transformer.registerSuperConstructorAdapter(STANDING_ITEM, OLD_STANDING_DESC, NEW_STANDING_DESC,
                mv -> mv.visitInsn(SWAP));
    }

    /** {@code static StandingAndWallBlockItem standingAndWallBlockItem(s, w, p, d) { return new StandingAndWallBlockItem(s, w, d, p); }} */
    static byte[] generateStandingOnly() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, STANDING_ONLY, null, "java/lang/Object", null);
        MethodVisitor standing = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "standingAndWallBlockItem",
                OLD_STANDING_DESC.replace(")V", ")L" + STANDING_ITEM + ";"), null, null);
        standing.visitCode();
        standing.visitTypeInsn(NEW, STANDING_ITEM);
        standing.visitInsn(DUP);
        standing.visitVarInsn(ALOAD, 0);
        standing.visitVarInsn(ALOAD, 1);
        standing.visitVarInsn(ALOAD, 3);
        standing.visitVarInsn(ALOAD, 2);
        standing.visitMethodInsn(INVOKESPECIAL, STANDING_ITEM, "<init>", NEW_STANDING_DESC, false);
        standing.visitInsn(ARETURN);
        standing.visitMaxs(0, 0);
        standing.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    public static byte[] generate() {
        return generate(true, ENTITY_TYPE);
    }

    static byte[] generate(boolean withSignItem, String boatTypeOwner) {
        return generate(withSignItem, true, true, boatTypeOwner);
    }

    /** The factories a host needs; a null boat owner leaves the boat factory out. */
    static byte[] generate(boolean withSignItem, boolean withStanding, boolean withPotion, String boatTypeOwner) {
        return generate(withSignItem, withStanding, withPotion, boatTypeOwner, false);
    }

    /** As above, with the boat entity type put on the properties for a 26.4 or newer host. */
    static byte[] generate(boolean withSignItem, boolean withStanding, boolean withPotion, String boatTypeOwner,
            boolean boatTypeOnProperties) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES) {
            @Override
            protected String getCommonSuperClass(String first, String second) {
                // Minecraft is not on Retromod's classpath when this class is generated.
                return "java/lang/Object";
            }
        };
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, INTERNAL, null, "java/lang/Object", null);

        // static SignItem signItem(Properties p, Block standing, Block wall) {
        //     return new SignItem(standing, wall, p); }
        if (withSignItem) {
            MethodVisitor sign = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "signItem",
                    OLD_SIGN_DESC.replace(")V", ")L" + SIGN_ITEM + ";"), null, null);
            sign.visitCode();
            sign.visitTypeInsn(NEW, SIGN_ITEM);
            sign.visitInsn(DUP);
            sign.visitVarInsn(ALOAD, 1);
            sign.visitVarInsn(ALOAD, 2);
            sign.visitVarInsn(ALOAD, 0);
            sign.visitMethodInsn(INVOKESPECIAL, SIGN_ITEM, "<init>",
                    "(" + BLOCK + BLOCK + ITEM_PROPS + ")V", false);
            sign.visitInsn(ARETURN);
            sign.visitMaxs(0, 0);
            sign.visitEnd();
        }

        // static StandingAndWallBlockItem standingAndWallBlockItem(Block s, Block w, Properties p,
        //     Direction d) { return new StandingAndWallBlockItem(s, w, d, p); }
        if (withStanding) {
            MethodVisitor standing = cw.visitMethod(ACC_PUBLIC | ACC_STATIC,
                    "standingAndWallBlockItem",
                    OLD_STANDING_DESC.replace(")V", ")L" + STANDING_ITEM + ";"), null, null);
            standing.visitCode();
            standing.visitTypeInsn(NEW, STANDING_ITEM);
            standing.visitInsn(DUP);
            standing.visitVarInsn(ALOAD, 0);
            standing.visitVarInsn(ALOAD, 1);
            standing.visitVarInsn(ALOAD, 3);
            standing.visitVarInsn(ALOAD, 2);
            standing.visitMethodInsn(INVOKESPECIAL, STANDING_ITEM, "<init>",
                    "(" + BLOCK + BLOCK + DIRECTION + ITEM_PROPS + ")V", false);
            standing.visitInsn(ARETURN);
            standing.visitMaxs(0, 0);
            standing.visitEnd();
        }

        if (withPotion) generatePotion(cw);
        if (boatTypeOwner != null) generateBoatItem(cw, boatTypeOwner, boatTypeOnProperties);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code static Potion potion(MobEffectInstance[] effects)}: named after the first effect. */
    private static void generatePotion(ClassWriter cw) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "potion",
                "(" + EFFECTS_DESC + ")L" + POTION + ";", null, null);
        mv.visitCode();
        mv.visitLdcInsn("empty");
        mv.visitVarInsn(ASTORE, 1);
        Label named = new Label();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitInsn(ARRAYLENGTH);
        mv.visitJumpInsn(IFEQ, named);
        // String id = effects[0].getDescriptionId(); name = id.substring(id.lastIndexOf('.') + 1);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitInsn(ICONST_0);
        mv.visitInsn(AALOAD);
        mv.visitMethodInsn(INVOKEVIRTUAL, EFFECT_INSTANCE, "getDescriptionId",
                "()Ljava/lang/String;", false);
        mv.visitVarInsn(ASTORE, 2);
        mv.visitVarInsn(ALOAD, 2);
        mv.visitVarInsn(ALOAD, 2);
        mv.visitIntInsn(BIPUSH, '.');
        mv.visitMethodInsn(INVOKEVIRTUAL, "java/lang/String", "lastIndexOf", "(I)I", false);
        mv.visitInsn(ICONST_1);
        mv.visitInsn(IADD);
        mv.visitMethodInsn(INVOKEVIRTUAL, "java/lang/String", "substring",
                "(I)Ljava/lang/String;", false);
        mv.visitVarInsn(ASTORE, 1);
        mv.visitLabel(named);
        mv.visitTypeInsn(NEW, POTION);
        mv.visitInsn(DUP);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKESPECIAL, POTION, "<init>",
                "(Ljava/lang/String;" + EFFECTS_DESC + ")V", false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** {@code static BoatItem boatItem(boolean chest, LegacyBoatType type, Properties p)}. */
    private static void generateBoatItem(ClassWriter cw, String boatTypeOwner, boolean typeOnProperties) {
        // static EntityType boatEntityType(boolean chest): the oak boat or chest boat entity type.
        MethodVisitor entity = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "boatEntityType", "(Z)L" + ENTITY_TYPE + ";", null, null);
        entity.visitCode();
        Label plainType = new Label();
        entity.visitVarInsn(ILOAD, 0);
        entity.visitJumpInsn(IFEQ, plainType);
        entity.visitFieldInsn(GETSTATIC, boatTypeOwner, "OAK_CHEST_BOAT", "L" + ENTITY_TYPE + ";");
        entity.visitInsn(ARETURN);
        entity.visitLabel(plainType);
        entity.visitFieldInsn(GETSTATIC, boatTypeOwner, "OAK_BOAT", "L" + ENTITY_TYPE + ";");
        entity.visitInsn(ARETURN);
        entity.visitMaxs(0, 0);
        entity.visitEnd();

        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "boatItem",
                STAND_IN_BOAT_DESC.replace(")V", ")L" + BOAT_ITEM + ";"), null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKEVIRTUAL, BOAT_TYPE, "warnStandIn", "()V", false);
        mv.visitTypeInsn(NEW, BOAT_ITEM);
        mv.visitInsn(DUP);
        Label plain = new Label();
        Label typed = new Label();
        mv.visitVarInsn(ILOAD, 0);
        mv.visitJumpInsn(IFEQ, plain);
        mv.visitFieldInsn(GETSTATIC, boatTypeOwner, "OAK_CHEST_BOAT", "L" + ENTITY_TYPE + ";");
        mv.visitJumpInsn(GOTO, typed);
        mv.visitLabel(plain);
        mv.visitFieldInsn(GETSTATIC, boatTypeOwner, "OAK_BOAT", "L" + ENTITY_TYPE + ";");
        mv.visitLabel(typed);
        mv.visitVarInsn(ALOAD, 2);
        // From 26.4: new BoatItem(p.spawns(type)), since the item reads the entity from its properties.
        if (typeOnProperties) {
            mv.visitInsn(SWAP);
            mv.visitMethodInsn(INVOKEVIRTUAL, ITEM_PROPERTIES, "spawns", SPAWNS_DESC, false);
            mv.visitMethodInsn(INVOKESPECIAL, BOAT_ITEM, "<init>", PROPERTIES_BOAT_DESC, false);
        } else {
            mv.visitMethodInsn(INVOKESPECIAL, BOAT_ITEM, "<init>",
                    "(L" + ENTITY_TYPE + ";" + ITEM_PROPS + ")V", false);
        }
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /**
     * The stand-in for a removed {@code Boat.Type}: {@code byName} and {@code getName} keep working,
     * and {@code warnStandIn} reports the oak substitution once per type.
     */
    public static byte[] generateBoatType() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, BOAT_TYPE, null, "java/lang/Object", null);
        cw.visitField(ACC_PRIVATE | ACC_FINAL, "name", "Ljava/lang/String;", null, null).visitEnd();
        cw.visitField(ACC_PRIVATE, "warned", "Z", null, null).visitEnd();
        // Each vanilla type an old mod reads, such as Boat.Type.MANGROVE, named as vanilla named it.
        for (String type : VANILLA_BOAT_TYPES) {
            cw.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, type, "L" + BOAT_TYPE + ";", null, null).visitEnd();
        }
        MethodVisitor clinit = cw.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        for (String type : VANILLA_BOAT_TYPES) {
            clinit.visitTypeInsn(NEW, BOAT_TYPE);
            clinit.visitInsn(DUP);
            clinit.visitLdcInsn(type.toLowerCase(java.util.Locale.ROOT));
            clinit.visitMethodInsn(INVOKESPECIAL, BOAT_TYPE, "<init>", "(Ljava/lang/String;)V", false);
            clinit.visitFieldInsn(PUTSTATIC, BOAT_TYPE, type, "L" + BOAT_TYPE + ";");
        }
        clinit.visitInsn(RETURN);
        clinit.visitMaxs(0, 0);
        clinit.visitEnd();

        MethodVisitor init = cw.visitMethod(ACC_PRIVATE, "<init>", "(Ljava/lang/String;)V",
                null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(ALOAD, 0);
        init.visitVarInsn(ALOAD, 1);
        init.visitFieldInsn(PUTFIELD, BOAT_TYPE, "name", "Ljava/lang/String;");
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        MethodVisitor byName = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "byName",
                "(Ljava/lang/String;)L" + BOAT_TYPE + ";", null, null);
        byName.visitCode();
        byName.visitTypeInsn(NEW, BOAT_TYPE);
        byName.visitInsn(DUP);
        byName.visitVarInsn(ALOAD, 0);
        byName.visitMethodInsn(INVOKESPECIAL, BOAT_TYPE, "<init>", "(Ljava/lang/String;)V", false);
        byName.visitInsn(ARETURN);
        byName.visitMaxs(0, 0);
        byName.visitEnd();

        for (String getter : new String[]{"getName", "toString", "getSerializedName"}) {
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, getter, "()Ljava/lang/String;",
                    null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(GETFIELD, BOAT_TYPE, "name", "Ljava/lang/String;");
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }

        // Block getPlanks(): the host's planks of the same name, such as MANGROVE_PLANKS, or oak planks for a mod's own type.
        String blocks = "net/minecraft/world/level/block/Blocks";
        String block = "Lnet/minecraft/world/level/block/Block;";
        MethodVisitor planks = cw.visitMethod(ACC_PUBLIC, "getPlanks", "()" + block, null, null);
        planks.visitCode();
        Label tryStart = new Label();
        Label tryEnd = new Label();
        Label oak = new Label();
        planks.visitTryCatchBlock(tryStart, tryEnd, oak, "java/lang/ReflectiveOperationException");
        planks.visitLabel(tryStart);
        planks.visitLdcInsn(org.objectweb.asm.Type.getObjectType(blocks));
        planks.visitVarInsn(ALOAD, 0);
        planks.visitFieldInsn(GETFIELD, BOAT_TYPE, "name", "Ljava/lang/String;");
        planks.visitFieldInsn(GETSTATIC, "java/util/Locale", "ROOT", "Ljava/util/Locale;");
        planks.visitMethodInsn(INVOKEVIRTUAL, "java/lang/String", "toUpperCase", "(Ljava/util/Locale;)Ljava/lang/String;", false);
        planks.visitLdcInsn("_PLANKS");
        planks.visitMethodInsn(INVOKEVIRTUAL, "java/lang/String", "concat", "(Ljava/lang/String;)Ljava/lang/String;", false);
        planks.visitMethodInsn(INVOKEVIRTUAL, "java/lang/Class", "getField", "(Ljava/lang/String;)Ljava/lang/reflect/Field;", false);
        planks.visitInsn(ACONST_NULL);
        planks.visitMethodInsn(INVOKEVIRTUAL, "java/lang/reflect/Field", "get", "(Ljava/lang/Object;)Ljava/lang/Object;", false);
        planks.visitTypeInsn(CHECKCAST, blocks.replace("Blocks", "Block"));
        planks.visitLabel(tryEnd);
        planks.visitInsn(ARETURN);
        planks.visitLabel(oak);
        planks.visitInsn(POP);
        planks.visitFieldInsn(GETSTATIC, blocks, "OAK_PLANKS", block);
        planks.visitInsn(ARETURN);
        planks.visitMaxs(0, 0);
        planks.visitEnd();

        MethodVisitor warn = cw.visitMethod(ACC_PUBLIC | ACC_SYNCHRONIZED, "warnStandIn", "()V",
                null, null);
        warn.visitCode();
        Label done = new Label();
        warn.visitVarInsn(ALOAD, 0);
        warn.visitFieldInsn(GETFIELD, BOAT_TYPE, "warned", "Z");
        warn.visitJumpInsn(IFNE, done);
        warn.visitVarInsn(ALOAD, 0);
        warn.visitInsn(ICONST_1);
        warn.visitFieldInsn(PUTFIELD, BOAT_TYPE, "warned", "Z");
        GeneratedLog.pushLogger(warn);
        warn.visitLdcInsn("[Retromod] Boat type ");
        warn.visitVarInsn(ALOAD, 0);
        warn.visitFieldInsn(GETFIELD, BOAT_TYPE, "name", "Ljava/lang/String;");
        warn.visitMethodInsn(INVOKEVIRTUAL, "java/lang/String", "concat",
                "(Ljava/lang/String;)Ljava/lang/String;", false);
        warn.visitLdcInsn(" has no boat entity on this Minecraft version. Its boat items place"
                + " a vanilla oak boat.");
        warn.visitMethodInsn(INVOKEVIRTUAL, "java/lang/String", "concat",
                "(Ljava/lang/String;)Ljava/lang/String;", false);
        GeneratedLog.warn(warn);
        warn.visitLabel(done);
        warn.visitInsn(RETURN);
        warn.visitMaxs(0, 0);
        warn.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }
}
