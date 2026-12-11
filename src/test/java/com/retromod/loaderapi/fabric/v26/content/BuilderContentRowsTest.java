/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.content;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.LoaderApiContext;
import com.retromod.loaderapi.LoaderApiRuntime;
import com.retromod.loaderapi.fabric.v26.BuilderContentRows;
import com.retromod.shim.api.fabric.FabricBlockSettingsShim;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Old object builder, item, content registry and networking calls reach their 26.x members and helpers on each host. */
class BuilderContentRowsTest {

    private static final String API = "net/fabricmc/fabric/api/";
    private static final String MOD_CLASS = "test/fabricapi/BuilderCaller";
    private static final String FBS = API + "object/builder/v1/block/FabricBlockSettings";
    private static final String PROPS = "net/minecraft/world/level/block/state/BlockBehaviour$Properties";
    private static final String L_PROPS = "L" + PROPS + ";";
    private static final String PREDICATE = "Lnet/minecraft/world/level/block/state/BlockBehaviour$StatePredicate;";
    private static final String SETTINGS = "com/retromod/legacyapi/fabric/object/LegacyBlockSettings";
    private static final String STATE_HELPERS = "com/retromod/legacyapi/minecraft/world/level/block/state/";
    private static final String WOOD = API + "object/builder/v1/block/type/WoodTypeBuilder";
    private static final String SET = API + "object/builder/v1/block/type/BlockSetTypeBuilder";
    private static final String SOUND = "Lnet/minecraft/world/level/block/SoundType;";
    private static final String LEGACY_SOUND = "Lcom/retromod/legacyapi/minecraft/world/level/block/LegacySoundType;";
    private static final String TYPES_264 = "com/retromod/legacyapi/fabric/object/LegacyFabricBlockTypes264";
    private static final String ID = "Lnet/minecraft/resources/Identifier;";
    private static final String SET_TYPE = "Lnet/minecraft/world/level/block/state/properties/BlockSetType;";
    private static final String WOOD_TYPE = "Lnet/minecraft/world/level/block/state/properties/WoodType;";
    private static final String TRADES = API + "object/builder/v1/trade/TradeOfferHelper";
    private static final String POOLS = TRADES + "$WanderingTraderOffersBuilder";
    private static final String LEGACY_TRADES = "com/retromod/loaderapi/fabric/v26/content/LegacyTrades";
    private static final String LISTING = "Lcom/retromod/generated/LegacyItemListing;";
    private static final String POI = API + "object/builder/v1/world/poi/PointOfInterestHelper";
    private static final String POI_HELPER = API + "object/builder/v1/world/poi/PoiHelper";
    private static final String POI_TYPE = "Lnet/minecraft/world/entity/ai/village/poi/PoiType;";
    private static final String BLOCKS = "[Lnet/minecraft/world/level/block/Block;";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @BeforeEach
    void reset() {
        transformer.clearRedirectsForTesting();
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("Old FabricBlockSettings setters reach block properties or the rebuilt setter helpers")
    void blockSettingsSetters() {
        registerRuntime("26.3");
        List<String> calls = calls(transform(
                FBS + ".luminance(I)L" + FBS + ";",
                FBS + ".solidBlock(" + PREDICATE + ")L" + FBS + ";",
                FBS + ".pistonBehavior(Lnet/minecraft/world/level/material/PushReaction;)L" + FBS + ";",
                FBS + ".breakByHand(Z)L" + FBS + ";",
                FBS + ".drops(" + ID + ")L" + FBS + ";",
                "static " + FBS + ".copyOf(Lnet/minecraft/world/level/block/state/BlockBehaviour;)L" + FBS + ";"));
        assertEquals(List.of(
                "INVOKESTATIC " + SETTINGS + ".lightLevel(" + L_PROPS + "I)" + L_PROPS,
                "INVOKEVIRTUAL " + PROPS + ".isRedstoneConductor(" + PREDICATE + ")" + L_PROPS,
                "INVOKEVIRTUAL " + PROPS + ".pushReaction(Lnet/minecraft/world/level/material/PushReaction;)" + L_PROPS,
                "INVOKESTATIC " + SETTINGS + ".breakByHand(" + L_PROPS + "Z)" + L_PROPS,
                "INVOKESTATIC " + SETTINGS + ".drops(" + L_PROPS + ID + ")" + L_PROPS,
                "INVOKESTATIC " + PROPS + ".ofFullCopy(Lnet/minecraft/world/level/block/state/BlockBehaviour;)" + L_PROPS),
                calls);
        assertTrue(transformer.getSyntheticClasses().containsKey(SETTINGS), "the setter helper travels with the mod");
    }

    @Test
    @DisplayName("blockVision keeps the host setter until 26.3 changed it, then takes the rebuilt one")
    void blockVisionFollowsTheHost() {
        String call = FBS + ".blockVision(" + PREDICATE + ")L" + FBS + ";";
        registerRuntime("26.2");
        assertEquals(List.of("INVOKEVIRTUAL " + PROPS + ".isViewBlocking(" + PREDICATE + ")" + L_PROPS), calls(transform(call)));
        transformer.clearRedirectsForTesting();
        registerRuntime("26.3");
        assertEquals(List.of("INVOKESTATIC " + STATE_HELPERS + "LegacyBlockProperties263.isViewBlocking(" + L_PROPS
                + PREDICATE + ")" + L_PROPS), calls(transform(call)));
    }

    @Test
    @DisplayName("Wood and block set builders take 26.3's names, and 26.4's sound set keys through the rebuilt helper")
    void woodAndBlockSetBuilders() {
        String woodSound = WOOD + ".soundGroup(" + SOUND + ")L" + WOOD + ";";
        String register = WOOD + ".register(" + ID + SET_TYPE + ")" + WOOD_TYPE;
        String setRegister = SET + ".register(" + ID + ")" + SET_TYPE;
        registerRuntime("26.3");
        assertEquals(List.of("INVOKEVIRTUAL " + WOOD + ".soundType(" + SOUND + ")L" + WOOD + ";",
                "INVOKEVIRTUAL " + register,
                "INVOKEVIRTUAL " + setRegister), calls(transform(woodSound, register, setRegister)));
        transformer.clearRedirectsForTesting();
        registerRuntime("26.4");
        assertEquals(List.of("INVOKESTATIC " + TYPES_264 + ".soundType(L" + WOOD + ";" + LEGACY_SOUND + ")L" + WOOD + ";",
                "INVOKESTATIC " + TYPES_264 + ".register(L" + WOOD + ";" + ID + SET_TYPE + ")" + WOOD_TYPE,
                "INVOKESTATIC " + TYPES_264 + ".register(L" + SET + ";" + ID + ")" + SET_TYPE),
                calls(transform(woodSound, register, setRegister)));
        assertTrue(transformer.getSyntheticClasses().containsKey(TYPES_264), "the 26.4 helper travels with the mod");
    }

    @Test
    @DisplayName("A mod built for 26.3 keeps its soundType setters on 26.3 and reaches the sound set helper on 26.4")
    void soundTypeSettersFromMods263() {
        String[] setters = {WOOD + ".soundType(" + SOUND + ")L" + WOOD + ";",
                WOOD + ".hangingSignSoundType(" + SOUND + ")L" + WOOD + ";",
                SET + ".soundType(" + SOUND + ")L" + SET + ";"};
        registerRuntime("26.3");
        assertEquals(List.of("INVOKEVIRTUAL " + setters[0], "INVOKEVIRTUAL " + setters[1], "INVOKEVIRTUAL " + setters[2]),
                calls(transform(setters)), "26.3 still has the setters");
        transformer.clearRedirectsForTesting();
        registerRuntime("26.4");
        assertEquals(List.of("INVOKESTATIC " + TYPES_264 + ".soundType(L" + WOOD + ";" + LEGACY_SOUND + ")L" + WOOD + ";",
                "INVOKESTATIC " + TYPES_264 + ".hangingSignSoundType(L" + WOOD + ";" + LEGACY_SOUND + ")L" + WOOD + ";",
                "INVOKESTATIC " + TYPES_264 + ".soundType(L" + SET + ";" + LEGACY_SOUND + ")L" + SET + ";"),
                calls(transform(setters)));
    }

    @Test
    @DisplayName("1.21's rebalanced wandering trader builder and its pool ids reach LegacyTrades")
    void wanderingTraderPools() {
        registerRuntime("26.3");
        ClassNode out = transform(
                "static " + TRADES + ".registerRebalancedWanderingTraderOffers(Ljava/util/function/Consumer;)V",
                "itf " + POOLS + ".addOffersToPool(" + ID + "[" + LISTING + ")L" + POOLS + ";",
                "itf " + POOLS + ".addAll(" + ID + "Ljava/util/Collection;)L" + POOLS + ";",
                "field " + POOLS + ".BUY_ITEMS_POOL:" + ID);
        String pools = "L" + LEGACY_TRADES + "$WandererPools;";
        assertEquals(List.of(
                "INVOKESTATIC " + LEGACY_TRADES + ".registerWandererPools(Ljava/util/function/Consumer;)V",
                "INVOKESTATIC " + LEGACY_TRADES + ".addOffersToPool(Ljava/lang/Object;Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;",
                // Fabric API 1.21's addAll made a new pool, so it is a custom pool, not a vanilla list.
                "INVOKESTATIC " + LEGACY_TRADES + ".addAll(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"),
                calls(out));
        assertEquals(List.of("com/retromod/legacyapi/fabric/trade/LegacyWandererPools.BUY_ITEMS_POOL:" + ID), fields(out));
        assertEquals(LEGACY_TRADES + "$WandererPools", transformer.getClassRedirects().get(POOLS), pools);
    }

    @Test
    @DisplayName("Points of interest register through PoiHelper until 26.4 removed it, then through PoiTypes")
    void pointsOfInterest() {
        String predicate = "static " + POI + ".register(" + ID + "ILjava/util/function/Predicate;I" + BLOCKS + ")" + POI_TYPE;
        String plain = "static " + POI + ".register(" + ID + "II" + BLOCKS + ")" + POI_TYPE;
        registerRuntime("26.3");
        assertEquals(List.of("INVOKESTATIC com/retromod/legacyapi/fabric/object/LegacyPoiHelper.register(" + ID
                + "ILjava/util/function/Predicate;I" + BLOCKS + ")" + POI_TYPE), calls(transform(predicate)));
        transformer.clearRedirectsForTesting();
        registerRuntime("26.4");
        assertEquals(List.of("INVOKESTATIC com/retromod/legacyapi/fabric/object/LegacyPoiHelper264.register(" + ID + "II"
                + BLOCKS + ")" + POI_TYPE), calls(transform(plain)));
    }

    @Test
    @DisplayName("A mod built for 26.3 keeps PoiHelper on 26.3 and reaches the rebuilt helper on 26.4, which removed it")
    void poiHelperFromMods263() {
        String blocks = "static " + POI_HELPER + ".register(" + ID + "II" + BLOCKS + ")" + POI_TYPE;
        String states = "static " + POI_HELPER + ".register(" + ID + "IILjava/lang/Iterable;)" + POI_TYPE;
        registerRuntime("26.3");
        assertEquals(List.of("INVOKESTATIC " + POI_HELPER + ".register(" + ID + "II" + BLOCKS + ")" + POI_TYPE,
                "INVOKESTATIC " + POI_HELPER + ".register(" + ID + "IILjava/lang/Iterable;)" + POI_TYPE),
                calls(transform(blocks, states)), "26.3 still has PoiHelper");
        transformer.clearRedirectsForTesting();
        registerRuntime("26.4");
        String helper = "com/retromod/legacyapi/fabric/object/LegacyPoiHelper264";
        assertEquals(List.of("INVOKESTATIC " + helper + ".register(" + ID + "II" + BLOCKS + ")" + POI_TYPE,
                "INVOKESTATIC " + helper + ".register(" + ID + "IILjava/lang/Iterable;)" + POI_TYPE),
                calls(transform(blocks, states)));
        assertTrue(transformer.getSyntheticClasses().containsKey(helper), "the 26.4 helper travels with the mod");
    }

    @Test
    @DisplayName("The renamed channel callbacks, configuration context and block entity call take their 26.x names")
    void renamedNetworkingAndBlockEntityMembers() {
        registerRuntime("26.4");
        assertEquals(API + "networking/v1/ClientboundPlayChannelEvents$Register",
                transformer.getClassRedirects().get(API + "networking/v1/S2CPlayChannelEvents$Register"));
        assertEquals(API + "networking/v1/ClientboundConfigurationChannelEvents$Unregister",
                transformer.getClassRedirects().get(API + "networking/v1/S2CConfigurationChannelEvents$Unregister"));
        List<String> calls = calls(transform(
                "itf " + API + "client/networking/v1/ClientConfigurationNetworking$Context.networkHandler()"
                        + "Lnet/minecraft/client/multiplayer/ClientConfigurationPacketListenerImpl;",
                "itf " + API + "object/builder/v1/block/entity/FabricBlockEntityType.addSupportedBlock("
                        + "Lnet/minecraft/world/level/block/Block;)V"));
        assertEquals(List.of(
                "INVOKEINTERFACE " + API + "client/networking/v1/ClientConfigurationNetworking$Context.packetListener()"
                        + "Lnet/minecraft/client/multiplayer/ClientConfigurationPacketListenerImpl;",
                "INVOKEINTERFACE " + API + "object/builder/v1/block/entity/FabricBlockEntityType.addValidBlock("
                        + "Lnet/minecraft/world/level/block/Block;)V"), calls);
    }

    @Test
    @DisplayName("ClientPlayNetworking::createC2SPacket and ServerPlayNetworking::createS2CPacket reach the raw channel helpers")
    void rawPacketFactoryReferences() {
        String raw = "(" + ID + "Lnet/minecraft/network/FriendlyByteBuf;)Lnet/minecraft/network/protocol/Packet;";
        String helper = "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;";
        String channels = "com/retromod/loaderapi/fabric/v26/net/LegacyChannels";
        for (String host : List.of("26.3", "26.4")) {
            transformer.clearRedirectsForTesting();
            registerRuntime(host);
            // PuzzlesLib passes both as a BiFunction, so the call lives in the method reference's handle.
            assertEquals(List.of(channels + ".clientCreatePacket" + helper, channels + ".serverCreatePacket" + helper),
                    references(API + "client/networking/v1/ClientPlayNetworking.createC2SPacket" + raw,
                            API + "networking/v1/ServerPlayNetworking.createS2CPacket" + raw), "on " + host);
        }
    }

    @Test
    @DisplayName("Old pick interaction becomes a shared type, and a typed call reaches its erased method")
    void pickInteractionIsShared() {
        registerRuntime("26.3");
        String shared = BuilderContentRows.PICK_AWARE.sharedName();
        assertEquals(shared, transformer.getClassRedirects().get(API + "block/BlockPickInteractionAware"));
        List<String> calls = calls(transform("itf " + API + "block/BlockPickInteractionAware.getPickedStack("
                + "Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/BlockGetter;"
                + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/phys/HitResult;)"
                + "Lnet/minecraft/world/item/ItemStack;"));
        assertEquals(List.of("INVOKEINTERFACE " + shared + ".legacyPickedStack(" + "Ljava/lang/Object;".repeat(5)
                + ")Ljava/lang/Object;"), calls);
    }

    @Test
    @DisplayName("A mod that fires an old login query callback itself passes through the login sender helper")
    void loginQueryStartTypedCall() {
        registerRuntime("26.3");
        String args = "Lnet/minecraft/server/network/ServerLoginPacketListenerImpl;Lnet/minecraft/server/MinecraftServer;";
        List<String> calls = calls(transform("itf " + API + "networking/v1/ServerLoginConnectionEvents$QueryStart.onLoginStart("
                + args + "L" + API + "networking/v1/PacketSender;L" + API + "networking/v1/ServerLoginNetworking$LoginSynchronizer;)V"));
        assertEquals(List.of("INVOKESTATIC com/retromod/loaderapi/fabric/v26/net/LegacyLoginQueries.onLoginStart("
                + "Ljava/lang/Object;".repeat(5) + ")V"), calls);
    }

    @Test
    @DisplayName("Item predicates, block appearance, remainders, dynamic path types and gift loot reach 26.x shapes")
    void renamedContentMembers() {
        registerRuntime("26.4");
        String predicates = API + "object/builder/v1/client/model/FabricModelPredicateProviderRegistry";
        String rebuilt = "com/retromod/legacyapi/minecraft/client/renderer/item/";
        String clamped = "L" + rebuilt + "ClampedItemPropertyFunction;";
        String state = "Lnet/minecraft/world/level/block/state/BlockState;";
        String tail = "Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;" + state + "Lnet/minecraft/core/BlockPos;)" + state;
        String stack = "Lnet/minecraft/world/item/ItemStack;";
        String profession = "Lnet/minecraft/world/entity/npc/villager/VillagerProfession;";
        String mob = API + "object/builder/v1/entity/FabricEntityType$Builder$Mob";
        String placement = "Lnet/minecraft/world/entity/SpawnPlacementType;Lnet/minecraft/world/level/levelgen/Heightmap$Types;"
                + "Lnet/minecraft/world/entity/SpawnPlacements$SpawnPredicate;";
        List<String> calls = calls(transform(
                "static " + predicates + ".register(Lnet/minecraft/world/item/Item;" + ID
                        + "Lnet/minecraft/client/renderer/item/ClampedItemPropertyFunction;)V",
                "static " + predicates + ".register(" + ID + clamped + ")V",
                "itf " + API + "block/v1/FabricBlockState.getAppearance(Lnet/minecraft/client/renderer/block/BlockAndTintGetter;" + tail,
                "itf " + API + "item/v1/FabricItem.getRecipeRemainder(" + stack + ")" + stack,
                "static " + API + "registry/LandPathNodeTypesRegistry.registerDynamic(Lnet/minecraft/world/level/block/Block;"
                        + "Lcom/retromod/generated/legacyevents/LandDynamicPathProvider;)V",
                "static " + API + "registry/VillagerInteractionRegistries.registerGiftLootTable(" + profession + ID + ")V",
                "itf " + mob + ".spawnRestriction(" + placement + ")L" + mob + ";"));
        assertEquals(List.of(
                "INVOKESTATIC " + rebuilt + "ItemProperties.register(Lnet/minecraft/world/item/Item;" + ID + clamped + ")V",
                "INVOKESTATIC " + rebuilt + "ItemProperties.fabricRegisterGeneric(" + ID + clamped + ")V",
                "INVOKEINTERFACE " + API + "block/v1/FabricBlockState.getAppearance(Lnet/minecraft/world/level/BlockAndLightGetter;" + tail,
                "INVOKESTATIC com/retromod/legacyapi/fabric/item/LegacyFabricItems.getRecipeRemainder(Ljava/lang/Object;" + stack + ")" + stack,
                "INVOKESTATIC " + API + "registry/LandPathTypeRegistry.registerDynamic(Lnet/minecraft/world/level/block/Block;L" + API
                        + "registry/LandPathTypeRegistry$DynamicPathTypeProvider;)V",
                "INVOKESTATIC com/retromod/legacyapi/fabric/registry/LegacyFabricRegistries.registerGiftLootTable(" + profession + ID + ")V",
                "INVOKEINTERFACE " + mob + ".spawnPlacement(" + placement + ")L" + mob + ";"),
                calls);
        assertEquals(BuilderContentRows.ATTRIBUTE_MODIFIERS.sharedName(),
                transformer.getClassRedirects().get(API + "item/v1/ModifyItemAttributeModifiersCallback"),
                "old libraries register on one shared attribute event");
        assertEquals("com/retromod/legacyapi/minecraft/client/renderer/item/ItemProperties",
                transformer.getClassRedirects().get(predicates));
    }

    @Test
    @DisplayName("getStrippedBlockState answers null for a state no old mod made strippable")
    void strippedStateOfAnUnknownState() {
        assertNull(LegacyContentRegistries.getStrippedBlockState(null));
    }

    // ---- fixtures ----

    /** The shim class moves these rows build on, then the runtime as a Fabric host of {@code host} registers it. */
    private void registerRuntime(String host) {
        RetromodVersion.TARGET_MC_VERSION = host;
        new FabricBlockSettingsShim().registerRedirects(transformer);
        if (!host.startsWith("26.1") && !host.startsWith("26.2") && !host.startsWith("26.3")) {
            transformer.registerClassRedirect("net/minecraft/world/level/block/SoundType",
                    "com/retromod/legacyapi/minecraft/world/level/block/LegacySoundType");
        }
        LoaderApiRuntime.prepareForced(transformer, new LoaderApiContext("fabric", host, LoaderApiContext.TransformPath.TEST, null));
    }

    /** One method per entry: {@code [static] [itf] owner.name(desc)} with null or zero arguments, or {@code field owner.name:desc}. */
    private ClassNode transform(String... entries) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MOD_CLASS, null, "java/lang/Object", null);
        int index = 0;
        for (String entry : entries) {
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "call" + index++, "()V", null, null);
            mv.visitCode();
            if (entry.startsWith("field ")) {
                String member = entry.substring(6);
                String owner = member.substring(0, member.indexOf('.'));
                mv.visitFieldInsn(Opcodes.GETSTATIC, owner, member.substring(member.indexOf('.') + 1, member.indexOf(':')),
                        member.substring(member.indexOf(':') + 1));
                mv.visitInsn(Opcodes.POP);
            } else {
                visitCall(mv, entry);
            }
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        byte[] bytes = cw.toByteArray();
        byte[] out = transformer.transformClass(bytes, MOD_CLASS);
        ClassNode node = new ClassNode();
        new ClassReader(out != null ? out : bytes).accept(node, 0);
        return node;
    }

    /** One {@code BiFunction} per static method {@code owner.name(desc)}, as {@code Owner::name}; returns each transformed handle. */
    private List<String> references(String... methods) {
        Handle metafactory = new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                        + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                        + "Ljava/lang/invoke/CallSite;", false);
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MOD_CLASS, null, "java/lang/Object", null);
        int index = 0;
        for (String method : methods) {
            String owner = method.substring(0, method.indexOf('.'));
            String name = method.substring(method.indexOf('.') + 1, method.indexOf('('));
            String desc = method.substring(method.indexOf('('));
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "bind" + index++,
                    "()Ljava/util/function/BiFunction;", null, null);
            mv.visitCode();
            mv.visitInvokeDynamicInsn("apply", "()Ljava/util/function/BiFunction;", metafactory,
                    Type.getType("(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"),
                    new Handle(Opcodes.H_INVOKESTATIC, owner, name, desc, false), Type.getType(desc));
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        byte[] bytes = cw.toByteArray();
        byte[] out = transformer.transformClass(bytes, MOD_CLASS);
        ClassNode node = new ClassNode();
        new ClassReader(out != null ? out : bytes).accept(node, 0);
        List<String> handles = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof InvokeDynamicInsnNode indy && indy.bsmArgs[1] instanceof Handle handle) {
                    handles.add(handle.getOwner() + "." + handle.getName() + handle.getDesc());
                }
            }
        }
        return handles;
    }

    private static void visitCall(MethodVisitor mv, String call) {
        String member = call;
        boolean isStatic = member.startsWith("static ");
        if (isStatic) member = member.substring(7);
        boolean itf = member.startsWith("itf ");
        if (itf) member = member.substring(4);
        String owner = member.substring(0, member.indexOf('.'));
        String name = member.substring(member.indexOf('.') + 1, member.indexOf('('));
        String desc = member.substring(member.indexOf('('));
        if (!isStatic) {
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitTypeInsn(Opcodes.CHECKCAST, owner);
        }
        for (Type argument : Type.getArgumentTypes(desc)) {
            mv.visitInsn(switch (argument.getSort()) {
                case Type.OBJECT, Type.ARRAY -> Opcodes.ACONST_NULL;
                case Type.DOUBLE -> Opcodes.DCONST_0;
                case Type.FLOAT -> Opcodes.FCONST_0;
                case Type.LONG -> Opcodes.LCONST_0;
                default -> Opcodes.ICONST_0;
            });
        }
        mv.visitMethodInsn(isStatic ? Opcodes.INVOKESTATIC : itf ? Opcodes.INVOKEINTERFACE : Opcodes.INVOKEVIRTUAL,
                owner, name, desc, itf);
        int size = Type.getReturnType(desc).getSize();
        if (size > 0) mv.visitInsn(size == 2 ? Opcodes.POP2 : Opcodes.POP);
    }

    private static List<String> calls(ClassNode node) {
        List<String> calls = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) {
                    String opcode = switch (call.getOpcode()) {
                        case Opcodes.INVOKESTATIC -> "INVOKESTATIC";
                        case Opcodes.INVOKEINTERFACE -> "INVOKEINTERFACE";
                        default -> "INVOKEVIRTUAL";
                    };
                    calls.add(opcode + " " + call.owner + "." + call.name + call.desc);
                }
            }
        }
        return calls;
    }

    private static List<String> fields(ClassNode node) {
        List<String> fields = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof FieldInsnNode field) fields.add(field.owner + "." + field.name + ":" + field.desc);
            }
        }
        return fields;
    }
}
