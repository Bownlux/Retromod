/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import com.retromod.core.RetromodTransformer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Host-proven Mixin repairs for 26.x member drift (Hold My Items, #281/#312). */
class MixinHostDriftRepairTest {

    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String SHADOW = "Lorg/spongepowered/asm/mixin/Shadow;";
    private static final String UNIQUE = "Lorg/spongepowered/asm/mixin/Unique;";
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String REDIRECT = "Lorg/spongepowered/asm/mixin/injection/Redirect;";
    private static final String AT = "Lorg/spongepowered/asm/mixin/injection/At;";
    private static final String CI = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";
    private static final String CIR = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;";

    private static final String GAME_RENDERER = "net/minecraft/client/renderer/GameRenderer";
    private static final String LEVEL_RENDERER = "net/minecraft/client/renderer/LevelRenderer";
    private static final String SECTIONS = "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;";
    private static final String DELTA_TRACKER = "Lnet/minecraft/client/DeltaTracker;";
    private static final String FEATURES = "net/minecraft/client/renderer/feature/FeatureRenderDispatcher";
    private static final String CAMERA = "net/minecraft/client/Camera";
    private static final String LIVING = "net/minecraft/world/entity/LivingEntity";
    private static final String CUBE_MOB = "net/minecraft/world/entity/monster/cubemob/AbstractCubeMob";
    private static final String SLIME = "net/minecraft/world/entity/monster/cubemob/Slime";
    private static final String MAP_FUNCTION = "net/minecraft/world/level/storage/loot/functions/ExplorationMapFunction";
    private static final String ITEM_TAGS = "net/minecraft/tags/ItemTags";
    private static final String EDIT_BOX = "net/minecraft/client/gui/components/MultiLineEditBox";
    private static final String TAG_KEY_DESC = "Lnet/minecraft/tags/TagKey;";
    private static final String MAP_CODEC_DESC = "Lcom/mojang/serialization/MapCodec;";
    private static final String LOCAL_PLAYER = "net/minecraft/client/player/LocalPlayer";
    private static final String MINECRAFT = "net/minecraft/client/Minecraft";
    private static final String STACK = "net/minecraft/world/item/ItemStack";
    private static final String HAND = "Lnet/minecraft/world/InteractionHand;";
    private static final String ANIMATION = "Lnet/minecraft/world/item/component/SwingAnimation;";
    private static final String SWING = "net/minecraft/world/entity/LivingEntity$SwingDescription";
    private static final String RENDERER = "net/minecraft/client/renderer/ItemInHandRenderer";
    private static final String OLD_SELECTION = "net/minecraft/client/renderer/ItemInHandRenderer$HandRenderSelection";
    private static final String NEW_SELECTION =
            "net/minecraft/client/renderer/state/level/FirstPersonHandsAndItemsRenderState$HandRenderSelection";

    // 26.2's ReloadableServerResources.loadResources, and the 1.20.1 arguments Balm's handler captures.
    private static final String RELOADABLE = "net/minecraft/server/ReloadableServerResources";
    private static final String RESOURCE_MANAGER = "Lnet/minecraft/server/packs/resources/ResourceManager;";
    private static final String EXECUTOR = "Ljava/util/concurrent/Executor;";
    private static final String LOAD_RESOURCES_ARGS = RESOURCE_MANAGER + "Lnet/minecraft/core/LayeredRegistryAccess;"
            + "Ljava/util/List;Lnet/minecraft/world/flag/FeatureFlagSet;Lnet/minecraft/commands/Commands$CommandSelection;"
            + "Lnet/minecraft/server/permissions/PermissionSet;" + EXECUTOR + EXECUTOR;
    private static final String LOAD_RESOURCES = "(" + LOAD_RESOURCES_ARGS + ")Ljava/util/concurrent/CompletableFuture;";
    private static final String BALM_CAPTURES = RESOURCE_MANAGER + "Lnet/minecraft/core/RegistryAccess$Frozen;"
            + "Lnet/minecraft/world/flag/FeatureFlagSet;Lnet/minecraft/commands/Commands$CommandSelection;I"
            + EXECUTOR + EXECUTOR;
    // A target whose host appended two flags, and one that gained a middle and a trailing parameter and a result.
    private static final String BLOCK = "net/minecraft/world/level/block/Block";
    private static final String DESTROY_ARGS = "Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;"
            + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;"
            + "Lnet/minecraft/world/level/block/entity/BlockEntity;L" + STACK + ";";
    private static final String PLAYER_DESTROY = "(" + DESTROY_ARGS + "ZZ)V";
    private static final String POS = "Lnet/minecraft/core/BlockPos;";
    private static final String SERVER_PLAYER = "net/minecraft/server/level/ServerPlayer";
    private static final String SERVER_LEVEL = "Lnet/minecraft/server/level/ServerLevel;";
    private static final String TELEPORT_TO = "(" + SERVER_LEVEL + "DDDLjava/util/Set;FFZ)Z";
    // 26.3's Block.playerDestroy passes the server level and player where 26.1 passed a Level and a Player (Collective).
    private static final String MOJANG_LEVEL = "net/minecraft/world/level/Level";
    private static final String MOJANG_SERVER_LEVEL = "net/minecraft/server/level/ServerLevel";
    private static final String LEVEL_ACCESSOR = "net/minecraft/world/level/LevelAccessor";
    private static final String DESTROY_REST = POS + "Lnet/minecraft/world/level/block/state/BlockState;"
            + "Lnet/minecraft/world/level/block/entity/BlockEntity;L" + STACK + ";";
    private static final String SERVER_DESTROY = "(" + SERVER_LEVEL + "L" + SERVER_PLAYER + ";" + DESTROY_REST + ")V";
    // 26.3 put setPosToBed(double, BlockPos) after setPosToBed(BlockPos), which now returns whether the sleeper moved (Debugify).
    private static final String BED_BY_POS = "(" + POS + ")Z";
    private static final String BED_BY_HEIGHT = "(D" + POS + ")V";
    // 26.3's VillagerType.byBiome returns the type's key, where 1.21.1 returned the type.
    private static final String VILLAGER_TYPE = "net/minecraft/world/entity/npc/villager/VillagerType";
    private static final String HOLDER = "Lnet/minecraft/core/Holder;";
    private static final String RESOURCE_KEY = "Lnet/minecraft/resources/ResourceKey;";
    private static final String MODIFY_RETURN_VALUE = "Lcom/llamalad7/mixinextras/injector/ModifyReturnValue;";
    private static final String LOCAL = "Lcom/llamalad7/mixinextras/sugar/Local;";
    // 26.3's ChunkGenerator.getMobsAt takes the Level where 1.21.1 took the Holder<Biome> (Moonlight).
    private static final String CHUNK_GENERATOR = "net/minecraft/world/level/chunk/ChunkGenerator";
    private static final String LEVEL = "Lnet/minecraft/world/level/Level;";
    private static final String MOBS_AT_REST = "Lnet/minecraft/world/level/StructureManager;"
            + "Lnet/minecraft/world/entity/MobCategory;" + POS;
    private static final String WEIGHTED = "Lnet/minecraft/util/random/WeightedList;";
    private static final String GET_MOBS_AT = "(" + LEVEL + MOBS_AT_REST + ")" + WEIGHTED;
    private static final String STRUCTURE = "Lnet/minecraft/world/level/levelgen/structure/Structure;";
    private static final String ENTRY = "Ljava/util/Map$Entry;";
    private static final String MOONLIGHT_DESC = "(" + HOLDER + MOBS_AT_REST + CIR + STRUCTURE + ENTRY + ")V";
    private static final String COERCE = "Lorg/spongepowered/asm/mixin/injection/Coerce;";
    private static final String SPAWN_OVERRIDES = STRUCTURE + "spawnOverrides()Ljava/util/Map;";
    private static final String SHARE = "Lcom/llamalad7/mixinextras/sugar/Share;";
    private static final String LOCAL_REF = "Lcom/llamalad7/mixinextras/sugar/ref/LocalRef;";
    private static final String LOCAL_INT_REF = "Lcom/llamalad7/mixinextras/sugar/ref/LocalIntRef;";

    // 1.21.5 gave the Inventory constructor an EntityEquipment after the Player (Shifty Hotbar, #425).
    private static final String INVENTORY = "net/minecraft/world/entity/player/Inventory";
    private static final String PLAYER = "Lnet/minecraft/world/entity/player/Player;";
    private static final String EQUIPMENT = "Lnet/minecraft/world/entity/EntityEquipment;";
    private static final String INVENTORY_CTOR = "(" + PLAYER + EQUIPMENT + ")V";

    // 1.21.1 and 26.3 pass the step height into Player.isAboveGround, which read it itself in 1.20.4 (#443).
    private static final String MOJANG_PLAYER = "net/minecraft/world/entity/player/Player";
    private static final String MOJANG_ENTITY = "net/minecraft/world/entity/Entity";
    private static final String INTERMEDIARY_PLAYER = "net/minecraft/class_1657";
    private static final String INTERMEDIARY_ENTITY = "net/minecraft/class_1297";
    private static final String INTERMEDIARY_THROWABLE = "net/minecraft/class_1682";
    private static final String FIREWORK = "net/minecraft/world/entity/projectile/FireworkRocketEntity";
    private static final String VEC3 = "Lnet/minecraft/world/phys/Vec3;";

    @TempDir
    Path tempDir;

    private MixinHostDriftRepair repair;
    private FuzzyMethodResolver host;

    @BeforeEach
    void indexHost() throws IOException {
        Path jar = tempDir.resolve("host.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            put(out, hostClass(GAME_RENDERER, "java/lang/Object", c -> method(c, 0, "render", "()V")));
            put(out, hostClass(LEVEL_RENDERER, "java/lang/Object",
                    c -> method(c, 0, "render", "(" + DELTA_TRACKER + "Z)V")));
            put(out, hostClass(FEATURES, "java/lang/Object",
                    c -> method(c, Opcodes.ACC_STATIC, "renderAllFeatures", "(Ljava/lang/Object;)V")));
            put(out, hostClass(CAMERA, "java/lang/Object", c -> {
                c.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "FORWARDS",
                        "Lorg/joml/Vector3fc;", null, null).visitEnd();
                method(c, 0, "setRotation", "(FF)V");
            }));
            put(out, hostClass(LIVING, "java/lang/Object", c -> {
                method(c, 0, "swing", "(" + HAND + ANIMATION + "Z)Z");
                method(c, Opcodes.ACC_PRIVATE, "getModifiedSwingDuration", "(" + ANIMATION + ")I");
                method(c, 0, "getCurrentSwing", "()L" + SWING + ";");
                method(c, 0, "getMainHandItem", "()L" + STACK + ";");
            }));
            put(out, hostClass(LOCAL_PLAYER, LIVING, c -> {}));
            put(out, hostClass(CUBE_MOB, LIVING, c -> method(c, 0, "getSize", "()I")));
            put(out, hostClass(SLIME, CUBE_MOB, c -> {}));
            put(out, hostClass(MAP_FUNCTION, "java/lang/Object", c -> c.visitField(
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "MAP_CODEC", MAP_CODEC_DESC, null, null).visitEnd()));
            put(out, hostClass(ITEM_TAGS, "java/lang/Object", c -> c.visitField(
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "WOODEN_BUTTONS", TAG_KEY_DESC, null, null).visitEnd()));
            put(out, hostClass(EDIT_BOX, "java/lang/Object", c -> c.visitField(
                    Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "PLACEHOLDER_TEXT_COLOR", "I", null, null).visitEnd()));
            put(out, hostClass(STACK, "java/lang/Object",
                    c -> method(c, 0, "getAttackAnimation", "()" + ANIMATION)));
            put(out, hostClass(MINECRAFT, "java/lang/Object", c -> {
                method(c, 0, "startUseItem", "()V");
                method(c, 0, "isPaused", "()Z");
                method(c, 0, "getTitle", "()Ljava/lang/String;");
            }));
            put(out, hostClass(RENDERER, "java/lang/Object",
                    c -> method(c, 0, "submitArmWithItem", "(F)V")));
            put(out, hostClass(NEW_SELECTION, "java/lang/Object", c -> {}));
            put(out, hostClass("net/minecraft/world/InteractionHand", "java/lang/Object", c -> {}));
            put(out, hostClass(RELOADABLE, "java/lang/Object",
                    c -> method(c, Opcodes.ACC_STATIC, "loadResources", LOAD_RESOURCES)));
            put(out, hostClass(BLOCK, "java/lang/Object", c -> {
                method(c, 0, "playerDestroy", PLAYER_DESTROY);
                method(c, 0, "onPlace", "(" + POS + POS + ")V");
            }));
            put(out, hostClass(SERVER_PLAYER, LIVING, c -> method(c, 0, "teleportTo", TELEPORT_TO)));
            put(out, hostClass(CHUNK_GENERATOR, "java/lang/Object", c -> method(c, 0, "getMobsAt", GET_MOBS_AT)));
            put(out, hostClass(VILLAGER_TYPE, "java/lang/Object",
                    c -> method(c, Opcodes.ACC_STATIC, "byBiome", "(" + HOLDER + ")" + RESOURCE_KEY)));
            put(out, hostClass(MOJANG_ENTITY, "java/lang/Object", c -> {
                method(c, 0, "maxUpStep", "()F");
                method(c, Opcodes.ACC_STATIC, "calculateViewVector", "(FF)" + VEC3);
                c.visitField(Opcodes.ACC_PUBLIC, "fallDistance", "D", null, null).visitEnd();
            }));
            put(out, fireworkRocket());
            put(out, hostClass(MOJANG_PLAYER, MOJANG_ENTITY,
                    c -> method(c, Opcodes.ACC_PRIVATE, "isAboveGround", "(F)Z")));
            put(out, hostClass(INTERMEDIARY_ENTITY, "java/lang/Object", c -> method(c, 0, "method_49476", "()F")));
            put(out, hostClass(INTERMEDIARY_PLAYER, INTERMEDIARY_ENTITY,
                    c -> method(c, Opcodes.ACC_PRIVATE, "method_30263", "(F)Z")));
            put(out, hostClass(INTERMEDIARY_THROWABLE, INTERMEDIARY_ENTITY, c -> method(c, 0, "method_7490", "()D")));
        }
        host = new FuzzyMethodResolver();
        host.indexJar(jar);
        assertTrue(host.isIndexed(), "the synthetic host jar must be indexed");
        repair = new MixinHostDriftRepair(host,
                Map.of(new RetromodTransformer.MethodKey(RENDERER, "renderArmWithItem", "(F)V"),
                        new RetromodTransformer.MethodTarget(RENDERER, "submitArmWithItem", "(F)V", false)),
                Map.of(OLD_SELECTION, NEW_SELECTION));
    }

    @Test
    void dropsCapturesTheHandlerNeverReadsWhenTheTargetLostThem() {
        byte[] mixin = mixin("GameRendererMixin", GAME_RENDERER, c -> {
            MethodVisitor handler = inject(c, "deltaTime", "(" + DELTA_TRACKER + "Z" + CI + ")V",
                    "render", "HEAD", 0);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(0, 4);
            handler.visitEnd();
        });

        MethodNode handler = method(repair.apply(mixin), "deltaTime");

        assertEquals("(" + CI + ")V", handler.desc,
                "GameRenderer.render() lost both parameters, so only the callback may remain");
    }

    @Test
    void dropsAnUnreadTrailingCaptureAndKeepsTheLeadingOnes() {
        byte[] mixin = mixin("LevelRendererMixin", LEVEL_RENDERER, c -> {
            MethodVisitor handler = inject(c, "beforeRender",
                    "(" + DELTA_TRACKER + "Z" + SECTIONS + CI + ")V", "render", "HEAD", 0);
            handler.visitVarInsn(Opcodes.ALOAD, 1);
            handler.visitInsn(Opcodes.POP);
            handler.visitVarInsn(Opcodes.ILOAD, 2);
            handler.visitInsn(Opcodes.POP);
            handler.visitVarInsn(Opcodes.ALOAD, 4);
            handler.visitInsn(Opcodes.POP);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(1, 5);
            handler.visitEnd();
        });

        MethodNode handler = method(repair.apply(mixin), "beforeRender");

        assertEquals("(" + DELTA_TRACKER + "Z" + CI + ")V", handler.desc,
                "26.2 dropped render's trailing parameter; the unread capture goes, the rest stay");
        VarInsnNode callback = (VarInsnNode) handler.instructions.get(4);
        assertEquals(3, callback.var, "the callback moves down into the dropped capture's slot");
    }

    @Test
    void keepsATrailingDropWhoseTypeAKeptCaptureShares() {
        byte[] mixin = mixin("AmbiguousDropMixin", LEVEL_RENDERER, c -> {
            MethodVisitor handler = inject(c, "beforeRender",
                    "(" + DELTA_TRACKER + "ZZ" + CI + ")V", "render", "HEAD", 0);
            handler.visitVarInsn(Opcodes.ILOAD, 2);
            handler.visitInsn(Opcodes.POP);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(1, 5);
            handler.visitEnd();
        });

        assertArrayEquals(mixin, repair.apply(mixin),
                "the host may have dropped the first boolean, so the read one could change meaning");
    }

    @Test
    void appendsTheHostsTrailingParametersWhenTheHandlerReadsAKeptCapture() {
        byte[] mixin = mixin("DestroyMixin", BLOCK, c -> {
            MethodVisitor handler = inject(c, "onDestroy", "(" + DESTROY_ARGS + CI + ")V", "playerDestroy", "HEAD", 0);
            handler.visitVarInsn(Opcodes.ALOAD, 3);
            handler.visitVarInsn(Opcodes.ASTORE, 8);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(1, 9);
            handler.visitEnd();
        });

        MethodNode handler = method(repair.apply(mixin), "onDestroy");

        assertEquals("(" + DESTROY_ARGS + "ZZ" + CI + ")V", handler.desc,
                "Mixin refuses a prefix of the arguments, so the two appended flags join the kept captures");
        assertMixinAccepts(handler, PLAYER_DESTROY);
        assertEquals(List.of(3, 10), varSlots(handler), "the body local moves past the appended slots");
    }

    @Test
    void takesOnlyTheCallbackWhenTheHandlerReadsNoKeptCapture() {
        byte[] mixin = mixin("DestroyNoticeMixin", BLOCK, c -> {
            MethodVisitor handler = inject(c, "onDestroy", "(" + DESTROY_ARGS + CI + ")V", "playerDestroy", "HEAD", 0);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(0, 8);
            handler.visitEnd();
        });

        MethodNode handler = method(repair.apply(mixin), "onDestroy");

        assertEquals("(" + CI + ")V", handler.desc, "a handler that reads no capture needs none");
        assertMixinAccepts(handler, PLAYER_DESTROY);
    }

    @Test
    void completesAnInsertedAndAnAppendedParameterAroundReadCaptures() {
        byte[] mixin = mixin("TeleportMixin", SERVER_PLAYER, c -> {
            MethodVisitor handler = inject(c, "onTeleport", "(" + SERVER_LEVEL + "DDDFF" + CI + ")V",
                    "teleportTo", "HEAD", 0);
            handler.visitVarInsn(Opcodes.DLOAD, 4);
            handler.visitInsn(Opcodes.POP2);
            handler.visitVarInsn(Opcodes.FLOAD, 9);
            handler.visitInsn(Opcodes.POP);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(2, 11);
            handler.visitEnd();
        });

        MethodNode handler = method(repair.apply(mixin), "onTeleport");

        assertEquals("(" + SERVER_LEVEL + "DDDLjava/util/Set;FFZ" + CIR + ")V", handler.desc,
                "the inserted Set and the appended flag both join, and the unread callback becomes returnable");
        assertMixinAccepts(handler, TELEPORT_TO);
        assertEquals(List.of(4, 10), varSlots(handler), "y stays put and pitch moves past the inserted Set");
    }

    @Test
    void completesAKeptLeadingCaptureWithEveryHostParameter() {
        byte[] mixin = mixin("ReloadReaderMixin", RELOADABLE, c -> {
            MethodVisitor handler = inject(c, "onLoad", "(" + BALM_CAPTURES + CIR + ")V", "loadResources", "RETURN",
                    Opcodes.ACC_STATIC);
            handler.visitVarInsn(Opcodes.ALOAD, 0);
            handler.visitInsn(Opcodes.POP);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(1, 8);
            handler.visitEnd();
        });

        MethodNode handler = method(repair.apply(mixin), "onLoad");

        assertEquals("(" + LOAD_RESOURCES_ARGS + CIR + ")V", handler.desc,
                "the read ResourceManager stays first, and every 26.2 argument follows it");
        assertMixinAccepts(handler, LOAD_RESOURCES);
        assertEquals(List.of(0), varSlots(handler));
    }

    @Test
    void keepsAReadCaptureThatAlsoFitsALaterArgument() {
        // The host's onPlace(BlockPos, BlockPos) may have put the old position first or second.
        byte[] mixin = mixin("PlaceMixin", BLOCK, c -> {
            MethodVisitor handler = inject(c, "onPlace", "(" + POS + CI + ")V", "onPlace", "HEAD", 0);
            handler.visitVarInsn(Opcodes.ALOAD, 1);
            handler.visitInsn(Opcodes.POP);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(1, 3);
            handler.visitEnd();
        });
        byte[] unread = mixin("PlaceNoticeMixin", BLOCK, c -> {
            MethodVisitor handler = inject(c, "onPlace", "(" + POS + CI + ")V", "onPlace", "HEAD", 0);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(0, 3);
            handler.visitEnd();
        });

        assertArrayEquals(mixin, repair.apply(mixin), "the read position could bind to either argument");
        assertEquals("(" + CI + ")V", method(repair.apply(unread), "onPlace").desc,
                "an unread capture binds to nothing, so the callback alone is safe");
    }

    @Test
    void keepsAHandlerThatNamesTheSecondHalfOfAWideCapture() {
        byte[] mixin = mixin("WideMixin", GAME_RENDERER, c -> {
            MethodVisitor handler = inject(c, "onRender", "(ZJ" + CI + ")V", "render", "HEAD", 0);
            handler.visitVarInsn(Opcodes.ILOAD, 3);
            handler.visitInsn(Opcodes.POP);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(1, 5);
            handler.visitEnd();
        });

        assertArrayEquals(mixin, repair.apply(mixin), "slot 3 has no place in the new layout");
    }

    @Test
    void dropsTheStaleMethodParametersAttribute() {
        ClassNode node = read(mixin("NamedMixin", GAME_RENDERER, c -> {
            MethodVisitor handler = inject(c, "onRender", "(" + DELTA_TRACKER + "Z" + CI + ")V", "render", "HEAD", 0);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(0, 4);
            handler.visitEnd();
        }));
        MethodNode named = method(node, "onRender");
        named.parameters = new java.util.ArrayList<>(List.of(new org.objectweb.asm.tree.ParameterNode("tracker", 0),
                new org.objectweb.asm.tree.ParameterNode("flag", 0), new org.objectweb.asm.tree.ParameterNode("ci", 0)));
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);

        MethodNode handler = method(repair.apply(writer.toByteArray()), "onRender");

        assertEquals("(" + CI + ")V", handler.desc);
        assertNull(handler.parameters, "three names for one parameter make reflection throw MalformedParametersException");
    }

    @Test
    void switchesAReadCallbackToReturnableWhenTheTargetGainedAResult() {
        byte[] mixin = mixin("PauseMixin", MINECRAFT, c -> {
            MethodVisitor handler = inject(c, "onPaused", "(" + CI + ")V", "isPaused", "HEAD", 0);
            handler.visitVarInsn(Opcodes.ALOAD, 1);
            handler.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CI.substring(1, CI.length() - 1), "cancel", "()V", false);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(1, 2);
            handler.visitEnd();
        });
        byte[] losing = mixin("RenderResultMixin", GAME_RENDERER, c -> {
            MethodVisitor handler = inject(c, "onRender", "(" + CIR + ")V", "render", "HEAD", 0);
            handler.visitVarInsn(Opcodes.ALOAD, 1);
            handler.visitInsn(Opcodes.POP);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(1, 2);
            handler.visitEnd();
        });

        assertEquals("(" + CIR + ")V", method(repair.apply(mixin), "onPaused").desc,
                "CallbackInfoReturnable extends CallbackInfo, so cancel() still works");
        assertArrayEquals(losing, repair.apply(losing), "a read returnable callback cannot become a plain one");
    }

    @Test
    void removesACancellingHandlerWhenTheTargetGainedAnObjectResult() {
        byte[] mixin = mixin("TitleMixin", MINECRAFT, c -> {
            MethodVisitor handler = inject(c, "onTitle", "(" + CI + ")V", "getTitle", "HEAD", 0);
            handler.visitVarInsn(Opcodes.ALOAD, 1);
            handler.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CI.substring(1, CI.length() - 1), "cancel", "()V", false);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(1, 2);
            handler.visitEnd();
            MethodVisitor other = inject(c, "onTick", "(" + CI + ")V", "tick", "HEAD", 0);
            other.visitInsn(Opcodes.RETURN);
            other.visitMaxs(0, 2);
            other.visitEnd();
        });

        ClassNode repaired = read(repair.apply(mixin));

        assertNull(method(repaired, "onTitle"), "Mixin refuses its CallbackInfo, and a CallbackInfoReturnable "
                + "cancel() would make getTitle() return null to its callers");
        assertNotNull(method(repaired, "onTick"), "the mixin's other handlers stay");
    }

    @Test
    void retypesAReadButNeverCancelledCallbackAndItsLocalEntry() {
        byte[] mixin = mixin("TitleCheckMixin", MINECRAFT, c -> {
            MethodVisitor handler = inject(c, "onTitle", "(" + CI + ")V", "getTitle", "HEAD", 0);
            org.objectweb.asm.Label start = new org.objectweb.asm.Label();
            org.objectweb.asm.Label end = new org.objectweb.asm.Label();
            handler.visitLabel(start);
            handler.visitVarInsn(Opcodes.ALOAD, 1);
            handler.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CI.substring(1, CI.length() - 1), "isCancelled", "()Z", false);
            handler.visitInsn(Opcodes.POP);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitLabel(end);
            handler.visitLocalVariable("callbackInfo", CI, null, start, end, 1);
            handler.visitMaxs(1, 2);
            handler.visitEnd();
        });

        MethodNode handler = method(repair.apply(mixin), "onTitle");

        assertEquals("(" + CIR + ")V", handler.desc);
        assertEquals(CIR, handler.localVariables.stream().filter(local -> local.index == 1).findFirst()
                .orElseThrow().desc, "the local entry names the callback's new type");
    }

    @Test
    void repairsBalmsReloadHandlerToTheCallbackAlone() {
        // Balm 1.20.1 captures every old loadResources argument and reads only the callback.
        byte[] mixin = mixin("ReloadableServerResourcesMixin", RELOADABLE, c -> {
            MethodVisitor handler = inject(c, "loadResources", "(" + BALM_CAPTURES + CIR + ")V", "loadResources",
                    "RETURN", Opcodes.ACC_STATIC);
            handler.visitVarInsn(Opcodes.ALOAD, 7);
            handler.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CIR.substring(1, CIR.length() - 1), "getReturnValue",
                    "()Ljava/lang/Object;", false);
            handler.visitInsn(Opcodes.POP);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(1, 8);
            handler.visitEnd();
        });

        MethodNode handler = method(repair.apply(mixin), "loadResources");

        assertEquals("(" + CIR + ")V", handler.desc,
                "only the ResourceManager lines up with 26.2, and the handler never reads it");
        assertMixinAccepts(handler, LOAD_RESOURCES);
        assertTrue((handler.access & Opcodes.ACC_STATIC) != 0);
        assertEquals(List.of(0), varSlots(handler), "the callback moves to the first slot");
        assertEquals(List.of("loadResources"), selectors(handler, INJECT));
    }

    @Test
    void keepsAHandlerThatReadsACaptureTheTargetLost() {
        byte[] mixin = mixin("ReadsCaptureMixin", GAME_RENDERER, c -> {
            MethodVisitor handler = inject(c, "deltaTime", "(" + DELTA_TRACKER + "Z" + CI + ")V",
                    "render", "HEAD", 0);
            handler.visitVarInsn(Opcodes.ALOAD, 1);
            handler.visitInsn(Opcodes.POP);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(1, 4);
            handler.visitEnd();
        });

        assertArrayEquals(mixin, repair.apply(mixin),
                "a handler that uses a removed capture has no safe layout and must be left alone");
    }

    @Test
    void leavesASelectorWrittenInRefmapSourceNamesAlone() {
        // Yarn source text: Mixin resolves it through the mod's refmap, which may name a
        // different host method than the same-named GameRenderer.render().
        byte[] mixin = mixin("YarnSelectorMixin", GAME_RENDERER, c -> {
            MethodVisitor handler = inject(c, "deltaTime", "(" + DELTA_TRACKER + "Z" + CI + ")V",
                    "render(Lnet/minecraft/client/render/RenderTickCounter;Z)V", "HEAD", 0);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(0, 4);
            handler.visitEnd();
        });

        assertArrayEquals(mixin, repair.apply(mixin),
                "a selector naming classes the host lacks is a refmap key, not proof of the target");
    }

    @Test
    void makesAHandlerStaticWhenItsTargetBecameStatic() {
        byte[] mixin = mixin("FeatureMixin", FEATURES, c -> {
            MethodVisitor handler = inject(c, "tester", "(" + CI + ")V", "renderAllFeatures", "TAIL", 0);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(0, 2);
            handler.visitEnd();
        });

        MethodNode handler = method(repair.apply(mixin), "tester");

        assertTrue((handler.access & Opcodes.ACC_STATIC) != 0,
                "the handler never reads this, so it can follow its target to static");
        assertEquals("(" + CI + ")V", handler.desc);
    }

    @Test
    void aPublicHandlerMadeStaticBecomesPrivate() {
        byte[] mixin = mixin("FeatureMixin", FEATURES, c -> {
            MethodVisitor handler = inject(c, "tester", "(" + CI + ")V", "renderAllFeatures", "TAIL", 0);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(0, 2);
            handler.visitEnd();
        });
        ClassNode publicHandler = read(mixin);
        method(publicHandler, "tester").access = Opcodes.ACC_PUBLIC;
        ClassWriter writer = new ClassWriter(0);
        publicHandler.accept(writer);

        MethodNode handler = method(repair.apply(writer.toByteArray()), "tester");

        assertEquals(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, handler.access,
                "Mixin refuses a static mixin method that is not private");
    }

    @Test
    void aPublicHandlerMadeStaticWakesItsMixinOnlyWhenItsCodeLinks() {
        // Minecraft.isPaused is on the host, so the woken mixin's helper links and the handler is repaired.
        MethodNode linked = method(repair.apply(publicTesterBeside(c -> callingHelper(c, "isPaused"))), "tester");
        assertEquals(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, linked.access);

        byte[] unlinked = publicTesterBeside(c -> callingHelper(c, "wasRemoved"));
        assertArrayEquals(unlinked, repair.apply(unlinked),
                "a helper calling a method the host lacks keeps the handler as Mixin refuses it, with its whole mixin");
    }

    @Test
    void aPublicHandlerMadeStaticKeepsItsMixinAsItWasWhenASiblingCannotApply() {
        byte[] mixin = publicTesterBeside(c -> {
            MethodVisitor sibling = inject(c, "sibling", "(" + CI + ")V", "renderNothing", "HEAD", Opcodes.ACC_STATIC);
            sibling.visitInsn(Opcodes.RETURN);
            sibling.visitMaxs(0, 1);
            sibling.visitEnd();
        });

        assertArrayEquals(mixin, repair.apply(mixin),
                "a sibling requiring a match in a method the target lacks would fail the woken mixin");
    }

    // A public @Inject at the tail of renderAllFeatures, which the host made static, beside the given members.
    private static byte[] publicTesterBeside(Consumer<ClassWriter> siblings) {
        byte[] mixin = mixin("FeatureMixin", FEATURES, c -> {
            MethodVisitor handler = inject(c, "tester", "(" + CI + ")V", "renderAllFeatures", "TAIL", 0);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(0, 2);
            handler.visitEnd();
            siblings.accept(c);
        });
        ClassNode node = read(mixin);
        method(node, "tester").access = Opcodes.ACC_PUBLIC;
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }

    // A helper of the mixin that calls Minecraft.<name>()Z.
    private static void callingHelper(ClassWriter writer, String name) {
        MethodVisitor helper = writer.visitMethod(Opcodes.ACC_PRIVATE, "helper", "()Z", null, null);
        helper.visitCode();
        helper.visitInsn(Opcodes.ACONST_NULL);
        helper.visitMethodInsn(Opcodes.INVOKEVIRTUAL, MINECRAFT, name, "()Z", false);
        helper.visitInsn(Opcodes.IRETURN);
        helper.visitMaxs(1, 1);
        helper.visitEnd();
    }

    @Test
    void retypesAReadOnlyJomlShadowAndCastsEachRead() {
        byte[] mixin = mixin("CameraMixin", CAMERA, c -> {
            FieldVisitor field = c.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "FORWARDS",
                    "Lorg/joml/Vector3f;", null, null);
            field.visitAnnotation(SHADOW, true).visitEnd();
            field.visitEnd();
            MethodVisitor reader = c.visitMethod(Opcodes.ACC_PUBLIC, "read", "()Ljava/lang/Object;", null, null);
            reader.visitCode();
            reader.visitFieldInsn(Opcodes.GETSTATIC, "test/mixin/CameraMixin", "FORWARDS", "Lorg/joml/Vector3f;");
            reader.visitInsn(Opcodes.ARETURN);
            reader.visitMaxs(1, 1);
            reader.visitEnd();
        });

        ClassNode repaired = read(repair.apply(mixin));
        FieldNode forwards = repaired.fields.get(0);
        MethodNode reader = method(repaired, "read");
        FieldInsnNode get = first(reader, FieldInsnNode.class);

        assertEquals("Lorg/joml/Vector3fc;", forwards.desc, "the shadow must match the host's read-only type");
        assertEquals("Lorg/joml/Vector3fc;", get.desc);
        assertTrue(get.getNext() instanceof TypeInsnNode cast && cast.desc.equals("org/joml/Vector3f"),
                "each read must be cast back to the type the mixin body uses");
    }

    @Test
    void bridgesTheRemovedSwingDurationShadowToTheSwingState() {
        byte[] mixin = mixin("LivingEntityMixin", LIVING, c -> {
            MethodVisitor shadow = c.visitMethod(Opcodes.ACC_PROTECTED | Opcodes.ACC_ABSTRACT,
                    "getCurrentSwingDuration", "()I", null, null);
            shadow.visitAnnotation(SHADOW, true).visitEnd();
            shadow.visitEnd();
        }, true);

        ClassNode repaired = read(repair.apply(mixin));
        MethodNode bridge = method(repaired, "getCurrentSwingDuration");

        assertTrue(hasAnnotation(bridge, UNIQUE), "the old shadow must become mixin-owned");
        assertFalse(hasAnnotation(bridge, SHADOW));
        assertTrue(calls(bridge, "getCurrentSwing") && calls(bridge, "getModifiedSwingDuration"),
                "the bridge must read the running swing and fall back to the modified duration");
        assertNotNull(method(repaired, "getModifiedSwingDuration"),
                "the private host method needs a shadow so the bridge can call it");
    }

    @ParameterizedTest(name = "{0}.{1}")
    @CsvSource({"net/minecraft/world/entity/player/Player, isAboveGround, maxUpStep",
            "net/minecraft/class_1657, method_30263, method_49476"})
    void bridgesAShadowWhoseHostMethodTookWhatItUsedToReadItself(String player, String name, String supplier) {
        byte[] mixin = mixin("PlayerMixin", player, c -> {
            MethodVisitor shadow = c.visitMethod(Opcodes.ACC_PROTECTED | Opcodes.ACC_ABSTRACT, name, "()Z", null, null);
            shadow.visitAnnotation(SHADOW, true).visitEnd();
            shadow.visitEnd();
            MethodVisitor caller = c.visitMethod(Opcodes.ACC_PRIVATE, "backOff", "()Z", null, null);
            caller.visitCode();
            caller.visitVarInsn(Opcodes.ALOAD, 0);
            caller.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "test/mixin/PlayerMixin", name, "()Z", false);
            caller.visitInsn(Opcodes.IRETURN);
            caller.visitMaxs(1, 1);
            caller.visitEnd();
        }, true);

        ClassNode repaired = read(repair.apply(mixin));
        MethodNode bridge = repaired.methods.stream()
                .filter(m -> m.name.equals(name) && m.desc.equals("()Z")).findFirst().orElseThrow();
        MethodNode grown = repaired.methods.stream()
                .filter(m -> m.name.equals(name) && m.desc.equals("(F)Z")).findFirst().orElse(null);

        assertTrue(hasAnnotation(bridge, UNIQUE) && !hasAnnotation(bridge, SHADOW),
                "the old shadow becomes mixin-owned, so the whole mixin no longer fails to apply");
        assertTrue(calls(bridge, supplier), "the step height comes from the target, as the old method read it");
        MethodInsnNode call = java.util.Arrays.stream(bridge.instructions.toArray())
                .filter(insn -> insn instanceof MethodInsnNode m && m.name.equals(name))
                .map(MethodInsnNode.class::cast).findFirst().orElseThrow();
        assertEquals("(F)Z", call.desc, "the bridge calls the host's current shape");
        assertNotNull(grown, "the private host method needs a shadow so the bridge can call it");
        assertTrue(hasAnnotation(grown, SHADOW));
        assertTrue(calls(method(repaired, "backOff"), name), "the mixin's own call keeps reaching the bridge");
    }

    @Test
    void aConcreteMixinGetsAGrownShadowWithABodyMixinDiscards() {
        byte[] mixin = mixin("PlayerMixin", MOJANG_PLAYER, c -> {
            MethodVisitor shadow = c.visitMethod(Opcodes.ACC_PROTECTED, "isAboveGround", "()Z", null, null);
            shadow.visitAnnotation(SHADOW, true).visitEnd();
            shadow.visitCode();
            shadow.visitInsn(Opcodes.ICONST_0);
            shadow.visitInsn(Opcodes.IRETURN);
            shadow.visitMaxs(1, 1);
            shadow.visitEnd();
        });

        ClassNode repaired = read(repair.apply(mixin));
        MethodNode grown = repaired.methods.stream()
                .filter(m -> m.name.equals("isAboveGround") && m.desc.equals("(F)Z")).findFirst().orElseThrow();

        assertEquals(0, grown.access & Opcodes.ACC_ABSTRACT, "a concrete class cannot declare an abstract method");
        assertTrue(grown.instructions.size() > 0);
    }

    @Test
    void leavesAShadowAloneWhileTheHostKeepsTheOldShape() throws IOException {
        Path jar = tempDir.resolve("old-host.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            put(out, hostClass(MOJANG_ENTITY, "java/lang/Object", c -> method(c, 0, "maxUpStep", "()F")));
            put(out, hostClass(MOJANG_PLAYER, MOJANG_ENTITY,
                    c -> method(c, Opcodes.ACC_PRIVATE, "isAboveGround", "()Z")));
        }
        FuzzyMethodResolver oldHost = new FuzzyMethodResolver();
        oldHost.indexJar(jar);
        byte[] mixin = mixin("PlayerMixin", MOJANG_PLAYER, c -> {
            MethodVisitor shadow = c.visitMethod(Opcodes.ACC_PROTECTED | Opcodes.ACC_ABSTRACT, "isAboveGround", "()Z",
                    null, null);
            shadow.visitAnnotation(SHADOW, true).visitEnd();
            shadow.visitEnd();
        }, true);

        assertSame(mixin, new MixinHostDriftRepair(oldHost, Map.of(), Map.of()).apply(mixin),
                "a 1.20.4 host still has isAboveGround(), so the mod's shadow already resolves");
    }

    @Test
    void bridgesAShadowWhoseHostResultWidenedAndNarrowsItBack() {
        byte[] mixin = mixin("ThrowableProjectileMixin", INTERMEDIARY_THROWABLE, c -> {
            MethodVisitor shadow = c.visitMethod(Opcodes.ACC_PROTECTED | Opcodes.ACC_ABSTRACT, "method_7490", "()F",
                    null, null);
            shadow.visitAnnotation(SHADOW, true).visitEnd();
            shadow.visitEnd();
        }, true);

        ClassNode repaired = read(repair.apply(mixin));
        MethodNode bridge = repaired.methods.stream()
                .filter(m -> m.name.equals("method_7490") && m.desc.equals("()F")).findFirst().orElseThrow();

        assertTrue(hasAnnotation(bridge, UNIQUE) && !hasAnnotation(bridge, SHADOW));
        assertTrue(java.util.Arrays.stream(bridge.instructions.toArray()).anyMatch(i -> i.getOpcode() == Opcodes.D2F),
                "the host's double gravity is narrowed to the float the mixin reads");
        assertTrue(repaired.methods.stream().anyMatch(m -> m.name.equals("method_7490") && m.desc.equals("()D")
                && hasAnnotation(m, SHADOW)), "ThrowableProjectile declares the double form, so it gets a shadow");
    }

    @Test
    void retypesAShadowFieldTheHostWidenedToDouble() throws Exception {
        byte[] mixin = mixin("EntityMixin", MOJANG_ENTITY, c -> {
            c.visitField(Opcodes.ACC_PUBLIC, "fallDistance", "F", null, null)
                    .visitAnnotation(SHADOW, true).visitEnd();
            MethodVisitor halve = c.visitMethod(Opcodes.ACC_PUBLIC, "halve", "()V", null, null);
            halve.visitCode();
            halve.visitVarInsn(Opcodes.ALOAD, 0);
            halve.visitVarInsn(Opcodes.ALOAD, 0);
            halve.visitFieldInsn(Opcodes.GETFIELD, "test/mixin/EntityMixin", "fallDistance", "F");
            halve.visitLdcInsn(2f);
            halve.visitInsn(Opcodes.FDIV);
            halve.visitFieldInsn(Opcodes.PUTFIELD, "test/mixin/EntityMixin", "fallDistance", "F");
            halve.visitInsn(Opcodes.RETURN);
            halve.visitMaxs(3, 1);
            halve.visitEnd();
        }, true);

        ClassNode repaired = read(repair.apply(mixin));
        FieldNode field = repaired.fields.stream().filter(f -> f.name.equals("fallDistance")).findFirst().orElseThrow();
        assertEquals("D", field.desc, "26.3 keeps the fall distance as a double");
        MethodNode halve = method(repaired, "halve");
        assertTrue(java.util.Arrays.stream(halve.instructions.toArray()).anyMatch(i -> i.getOpcode() == Opcodes.D2F),
                "a read narrows the host's double back to the float the mixin computes with");
        assertTrue(java.util.Arrays.stream(halve.instructions.toArray()).anyMatch(i -> i.getOpcode() == Opcodes.F2D),
                "a write widens the mixin's float to the host's double");
        new Analyzer<>(new BasicVerifier()).analyze(repaired.name, halve);
    }

    @Test
    void dropsAStoreModifierWhoseLocalSlotTheHostSharesWithAnotherType() throws Exception {
        try (java.net.URLClassLoader hostClasses = new java.net.URLClassLoader(
                new java.net.URL[] {tempDir.resolve("host.jar").toUri().toURL()}, null)) {
            com.retromod.core.ClassResourceInspector.setOfflineHost(hostClasses);
            byte[] shared = repair.apply(storeModifier("tick"));
            byte[] own = repair.apply(storeModifier("tickAlone"));
            byte[] unnamedLevel = repair.apply(storeModifier("tickNamedVec"));
            byte[] bothNamed = repair.apply(storeModifier("tickBothNamed"));
            byte[] levelFirst = repair.apply(storeModifier("tickLevelFirst"));
            assertNull(method(shared, "modifyLook"),
                    "a tick() without a local table keeps a Level where it kept the Vec3, and Mixin hands the handler that Level");
            assertNotNull(method(own, "modifyLook"), "a slot that only ever holds the Vec3 keeps the handler");
            assertNull(method(unnamedLevel, "modifyLook"),
                    "26.3's tick() names the Vec3 but not the Level stored later in its slot, so Mixin still guesses the Vec3");
            assertNotNull(method(bothNamed, "modifyLook"), "a table that names both stores lets Mixin tell them apart");
            assertNotNull(method(levelFirst, "modifyLook"),
                    "an unnamed Level stored before any Vec3 has no earlier Vec3 entry for Mixin to mistake it for");
        } finally {
            com.retromod.core.ClassResourceInspector.setOfflineHost(null);
        }
    }

    /** Gravity Changer's FireworkRocketMixin: a type-only {@code @ModifyVariable} on the first Vec3 a method stores. */
    private static byte[] storeModifier(String targetMethod) {
        return mixin("FireworkMixin", FIREWORK, c -> {
            MethodVisitor handler = c.visitMethod(Opcodes.ACC_PUBLIC, "modifyLook", "(" + VEC3 + ")" + VEC3, null, null);
            AnnotationVisitor modify = handler.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/ModifyVariable;", true);
            AnnotationVisitor methods = modify.visitArray("method");
            methods.visit(null, "L" + FIREWORK + ";" + targetMethod + "()V");
            methods.visitEnd();
            AnnotationVisitor at = modify.visitAnnotation("at", AT);
            at.visit("value", "STORE");
            at.visitEnd();
            modify.visit("ordinal", 0);
            modify.visitEnd();
            handler.visitCode();
            handler.visitVarInsn(Opcodes.ALOAD, 1);
            handler.visitInsn(Opcodes.ARETURN);
            handler.visitMaxs(1, 2);
            handler.visitEnd();
        });
    }

    /** A host class whose tick methods store a Vec3 and then a Level in one slot, naming none, one or both of them. */
    private static byte[] fireworkRocket() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, FIREWORK, null, "java/lang/Object", null);
        for (String name : new String[] {"tick", "tickAlone", "tickNamedVec", "tickBothNamed", "tickLevelFirst"}) {
            MethodVisitor tick = writer.visitMethod(Opcodes.ACC_PUBLIC, name, "()V", null, null);
            Label vecStart = new Label();
            Label vecEnd = new Label();
            Label levelStart = new Label();
            Label end = new Label();
            tick.visitCode();
            if (name.equals("tickLevelFirst")) {
                tick.visitFieldInsn(Opcodes.GETSTATIC, FIREWORK, "LEVEL", LEVEL);
                tick.visitVarInsn(Opcodes.ASTORE, 1);
            }
            tick.visitFieldInsn(Opcodes.GETSTATIC, "net/minecraft/world/phys/Vec3", "ZERO", VEC3);
            tick.visitVarInsn(Opcodes.ASTORE, 1);
            tick.visitLabel(vecStart);
            tick.visitLabel(vecEnd);
            if (!name.equals("tickAlone") && !name.equals("tickLevelFirst")) {
                tick.visitFieldInsn(Opcodes.GETSTATIC, FIREWORK, "LEVEL", LEVEL);
                tick.visitVarInsn(Opcodes.ASTORE, 1);
            }
            tick.visitLabel(levelStart);
            tick.visitInsn(Opcodes.RETURN);
            tick.visitLabel(end);
            if (name.equals("tickNamedVec") || name.equals("tickBothNamed")) {
                tick.visitLocalVariable("lookAngle", VEC3, null, vecStart, vecEnd, 1);
            }
            if (name.equals("tickBothNamed")) tick.visitLocalVariable("level", LEVEL, null, levelStart, end, 1);
            tick.visitMaxs(1, 2);
            tick.visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    @Test
    void dropsAnInstanceHandlerThatReadsThisWhenItsTargetBecameStatic() {
        byte[] mixin = mixin("ViewVectorMixin", MOJANG_ENTITY, c -> {
            for (String selector : new String[] {"L" + MOJANG_ENTITY + ";calculateViewVector(FF)" + VEC3, "maxUpStep"}) {
                String name = selector.startsWith("L") ? "rotateView" : "readStep";
                MethodVisitor handler = inject(c, name, "(" + CIR + ")V", selector, "RETURN", 0);
                handler.visitVarInsn(Opcodes.ALOAD, 0);
                handler.visitInsn(Opcodes.POP);
                handler.visitInsn(Opcodes.RETURN);
                handler.visitMaxs(1, 2);
                handler.visitEnd();
            }
        });

        ClassNode repaired = read(repair.apply(mixin));

        assertNull(method(repaired, "rotateView"),
                "26.3 made calculateViewVector static, and a handler that reads the entity cannot follow it");
        assertNotNull(method(repaired, "readStep"), "a handler on an instance target stays");
    }

    @Test
    void everyGrownShadowRowIsBridgeable() {
        assertEquals(5, MixinHostDriftRepair.loadGrownShadows().size(),
                "a row whose new shape is not the old one plus its suppliers, or a widened result, is never applied");
    }

    @Test
    void retypesAnInjectForATargetThatGainedAParameterAndAReturnValue() {
        byte[] mixin = mixin("SwingMixin", LIVING, c -> {
            MethodVisitor handler = inject(c, "onSwingHand", "(" + HAND + "Z" + CI + ")V",
                    "swing(" + HAND + "Z)V", "HEAD", 0);
            handler.visitVarInsn(Opcodes.ALOAD, 1);
            handler.visitInsn(Opcodes.POP);
            handler.visitVarInsn(Opcodes.ILOAD, 2);
            handler.visitInsn(Opcodes.POP);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(1, 4);
            handler.visitEnd();
        });

        ClassNode repaired = read(repair.apply(mixin));
        MethodNode handler = method(repaired, "onSwingHand");

        assertEquals("(" + HAND + ANIMATION + "Z" + CIR + ")V", handler.desc,
                "the new SwingAnimation slot is inserted and the unread callback becomes returnable");
        assertEquals(List.of("swing"), selectors(handler, INJECT));
        assertEquals(3, ((org.objectweb.asm.tree.VarInsnNode) handler.instructions.toArray()[2]).var,
                "the boolean capture moves past the inserted SwingAnimation slot");
    }

    @Test
    void regrowsARedirectWhoseCallGainedTrailingParameters() {
        String oldCall = "L" + LOCAL_PLAYER + ";swing(" + HAND + ")V";
        byte[] mixin = mixin("UseItemMixin", MINECRAFT, c -> {
            MethodVisitor handler = c.visitMethod(Opcodes.ACC_PRIVATE, "doItemUse",
                    "(L" + LOCAL_PLAYER + ";" + HAND + ")V", null, null);
            AnnotationVisitor redirect = handler.visitAnnotation(REDIRECT, true);
            AnnotationVisitor methods = redirect.visitArray("method");
            methods.visit(null, "startUseItem");
            methods.visitEnd();
            AnnotationVisitor at = redirect.visitAnnotation("at", AT);
            at.visit("value", "INVOKE");
            at.visit("target", oldCall);
            at.visitEnd();
            redirect.visitEnd();
            handler.visitCode();
            handler.visitVarInsn(Opcodes.ALOAD, 1);
            handler.visitVarInsn(Opcodes.ALOAD, 2);
            handler.visitMethodInsn(Opcodes.INVOKEVIRTUAL, LOCAL_PLAYER, "swing", "(" + HAND + ")V", false);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(2, 3);
            handler.visitEnd();
        });

        MethodNode handler = method(read(repair.apply(mixin)), "doItemUse");
        MethodInsnNode passThrough = first(handler, MethodInsnNode.class);

        assertEquals("(L" + LOCAL_PLAYER + ";" + HAND + ANIMATION + "Z)Z", handler.desc,
                "the handler must accept and return what the new call does");
        assertEquals("(" + HAND + ANIMATION + "Z)Z", passThrough.desc,
                "the pass-through call must forward the new arguments");
    }

    private static final String CLIENT_INPUT = "net/minecraft/client/player/ClientInput";
    private static final String WRAP_OPERATION = "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;";
    private static final String OPERATION = "com/llamalad7/mixinextras/injector/wrapoperation/Operation";

    /** InvMove's movement wrap: {@code ClientInput.tick(ZF)V} called in {@code aiStep}, the old arguments passed on. */
    private static byte[] inputWrapMixin(boolean alsoReadsArguments) {
        return mixin("MovementMixin", LOCAL_PLAYER, c -> {
            MethodVisitor handler = c.visitMethod(Opcodes.ACC_PRIVATE, "onTick", "(L" + CLIENT_INPUT + ";ZFL" + OPERATION + ";)V",
                    "(L" + CLIENT_INPUT + ";ZFL" + OPERATION + "<Ljava/lang/Void;>;)V", null);
            AnnotationVisitor wrap = handler.visitAnnotation(WRAP_OPERATION, true);
            AnnotationVisitor methods = wrap.visitArray("method");
            methods.visit(null, "aiStep()V");
            methods.visitEnd();
            AnnotationVisitor ats = wrap.visitArray("at");
            AnnotationVisitor at = ats.visitAnnotation(null, AT);
            at.visit("value", "INVOKE");
            at.visit("target", "L" + CLIENT_INPUT + ";tick(ZF)V");
            at.visitEnd();
            ats.visitEnd();
            wrap.visitEnd();
            handler.visitCode();
            handler.visitVarInsn(Opcodes.ALOAD, 4);
            handler.visitInsn(Opcodes.ICONST_3);
            handler.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/Object");
            handler.visitInsn(Opcodes.DUP);
            handler.visitInsn(Opcodes.ICONST_0);
            handler.visitVarInsn(Opcodes.ALOAD, 1);
            handler.visitInsn(Opcodes.AASTORE);
            handler.visitInsn(Opcodes.DUP);
            handler.visitInsn(Opcodes.ICONST_1);
            handler.visitVarInsn(Opcodes.ILOAD, 2);
            handler.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Boolean", "valueOf", "(Z)Ljava/lang/Boolean;", false);
            handler.visitInsn(Opcodes.AASTORE);
            handler.visitInsn(Opcodes.DUP);
            handler.visitInsn(Opcodes.ICONST_2);
            handler.visitVarInsn(Opcodes.FLOAD, 3);
            handler.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Float", "valueOf", "(F)Ljava/lang/Float;", false);
            handler.visitInsn(Opcodes.AASTORE);
            handler.visitMethodInsn(Opcodes.INVOKEINTERFACE, OPERATION, "call", "([Ljava/lang/Object;)Ljava/lang/Object;", true);
            handler.visitInsn(Opcodes.POP);
            if (alsoReadsArguments) {
                handler.visitVarInsn(Opcodes.ILOAD, 2);
                handler.visitInsn(Opcodes.POP);
            }
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(6, 5);
            handler.visitEnd();
        });
    }

    private MixinHostDriftRepair inputHost() throws IOException {
        return hostOf("input.jar", hostClass(CLIENT_INPUT, "java/lang/Object", c -> method(c, 0, "tick", "()V")),
                hostClass(LOCAL_PLAYER, "java/lang/Object", c -> method(c, 0, "aiStep", "()V")));
    }

    @Test
    void dropsArgumentsAWrapOnlyPassesOnWhenItsCallLostThem() throws IOException {
        MethodNode handler = method(read(inputHost().apply(inputWrapMixin(false))), "onTick");

        assertEquals("(L" + CLIENT_INPUT + ";L" + OPERATION + ";)V", handler.desc, "the old arguments leave the handler");
        assertEquals("(L" + CLIENT_INPUT + ";L" + OPERATION + "<Ljava/lang/Void;>;)V", handler.signature);
        String target = (String) atValue(handler, WRAP_OPERATION, "target");
        assertEquals("L" + CLIENT_INPUT + ";tick()V", target);
        assertEquals(Opcodes.ICONST_1, handler.instructions.get(1).getOpcode(), "the operation gets the receiver alone");
        assertEquals(2, ((org.objectweb.asm.tree.VarInsnNode) handler.instructions.get(0)).var, "the operation moves to slot 2");
        for (AbstractInsnNode insn : handler.instructions) {
            assertFalse(insn instanceof MethodInsnNode call && call.name.equals("valueOf"), "no old argument is boxed");
        }
    }

    @Test
    void leavesAWrapThatReadsTheLostArgumentsItself() throws IOException {
        byte[] mixin = inputWrapMixin(true);

        assertSame(mixin, inputHost().apply(mixin), "nothing on the host can supply what the old arguments held");
    }

    @Test
    void retargetsAnInjectAtACallThatLostItsArguments() throws IOException {
        byte[] mixin = mixin("TickMixin", LOCAL_PLAYER, c -> {
            MethodVisitor handler = c.visitMethod(Opcodes.ACC_PRIVATE, "beforeTick", "(" + CI + ")V", null, null);
            AnnotationVisitor inject = handler.visitAnnotation(INJECT, true);
            AnnotationVisitor methods = inject.visitArray("method");
            methods.visit(null, "aiStep");
            methods.visitEnd();
            AnnotationVisitor ats = inject.visitArray("at");
            AnnotationVisitor at = ats.visitAnnotation(null, AT);
            at.visit("value", "INVOKE");
            at.visit("target", "L" + CLIENT_INPUT + ";tick(ZF)V");
            at.visitEnd();
            ats.visitEnd();
            inject.visitEnd();
            handler.visitCode();
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(0, 2);
            handler.visitEnd();
        });

        MethodNode handler = method(read(inputHost().apply(mixin)), "beforeTick");

        assertEquals("L" + CLIENT_INPUT + ";tick()V", atValue(handler, INJECT, "target"));
    }

    /** A value of the first @At of the handler's injector. */
    private static Object atValue(MethodNode handler, String injector, String key) {
        for (AnnotationNode annotation : handler.visibleAnnotations) {
            if (!annotation.desc.equals(injector)) continue;
            for (int i = 0; i < annotation.values.size(); i += 2) {
                if (!"at".equals(annotation.values.get(i))) continue;
                Object at = annotation.values.get(i + 1);
                AnnotationNode point = at instanceof List<?> list ? (AnnotationNode) list.get(0) : (AnnotationNode) at;
                for (int j = 0; j < point.values.size(); j += 2) {
                    if (key.equals(point.values.get(j))) return point.values.get(j + 1);
                }
            }
        }
        return null;
    }

    private static final String LIVING_RENDERER = "net/minecraft/client/renderer/entity/LivingEntityRenderer";
    private static final String AVATAR = "net/minecraft/client/renderer/entity/player/AvatarRenderer";

    /** A mixin on the avatar renderer with javac's getShadowRadius(Entity) bridge forwarding to the 1.21.1 method. */
    private static byte[] shadowBridgeMixin() {
        return mixin("PlayerRendererMixin", AVATAR, c -> {
            MethodVisitor bridge = c.visitMethod(Opcodes.ACC_PROTECTED | Opcodes.ACC_BRIDGE | Opcodes.ACC_SYNTHETIC,
                    "getShadowRadius", "(Lnet/minecraft/world/entity/Entity;)F", null, null);
            bridge.visitCode();
            bridge.visitVarInsn(Opcodes.ALOAD, 0);
            bridge.visitVarInsn(Opcodes.ALOAD, 1);
            bridge.visitTypeInsn(Opcodes.CHECKCAST, LIVING);
            bridge.visitMethodInsn(Opcodes.INVOKESPECIAL, LIVING_RENDERER, "getShadowRadius", "(L" + LIVING + ";)F", false);
            bridge.visitInsn(Opcodes.FRETURN);
            bridge.visitMaxs(2, 2);
            bridge.visitEnd();
        });
    }

    private MixinHostDriftRepair rendererHost(String rendererMethod, String avatarMethod) throws IOException {
        return hostOf("renderer.jar",
                hostClass(LIVING_RENDERER, "java/lang/Object", c -> method(c, 0, "getShadowRadius", rendererMethod)),
                hostClass(AVATAR, LIVING_RENDERER, c -> {
                    if (avatarMethod != null) method(c, 0, "getShadowRadius", avatarMethod);
                }));
    }

    @Test
    void dropsACompilerBridgeToARemovedHostMethod() throws IOException {
        MixinHostDriftRepair repair = rendererHost("(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;)F", null);

        ClassNode repaired = read(repair.apply(shadowBridgeMixin()));

        assertNull(method(repaired, "getShadowRadius"), "the bridge forwards to a method the host no longer has");
    }

    @Test
    void keepsACompilerBridgeWhoseForwardedMethodTheHostStillHas() throws IOException {
        byte[] mixin = shadowBridgeMixin();

        assertSame(mixin, rendererHost("(L" + LIVING + ";)F", null).apply(mixin));
    }

    @Test
    void keepsACompilerBridgeThatStillOverridesAHostMethod() throws IOException {
        byte[] mixin = shadowBridgeMixin();

        assertSame(mixin, rendererHost("(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;)F",
                "(Lnet/minecraft/world/entity/Entity;)F").apply(mixin), "host code still calls the bridge's own descriptor");
    }

    @Test
    void renamesAShadowThroughAHostProvenMethodRedirect() {
        byte[] mixin = mixin("ArmMixin", RENDERER, c -> {
            MethodVisitor shadow = c.visitMethod(Opcodes.ACC_PRIVATE, "renderArmWithItem", "(F)V", null, null);
            shadow.visitAnnotation(SHADOW, true).visitEnd();
            shadow.visitCode();
            shadow.visitInsn(Opcodes.RETURN);
            shadow.visitMaxs(0, 2);
            shadow.visitEnd();
        });

        ClassNode repaired = read(repair.apply(mixin));

        assertNotNull(method(repaired, "submitArmWithItem"), "26.2 renamed the arm call to submitArmWithItem");
        assertNull(method(repaired, "renderArmWithItem"));
    }

    @Test
    void turnsAShadowWhoseCallsGoToAnAdapterIntoAnAdapterCall() {
        String attribute = "Lnet/minecraft/world/entity/ai/attributes/Attribute;";
        String instance = "Lnet/minecraft/world/entity/ai/attributes/AttributeInstance;";
        String oldDesc = "(" + attribute + ")" + instance;
        String adapter = "com/retromod/generated/LegacyRegistryHolders";
        String adapterDesc = "(L" + LIVING + ";Ljava/lang/Object;)" + instance;
        MixinHostDriftRepair adapting = new MixinHostDriftRepair(host,
                Map.of(new RetromodTransformer.MethodKey(LIVING, "getAttribute", oldDesc),
                        new RetromodTransformer.MethodTarget(adapter, "LivingEntity$getAttribute", adapterDesc)),
                Map.of());
        byte[] mixin = mixin("AttributeMixin", LIVING, c -> {
            MethodVisitor shadow = c.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT,
                    "getAttribute", oldDesc, null, null);
            shadow.visitAnnotation(SHADOW, true).visitEnd();
            shadow.visitEnd();
        }, true);

        MethodNode bridged = method(adapting.apply(mixin), "getAttribute");

        assertFalse(hasAnnotation(bridged, SHADOW), "the host has no getAttribute(Attribute) to shadow");
        assertTrue(hasAnnotation(bridged, UNIQUE));
        assertEquals(0, bridged.access & Opcodes.ACC_ABSTRACT);
        MethodInsnNode call = first(bridged, MethodInsnNode.class);
        assertEquals(adapter, call.owner);
        assertEquals(adapterDesc, call.desc, "the mixin must call the same adapter its callers use");
    }

    @Test
    void dropsAShadowTheHostMovedToASuperclassAndKeepsItsCalls() {
        byte[] mixin = mixin("SlimeMixin", SLIME, c -> {
            MethodVisitor shadow = c.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "getSize", "()I", null, null);
            shadow.visitAnnotation(SHADOW, true).visitEnd();
            shadow.visitEnd();
            MethodVisitor user = c.visitMethod(Opcodes.ACC_PRIVATE, "big", "()Z", null, null);
            user.visitCode();
            user.visitVarInsn(Opcodes.ALOAD, 0);
            user.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "test/mixin/SlimeMixin", "getSize", "()I", false);
            user.visitInsn(Opcodes.IRETURN);
            user.visitMaxs(1, 1);
            user.visitEnd();
        }, true);

        ClassNode repaired = read(repair.apply(mixin));

        assertNull(method(repaired, "getSize"), "Mixin finds shadows in Slime alone, and 26.2 moved getSize to AbstractCubeMob");
        assertEquals("getSize", first(method(repaired, "big"), MethodInsnNode.class).name, "the call still reaches the inherited method");
    }

    @Test
    void renamesAShadowFieldTheHostGaveAPrefix() {
        byte[] mixin = mixin("MapFunctionMixin", MAP_FUNCTION, c -> {
            FieldVisitor shadow = c.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "CODEC", MAP_CODEC_DESC, null, null);
            shadow.visitAnnotation(SHADOW, true).visitEnd();
            shadow.visitEnd();
            MethodVisitor user = c.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "codec", "()" + MAP_CODEC_DESC, null, null);
            user.visitCode();
            user.visitFieldInsn(Opcodes.GETSTATIC, "test/mixin/MapFunctionMixin", "CODEC", MAP_CODEC_DESC);
            user.visitInsn(Opcodes.ARETURN);
            user.visitMaxs(1, 0);
            user.visitEnd();
        });

        ClassNode repaired = read(repair.apply(mixin));

        assertEquals("MAP_CODEC", repaired.fields.get(0).name, "26.1 renamed the loot function codec");
        assertEquals("MAP_CODEC", first(method(repaired, "codec"), org.objectweb.asm.tree.FieldInsnNode.class).name);
    }

    @Test
    void leavesOtherPrefixedFieldsAlone() {
        // WOODEN_BUTTONS is a narrower tag than the BUTTONS 26.3 removed, and PLACEHOLDER_TEXT_COLOR another color.
        String[][] shadows = {{"ItemTagsMixin", ITEM_TAGS, "BUTTONS", TAG_KEY_DESC}, {"EditBoxMixin", EDIT_BOX, "TEXT_COLOR", "I"}};
        for (String[] shadow : shadows) {
            byte[] mixin = mixin(shadow[0], shadow[1], c -> {
                FieldVisitor field = c.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, shadow[2], shadow[3], null, null);
                field.visitAnnotation(SHADOW, true).visitEnd();
                field.visitEnd();
            });
            byte[] repaired = repair.apply(mixin);
            ClassNode node = read(repaired == null ? mixin : repaired);
            assertTrue(node.fields.stream().noneMatch(f -> f.name.startsWith("WOODEN_") || f.name.startsWith("PLACEHOLDER_")),
                    shadow[2] + " keeps its name");
        }
    }

    @Test
    void leavesAnAccessorInterfaceShadowAlone() {
        String oldDesc = "(Ljava/lang/Object;)V";
        MixinHostDriftRepair adapting = new MixinHostDriftRepair(host,
                Map.of(new RetromodTransformer.MethodKey(LIVING, "tick", oldDesc),
                        new RetromodTransformer.MethodTarget("com/retromod/generated/Adapters",
                                "tick", "(L" + LIVING + ";Ljava/lang/Object;)V")),
                Map.of());
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE,
                "test/mixin/TickAccessor", null, "java/lang/Object", null);
        AnnotationVisitor annotation = writer.visitAnnotation(MIXIN, false);
        AnnotationVisitor value = annotation.visitArray("value");
        value.visit(null, Type.getObjectType(LIVING));
        value.visitEnd();
        annotation.visitEnd();
        MethodVisitor shadow = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "tick", oldDesc,
                null, null);
        shadow.visitAnnotation(SHADOW, true).visitEnd();
        shadow.visitEnd();
        writer.visitEnd();
        byte[] mixin = writer.toByteArray();

        assertArrayEquals(mixin, adapting.apply(mixin), "an interface mixin is not merged into its target");
    }

    @Test
    void dropsAShadowFieldTheMixinNeverUsesWhenTheHostChangedIt() {
        byte[] mixin = mixin("SelectorMixin", LIVING, c -> {
            FieldVisitor field = c.visitField(Opcodes.ACC_PRIVATE, "predicate",
                    "Ljava/util/function/Predicate;", null, null);
            field.visitAnnotation(SHADOW, true).visitEnd();
            field.visitEnd();
        });

        ClassNode repaired = read(repair.apply(mixin));

        assertTrue(repaired.fields.isEmpty(),
                "an unused shadow of a field the host no longer has in that shape only fails validation");
    }

    @Test
    void keepsAShadowFieldTheMixinReads() {
        byte[] mixin = mixin("ReadsSelectorMixin", LIVING, c -> {
            FieldVisitor field = c.visitField(Opcodes.ACC_PRIVATE, "predicate",
                    "Ljava/util/function/Predicate;", null, null);
            field.visitAnnotation(SHADOW, true).visitEnd();
            field.visitEnd();
            MethodVisitor reader = c.visitMethod(Opcodes.ACC_PRIVATE, "read", "()V", null, null);
            reader.visitCode();
            reader.visitVarInsn(Opcodes.ALOAD, 0);
            reader.visitFieldInsn(Opcodes.GETFIELD, "test/mixin/ReadsSelectorMixin", "predicate",
                    "Ljava/util/function/Predicate;");
            reader.visitInsn(Opcodes.POP);
            reader.visitInsn(Opcodes.RETURN);
            reader.visitMaxs(1, 1);
            reader.visitEnd();
        });

        assertArrayEquals(mixin, repair.apply(mixin), "a shadow the mixin uses must keep failing loudly");
    }

    @Test
    void removesAReturnModifierWhoseTargetNowReturnsAnotherType() {
        // Lithostitched's handler: Mixin refuses it, and the refusal left VillagerType failing verification.
        byte[] mixin = mixin("VillagerTypeMixin", VILLAGER_TYPE, c -> {
            MethodVisitor handler = returnModifier(c, "useBiomeTags",
                    "(L" + VILLAGER_TYPE + ";" + HOLDER + ")L" + VILLAGER_TYPE + ";", "byBiome");
            handler.visitVarInsn(Opcodes.ALOAD, 1);
            handler.visitInsn(Opcodes.POP);
            handler.visitVarInsn(Opcodes.ALOAD, 0);
            handler.visitInsn(Opcodes.ARETURN);
            handler.visitMaxs(1, 2);
            handler.visitEnd();
            MethodVisitor other = inject(c, "onRender", "(" + CI + ")V", "byBiome", "HEAD", Opcodes.ACC_STATIC);
            other.visitInsn(Opcodes.RETURN);
            other.visitMaxs(0, 1);
            other.visitEnd();
        });

        ClassNode repaired = read(repair.apply(mixin));

        assertNull(method(repaired, "useBiomeTags"), "byBiome now returns a key, so the handler can never apply");
        assertNotNull(method(repaired, "onRender"), "the mixin's other handlers stay");
    }

    @Test
    void keepsAReturnModifierBuiltForTheHostsReturnType() {
        byte[] mixin = mixin("CurrentVillagerTypeMixin", VILLAGER_TYPE, c -> {
            MethodVisitor handler = returnModifier(c, "useBiomeTags",
                    "(" + RESOURCE_KEY + HOLDER + ")" + RESOURCE_KEY, "byBiome");
            handler.visitVarInsn(Opcodes.ALOAD, 0);
            handler.visitInsn(Opcodes.ARETURN);
            handler.visitMaxs(1, 2);
            handler.visitEnd();
        });

        assertArrayEquals(mixin, repair.apply(mixin));
    }

    @Test
    void movesAStringMixinTargetThroughAClassRedirect() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/mixin/SelectionMixin", null, "java/lang/Object", null);
        AnnotationVisitor mixin = writer.visitAnnotation(MIXIN, false);
        AnnotationVisitor targets = mixin.visitArray("targets");
        targets.visit(null, OLD_SELECTION);
        targets.visitEnd();
        mixin.visitEnd();
        writer.visitEnd();

        ClassNode repaired = read(repair.apply(writer.toByteArray()));

        assertEquals(List.of(NEW_SELECTION), annotationValue(repaired.invisibleAnnotations.get(0), "targets"),
                "a string target is annotation text, so the class move must be applied explicitly");
    }

    @Test
    void dropsAnUnreadCaptureFromAConstructorInjectWhenTheConstructorGainedAParameter() throws IOException {
        MixinHostDriftRepair inventoryHost = hostOf("inventory.jar", constructors(INVENTORY, INVENTORY_CTOR));
        byte[] mixin = mixin("InventoryMixin", INVENTORY, c -> {
            MethodVisitor handler = inject(c, "init", "(" + PLAYER + CI + ")V", "<init>", "RETURN", 0);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(0, 3);
            handler.visitEnd();
        });

        MethodNode handler = method(inventoryHost.apply(mixin), "init");

        assertEquals("(" + CI + ")V", handler.desc, "a handler that never reads the Player needs only the callback");
        assertMixinAccepts(handler, INVENTORY_CTOR);
    }

    @Test
    void appendsTheNewConstructorParameterWhenTheHandlerReadsTheOldOne() throws IOException {
        MixinHostDriftRepair inventoryHost = hostOf("inventory.jar", constructors(INVENTORY, INVENTORY_CTOR));
        byte[] mixin = mixin("InventoryMixin", INVENTORY, c -> {
            MethodVisitor handler = inject(c, "init", "(" + PLAYER + CI + ")V", "<init>", "RETURN", 0);
            handler.visitVarInsn(Opcodes.ALOAD, 1);
            handler.visitInsn(Opcodes.POP);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(1, 3);
            handler.visitEnd();
        });

        MethodNode handler = method(inventoryHost.apply(mixin), "init");

        assertEquals("(" + PLAYER + EQUIPMENT + CI + ")V", handler.desc,
                "the read Player stays first and the host's EntityEquipment joins after it");
        assertMixinAccepts(handler, INVENTORY_CTOR);
        assertEquals(List.of(1), varSlots(handler), "the Player keeps its slot");
    }

    @Test
    void dropsCapturesOfRemovedMinecraftClassesFromAConstructorInject() throws IOException {
        // #440: Envelope builds its mail service from ServerLevel's constructor, whose 1.21.1 selector names
        // ChunkProgressListener and RandomSequences, two classes 26.x no longer has.
        String level = "net/minecraft/server/level/ServerLevel";
        String server = "Lnet/minecraft/server/MinecraftServer;";
        String progress = "Lnet/minecraft/server/level/progress/ChunkProgressListener;";
        String sequences = "Lnet/minecraft/world/RandomSequences;";
        String liveCtor = "(" + server + "ZJ)V";
        MixinHostDriftRepair levelHost = hostOf("level.jar", constructors(level, liveCtor),
                constructors("net/minecraft/server/MinecraftServer", "()V"));
        byte[] mixin = mixin("ServerLevelMixin", level, c -> {
            MethodVisitor handler = inject(c, "onInit", "(" + server + progress + "ZJ" + sequences + CI + ")V",
                    "<init>(" + server + progress + "ZJ" + sequences + ")V", "RETURN", 0);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(0, 8);
            handler.visitEnd();
        });

        MethodNode handler = method(levelHost.apply(mixin), "onInit");

        assertEquals("(" + CI + ")V", handler.desc, "the handler reads none of the constructor's arguments");
        assertMixinAccepts(handler, liveCtor);
    }

    @Test
    void leavesAMethodSelectorThatNamesAClassTheHostLacksAlone() throws IOException {
        // Outside constructors such a selector may be Yarn text its refmap resolves, so it proves nothing.
        String level = "net/minecraft/server/level/ServerLevel";
        String progress = "Lnet/minecraft/server/level/progress/ChunkProgressListener;";
        MixinHostDriftRepair levelHost = hostOf("level.jar", hostClass(level, "java/lang/Object", c -> method(c, 0, "tick", "(Z)V")));
        byte[] mixin = mixin("ServerLevelMixin", level, c -> {
            MethodVisitor handler = inject(c, "onTick", "(" + progress + CI + ")V", "tick(" + progress + ")V", "HEAD", 0);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(0, 3);
            handler.visitEnd();
        });

        assertArrayEquals(mixin, levelHost.apply(mixin));
    }

    @Test
    void leavesAConstructorInjectAloneWhenTheHostHasTwoConstructors() throws IOException {
        MixinHostDriftRepair inventoryHost = hostOf("inventory.jar",
                constructors(INVENTORY, INVENTORY_CTOR, "(I)V"));
        byte[] mixin = mixin("InventoryMixin", INVENTORY, c -> {
            MethodVisitor handler = inject(c, "init", "(" + PLAYER + CI + ")V", "<init>", "RETURN", 0);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(0, 3);
            handler.visitEnd();
        });

        assertArrayEquals(mixin, inventoryHost.apply(mixin), "two constructors leave the selector ambiguous");
    }

    @Test
    void leavesAMixinAlreadyBuiltForTheHostByteIdentical() {
        byte[] mixin = mixin("CurrentMixin", GAME_RENDERER, c -> {
            MethodVisitor handler = inject(c, "onRender", "(" + CI + ")V", "render", "HEAD", 0);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(0, 2);
            handler.visitEnd();
        });

        assertArrayEquals(mixin, repair.apply(mixin));
    }

    @Test
    void retypesAnInvokePointHandlerWithLocalsWhenItsTargetRetypedAParameterItNeverReads() throws Exception {
        MethodNode handler = method(repair.apply(localCaptureMixin(MOONLIGHT_DESC, "", 1, 2, 3, 4, 5, 6)),
                "ml$getSpecialSpawnsOverrides");

        assertEquals("(" + LEVEL + MOBS_AT_REST + CIR + STRUCTURE + ENTRY + ")V", handler.desc,
                "the unread Holder<Biome> becomes the Level and the @Local captures stay after the callback");
        assertMixinAccepts(MixinHostDriftRepair.checkedArguments(handler), GET_MOBS_AT);
        assertEquals(List.of(LOCAL), descs(handler.invisibleParameterAnnotations[5]));
        assertEquals(List.of(LOCAL), descs(handler.invisibleParameterAnnotations[6]));
        assertEquals(List.of(2, 3, 4, 5, 6, 7, 8), varSlots(handler), "every slot keeps its meaning");
        new Analyzer<>(new BasicVerifier()).analyze("test/mixin/ChunkGeneratorMixin", handler);
    }

    @Test
    void movesALongLocalPastAWiderRetypedParameter() throws Exception {
        // The host's first parameter became a double, so every later slot moves up by one.
        String wide = "(D" + MOBS_AT_REST + ")" + WEIGHTED;
        MixinHostDriftRepair wideHost = hostOf("wide.jar", hostClass(CHUNK_GENERATOR, "java/lang/Object",
                c -> method(c, 0, "getMobsAt", wide)));
        String desc = "(" + HOLDER + MOBS_AT_REST + CIR + "J" + STRUCTURE + ")V";

        MethodNode handler = method(wideHost.apply(localCaptureMixin(desc, "", 1, 2, 3, 4, 5, 6)),
                "ml$getSpecialSpawnsOverrides");

        assertEquals("(D" + MOBS_AT_REST + CIR + "J" + STRUCTURE + ")V", handler.desc);
        assertEquals(List.of(3, 4, 5, 6, 7, 9, 10), varSlots(handler),
                "captures, callback, the two-slot @Local long and the structure each move up by one");
        new Analyzer<>(new BasicVerifier()).analyze("test/mixin/ChunkGeneratorMixin", handler);
    }

    @Test
    void doesNotRetypeWhenALocalHasTheTypeOfAChangedParameter() {
        // MixinExtras counts the target's parameters as locals, so a @Local Level could now be the new parameter.
        String desc = "(" + HOLDER + MOBS_AT_REST + CIR + LEVEL + ")V";
        ClassNode repaired = read(repair.apply(localCaptureMixin(desc, "", 1, 2, 3, 4, 5)));

        assertNull(method(repaired, "ml$getSpecialSpawnsOverrides"),
                "not retyped, and as Mixin refuses it as it is, removed instead");
    }

    @Test
    void doesNotRetypeAReadCaptureThatSharesItsTypeWithAnotherOldCapture() throws IOException {
        // Old onPlace(BlockPos, BlockPos) against a host onPlace(BlockPos, Level): the read first position may be the second now.
        MixinHostDriftRepair placeHost = hostOf("place.jar", hostClass(BLOCK, "java/lang/Object",
                c -> method(c, 0, "onPlace", "(" + POS + LEVEL + ")V")));
        byte[] mixin = mixin("PlaceMixin", BLOCK, c -> {
            MethodVisitor handler = inject(c, "onPlace", "(" + POS + POS + CI + ")V", "onPlace", "INVOKE", 0);
            handler.visitVarInsn(Opcodes.ALOAD, 1);
            handler.visitInsn(Opcodes.POP);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(1, 4);
            handler.visitEnd();
        });

        assertArrayEquals(mixin, placeHost.apply(mixin));
    }

    @Test
    void removesALocalCaptureHandlerWhoseTargetStillRefusesIt() {
        // The handler reads the Holder<Biome> the host retyped, so no layout fits and MixinExtras would leave it half applied.
        ClassNode repaired = read(repair.apply(localCaptureMixin(MOONLIGHT_DESC, "", 0, 1, 2)));

        assertNull(method(repaired, "ml$getSpecialSpawnsOverrides"), "the refused handler must not reach Mixin");
        assertNotNull(method(repaired, "keep"), "the mixin's other members stay");
    }

    @Test
    void removesOnlyWithAnIndexThatHasTheLoadersPatches() throws IOException {
        byte[] mixin = localCaptureMixin(MOONLIGHT_DESC, "", 0, 1, 2);
        MixinHostDriftRepair vanilla = hostOf("vanilla.jar",
                hostClass(CHUNK_GENERATOR, "java/lang/Object", c -> method(c, 0, "getMobsAt", GET_MOBS_AT)),
                item(null));
        MixinHostDriftRepair patched = hostOf("patched.jar",
                hostClass(CHUNK_GENERATOR, "java/lang/Object", c -> method(c, 0, "getMobsAt", GET_MOBS_AT)),
                item("net/neoforged/neoforge/common/extensions/IItemExtension"));
        com.retromod.util.McReflect.setForceNeoForge(true);
        try {
            assertArrayEquals(mixin, vanilla.apply(mixin),
                    "a vanilla jar cannot speak for a NeoForge-patched target, so the handler stays");
            assertNull(method(read(patched.apply(mixin)), "ml$getSpecialSpawnsOverrides"));
        } finally {
            com.retromod.util.McReflect.setForceNeoForge(false);
        }
    }

    @Test
    void keepsALocalCaptureHandlerWithACoercedParameter() {
        byte[] mixin = localCaptureMixin(MOONLIGHT_DESC, COERCE, 0, 1, 2);

        assertArrayEquals(mixin, repair.apply(mixin), "@Coerce may let Mixin accept it, so nothing is proven");
    }

    @Test
    void leavesALocalCaptureHandlerBuiltForTheHostByteIdentical() {
        byte[] mixin = localCaptureMixin("(" + LEVEL + MOBS_AT_REST + CIR + STRUCTURE + ")V", "", 0, 1, 5);

        assertArrayEquals(mixin, repair.apply(mixin));
    }

    @Test
    void picksTheOneOverloadALocalCaptureHandlerFits() throws Exception {
        MixinHostDriftRepair overloaded = hostOf("overloaded.jar", hostClass(CHUNK_GENERATOR, "java/lang/Object", c -> {
            method(c, 0, "getMobsAt", GET_MOBS_AT);
            method(c, 0, "getMobsAt", "(Lnet/minecraft/world/entity/MobCategory;)" + WEIGHTED);
        }));

        MethodNode handler = method(overloaded.apply(localCaptureMixin(MOONLIGHT_DESC, "", 1, 2, 3, 4, 5, 6)),
                "ml$getSpecialSpawnsOverrides");

        assertEquals("(" + LEVEL + MOBS_AT_REST + CIR + STRUCTURE + ENTRY + ")V", handler.desc);
        assertEquals(List.of("getMobsAt" + GET_MOBS_AT), selectors(handler, INJECT), "the selector names the overload");
        assertEquals(List.of(LOCAL), descs(handler.invisibleParameterAnnotations[6]));
        new Analyzer<>(new BasicVerifier()).analyze("test/mixin/ChunkGeneratorMixin", handler);
    }

    @Test
    void leavesALocalCaptureHandlerTwoOverloadsFitAlone() throws IOException {
        MixinHostDriftRepair overloaded = hostOf("ambiguous.jar", hostClass(CHUNK_GENERATOR, "java/lang/Object", c -> {
            method(c, 0, "getMobsAt", GET_MOBS_AT);
            method(c, 0, "getMobsAt", "(Lnet/minecraft/server/level/ServerLevel;" + MOBS_AT_REST + ")" + WEIGHTED);
        }));
        byte[] mixin = localCaptureMixin(MOONLIGHT_DESC, "", 1, 2, 3, 4, 5, 6);

        assertArrayEquals(mixin, overloaded.apply(mixin),
                "either overload fits, so it is neither retyped nor removed");
    }

    @Test
    void narrowsAReadOnlyLevelAndPlayerToTheServerTypesTheHostPasses() throws Exception {
        MethodNode handler = method(narrowingHost(SERVER_DESTROY).apply(destroyHook(false)), "onDestroy");

        assertEquals("(" + SERVER_LEVEL + "L" + SERVER_PLAYER + ";" + DESTROY_REST + CI + ")V", handler.desc,
                "a ServerLevel is a Level and a ServerPlayer is a Player, so every read stays valid");
        assertMixinAccepts(handler, SERVER_DESTROY);
        assertEquals(List.of(1, 2), varSlots(handler), "the level and player keep their slots");
        new Analyzer<>(new BasicVerifier()).analyze("test/mixin/DestroyMixin", handler);
    }

    @Test
    void leavesANarrowedParameterTheHandlerStoresInto() throws IOException {
        byte[] mixin = destroyHook(true);

        assertArrayEquals(mixin, narrowingHost(SERVER_DESTROY).apply(mixin),
                "the handler may store a plain Level there, which the narrower parameter cannot hold");
    }

    @Test
    void leavesANarrowingWhoseTypeRepeats() throws IOException {
        String twoServerLevels = "(" + SERVER_LEVEL + SERVER_LEVEL + ")V";
        MixinHostDriftRepair narrowed = narrowingHost(twoServerLevels);

        byte[] twoLevels = copyHook(LEVEL + LEVEL);
        assertArrayEquals(twoLevels, narrowed.apply(twoLevels), "either Level capture could be either argument");
        byte[] levelAndAccessor = copyHook(LEVEL + "L" + LEVEL_ACCESSOR + ";");
        assertArrayEquals(levelAndAccessor, narrowed.apply(levelAndAccessor),
                "both captures narrow to the one ServerLevel type, so neither is proven by its type alone");
    }

    @Test
    void leavesANarrowingAnotherCaptureCouldMean() throws IOException {
        MixinHostDriftRepair narrowed = narrowingHost("(" + SERVER_LEVEL + "Ljava/lang/String;)V");

        byte[] levelThenServerLevel = copyHook(LEVEL + SERVER_LEVEL, 1);
        assertArrayEquals(levelThenServerLevel, narrowed.apply(levelThenServerLevel),
                "the ServerLevel passed first could be the old ServerLevel capture moved forward");
        byte[] accessorThenLevel = copyHook("L" + LEVEL_ACCESSOR + ";" + LEVEL, 1);
        assertArrayEquals(accessorThenLevel, narrowed.apply(accessorThenLevel),
                "a ServerLevel is also a Level, so it could be the old Level capture moved forward");
        byte[] accessorThenServerLevel = copyHook("L" + LEVEL_ACCESSOR + ";" + SERVER_LEVEL, 1);
        assertArrayEquals(accessorThenServerLevel,
                narrowingHost("(" + LEVEL + "Ljava/lang/String;)V").apply(accessorThenServerLevel),
                "the Level passed first could be the old ServerLevel capture, widened and moved forward");
    }

    @Test
    void leavesANarrowingWhoseOldTypeIsStillPassed() throws IOException {
        byte[] mixin = copyHook("Ljava/lang/String;" + LEVEL, 2);

        assertArrayEquals(mixin, narrowingHost("(" + LEVEL + SERVER_LEVEL + ")V").apply(mixin),
                "the host still passes a Level first, so the read Level could be that argument moved forward");
    }

    @Test
    void pinsMixinsOwnOverloadWhenItTakesTheCapturedArguments() throws IOException {
        MethodNode handler = method(bedHost(BED_BY_POS, BED_BY_HEIGHT).apply(bedHook("setPosToBed")), "teleportToBed");

        assertEquals("(" + POS + CIR + ")V", handler.desc, "Mixin binds the bare name to the first overload, which returns a result");
        assertEquals(List.of("setPosToBed" + BED_BY_POS), selectors(handler, INJECT), "the selector names that overload");
    }

    @Test
    void leavesABareSelectorWhoseFirstOverloadTakesOtherArguments() throws IOException {
        byte[] mixin = bedHook("setPosToBed");

        assertArrayEquals(mixin, bedHost(BED_BY_HEIGHT, BED_BY_POS).apply(mixin),
                "Mixin's pick takes a height the handler never captured, and the other overload is not what Mixin binds");
    }

    @Test
    void leavesAStaleDescriptorTwoOverloadsFit() throws IOException {
        byte[] mixin = bedHook("setPosToBed(" + POS + ")V");

        assertArrayEquals(mixin, bedHost(BED_BY_POS, BED_BY_HEIGHT).apply(mixin),
                "an explicit descriptor no overload has binds nothing, so no overload is Mixin's own pick");
    }

    /** A host whose Block.playerDestroy has {@code destroyDesc}, with ServerLevel a Level and ServerPlayer a Player. */
    private MixinHostDriftRepair narrowingHost(String destroyDesc) throws IOException {
        return hostOf("narrowed.jar",
                hostClass(BLOCK, "java/lang/Object", c -> {
                    method(c, 0, "playerDestroy", destroyDesc);
                    method(c, 0, "copyBetween", destroyDesc);
                }),
                implementing(LEVEL_ACCESSOR, "java/lang/Object", Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT),
                implementing(MOJANG_LEVEL, "java/lang/Object", 0, LEVEL_ACCESSOR),
                implementing(MOJANG_SERVER_LEVEL, MOJANG_LEVEL, 0),
                implementing(MOJANG_PLAYER, "java/lang/Object", 0),
                implementing(SERVER_PLAYER, MOJANG_PLAYER, 0));
    }

    /** Collective's shape: a HEAD hook on playerDestroy that passes the level and player on, and stores into the level when asked. */
    private static byte[] destroyHook(boolean storesLevel) {
        return mixin("DestroyMixin", BLOCK, c -> {
            MethodVisitor handler = inject(c, "onDestroy", "(" + DESTROY_ARGS + CI + ")V", "playerDestroy", "HEAD", 0);
            handler.visitVarInsn(Opcodes.ALOAD, 1);
            handler.visitVarInsn(Opcodes.ALOAD, 2);
            handler.visitMethodInsn(Opcodes.INVOKESTATIC, "test/mixin/Events", "destroyed", "(" + LEVEL + PLAYER + ")V", false);
            if (storesLevel) {
                handler.visitInsn(Opcodes.ACONST_NULL);
                handler.visitVarInsn(Opcodes.ASTORE, 1);
            }
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(2, 8);
            handler.visitEnd();
        });
    }

    /** A HEAD hook on Block.copyBetween with these two captures, reading both. */
    private static byte[] copyHook(String captures) {
        return copyHook(captures, 1, 2);
    }

    /** A HEAD hook on Block.copyBetween with these two captures, reading only the given slots. */
    private static byte[] copyHook(String captures, int... readSlots) {
        return mixin("CopyMixin", BLOCK, c -> {
            MethodVisitor handler = inject(c, "onCopy", "(" + captures + CI + ")V", "copyBetween", "HEAD", 0);
            for (int slot : readSlots) {
                handler.visitVarInsn(Opcodes.ALOAD, slot);
                handler.visitInsn(Opcodes.POP);
            }
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(1, 4);
            handler.visitEnd();
        });
    }

    /** A host whose LivingEntity declares setPosToBed with these descriptors, in this order. */
    private MixinHostDriftRepair bedHost(String... descs) throws IOException {
        return hostOf("beds.jar", hostClass(LIVING, "java/lang/Object", c -> {
            for (String desc : descs) method(c, 0, "setPosToBed", desc);
        }), implementing("net/minecraft/core/BlockPos", "java/lang/Object", 0));
    }

    /** Debugify's shape: a TAIL hook on {@code selector} that reads the bed position and not the callback. */
    private static byte[] bedHook(String selector) {
        return mixin("BedMixin", LIVING, c -> {
            MethodVisitor handler = inject(c, "teleportToBed", "(" + POS + CI + ")V", selector, "TAIL", 0);
            handler.visitVarInsn(Opcodes.ALOAD, 1);
            handler.visitInsn(Opcodes.POP);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(1, 3);
            handler.visitEnd();
        });
    }

    /** A memberless host class or interface with these access flags and interfaces. */
    private static byte[] implementing(String name, String superName, int access, String... interfaces) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | access, name, null, superName, interfaces);
        writer.visitEnd();
        return writer.toByteArray();
    }

    @Test
    void doesNotRetypeAHandlerWithASharedGenericLocalRef() {
        // MixinExtras reads LocalRef<T>'s T from the Signature, which a retype drops.
        String desc = "(" + HOLDER + MOBS_AT_REST + CIR + LOCAL_REF + ")V";
        String signature = "(Lnet/minecraft/core/Holder<Lnet/minecraft/world/level/biome/Biome;>;" + MOBS_AT_REST
                + CIR + "Lcom/llamalad7/mixinextras/sugar/ref/LocalRef<Ljava/lang/String;>;)V";
        ClassNode repaired = read(repair.apply(sugarMixin(desc, signature, "", SHARE, null, 1, 2, 3, 4, 5)));

        assertNull(method(repaired, "ml$getSpecialSpawnsOverrides"),
                "not retyped without its type argument, and as Mixin refuses it as it is, removed instead");
    }

    @Test
    void doesNotRetypeACallbackOnlyHandlerWithALocalGenericLocalRef() {
        // A handler written for a void target, whose target now returns a list: only the callback would change.
        String desc = "(" + CI + LOCAL_REF + ")V";
        String signature = "(" + CI + "Lcom/llamalad7/mixinextras/sugar/ref/LocalRef<" + STRUCTURE + ">;)V";
        ClassNode repaired = read(repair.apply(sugarMixin(desc, signature, "", LOCAL, null, 1)));

        assertNull(method(repaired, "ml$getSpecialSpawnsOverrides"),
                "not retyped without its type argument, and as Mixin refuses it as it is, removed instead");
    }

    @Test
    void retypesAHandlerWhoseTypedLocalRefNamesAnUnchangedType() throws Exception {
        String desc = "(" + HOLDER + MOBS_AT_REST + CIR + LOCAL_INT_REF + ")V";
        MethodNode handler = method(repair.apply(sugarMixin(desc, null, "", LOCAL, null, 1, 2, 3, 4, 5)),
                "ml$getSpecialSpawnsOverrides");

        assertEquals("(" + LEVEL + MOBS_AT_REST + CIR + LOCAL_INT_REF + ")V", handler.desc,
                "a LocalIntRef states its type, and no int parameter changed");
        new Analyzer<>(new BasicVerifier()).analyze("test/mixin/ChunkGeneratorMixin", handler);
    }

    @Test
    void retypesALocalWithAnIndexOnlyWhileTheParametersKeepTheirSlots() throws IOException {
        String desc = "(" + HOLDER + MOBS_AT_REST + CIR + STRUCTURE + ")V";
        MixinHostDriftRepair wideHost = hostOf("wide-index.jar", hostClass(CHUNK_GENERATOR, "java/lang/Object",
                c -> method(c, 0, "getMobsAt", "(D" + MOBS_AT_REST + ")" + WEIGHTED)));

        MethodNode sameSlots = method(repair.apply(sugarMixin(desc, null, "", LOCAL, 8, 1, 2, 3, 4, 5)),
                "ml$getSpecialSpawnsOverrides");
        ClassNode movedSlots = read(wideHost.apply(sugarMixin(desc, null, "", LOCAL, 8, 1, 2, 3, 4, 5)));

        assertEquals("(" + LEVEL + MOBS_AT_REST + CIR + STRUCTURE + ")V", sameSlots.desc, "a Level takes the Holder's one slot");
        assertNull(method(movedSlots, "ml$getSpecialSpawnsOverrides"), "a double takes two slots, so index 8 may name another local");
    }

    @Test
    void doesNotMakeAHandlerStaticWhenALocalSetsAnIndex() throws IOException {
        // The target lost its this slot, so index 8 would name the next local down.
        String desc = "(" + LEVEL + MOBS_AT_REST + CIR + STRUCTURE + ")V";
        MixinHostDriftRepair staticHost = hostOf("static-index.jar", hostClass(CHUNK_GENERATOR, "java/lang/Object",
                c -> method(c, Opcodes.ACC_STATIC, "getMobsAt", GET_MOBS_AT)));

        MethodNode withoutIndex = method(staticHost.apply(sugarMixin(desc, null, "", LOCAL, null, 1, 2, 3, 4, 5)),
                "ml$getSpecialSpawnsOverrides");
        ClassNode withIndex = read(staticHost.apply(sugarMixin(desc, null, "", LOCAL, 8, 1, 2, 3, 4, 5)));

        assertTrue((withoutIndex.access & Opcodes.ACC_STATIC) != 0, "a @Local found by type follows the target");
        assertNull(method(withIndex, "ml$getSpecialSpawnsOverrides"),
                "not made static, and as Mixin refuses it as it is, removed instead");
    }

    // ---- a superclass the host took out of the target's hierarchy ----------------------------

    // 26.4's shape: the target moved from under OldSuper to NewSuper, and both share Block. Only the old chain has Mid and OldItf.
    private static final String RV = "net/minecraft/rv/";
    private static final String RV_BLOCK = RV + "Block";
    private static final String MID = RV + "Mid";
    private static final String OLD_ITF = RV + "OldItf";
    private static final String OLD_SUPER = RV + "OldSuper";
    private static final String NEW_SUPER = RV + "NewSuper";
    private static final String CLUSTER = RV + "Cluster";
    private static final String CLUSTER_MIXIN = "test/mixin/ClusterMixin";

    @Test
    void rebasesAMixinWhoseSuperCallReachesTheSameMethodFromTheNewSuperclass() throws IOException {
        // Its own reads of an inherited field and of an Object method resolve alike from both superclasses.
        byte[] mixin = clusterMixin(tick -> {
            tick.visitVarInsn(Opcodes.ALOAD, 0);
            tick.visitFieldInsn(Opcodes.GETFIELD, CLUSTER_MIXIN, "counter", "I");
            tick.visitInsn(Opcodes.POP);
            tick.visitVarInsn(Opcodes.ALOAD, 0);
            tick.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CLUSTER_MIXIN, "hashCode", "()I", false);
            tick.visitInsn(Opcodes.POP);
        });

        ClassNode repaired = read(rebaseHost().apply(mixin));

        assertEquals(NEW_SUPER, repaired.superName, "Mixin wants a superclass that is an ancestor of the target");
        MethodInsnNode superCall = first(method(repaired, "animateTick"), MethodInsnNode.class);
        assertEquals(NEW_SUPER, superCall.owner, "super.animateTick still reaches Block's, now through the new superclass");
    }

    @Test
    void keepsTheSuperclassWhenAnInheritedCallResolvesOnlyThroughTheOldOne() throws IOException {
        // javac names the mixin itself as the owner of an inherited method reached through this.
        byte[] mixin = clusterMixin(tick -> {
            tick.visitVarInsn(Opcodes.ALOAD, 0);
            tick.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CLUSTER_MIXIN, "onlyOnOldSuper", "()V", false);
        });

        assertEquals(OLD_SUPER, read(rebaseHost().apply(mixin)).superName,
                "onlyOnOldSuper would throw NoSuchMethodError once the target no longer inherits it");
    }

    @Test
    void keepsTheSuperclassWhenTheMixinPassesItselfAsTheOldSuperclass() throws IOException {
        byte[] mixin = clusterMixin(tick -> {
            tick.visitVarInsn(Opcodes.ALOAD, 0);
            tick.visitMethodInsn(Opcodes.INVOKESTATIC, RV + "Helper", "take", "(L" + OLD_SUPER + ";)V", false);
        });

        assertEquals(OLD_SUPER, read(rebaseHost().apply(mixin)).superName,
                "the merged target is no OldSuper, so passing it as one fails verification");
    }

    @Test
    void keepsTheSuperclassWhenTheMixinPassesItselfAsAClassBetweenTheOldSuperclassAndTheSharedOne() throws IOException {
        byte[] mixin = clusterMixin(tick -> {
            tick.visitVarInsn(Opcodes.ALOAD, 0);
            tick.visitMethodInsn(Opcodes.INVOKESTATIC, RV + "Helper", "takeMid", "(L" + MID + ";)V", false);
        });

        assertEquals(OLD_SUPER, read(rebaseHost().apply(mixin)).superName,
                "the merged target is no Mid, so passing it as one fails verification");
    }

    @Test
    void keepsTheSuperclassWhenTheMixinPassesItselfAsAnInterfaceOnlyTheOldSuperclassImplements() throws IOException {
        byte[] mixin = clusterMixin(tick -> {
            tick.visitVarInsn(Opcodes.ALOAD, 0);
            tick.visitMethodInsn(Opcodes.INVOKESTATIC, RV + "Helper", "takeItf", "(L" + OLD_ITF + ";)V", false);
        });

        assertEquals(OLD_SUPER, read(rebaseHost().apply(mixin)).superName,
                "the merged target is no OldItf, so passing it as one fails verification");
    }

    @Test
    void keepsTheSuperclassWhenAMergedMethodOverridesOneOnlyTheOldChainHas() throws IOException {
        byte[] mixin = clusterMixin(tick -> {}, c -> mergedMethod(c, "onlyOnMid"));

        assertEquals(OLD_SUPER, read(rebaseHost().apply(mixin)).superName,
                "onlyOnMid would no longer override Mid's, so calls through Mid would stop reaching it");
    }

    @Test
    void keepsTheSuperclassWhenAMergedMethodWouldOverrideOneOnlyTheNewChainHas() throws IOException {
        byte[] mixin = clusterMixin(tick -> {}, c -> mergedMethod(c, "onlyOnNewSuper"));

        assertEquals(OLD_SUPER, read(rebaseHost().apply(mixin)).superName,
                "onlyOnNewSuper would start overriding NewSuper's, which the mod never meant to replace");
    }

    private MixinHostDriftRepair rebaseHost() throws IOException {
        return hostOf("rebase.jar",
                hostClass(RV_BLOCK, "java/lang/Object", c -> {
                    method(c, 0, "animateTick", "(I)V");
                    c.visitField(Opcodes.ACC_PROTECTED, "counter", "I", null, null).visitEnd();
                }),
                hostClass(MID, RV_BLOCK, c -> method(c, 0, "onlyOnMid", "()V")),
                hostClass(OLD_ITF, Opcodes.ACC_INTERFACE, "java/lang/Object", null, c -> {}),
                hostClass(OLD_SUPER, 0, MID, new String[] {OLD_ITF}, c -> method(c, 0, "onlyOnOldSuper", "()V")),
                hostClass(NEW_SUPER, RV_BLOCK, c -> method(c, 0, "onlyOnNewSuper", "()V")),
                hostClass(CLUSTER, NEW_SUPER, c -> {}),
                hostClass(RV + "Helper", "java/lang/Object", c -> {
                    method(c, Opcodes.ACC_STATIC, "take", "(L" + OLD_SUPER + ";)V");
                    method(c, Opcodes.ACC_STATIC, "takeMid", "(L" + MID + ";)V");
                    method(c, Opcodes.ACC_STATIC, "takeItf", "(L" + OLD_ITF + ";)V");
                }));
    }

    private static byte[] clusterMixin(Consumer<MethodVisitor> more) {
        return clusterMixin(more, c -> {});
    }

    /** A block mixin that extends the old superclass and calls super.animateTick, then {@code more}, with {@code members}. */
    private static byte[] clusterMixin(Consumer<MethodVisitor> more, Consumer<ClassWriter> members) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, CLUSTER_MIXIN, null, OLD_SUPER, null);
        AnnotationVisitor annotation = writer.visitAnnotation(MIXIN, false);
        AnnotationVisitor value = annotation.visitArray("value");
        value.visit(null, Type.getObjectType(CLUSTER));
        value.visitEnd();
        annotation.visitEnd();
        MethodVisitor init = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, OLD_SUPER, "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor tick = writer.visitMethod(Opcodes.ACC_PUBLIC, "animateTick", "(I)V", null, null);
        tick.visitCode();
        tick.visitVarInsn(Opcodes.ALOAD, 0);
        tick.visitVarInsn(Opcodes.ILOAD, 1);
        tick.visitMethodInsn(Opcodes.INVOKESPECIAL, OLD_SUPER, "animateTick", "(I)V", false);
        more.accept(tick);
        tick.visitInsn(Opcodes.RETURN);
        tick.visitMaxs(0, 0);
        tick.visitEnd();
        members.accept(writer);
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** A public no-argument method of the mixin, which Mixin merges into the target. */
    private static void mergedMethod(ClassWriter writer, String name) {
        MethodVisitor body = writer.visitMethod(Opcodes.ACC_PUBLIC, name, "()V", null, null);
        body.visitCode();
        body.visitInsn(Opcodes.RETURN);
        body.visitMaxs(0, 1);
        body.visitEnd();
    }

    // ---- shadow fields the target now inherits --------------------------------------------

    // 26.2's shape: the target and a class of another package inherit fields from Base.
    private static final String RV2_BASE = "net/minecraft/rv2/Base";
    private static final String RV2_TARGET = "net/minecraft/rv2/Target";
    private static final String OTHER_LEAF = "net/minecraft/other/Leaf";
    private static final String ACCESSOR = "Lnet/minecraft/network/syncher/EntityDataAccessor;";

    @Test
    void dropsAnInheritedStaticShadowAndReadsItFromTheDeclaringClass() throws IOException {
        byte[] mixin = fieldShadowMixin("SizeMixin", RV2_TARGET, Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                "ID_SIZE", ACCESSOR, false);

        ClassNode repaired = read(inheritedFieldHost().apply(mixin));

        assertTrue(repaired.fields.isEmpty(), "Mixin finds shadows in the target alone, and Base declares ID_SIZE");
        FieldInsnNode read = first(method(repaired, "use"), FieldInsnNode.class);
        assertEquals(RV2_BASE, read.owner, "the read names the class that declares the field");
    }

    @Test
    void keepsAnInheritedShadowOfAPrivateField() throws IOException {
        byte[] mixin = fieldShadowMixin("SecretMixin", RV2_TARGET, Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "SECRET", "I", false);

        assertArrayEquals(mixin, inheritedFieldHost().apply(mixin), "Base's SECRET is private, so the target cannot read it");
    }

    @Test
    void keepsAnInheritedShadowOfAnotherKind() throws IOException {
        byte[] mixin = fieldShadowMixin("CountMixin", RV2_TARGET, Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "count", "I", false);

        assertArrayEquals(mixin, inheritedFieldHost().apply(mixin), "Base's count is an instance field, and the shadow is static");
    }

    @Test
    void keepsAnInheritedFinalShadowTheMixinWrites() throws IOException {
        // A @Mutable shadow: only Base itself may write its final size.
        byte[] mixin = fieldShadowMixin("GrowMixin", RV2_TARGET, Opcodes.ACC_PROTECTED, "size", "I", true);

        assertArrayEquals(mixin, inheritedFieldHost().apply(mixin));
    }

    @Test
    void keepsAnInheritedPackagePrivateShadowOnlyForATargetOfAnotherPackage() throws IOException {
        MixinHostDriftRepair repair = inheritedFieldHost();
        byte[] leaf = fieldShadowMixin("LeafMixin", OTHER_LEAF, 0, "packageOnly", "I", false);
        byte[] sibling = fieldShadowMixin("SiblingMixin", RV2_TARGET, 0, "packageOnly", "I", false);

        assertArrayEquals(leaf, repair.apply(leaf), "Leaf's package cannot see Base's package-private field");
        assertTrue(read(repair.apply(sibling)).fields.isEmpty(), "Target shares Base's package");
    }

    private MixinHostDriftRepair inheritedFieldHost() throws IOException {
        return hostOf("inherited-fields.jar",
                hostClass(RV2_BASE, "java/lang/Object", c -> {
                    c.visitField(Opcodes.ACC_PROTECTED | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "ID_SIZE", ACCESSOR, null, null)
                            .visitEnd();
                    c.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "SECRET", "I", null, null).visitEnd();
                    c.visitField(Opcodes.ACC_PROTECTED, "count", "I", null, null).visitEnd();
                    c.visitField(Opcodes.ACC_PROTECTED | Opcodes.ACC_FINAL, "size", "I", null, null).visitEnd();
                    c.visitField(0, "packageOnly", "I", null, null).visitEnd();
                }),
                hostClass(RV2_TARGET, RV2_BASE, c -> {}),
                hostClass(OTHER_LEAF, RV2_BASE, c -> {}));
    }

    /** A mixin with one {@code @Shadow} field and a {@code use} method that reads it, and writes it back when {@code writes}. */
    private static byte[] fieldShadowMixin(String simpleName, String target, int access, String name, String desc, boolean writes) {
        String owner = "test/mixin/" + simpleName;
        boolean isStatic = (access & Opcodes.ACC_STATIC) != 0;
        return mixin(simpleName, target, c -> {
            FieldVisitor shadow = c.visitField(access, name, desc, null, null);
            shadow.visitAnnotation(SHADOW, true).visitEnd();
            if (writes) shadow.visitAnnotation("Lorg/spongepowered/asm/mixin/Mutable;", true).visitEnd();
            shadow.visitEnd();
            MethodVisitor use = c.visitMethod(Opcodes.ACC_PRIVATE | (isStatic ? Opcodes.ACC_STATIC : 0), "use", "()V", null, null);
            use.visitCode();
            if (!isStatic) use.visitVarInsn(Opcodes.ALOAD, 0);
            if (writes) use.visitInsn(Opcodes.DUP);
            use.visitFieldInsn(isStatic ? Opcodes.GETSTATIC : Opcodes.GETFIELD, owner, name, desc);
            if (writes) {
                use.visitInsn(Opcodes.ICONST_1);
                use.visitInsn(Opcodes.IADD);
                use.visitFieldInsn(Opcodes.PUTFIELD, owner, name, desc);
            } else {
                use.visitInsn(Type.getType(desc).getSize() == 2 ? Opcodes.POP2 : Opcodes.POP);
            }
            use.visitInsn(Opcodes.RETURN);
            use.visitMaxs(3, 1);
            use.visitEnd();
        }, true);
    }

    // ---- fixtures ------------------------------------------------------------------------

    /** {@link #localCaptureMixin} with a handler Signature, the sugar annotation, and a {@code @Local} index. */
    private static byte[] sugarMixin(String desc, String signature, String captureAnnotation, String sugar,
            Integer localIndex, int... reads) {
        return mixin("ChunkGeneratorMixin", CHUNK_GENERATOR, c -> {
            MethodVisitor handler = c.visitMethod(Opcodes.ACC_PRIVATE, "ml$getSpecialSpawnsOverrides", desc, signature, null);
            AnnotationVisitor inject = handler.visitAnnotation(INJECT, true);
            AnnotationVisitor methods = inject.visitArray("method");
            methods.visit(null, "getMobsAt");
            methods.visitEnd();
            AnnotationVisitor ats = inject.visitArray("at");
            AnnotationVisitor at = ats.visitAnnotation(null, AT);
            at.visit("value", "INVOKE");
            at.visit("target", SPAWN_OVERRIDES);
            at.visitEnd();
            ats.visitEnd();
            inject.visit("cancellable", true);
            inject.visitEnd();
            Type[] args = Type.getArgumentTypes(desc);
            int callback = 0;
            while (!args[callback].getInternalName().startsWith("org/spongepowered/")) callback++;
            if (!captureAnnotation.isEmpty()) handler.visitParameterAnnotation(0, captureAnnotation, false).visitEnd();
            for (int i = callback + 1; i < args.length; i++) {
                AnnotationVisitor annotation = handler.visitParameterAnnotation(i, sugar, false);
                if (sugar.equals(SHARE)) annotation.visit("value", "spawns");
                if (localIndex != null) annotation.visit("index", localIndex);
                annotation.visitEnd();
            }
            handler.visitCode();
            int[] slots = new int[args.length + 1];
            slots[0] = 1;
            for (int i = 0; i < args.length; i++) slots[i + 1] = slots[i] + args[i].getSize();
            for (int read : reads) {
                handler.visitVarInsn(args[read].getOpcode(Opcodes.ILOAD), slots[read]);
                handler.visitInsn(args[read].getSize() == 2 ? Opcodes.POP2 : Opcodes.POP);
            }
            handler.visitInsn(Opcodes.ACONST_NULL);
            handler.visitVarInsn(Opcodes.ASTORE, slots[args.length]);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(2, slots[args.length] + 1);
            handler.visitEnd();
            MethodVisitor keep = c.visitMethod(Opcodes.ACC_PRIVATE, "keep", "()V", null, null);
            keep.visitCode();
            keep.visitInsn(Opcodes.RETURN);
            keep.visitMaxs(0, 1);
            keep.visitEnd();
        });
    }

    /**
     * Moonlight's 1.21.1 {@code ChunkGeneratorMixin} shape: an {@code INVOKE} point inside {@code getMobsAt},
     * every parameter after the callback a {@code @Local}. The body reads the parameters at {@code reads},
     * by index, then stores one local; {@code captureAnnotation} marks the first parameter when set.
     */
    private static byte[] localCaptureMixin(String desc, String captureAnnotation, int... reads) {
        return sugarMixin(desc, null, captureAnnotation, LOCAL, null, reads);
    }

    /** {@code Item}, implementing {@code extension} when it is not null, as a loader's patched client does. */
    private static byte[] item(String extension) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "net/minecraft/world/item/Item", null, "java/lang/Object",
                extension == null ? null : new String[] {extension});
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** A repair over a host jar that holds only {@code classes}. */
    private MixinHostDriftRepair hostOf(String jarName, byte[]... classes) throws IOException {
        Path jar = tempDir.resolve(jarName);
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (byte[] hostClass : classes) put(out, hostClass);
        }
        FuzzyMethodResolver index = new FuzzyMethodResolver();
        index.indexJar(jar);
        return new MixinHostDriftRepair(index, Map.of(), Map.of());
    }

    /** Mixin's callback rule for checked arguments: every target argument then the callback, or the callback alone. */
    private static void assertMixinAccepts(List<Type> arguments, String targetDesc) {
        Type callback = Type.getType(Type.getReturnType(targetDesc).getSort() == Type.VOID ? CI : CIR);
        List<Type> every = new java.util.ArrayList<>(Arrays.asList(Type.getArgumentTypes(targetDesc)));
        every.add(callback);
        assertTrue(arguments.equals(every) || arguments.equals(List.of(callback)), arguments + " fits neither layout");
    }

    private static List<String> descs(List<AnnotationNode> annotations) {
        return annotations.stream().map(a -> a.desc).toList();
    }


    /** Mixin's callback rule without locals: every target argument then the callback, or the callback alone. */
    private static void assertMixinAccepts(MethodNode handler, String targetDesc) {
        Type returnType = Type.getReturnType(targetDesc);
        String callback = returnType.getSort() == Type.VOID ? CI : CIR;
        String arguments = targetDesc.substring(1, targetDesc.indexOf(')'));
        String every = "(" + arguments + callback + ")V";
        String alone = "(" + callback + ")V";
        assertTrue(handler.desc.equals(every) || handler.desc.equals(alone),
                handler.name + handler.desc + " is neither " + every + " nor " + alone);
    }

    /** The local slot of each load or store, in order. */
    private static List<Integer> varSlots(MethodNode method) {
        List<Integer> slots = new java.util.ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof VarInsnNode var) slots.add(var.var);
        }
        return slots;
    }

    private static void put(JarOutputStream out, byte[] classBytes) throws IOException {
        out.putNextEntry(new JarEntry(new ClassReader(classBytes).getClassName() + ".class"));
        out.write(classBytes);
        out.closeEntry();
    }

    private static byte[] hostClass(String name, String superName, Consumer<ClassWriter> members) {
        return hostClass(name, 0, superName, null, members);
    }

    /** A host class with these extra access flags, such as {@code ACC_INTERFACE}, and interfaces. */
    private static byte[] hostClass(String name, int access, String superName, String[] interfaces,
            Consumer<ClassWriter> members) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | access, name, null, superName, interfaces);
        members.accept(writer);
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** A host class that declares only these constructors. */
    private static byte[] constructors(String name, String... descs) {
        return hostClass(name, "java/lang/Object", c -> {
            for (String desc : descs) {
                MethodVisitor body = c.visitMethod(Opcodes.ACC_PUBLIC, "<init>", desc, null, null);
                body.visitCode();
                body.visitInsn(Opcodes.RETURN);
                body.visitMaxs(0, Type.getArgumentsAndReturnSizes(desc) >> 2);
                body.visitEnd();
            }
        });
    }

    private static void method(ClassWriter writer, int access, String name, String desc) {
        if ((access & Opcodes.ACC_STATIC) == 0) {
            writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | access, name, desc, null, null)
                    .visitEnd();
            return;
        }
        MethodVisitor body = writer.visitMethod(Opcodes.ACC_PUBLIC | access, name, desc, null, null);
        body.visitCode();
        body.visitInsn(Opcodes.RETURN);
        body.visitMaxs(0, Type.getArgumentsAndReturnSizes(desc) >> 2);
        body.visitEnd();
    }

    private static byte[] mixin(String simpleName, String target, Consumer<ClassWriter> members) {
        return mixin(simpleName, target, members, false);
    }

    private static byte[] mixin(String simpleName, String target, Consumer<ClassWriter> members,
            boolean isAbstract) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | (isAbstract ? Opcodes.ACC_ABSTRACT : 0),
                "test/mixin/" + simpleName, null, "java/lang/Object", null);
        AnnotationVisitor mixin = writer.visitAnnotation(MIXIN, false);
        AnnotationVisitor value = mixin.visitArray("value");
        value.visit(null, Type.getObjectType(target));
        value.visitEnd();
        mixin.visitEnd();
        members.accept(writer);
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static MethodVisitor inject(ClassWriter writer, String name, String desc, String selector,
            String point, int extraAccess) {
        MethodVisitor handler = writer.visitMethod(Opcodes.ACC_PRIVATE | extraAccess, name, desc, null, null);
        AnnotationVisitor inject = handler.visitAnnotation(INJECT, true);
        AnnotationVisitor methods = inject.visitArray("method");
        methods.visit(null, selector);
        methods.visitEnd();
        AnnotationVisitor ats = inject.visitArray("at");
        AnnotationVisitor at = ats.visitAnnotation(null, AT);
        at.visit("value", point);
        at.visitEnd();
        ats.visitEnd();
        inject.visitEnd();
        handler.visitCode();
        return handler;
    }

    /** A static {@code @ModifyReturnValue} handler whose second parameter is a MixinExtras {@code @Local}. */
    private static MethodVisitor returnModifier(ClassWriter writer, String name, String desc, String selector) {
        MethodVisitor handler = writer.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, name, desc, null, null);
        AnnotationVisitor modifier = handler.visitAnnotation(MODIFY_RETURN_VALUE, true);
        AnnotationVisitor methods = modifier.visitArray("method");
        methods.visit(null, selector);
        methods.visitEnd();
        AnnotationVisitor ats = modifier.visitArray("at");
        AnnotationVisitor at = ats.visitAnnotation(null, AT);
        at.visit("value", "RETURN");
        at.visitEnd();
        ats.visitEnd();
        modifier.visitEnd();
        AnnotationVisitor local = handler.visitParameterAnnotation(1, LOCAL, false);
        local.visit("argsOnly", true);
        local.visitEnd();
        handler.visitCode();
        return handler;
    }

    private static ClassNode read(byte[] classBytes) {
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(byte[] classBytes, String name) {
        return method(read(classBytes), name);
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElse(null);
    }

    private static <T extends AbstractInsnNode> T first(MethodNode method, Class<T> type) {
        for (AbstractInsnNode insn : method.instructions) {
            if (type.isInstance(insn)) return type.cast(insn);
        }
        throw new AssertionError("no " + type.getSimpleName() + " in " + method.name);
    }

    private static boolean calls(MethodNode method, String name) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.name.equals(name)) return true;
        }
        return false;
    }

    private static boolean hasAnnotation(MethodNode method, String desc) {
        for (List<AnnotationNode> list : java.util.Arrays.asList(method.visibleAnnotations,
                method.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) if (annotation.desc.equals(desc)) return true;
        }
        return false;
    }

    private static List<Object> selectors(MethodNode method, String injectorDesc) {
        for (AnnotationNode annotation : method.visibleAnnotations) {
            if (annotation.desc.equals(injectorDesc)) return annotationValue(annotation, "method");
        }
        throw new AssertionError("no " + injectorDesc + " on " + method.name);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> annotationValue(AnnotationNode annotation, String key) {
        for (int i = 0; i < annotation.values.size(); i += 2) {
            if (annotation.values.get(i).equals(key)) return (List<Object>) annotation.values.get(i + 1);
        }
        throw new AssertionError("no " + key + " on " + annotation.desc);
    }
}
