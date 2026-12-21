/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.shim.common.RebuiltApiClasses;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.objectweb.asm.Opcodes.*;

/** Runs mods built for NeoForge 26.3 and 26.4.0.0, and Retromod's own NeoForge bridges, on NeoForge 26.4.0.34 and later builds. */
public final class LegacyNeoForgeBeta34 {

    static final String NEO = "net/neoforged/neoforge/";
    static final String CLIENT_EVENT = NEO + "client/event/";
    static final String CLIENT_GUI = NEO + "client/gui/";
    static final String GUI_LAYER = CLIENT_GUI + "GuiLayer";
    static final String HELPER = "com/retromod/generated/LegacyNeoForgeBeta34";
    static final String MENU_DATA = RebuiltApiClasses.ROOT + "neoforge/common/LegacyMenuData";
    static final String ITEM_FONTS = RebuiltApiClasses.ROOT + "neoforge/client/extensions/LegacyItemFonts";

    /** Each HUD class 26.4.0.34 renamed, old name to new; every member kept its shape. */
    public static final Map<String, String> HUD_RENAMES = hudRenames();

    static final String PLAYER = "net/minecraft/world/entity/player/Player";
    static final String SERVER_PLAYER = "net/minecraft/server/level/ServerPlayer";
    static final String PLAYER_EXTENSION = NEO + "common/extensions/IPlayerExtension";
    static final String PROVIDER = "Lnet/minecraft/world/MenuProvider;";
    static final String OPEN_WITH_DATA = "(" + PROVIDER + "Ljava/util/function/Consumer;)Ljava/util/OptionalInt;";
    static final String OPEN_AT = "(" + PROVIDER + "Lnet/minecraft/core/BlockPos;)Ljava/util/OptionalInt;";

    static final String TAGS = NEO + "common/Tags";
    static final String BLOCK_ITEM_TAG = "net/minecraft/tags/BlockItemTagId";
    static final String TAG_KEY = "Lnet/minecraft/tags/TagKey;";

    static final String HOLDER = "net/minecraft/core/Holder";
    static final String HOLDER_EXTENSION = NEO + "common/extensions/IHolderExtension";
    static final String KEY_GETTER = "()Lnet/minecraft/resources/ResourceKey;";

    static final String ITEM = "net/minecraft/world/item/Item";
    static final String ITEM_EXTENSION = NEO + "common/extensions/IItemExtension";
    static final String STACK = "Lnet/minecraft/world/item/ItemStack;";
    static final String OLD_CREATOR = "(Lnet/minecraft/core/HolderLookup$Provider;" + STACK + ")Ljava/lang/String;";
    static final String NEW_CREATOR = "(" + STACK + ")Ljava/lang/String;";

    static final String ITEM_EXTENSIONS = NEO + "client/extensions/common/IClientItemExtensions";
    static final String FONT_CONTEXT = ITEM_EXTENSIONS + "$FontContext";
    static final String FONT = "Lnet/minecraft/client/gui/Font;";
    static final String CLIENT_HOOKS = NEO + "client/ClientHooks";
    static final String HAND_TRANSFORM = "(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/state/level/PlayerRenderState;"
            + "Lnet/minecraft/world/entity/HumanoidArm;" + STACK + "FFF)Z";

    static final String DECORATOR = NEO + "client/IItemDecorator";
    static final String DECORATOR_HANDLER = NEO + "client/ItemDecoratorHandler";
    static final String DECORATE_ARGS = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;" + FONT + STACK + "II";

    static final String FLUID_TINT = NEO + "client/fluid/FluidTintSource";
    static final String OLD_TINT = "(Lnet/neoforged/neoforge/fluids/FluidStack;)I";
    static final String NEW_TINT = "(Lnet/minecraft/core/TypedInstance;)I";

    static final String BLOCK_EXTENSION = NEO + "common/extensions/IBlockExtension";
    static final String STATE_EXTENSION = NEO + "common/extensions/IBlockStateExtension";
    static final String BLOCK = "net/minecraft/world/level/block/Block";
    static final String BLOCK_STATE = "net/minecraft/world/level/block/state/BlockState";
    static final String STATE_BASE = "net/minecraft/world/level/block/state/BlockBehaviour$BlockStateBase";
    static final String FIRE_ARGS = "Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;";
    static final String BLOCK_FIRE = "(L" + BLOCK_STATE + ";" + FIRE_ARGS + ")I";
    static final String STATE_FIRE = "(" + FIRE_ARGS + ")I";
    /** Old fire hook name to new: the same data map value under vanilla's FireBlock names, in a fixed order. */
    static final Map<String, String> FIRE_RENAMES = fireRenames();

    static final String BASE_RAIL = "net/minecraft/world/level/block/BaseRailBlock";
    static final String RAIL_EXTENSION = NEO + "common/extensions/IBaseRailBlockExtension";
    static final String RAIL_SHAPE = "(L" + BLOCK_STATE + ";Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;"
            + "Lnet/minecraft/world/entity/vehicle/minecart/AbstractMinecart;)Lnet/minecraft/world/level/block/state/properties/RailShape;";

    static final String ENTITY_BUILDER = "net/minecraft/world/entity/EntityType$Builder";
    static final String FIRE_BLOCK = "net/minecraft/world/level/block/FireBlock";
    static final String FIRE_BLOCK_EXTENSION = NEO + "common/extensions/FireBlockExtension";
    static final String CATCH_FIRE = "(" + FIRE_ARGS + ")Z";
    static final String BUCKET_ITEM = "net/minecraft/world/item/BucketItem";
    static final String SAVED_DATA = "net/minecraft/world/level/saveddata/SavedData";
    static final String SAVED_DATA_TYPE = "net/minecraft/world/level/saveddata/SavedDataType";
    static final String SAVED_DATA_STORAGE = "net/minecraft/world/level/storage/SavedDataStorage";
    static final String SAVED_DATA_TYPES = RebuiltApiClasses.ROOT + "neoforge/common/LegacySavedDataTypes";

    private LegacyNeoForgeBeta34() {}

    /** The NeoForge 26.3 to 26.4 shim calls this inside its host code window, so Retromod's own classes take the calls too. */
    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    /** Registers each bridge only where {@code host} lacks the old form. */
    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        // A host Retromod cannot read, offline without --host-jar, gets the newest build's shape: players install that one.
        Forms forms = new Forms(host);
        boolean any = registerHudLayers(t, forms);
        any |= registerMenus(t, forms);
        any |= registerTags(t, forms);
        any |= registerPlayerEvents(t, forms);
        any |= registerArrows(t, forms);
        any |= registerHolderKeys(t, forms);
        any |= registerItems(t, forms);
        any |= registerClientItems(t, forms);
        any |= registerBlocks(t, forms);
        any |= registerPatchedMembers(t, forms);
        LegacyNeoForgePermissions2641.register(t, forms);
        if (any) t.registerSyntheticClass(HELPER, generateHelper());
    }

    // The HUD classes took Hud names; a mod, a rebuilt class and an earlier bridge that name the Gui ones follow the move.
    private static boolean registerHudLayers(RetromodTransformer t, Forms forms) {
        if (!forms.gone(GUI_LAYER)) return false;
        HUD_RENAMES.forEach(t::registerClassRedirect);
        return true;
    }

    // The container factory became ExtendedMenuSupplier with the same methods; openMenu lost its extra data argument.
    private static boolean registerMenus(RetromodTransformer t, Forms forms) {
        boolean any = false;
        if (forms.gone(NEO + "network/IContainerFactory")) {
            t.registerClassRedirect(NEO + "network/IContainerFactory", NEO + "network/ExtendedMenuSupplier");
            any = true;
        }
        if (forms.lacks(PLAYER_EXTENSION, "openMenu", OPEN_WITH_DATA)) {
            RebuiltApiClasses.registerTree(t, MENU_DATA);
            String withData = "(L" + PLAYER + ";" + PROVIDER + "Ljava/util/function/Consumer;)Ljava/util/OptionalInt;";
            String at = "(L" + PLAYER + ";" + PROVIDER + "Lnet/minecraft/core/BlockPos;)Ljava/util/OptionalInt;";
            for (String owner : List.of(PLAYER, SERVER_PLAYER, PLAYER_EXTENSION, NEO + "common/util/FakePlayer")) {
                t.registerMethodRedirect(owner, "openMenu", OPEN_WITH_DATA, MENU_DATA, "openMenu", withData, true);
                t.registerMethodRedirect(owner, "openMenu", OPEN_AT, MENU_DATA, "openMenu", at, true);
            }
            any = true;
        }
        return any;
    }

    // Tags.Items.X and Tags.Blocks.X were views of Tags.BlockItems.X, a tag pair; a read takes that pair's item or block tag.
    private static boolean registerTags(RetromodTransformer t, Forms forms) {
        ClassNode pairs = forms.read(TAGS + "$BlockItems");
        if (pairs == null && forms.readable()) return false;
        boolean any = false;
        for (String[] kind : new String[][] {{"$Items", "item"}, {"$Blocks", "block"}}) {
            String owner = TAGS + kind[0];
            for (String name : removedTagViews(pairs)) {
                if (!forms.lacksField(owner, name, TAG_KEY)) continue;
                t.registerStaticFieldAccessor(owner, name, TAGS + "$BlockItems", name, "L" + BLOCK_ITEM_TAG + ";",
                        null, null, null, BLOCK_ITEM_TAG, kind[1], "()" + TAG_KEY, null);
                any = true;
            }
        }
        return any;
    }

    /** The views 26.4.0.34 removed whose pair the host declares; unreadable, every removed view. */
    static List<String> removedTagViews(ClassNode pairs) {
        if (pairs == null) return BlockItemTagNames.ALL;
        // A pair 26.4.0.0 never had a view of, such as ICE, gets no accessor.
        java.util.Set<String> declared = new java.util.HashSet<>();
        for (FieldNode field : pairs.fields) {
            if ((field.access & ACC_STATIC) != 0 && field.desc.equals("L" + BLOCK_ITEM_TAG + ";")) declared.add(field.name);
        }
        return BlockItemTagNames.ALL.stream().filter(declared::contains).toList();
    }

    // The player events carry a ServerPlayer; the original player of a clone is one too.
    private static boolean registerPlayerEvents(RetromodTransformer t, Forms forms) {
        String clone = NEO + "event/entity/player/PlayerEvent$Clone";
        String oldOriginal = "()L" + PLAYER + ";";
        if (!forms.lacks(clone, "getOriginal", oldOriginal)) return false;
        t.registerMethodRedirect(clone, "getOriginal", oldOriginal, clone, "getOriginal", "()L" + SERVER_PLAYER + ";");
        // A mod that posts a container event builds it from a server player, the only kind that opens a menu.
        String container = NEO + "event/entity/player/PlayerContainerEvent";
        String menu = "Lnet/minecraft/world/inventory/AbstractContainerMenu;";
        for (String kind : List.of("$Open", "$Close")) {
            t.registerConstructorRedirect(container + kind, "(L" + PLAYER + ";" + menu + ")V", HELPER,
                    "container" + kind.substring(1), "(L" + PLAYER + ";" + menu + ")L" + container + kind + ";");
        }
        // The conversion timer setter became an IntConsumer.
        String convert = "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EntityType;";
        t.registerMethodRedirect(NEO + "event/EventHooks", "canLivingConvert", convert + "Ljava/util/function/Consumer;)Z",
                HELPER, "canLivingConvert", convert + "Ljava/util/function/Consumer;)Z");
        return true;
    }

    // ArrowLooseEvent lost hasAmmo, which was true on every event the host fired: the bow fires it only with a projectile.
    private static boolean registerArrows(RetromodTransformer t, Forms forms) {
        String loose = NEO + "event/entity/player/ArrowLooseEvent";
        if (!forms.lacks(loose, "hasAmmo", "()Z")) return false;
        t.registerMethodRedirect(loose, "hasAmmo", "()Z", HELPER, "hasAmmo", "(L" + loose + ";)Z", true);
        // The hook dropped the same flag, which the event no longer carries.
        String head = "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;L" + PLAYER + ";I";
        t.registerArgDropMethodRedirect(NEO + "event/EventHooks", "onArrowLoose", head + "Z)I", NEO + "event/EventHooks", "onArrowLoose", head + ")I");
        return true;
    }

    // IHolderExtension.getKey() is gone; it answered the holder's unwrapped key or null.
    private static boolean registerHolderKeys(RetromodTransformer t, Forms forms) {
        if (!forms.lacks(HOLDER_EXTENSION, "getKey", KEY_GETTER)) return false;
        String helperDesc = "(L" + HOLDER + ";)Lnet/minecraft/resources/ResourceKey;";
        for (String owner : List.of(HOLDER, HOLDER + "$Reference", HOLDER + "$Direct", HOLDER_EXTENSION,
                NEO + "registries/DeferredItem", NEO + "registries/DeferredBlock")) {
            t.registerMethodRedirect(owner, "getKey", KEY_GETTER, HELPER, "getKey", helperDesc, true);
        }
        return true;
    }

    // An item's creator mod id no longer takes the registries; calls and overrides are fixed per class, so a super call stays one.
    private static boolean registerItems(RetromodTransformer t, Forms forms) {
        if (!forms.lacks(ITEM_EXTENSION, "getCreatorModId", OLD_CREATOR)) return false;
        t.enablePostProcess(LegacyNeoForgeBeta34Overrides.CREATOR);
        return true;
    }

    // Item fonts left the client item extension, the hand transform was renamed, and decorators extract in two passes.
    private static boolean registerClientItems(RetromodTransformer t, Forms forms) {
        boolean any = false;
        String getFont = "(" + STACK + "L" + FONT_CONTEXT + ";)" + FONT;
        if (forms.lacks(ITEM_EXTENSIONS, "getFont", getFont)) {
            RebuiltApiClasses.registerTree(t, ITEM_FONTS);
            String fontOf = "(L" + ITEM_EXTENSIONS + ";" + getFont.substring(1);
            t.registerMethodRedirect(ITEM_EXTENSIONS, "getFont", getFont, ITEM_FONTS, "getFont", fontOf, true);
            // An override's own super call gets NeoForge's old default, so the helper does not run the override again.
            t.registerSuperCallHelper(ITEM_FONTS, "getFont", fontOf, "defaultFont");
            for (String hook : List.of("getTooltipFont", "getItemCountFont", "getSelectedNameFont")) {
                String desc = "(" + STACK + FONT + ")" + FONT;
                t.registerMethodRedirect(CLIENT_HOOKS, hook, desc, ITEM_FONTS, hook, desc);
            }
            any = true;
        }
        if (forms.lacks(ITEM_EXTENSIONS, "applyForgeHandTransform", HAND_TRANSFORM)) {
            t.registerMethodRedirect(ITEM_EXTENSIONS, "applyForgeHandTransform", HAND_TRANSFORM, ITEM_EXTENSIONS,
                    "applyCustomHandTransform", HAND_TRANSFORM);
            t.enablePostProcess(LegacyNeoForgeBeta34Overrides.HAND);
            any = true;
        }
        String oldRender = "(" + DECORATE_ARGS + ")Z";
        if (forms.lacks(DECORATOR, "render", oldRender)) {
            // A decorator lambda implements the main pass; its old result was never read.
            t.registerLambdaAdapter(DECORATOR, "render", oldRender, new RetromodTransformer.LambdaAdapter(DECORATOR,
                    "extractMainDecorations", "(" + DECORATE_ARGS + ")V", null, null, null, true));
            t.registerMethodRedirect(DECORATOR_HANDLER, "render", "(" + DECORATE_ARGS + ")V", HELPER, "decorate",
                    "(L" + DECORATOR_HANDLER + ";" + DECORATE_ARGS + ")V", true);
            t.enablePostProcess(LegacyNeoForgeBeta34Overrides.DECORATOR);
            any = true;
        }
        if (forms.lacks(FLUID_TINT, "colorAsStack", OLD_TINT)) {
            t.registerMethodRedirect(FLUID_TINT, "colorAsStack", OLD_TINT, FLUID_TINT, "colorAsStack", NEW_TINT);
            t.enablePostProcess(LegacyNeoForgeBeta34Overrides.TINT);
            any = true;
        }
        return any;
    }

    // The fire hooks and the rail shape query were renamed, and a neighbor's signal change reaches handlesAnalogSignal instead of onNeighborChange.
    private static boolean registerBlocks(RetromodTransformer t, Forms forms) {
        boolean any = false;
        if (forms.lacks(BLOCK_EXTENSION, "getFlammability", BLOCK_FIRE)) {
            FIRE_RENAMES.forEach((oldName, newName) -> {
                // A call through any block class, a vanilla subclass or the mod's own, keeps its kind, so a super call stays one.
                t.registerInheritedMethodRedirect(BLOCK, oldName, BLOCK_FIRE, BLOCK, newName, BLOCK_FIRE);
                t.registerMethodRedirect(BLOCK_EXTENSION, oldName, BLOCK_FIRE, BLOCK_EXTENSION, newName, BLOCK_FIRE);
                for (String state : List.of(BLOCK_STATE, STATE_BASE, STATE_EXTENSION)) {
                    t.registerMethodRedirect(state, oldName, STATE_FIRE, state, newName, STATE_FIRE);
                }
            });
            t.enablePostProcess(LegacyNeoForgeBeta34Overrides.FIRE);
            any = true;
        }
        if (forms.lacks(BLOCK_EXTENSION, "onNeighborChange", LegacyNeoForgeBeta34Overrides.OLD_NEIGHBOR)) {
            t.enablePostProcess(LegacyNeoForgeBeta34Overrides.NEIGHBOR);
            any = true;
        }
        // A rail's shape query kept its arguments and took a new name; calls through any rail keep their kind.
        if (forms.lacks(RAIL_EXTENSION, "getRailDirection", RAIL_SHAPE)) {
            t.registerInheritedMethodRedirect(BASE_RAIL, "getRailDirection", RAIL_SHAPE, BASE_RAIL, "getRailShape", RAIL_SHAPE);
            t.registerMethodRedirect(RAIL_EXTENSION, "getRailDirection", RAIL_SHAPE, RAIL_EXTENSION, "getRailShape", RAIL_SHAPE);
            t.enablePostProcess(LegacyNeoForgeBeta34Overrides.RAIL);
            any = true;
        }
        return any;
    }

    // Members NeoForge patched into vanilla classes, which 26.4.0.34 dropped: fire, entity type, bucket and saved data.
    private static boolean registerPatchedMembers(RetromodTransformer t, Forms forms) {
        // FireBlock.canCatchFire became FireBlockExtension.canBurn with the same arguments; calls through any fire block keep their kind.
        if (forms.has(FIRE_BLOCK_EXTENSION)) {
            t.registerInheritedMethodRedirect(FIRE_BLOCK, "canCatchFire", CATCH_FIRE, FIRE_BLOCK, "canBurn", CATCH_FIRE);
        }
        if (!forms.patchesMoved()) return false;
        // The builder's setters stored suppliers the type answered with; vanilla's setters hold the same values.
        String builder = "L" + ENTITY_BUILDER + ";";
        t.registerMethodRedirect(ENTITY_BUILDER, "setTrackingRange", "(I)" + builder, ENTITY_BUILDER, "clientTrackingRange", "(I)" + builder);
        t.registerMethodRedirect(ENTITY_BUILDER, "setUpdateInterval", "(I)" + builder, ENTITY_BUILDER, "updateInterval", "(I)" + builder);
        t.registerMethodRedirect(ENTITY_BUILDER, "setShouldReceiveVelocityUpdates", "(Z)" + builder, HELPER, "velocityUpdates",
                "(" + builder + "Z)" + builder, true);
        // The bucket's fluid is protected again, as in vanilla; vanilla's getContent() reads it for any caller.
        t.registerFieldAccessorRedirect(BUCKET_ITEM, "content", "getContent", "()Lnet/minecraft/world/level/material/Fluid;", null, null);
        registerSavedDataFactories(t);
        return true;
    }

    // A saved data type built from level factories becomes a vanilla one per level, made when a storage is asked for it.
    private static void registerSavedDataFactories(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, SAVED_DATA_TYPES);
        t.registerClassRedirect(SAVED_DATA_TYPE + "$Factory", SAVED_DATA_TYPES + "$Factory");
        String factories = "Lnet/minecraft/resources/Identifier;L" + SAVED_DATA_TYPES + "$Factory;L" + SAVED_DATA_TYPES + "$Factory;";
        String type = "L" + SAVED_DATA_TYPE + ";";
        for (String tail : List.of("", "Lnet/minecraft/util/datafix/DataFixTypes;")) {
            t.registerConstructorRedirect(SAVED_DATA_TYPE, "(" + factories + tail + ")V", SAVED_DATA_TYPES, "of", "(" + factories + tail + ")" + type);
        }
        String storage = "L" + SAVED_DATA_STORAGE + ";";
        String data = "L" + SAVED_DATA + ";";
        for (String lookup : List.of("computeIfAbsent", "get")) {
            t.registerMethodRedirect(SAVED_DATA_STORAGE, lookup, "(" + type + ")" + data, SAVED_DATA_TYPES, lookup,
                    "(" + storage + type + ")" + data, true);
        }
        t.registerMethodRedirect(SAVED_DATA_STORAGE, "set", "(" + type + data + ")V", SAVED_DATA_TYPES, "set", "(" + storage + type + data + ")V", true);
    }

    private static Map<String, String> fireRenames() {
        Map<String, String> renames = new LinkedHashMap<>();
        renames.put("getFlammability", "getBurnOdds");
        renames.put("getFireSpreadSpeed", "getIgniteOdds");
        return java.util.Collections.unmodifiableMap(renames);
    }

    /** Old HUD class name to its 26.4.0.34 name. */
    private static Map<String, String> hudRenames() {
        Map<String, String> renames = new LinkedHashMap<>();
        for (String event : List.of("RegisterGuiLayersEvent", "RegisterGuiLayersEvent$Ordering", "RenderGuiEvent", "RenderGuiEvent$Pre",
                "RenderGuiEvent$Post", "RenderGuiLayerEvent", "RenderGuiLayerEvent$Pre", "RenderGuiLayerEvent$Post",
                "CustomizeGuiOverlayEvent", "CustomizeGuiOverlayEvent$BossEventProgress", "CustomizeGuiOverlayEvent$Chat")) {
            renames.put(CLIENT_EVENT + event, CLIENT_EVENT + event.replace("Gui", "Hud"));
        }
        for (String gui : List.of("GuiLayer", "GuiLayerManager", "GuiLayerManager$NamedLayer", "VanillaGuiLayers")) {
            renames.put(CLIENT_GUI + gui, CLIENT_GUI + gui.replace("Gui", "Hud"));
        }
        return java.util.Collections.unmodifiableMap(renames);
    }

    /** The host class for {@code guiName}, or for its Hud name on a build that renamed it; null when neither is readable. */
    public static ClassNode readHud(Function<String, ClassNode> host, String guiName) {
        ClassNode gui = host.apply(guiName);
        if (gui != null) return gui;
        String hud = HUD_RENAMES.get(guiName);
        return hud == null ? null : host.apply(hud);
    }

    /** Static stand-ins for the removed members whose replacement takes other arguments. */
    static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, HELPER, null, "java/lang/Object", null);

        // getKey(holder): holder.unwrapKey().orElse(null)
        MethodVisitor key = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "getKey", "(L" + HOLDER + ";)Lnet/minecraft/resources/ResourceKey;", null, null);
        key.visitCode();
        key.visitVarInsn(ALOAD, 0);
        key.visitMethodInsn(INVOKEINTERFACE, HOLDER, "unwrapKey", "()Ljava/util/Optional;", true);
        key.visitInsn(ACONST_NULL);
        key.visitMethodInsn(INVOKEVIRTUAL, "java/util/Optional", "orElse", "(Ljava/lang/Object;)Ljava/lang/Object;", false);
        key.visitTypeInsn(CHECKCAST, "net/minecraft/resources/ResourceKey");
        key.visitInsn(ARETURN);
        key.visitMaxs(0, 0);
        key.visitEnd();

        emitRegistries(cw);
        emitNeighborChanged(cw);

        // decorate(handler, graphics, font, stack, x, y): the main decoration pass, which old decorators draw in.
        MethodVisitor decorate = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "decorate", "(L" + DECORATOR_HANDLER + ";" + DECORATE_ARGS + ")V", null, null);
        decorate.visitCode();
        for (int slot = 0; slot <= 3; slot++) decorate.visitVarInsn(ALOAD, slot);
        decorate.visitVarInsn(ILOAD, 4);
        decorate.visitVarInsn(ILOAD, 5);
        decorate.visitInsn(ICONST_1);
        decorate.visitMethodInsn(INVOKEVIRTUAL, DECORATOR_HANDLER, "extractDecorations", "(" + DECORATE_ARGS + "Z)V", false);
        decorate.visitInsn(RETURN);
        decorate.visitMaxs(0, 0);
        decorate.visitEnd();

        // hasAmmo(event): true, as for every event 26.4.0.0 fired itself.
        MethodVisitor ammo = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "hasAmmo", "(L" + NEO + "event/entity/player/ArrowLooseEvent;)Z", null, null);
        ammo.visitCode();
        ammo.visitInsn(ICONST_1);
        ammo.visitInsn(IRETURN);
        ammo.visitMaxs(0, 0);
        ammo.visitEnd();

        emitContainerEvent(cw, "Open");
        emitContainerEvent(cw, "Close");
        emitCanConvert(cw);
        emitVelocityUpdates(cw);
        cw.visitEnd();
        return cw.toByteArray();
    }

    // velocityUpdates(builder, receive): on NeoForge 26.3 and 26.4.0.0, false made the type's hasUpdateInterval() answer
    // false, so the server sent the entity no periodic updates; vanilla's noUpdateInterval() does that now. True was the default.
    private static void emitVelocityUpdates(ClassWriter cw) {
        String builder = "L" + ENTITY_BUILDER + ";";
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "velocityUpdates", "(" + builder + "Z)" + builder, null, null);
        mv.visitCode();
        Label off = new Label();
        mv.visitVarInsn(ILOAD, 1);
        mv.visitJumpInsn(IFEQ, off);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitInsn(ARETURN);
        mv.visitLabel(off);
        mv.visitFrame(F_SAME, 0, null, 0, null);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKEVIRTUAL, ENTITY_BUILDER, "noUpdateInterval", "()" + builder, false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    // registries(): the running server's registries, or null with no server, for an old getCreatorModId override.
    private static void emitRegistries(ClassWriter cw) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "registries", "()Lnet/minecraft/core/HolderLookup$Provider;", null, null);
        mv.visitCode();
        Label none = new Label();
        mv.visitMethodInsn(INVOKESTATIC, NEO + "server/ServerLifecycleHooks", "getCurrentServer", "()Lnet/minecraft/server/MinecraftServer;", false);
        mv.visitInsn(DUP);
        mv.visitJumpInsn(IFNULL, none);
        mv.visitMethodInsn(INVOKEVIRTUAL, "net/minecraft/server/MinecraftServer", "registryAccess", "()Lnet/minecraft/core/RegistryAccess$Frozen;", false);
        mv.visitInsn(ARETURN);
        mv.visitLabel(none);
        mv.visitFrame(F_SAME1, 0, null, 1, new Object[] {"net/minecraft/server/MinecraftServer"});
        mv.visitInsn(POP);
        mv.visitInsn(ACONST_NULL);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    // neighborChanged(block, state, level, pos, neighbor): 26.4.0.0 dispatched to the block's onNeighborChange; on later
    // builds that reaches the block through handlesAnalogSignal(state, level, neighbor, side toward neighbor, false), whose
    // bridge in an old block calls its own hook.
    private static void emitNeighborChanged(ClassWriter cw) {
        String desc = "(L" + BLOCK + ";Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelReader;"
                + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)V";
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "neighborChanged", desc, null, null);
        mv.visitCode();
        Label none = new Label();
        for (String axis : List.of("getX", "getY", "getZ")) {
            mv.visitVarInsn(ALOAD, 4);
            mv.visitMethodInsn(INVOKEVIRTUAL, "net/minecraft/core/BlockPos", axis, "()I", false);
            mv.visitVarInsn(ALOAD, 3);
            mv.visitMethodInsn(INVOKEVIRTUAL, "net/minecraft/core/BlockPos", axis, "()I", false);
            mv.visitInsn(ISUB);
        }
        mv.visitInsn(ACONST_NULL);
        mv.visitMethodInsn(INVOKESTATIC, "net/minecraft/core/Direction", "getNearest", "(IIILnet/minecraft/core/Direction;)Lnet/minecraft/core/Direction;", false);
        mv.visitVarInsn(ASTORE, 5);
        mv.visitVarInsn(ALOAD, 5);
        mv.visitJumpInsn(IFNULL, none);
        // The host asks with the changed block's position and the side of this block that faces it.
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitVarInsn(ALOAD, 2);
        mv.visitVarInsn(ALOAD, 4);
        mv.visitVarInsn(ALOAD, 5);
        mv.visitInsn(ICONST_0);
        mv.visitMethodInsn(INVOKEVIRTUAL, BLOCK, "handlesAnalogSignal", LegacyNeoForgeBeta34Overrides.ANALOG, false);
        mv.visitInsn(POP);
        mv.visitLabel(none);
        mv.visitFrame(F_APPEND, 1, new Object[] {"net/minecraft/core/Direction"}, 0, null);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    // containerOpen(player, menu): the event over the server player that opened the menu.
    private static void emitContainerEvent(ClassWriter cw, String kind) {
        String event = NEO + "event/entity/player/PlayerContainerEvent$" + kind;
        String menu = "Lnet/minecraft/world/inventory/AbstractContainerMenu;";
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "container" + kind, "(L" + PLAYER + ";" + menu + ")L" + event + ";", null, null);
        mv.visitCode();
        mv.visitTypeInsn(NEW, event);
        mv.visitInsn(DUP);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitTypeInsn(CHECKCAST, SERVER_PLAYER);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKESPECIAL, event, "<init>", "(L" + SERVER_PLAYER + ";" + menu + ")V", false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    // canLivingConvert(entity, type, timer): the IntConsumer form, with each new time boxed for the old Consumer.
    private static void emitCanConvert(ClassWriter cw) {
        String head = "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EntityType;";
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "canLivingConvert", head + "Ljava/util/function/Consumer;)Z", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitVarInsn(ALOAD, 2);
        mv.visitInvokeDynamicInsn("accept", "(Ljava/util/function/Consumer;)Ljava/util/function/IntConsumer;",
                new org.objectweb.asm.Handle(H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                                + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                                + "Ljava/lang/invoke/CallSite;", false),
                org.objectweb.asm.Type.getType("(I)V"),
                new org.objectweb.asm.Handle(H_INVOKESTATIC, HELPER, "acceptBoxed", "(Ljava/util/function/Consumer;I)V", false),
                org.objectweb.asm.Type.getType("(I)V"));
        mv.visitMethodInsn(INVOKESTATIC, NEO + "event/EventHooks", "canLivingConvert", head + "Ljava/util/function/IntConsumer;)Z", false);
        mv.visitInsn(IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        MethodVisitor boxed = cw.visitMethod(ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC, "acceptBoxed", "(Ljava/util/function/Consumer;I)V", null, null);
        boxed.visitCode();
        boxed.visitVarInsn(ALOAD, 0);
        boxed.visitVarInsn(ILOAD, 1);
        boxed.visitMethodInsn(INVOKESTATIC, "java/lang/Integer", "valueOf", "(I)Ljava/lang/Integer;", false);
        boxed.visitMethodInsn(INVOKEINTERFACE, "java/util/function/Consumer", "accept", "(Ljava/lang/Object;)V", true);
        boxed.visitInsn(RETURN);
        boxed.visitMaxs(0, 0);
        boxed.visitEnd();
    }

    /** What the host has, read once per class; an unreadable host counts as the newest build. */
    static final class Forms {
        private final Function<String, ClassNode> host;
        private final Map<String, ClassNode> read = new java.util.HashMap<>();
        private Boolean readable;

        Forms(Function<String, ClassNode> host) {
            this.host = host;
        }

        ClassNode read(String name) {
            return read.computeIfAbsent(name, host);
        }

        /** Whether any NeoForge class of the host can be read, so a missing class is really missing. */
        boolean readable() {
            if (readable == null) readable = read(NEO + "common/NeoForge") != null || read(NEO + "common/NeoForgeMod") != null;
            return readable;
        }

        /** Whether the host has no class {@code name}. */
        boolean gone(String name) {
            return read(name) == null;
        }

        /** Whether the host has the class {@code name}; an unreadable host counts as having it. */
        boolean has(String name) {
            return read(name) != null || !readable();
        }

        /** Whether NeoForge's patches into vanilla classes have 26.4.0.34's shape. */
        boolean patchesMoved() {
            // Offline host folders hold the vanilla client, so the patched members cannot be read; the HUD layer rename,
            // in the same build, stands in for them, and an unreadable host counts as the newest build.
            return gone(GUI_LAYER);
        }

        /** Whether {@code owner} does not declare the method; an unreadable owner counts as lacking it. */
        boolean lacks(String owner, String name, String desc) {
            ClassNode node = read(owner);
            if (node == null) return true;
            for (MethodNode method : node.methods) {
                if (method.name.equals(name) && method.desc.equals(desc)) return false;
            }
            return true;
        }

        boolean lacksField(String owner, String name, String desc) {
            ClassNode node = read(owner);
            if (node == null) return true;
            for (FieldNode field : node.fields) {
                if (field.name.equals(name) && field.desc.equals(desc)) return false;
            }
            return true;
        }
    }
}
