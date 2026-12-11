/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.LoaderApiContext;
import com.retromod.loaderapi.LoaderApiRuntime;
import com.retromod.shim.common.LegacyWorldgenMembersBridge;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Old transfer, biome, tag, recipe and event calls reach their 26.x members and rebuilt helpers on 26.3 and 26.4. */
class TransferBiomeTagRowsTest {

    private static final String API = "net/fabricmc/fabric/api/";
    private static final String MOD_CLASS = "test/fabricapi/TransferCaller";
    private static final String REBUILT = "com/retromod/legacyapi/fabric/";
    private static final String TRANSFER = REBUILT + "transfer/LegacyTransferCalls";
    private static final String BIOME = REBUILT + "biome/LegacyBiomeContexts";
    private static final String INGREDIENTS = REBUILT + "recipe/LegacyIngredientCalls";
    private static final String TV = API + "transfer/v1/storage/TransferVariant";
    private static final String FV = API + "transfer/v1/fluid/FluidVariant";
    private static final String IV = API + "transfer/v1/item/ItemVariant";
    private static final String TAG = "Lnet/minecraft/nbt/CompoundTag;";
    private static final String BUF = "Lnet/minecraft/network/FriendlyByteBuf;";
    private static final String EFFECTS = API + "biome/v1/BiomeModificationContext$EffectsContext";
    private static final String WEATHER = API + "biome/v1/BiomeModificationContext$WeatherContext";
    private static final String STORAGE = API + "transfer/v1/storage/";
    private static final String TC = "L" + API + "transfer/v1/transaction/TransactionContext;";
    private static final String SERIALIZER = API + "recipe/v1/ingredient/CustomIngredientSerializer";
    private static final String INGREDIENT = API + "recipe/v1/ingredient/CustomIngredient";
    private static final String TAG_KEY = "Lnet/minecraft/tags/TagKey;";
    private static final String V1 = API + "tag/convention/v1/";
    private static final String V2 = API + "tag/convention/v2/";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @BeforeEach
    void reset() {
        transformer.clearRedirectsForTesting();
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.setModSourceVersion(null);
        transformer.clearRedirectsForTesting();
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.3", "26.4"})
    @DisplayName("Old variant tags, packets, contexts and storage calls reach the transfer helper or their 26.x names")
    void transferCalls(String host) {
        registerRuntime(host);
        List<String> calls = calls(transform(
                "itf " + TV + ".getNbt()" + TAG,
                "itf " + IV + ".getNbt()" + TAG,
                "itf " + IV + ".hasNbt()Z",
                "itf " + FV + ".nbtMatches(" + TAG + ")Z",
                "itf " + IV + ".toPacket(" + BUF + ")V",
                "static itf " + FV + ".fromNbt(" + TAG + ")L" + FV + ";",
                "static itf " + IV + ".of(Lnet/minecraft/world/level/ItemLike;" + TAG + ")L" + IV + ";",
                "itf " + FV + ".getRegistryEntry()Lnet/minecraft/core/Holder;",
                "static itf " + API + "transfer/v1/context/ContainerItemContext.withInitial(Lnet/minecraft/world/item/ItemStack;)L"
                        + API + "transfer/v1/context/ContainerItemContext;",
                "static " + STORAGE + "StorageUtil.findStoredResource(L" + STORAGE + "Storage;" + TC + ")Ljava/lang/Object;",
                "static " + STORAGE + "StorageUtil.calculateComparatorOutput(L" + STORAGE + "Storage;)I",
                "itf " + API + "lookup/v1/block/BlockApiCache.getWorld()Lnet/minecraft/server/level/ServerLevel;"));
        assertEquals(List.of(
                "INVOKESTATIC " + TRANSFER + ".nbt(L" + TV + ";)" + TAG,
                "INVOKESTATIC " + TRANSFER + ".nbt(L" + TV + ";)" + TAG,
                "INVOKESTATIC " + TRANSFER + ".hasNbt(L" + TV + ";)Z",
                "INVOKESTATIC " + TRANSFER + ".nbtMatches(L" + TV + ";" + TAG + ")Z",
                "INVOKESTATIC " + TRANSFER + ".toPacket(L" + TV + ";" + BUF + ")V",
                "INVOKESTATIC " + TRANSFER + ".fluidFromNbt(" + TAG + ")L" + FV + ";",
                "INVOKESTATIC " + TRANSFER + ".itemOf(Lnet/minecraft/world/level/ItemLike;" + TAG + ")L" + IV + ";",
                "INVOKEINTERFACE " + FV + ".typeHolder()Lnet/minecraft/core/Holder;",
                "INVOKESTATIC " + API + "transfer/v1/context/ContainerItemContext.withConstant(Lnet/minecraft/world/item/ItemStack;)L"
                        + API + "transfer/v1/context/ContainerItemContext;",
                "INVOKESTATIC " + TRANSFER + ".findStoredResource(L" + STORAGE + "Storage;" + TC + ")Ljava/lang/Object;",
                "INVOKESTATIC " + STORAGE + "StorageUtil.getRedstoneSignal(L" + STORAGE + "Storage;)I",
                "INVOKEINTERFACE " + API + "lookup/v1/block/BlockApiCache.getLevel()Lnet/minecraft/server/level/ServerLevel;"),
                calls, "on " + host);
        assertTrue(transformer.getSyntheticClasses().containsKey(TRANSFER), "the transfer helper ships on " + host);
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.3", "26.4"})
    @DisplayName("Renamed types move whole: the old inventory storage, value views and the old single view iterator")
    void renamedTypes(String host) {
        registerRuntime(host);
        List<String> calls = calls(transform(
                "itf " + API + "transfer/v1/item/InventoryStorage.iterator()Ljava/util/Iterator;",
                "itf " + API + "serialization/v1/view/FabricReadView.keys()Ljava/util/Collection;",
                "static " + STORAGE + "base/SingleViewIterator.create(L" + STORAGE + "StorageView;" + TC + ")Ljava/util/Iterator;"));
        assertEquals(List.of(
                "INVOKEINTERFACE " + API + "transfer/v1/item/ContainerStorage.iterator()Ljava/util/Iterator;",
                "INVOKEINTERFACE " + API + "serialization/v1/value/FabricValueInput.keySet()Ljava/util/Collection;",
                "INVOKESTATIC " + REBUILT + "transfer/LegacySingleViewIterator.create(L" + STORAGE + "StorageView;" + TC
                        + ")Ljava/util/Iterator;"), calls, "on " + host);
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.3", "26.4"})
    @DisplayName("Old biome effect setters reach the attribute helper, renamed colors their override names, and weather its flag")
    void biomeCalls(String host) {
        registerRuntime(host);
        List<String> calls = calls(transform(
                "itf " + EFFECTS + ".setMusic(Ljava/util/Optional;)V",
                "itf " + EFFECTS + ".setAmbientSound(Ljava/util/Optional;)V",
                "itf " + EFFECTS + ".setParticleConfig(Lnet/minecraft/world/attribute/AmbientParticle;)V",
                "itf " + EFFECTS + ".setMusic(Lnet/minecraft/util/random/WeightedList;)V",
                "itf " + EFFECTS + ".clearMoodSound()V",
                "itf " + EFFECTS + ".setFoliageColor(I)V",
                "itf " + EFFECTS + ".clearGrassColor()V",
                "itf " + WEATHER + ".setPrecipitation(Lnet/minecraft/world/level/biome/Biome$Precipitation;)V",
                "itf " + API + "biome/v1/BiomeSelectionContext.hasStructure(Lnet/minecraft/resources/ResourceKey;)Z",
                "static " + API + "biome/v1/BiomeSelectors.builtIn()Ljava/util/function/Predicate;"));
        String effects = "L" + EFFECTS + ";";
        assertEquals(List.of(
                "INVOKESTATIC " + BIOME + ".music(" + effects + "Ljava/util/Optional;)V",
                "INVOKESTATIC " + BIOME + ".ambientSound(" + effects + "Ljava/util/Optional;)V",
                "INVOKESTATIC " + BIOME + ".particles(" + effects + "Lnet/minecraft/world/attribute/AmbientParticle;)V",
                "INVOKESTATIC " + BIOME + ".music(" + effects + "Lnet/minecraft/util/random/WeightedList;)V",
                "INVOKESTATIC " + BIOME + ".clearMoodSound(" + effects + ")V",
                "INVOKEINTERFACE " + EFFECTS + ".setFoliageColorOverride(I)V",
                "INVOKEINTERFACE " + EFFECTS + ".clearGrassColorOverride()V",
                "INVOKESTATIC " + BIOME + ".precipitation(L" + WEATHER + ";Lnet/minecraft/world/level/biome/Biome$Precipitation;)V",
                "INVOKEINTERFACE " + API + "biome/v1/BiomeSelectionContext.validForStructure(Lnet/minecraft/resources/ResourceKey;)Z",
                "INVOKESTATIC " + API + "biome/v1/BiomeSelectors.vanilla()Ljava/util/function/Predicate;"), calls, "on " + host);
        assertTrue(transformer.getSyntheticClasses().containsKey(BIOME), "the biome helper ships on " + host);
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.3", "26.4"})
    @DisplayName("Old convention tags read their v2 or vanilla successors, and dropped constants read their rebuilt holders")
    void fieldReads(String host) {
        // The 26.1 shim moves the v1 holders onto v2 before the runtime registers, as at pre-launch.
        transformer.registerClassRedirect(V1 + "ConventionalItemTags", V2 + "ConventionalItemTags");
        transformer.registerClassRedirect(V1 + "ConventionalEnchantmentTags", V2 + "ConventionalEnchantmentTags");
        registerRuntime(host);
        List<String> reads = reads(transformReads(
                V1 + "ConventionalItemTags.HOES:" + TAG_KEY,
                V1 + "ConventionalEnchantmentTags.ENTITY_MOVEMENT_ENHANCEMENT:" + TAG_KEY,
                V2 + "ConventionalItemTags.SHEARS_TOOLS:" + TAG_KEY,
                V2 + "ConventionalItemTags.SPEAR_TOOLS:" + TAG_KEY,
                V2 + "ConventionalBlockTags.SHULKER_BOXES:" + TAG_KEY,
                API + "util/NbtType.NUMBER:I",
                API + "client/particle/v1/ParticleRenderEvents.ALLOW_BLOCK_DUST_TINT:L" + API + "event/Event;",
                API + "event/client/player/ClientPickBlockGatherCallback.EVENT:L" + API + "event/Event;"));
        assertEquals(List.of(
                "net/minecraft/tags/ItemTags.HOES",
                V2 + "ConventionalEnchantmentTags.ENTITY_SPEED_ENHANCEMENTS",
                V2 + "ConventionalItemTags.SHEAR_TOOLS",
                V2 + "ConventionalItemTags.TRIDENT_TOOLS",
                "net/minecraft/tags/BlockTags.SHULKER_BOXES",
                REBUILT + "util/LegacyNbtTypes.NUMBER",
                API + "client/particle/v1/ParticleRenderEvents.ALLOW_TERRAIN_PARTICLE_TINT",
                REBUILT + "pick/LegacyClientPickBlockGatherCallback.EVENT"), reads, "on " + host);
        assertTrue(transformer.getSyntheticClasses().containsKey(REBUILT + "pick/LegacyPickEvents"),
                "the pick events travel with the callback on " + host);
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.3", "26.4"})
    @DisplayName("An old feature key lookup names the 26.3 feature, which the shims move configured features onto")
    void featureKeyFollowsTheFeatureMove(String host) {
        // The 26.2 to 26.3 shim registers the move offline from the host version, as the CLI does.
        RetromodVersion.TARGET_MC_VERSION = host;
        LegacyWorldgenMembersBridge.register263(transformer);
        registerRuntime(host);
        transformer.setModSourceVersion("1.20.1");
        String feature = "net/minecraft/world/level/levelgen/feature/";
        List<String> calls = calls(transform("itf " + API + "biome/v1/BiomeSelectionContext.getFeatureKey(L" + feature
                + "ConfiguredFeature;)Ljava/util/Optional;"));
        assertEquals(List.of("INVOKEINTERFACE " + API + "biome/v1/BiomeSelectionContext.getFeatureKey(L" + feature
                + "Feature;)Ljava/util/Optional;"), calls, "on " + host);
    }

    @Test
    @DisplayName("The 26.3 rename of DynamicRegistries.getDynamicRegistries applies only from 26.3")
    void dynamicRegistriesRenameIsGated() {
        String call = "static " + API + "event/registry/DynamicRegistries.getDynamicRegistries()Ljava/util/List;";
        registerRuntime("26.1");
        assertEquals(List.of("INVOKESTATIC " + API + "event/registry/DynamicRegistries.getDynamicRegistries()Ljava/util/List;"),
                calls(transform(call)), "26.1 and 26.2 still have the old name");
        transformer.clearRedirectsForTesting();
        registerRuntime("26.4");
        assertEquals(List.of("INVOKESTATIC " + API + "event/registry/DynamicRegistries.getAllDynamicRegistries()Ljava/util/List;"),
                calls(transform(call)));
    }

    @Test
    @DisplayName("A brigadier game rule argument reaches the 26.4 helper through every builder, and stays put on 26.3")
    void gameRuleArgumentTypeOn264() {
        String builder = API + "gamerule/v1/GameRuleBuilder";
        String helper = REBUILT + "gamerule/LegacyGameRuleArguments";
        String argument = "Lcom/mojang/brigadier/arguments/ArgumentType;";
        List<String> owners = List.of(builder, builder + "$BooleanRuleBuilder", builder + "$DoubleRuleBuilder",
                builder + "$EnumRuleBuilder", builder + "$IntegerRuleBuilder");
        List<String> written = new ArrayList<>();
        List<String> expected = new ArrayList<>();
        for (String owner : owners) {
            written.add(owner + ".argumentType(" + argument + ")L" + owner + ";");
            expected.add("INVOKESTATIC " + helper + ".argumentType(L" + owner + ";" + argument + ")L" + owner + ";");
        }
        // javac names the class it found the method on, so a call through a number builder names that class.
        written.add(builder + "$NumberRuleBuilder.argumentType(" + argument + ")L" + builder + ";");
        expected.add("INVOKESTATIC " + helper + ".argumentType(L" + builder + ";" + argument + ")L" + builder + ";");

        registerRuntime("26.3");
        List<String> unchanged = new ArrayList<>();
        for (String call : written) unchanged.add("INVOKEVIRTUAL " + call);
        assertEquals(unchanged, calls(transform(written.toArray(new String[0]))), "26.3 still takes a brigadier type");
        transformer.clearRedirectsForTesting();
        registerRuntime("26.4");
        assertEquals(expected, calls(transform(written.toArray(new String[0]))));
        assertTrue(transformer.getSyntheticClasses().containsKey(helper), "the helper ships with the mod");
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.3", "26.4"})
    @DisplayName("Old registry, ingredient and callback calls reach their 26.x names and helpers")
    void registryRecipeAndEventCalls(String host) {
        registerRuntime(host);
        String events = REBUILT + "event/LegacyEventCalls";
        String mob = "Lnet/minecraft/world/entity/Mob;";
        String conversion = API + "entity/event/v1/ServerLivingEntityEvents$MobConversion";
        List<String> calls = calls(transform(
                "static " + API + "event/registry/FabricRegistryBuilder.createSimple(Ljava/lang/Class;Lnet/minecraft/resources/Identifier;)L"
                        + API + "event/registry/FabricRegistryBuilder;",
                "static itf " + API + "event/registry/RegistryEntryRemovedCallback.event(Lnet/minecraft/core/Registry;)L"
                        + API + "event/Event;",
                "itf " + SERIALIZER + ".getPacketCodec()Lnet/minecraft/network/codec/StreamCodec;",
                "itf " + SERIALIZER + ".read(Lcom/google/gson/JsonObject;)L" + INGREDIENT + ";",
                "itf " + INGREDIENT + ".getMatchingStacks()Ljava/util/List;",
                "itf " + conversion + ".onConversion(" + mob + mob + "Z)V"));
        assertEquals(List.of(
                "INVOKESTATIC " + API + "event/registry/FabricRegistryBuilder.create(Ljava/lang/Class;Lnet/minecraft/resources/Identifier;)L"
                        + API + "event/registry/FabricRegistryBuilder;",
                "INVOKESTATIC " + REBUILT + "registry/LegacyRegistryEntryRemovedCallback.event(Lnet/minecraft/core/Registry;)L"
                        + API + "event/Event;",
                "INVOKEINTERFACE " + SERIALIZER + ".getStreamCodec()Lnet/minecraft/network/codec/StreamCodec;",
                "INVOKESTATIC " + INGREDIENTS + ".readJson(L" + SERIALIZER + ";Lcom/google/gson/JsonObject;)L" + INGREDIENT + ";",
                "INVOKESTATIC " + INGREDIENTS + ".matchingStacks(L" + INGREDIENT + ";)Ljava/util/List;",
                "INVOKESTATIC " + events + ".onConversion(L" + conversion + ";" + mob + mob + "Z)V"), calls, "on " + host);
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.3", "26.4"})
    @DisplayName("An old conversion callback's bridge hands it the keep equipment flag from the 26.x conversion parameters")
    void conversionBridgeConvertsTheParameters(String host) {
        registerRuntime(host);
        byte[] bridge = transformer.getSyntheticClasses().get("com/retromod/generated/fabric/MobConversionBridge");
        assertTrue(bridge != null, "the conversion bridge is registered on " + host);
        ClassNode node = new ClassNode();
        new ClassReader(bridge).accept(node, 0);
        MethodNode host26 = node.methods.stream().filter(method -> method.desc.endsWith("Lnet/minecraft/world/entity/ConversionParams;)V"))
                .findFirst().orElseThrow();
        List<String> called = new ArrayList<>();
        for (AbstractInsnNode insn : host26.instructions) {
            if (insn instanceof MethodInsnNode call) called.add(call.owner + "." + call.name);
        }
        assertEquals(List.of(REBUILT + "event/LegacyEventCalls.keepEquipment",
                "com/retromod/generated/fabric/MobConversionBridge.onConversion"), called);
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.3", "26.4"})
    @DisplayName("An old fluid attribute handler answers the light level 26.x asks for, and old calls ask for it by its new name")
    void attributeHandlerImplementationIsRenamed(String host) {
        registerRuntime(host);
        String handler = API + "transfer/v1/fluid/FluidVariantAttributeHandler";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/fabricapi/OldAttributes", null, "java/lang/Object", new String[]{handler});
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "getLuminance", "(L" + FV + ";)I", null, null);
        mv.visitCode();
        mv.visitInsn(Opcodes.ICONST_5);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        transformer.setModSourceVersion("1.20.1");
        ClassNode out = transformed(cw, "test/fabricapi/OldAttributes");
        assertEquals(List.of(REBUILT + "transfer/LegacyFluidAttributeHandler"), out.interfaces,
                "the bridge answers the host's getLightEmission from the old getLuminance on " + host);
        assertTrue(transformer.getSyntheticClasses().containsKey(REBUILT + "transfer/LegacyFluidAttributeHandler"));
        List<String> calls = calls(transform("itf " + handler + ".getLuminance(L" + FV + ";)I"));
        assertEquals(List.of("INVOKEINTERFACE " + handler + ".getLightEmission(L" + FV + ";)I"), calls, "a call on " + host);
    }

    @Test
    @DisplayName("An old ingredient serializer implements the rebuilt bridge, and a 26.1 one keeps the host interface")
    void oldSerializersGetTheBridge() {
        registerRuntime("26.4");
        String bridge = REBUILT + "recipe/LegacyIngredientSerializer";
        transformer.setModSourceVersion("1.20.1");
        assertEquals(List.of(bridge), List.of(serializerClass().interfaces.toArray(new String[0])), "a 1.20.1 serializer");
        transformer.setModSourceVersion("26.1");
        assertEquals(List.of(SERIALIZER), List.of(serializerClass().interfaces.toArray(new String[0])), "a 26.1 serializer");
        assertTrue(transformer.getSyntheticClasses().containsKey(REBUILT + "recipe/LegacyIngredientCodecs"),
                "the codecs travel with the bridge");
    }

    // ---- fixtures ----

    /** The runtime as a Fabric host of {@code host} registers it. */
    private void registerRuntime(String host) {
        RetromodVersion.TARGET_MC_VERSION = host;
        LoaderApiRuntime.prepareForced(transformer, new LoaderApiContext("fabric", host, LoaderApiContext.TransformPath.TEST, null));
    }

    private ClassNode serializerClass() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/fabricapi/OldSerializer", null, "java/lang/Object", new String[]{SERIALIZER});
        cw.visitEnd();
        return transformed(cw, "test/fabricapi/OldSerializer");
    }

    /** One method per call: {@code [static] [itf] owner.name(desc)}, made with null or zero arguments. */
    private ClassNode transform(String... calls) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MOD_CLASS, null, "java/lang/Object", null);
        int index = 0;
        for (String call : calls) {
            String member = call;
            boolean isStatic = member.startsWith("static ");
            if (isStatic) member = member.substring(7);
            boolean itf = member.startsWith("itf ");
            if (itf) member = member.substring(4);
            String owner = member.substring(0, member.indexOf('.'));
            String name = member.substring(member.indexOf('.') + 1, member.indexOf('('));
            String desc = member.substring(member.indexOf('('));
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "call" + index++, "()V", null, null);
            mv.visitCode();
            if (!isStatic) {
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitTypeInsn(Opcodes.CHECKCAST, owner);
            }
            for (Type argument : Type.getArgumentTypes(desc)) mv.visitInsn(zero(argument));
            int opcode = isStatic ? Opcodes.INVOKESTATIC : itf ? Opcodes.INVOKEINTERFACE : Opcodes.INVOKEVIRTUAL;
            mv.visitMethodInsn(opcode, owner, name, desc, itf);
            int size = Type.getReturnType(desc).getSize();
            if (size > 0) mv.visitInsn(size == 2 ? Opcodes.POP2 : Opcodes.POP);
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return transformed(cw, MOD_CLASS);
    }

    /** One method per static field read: {@code owner.name:desc}. */
    private ClassNode transformReads(String... fields) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MOD_CLASS, null, "java/lang/Object", null);
        int index = 0;
        for (String field : fields) {
            String owner = field.substring(0, field.indexOf('.'));
            String name = field.substring(field.indexOf('.') + 1, field.indexOf(':'));
            String desc = field.substring(field.indexOf(':') + 1);
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "read" + index++, "()V", null, null);
            mv.visitCode();
            mv.visitFieldInsn(Opcodes.GETSTATIC, owner, name, desc);
            mv.visitInsn(Type.getType(desc).getSize() == 2 ? Opcodes.POP2 : Opcodes.POP);
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return transformed(cw, MOD_CLASS);
    }

    private static int zero(Type argument) {
        return switch (argument.getSort()) {
            case Type.OBJECT, Type.ARRAY -> Opcodes.ACONST_NULL;
            case Type.DOUBLE -> Opcodes.DCONST_0;
            case Type.FLOAT -> Opcodes.FCONST_0;
            case Type.LONG -> Opcodes.LCONST_0;
            default -> Opcodes.ICONST_0;
        };
    }

    /** The class {@code cw} wrote, after the transform; an unchanged class comes back as written. */
    private ClassNode transformed(ClassWriter cw, String name) {
        byte[] bytes = cw.toByteArray();
        byte[] out = transformer.transformClass(bytes, name);
        return node(out != null ? out : bytes);
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static List<String> calls(ClassNode node) {
        List<String> calls = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && !call.name.equals("<init>")) {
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

    private static List<String> reads(ClassNode node) {
        List<String> reads = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof FieldInsnNode read) reads.add(read.owner + "." + read.name);
            }
        }
        return reads;
    }
}
