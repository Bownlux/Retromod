/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A 26.3 mod's world, worldgen, command, packet and sound calls reach 26.4's forms. */
class LegacyWorldCommands264Test {

    private static final String WORLD = LegacyWorldCommands264.WORLD;
    private static final String COMMANDS = LegacyWorldCommands264.COMMANDS;
    private static final String HELPER = LegacyWorldCommands264.HELPER;

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("Command calls 26.4 removed go to the rebuilt command members, with the receiver passed first")
    void commandCallsReachTheRebuiltMembers(@TempDir Path dir) throws Exception {
        Map<String, byte[]> mod = transformed(dir);
        assertEquals(List.of(COMMANDS + ".lookupOrThrow(Ljava/lang/Object;Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/core/HolderLookup$RegistryLookup;",
                COMMANDS + ".getOrThrow(Ljava/lang/Object;Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/core/Holder$Reference;"),
                BridgeHarness.calls(mod.get("mod/Calls"), "registries"));
        assertEquals(List.of(COMMANDS + ".dispatcher(Lnet/minecraft/commands/CommandSourceStack;)Lcom/mojang/brigadier/CommandDispatcher;"),
                BridgeHarness.calls(mod.get("mod/Calls"), "dispatcher"));
        assertEquals(List.of(COMMANDS + ".mapSource(Lcom/mojang/brigadier/ParseResults;Ljava/util/function/UnaryOperator;)Lcom/mojang/brigadier/ParseResults;",
                COMMANDS + ".performCommand(Ljava/lang/Object;Lcom/mojang/brigadier/ParseResults;Ljava/lang/String;)V"),
                BridgeHarness.calls(mod.get("mod/Calls"), "rerun"));
        assertEquals(List.of(COMMANDS + ".registryAccess(Ljava/lang/Object;)Lnet/minecraft/core/RegistryAccess;"),
                BridgeHarness.calls(mod.get("mod/Calls"), "suggestionRegistries"));
    }

    @Test
    @DisplayName("World reads 26.4 removed go to the rebuilt members, and a write to a flag 26.4 dropped goes to a setter that keeps nothing")
    void worldCallsReachTheRebuiltMembers(@TempDir Path dir) throws Exception {
        Map<String, byte[]> mod = transformed(dir);
        assertEquals(List.of(WORLD + ".gatherChunkSourceStats(Ljava/lang/Object;)Ljava/lang/String;"),
                BridgeHarness.calls(mod.get("mod/Calls"), "stats"));
        assertEquals(List.of(LegacyWorldCommands264.NOISE + ".defaultBlock(Lnet/minecraft/world/level/levelgen/NoiseGeneratorSettings;)"
                + "Lnet/minecraft/world/level/block/state/BlockState;"), BridgeHarness.calls(mod.get("mod/Calls"), "defaultBlock"));
        assertEquals(List.of(WORLD + ".setFullResolutionBiomes(Ljava/lang/Object;Z)V"), BridgeHarness.calls(mod.get("mod/Calls"), "tune"));
        assertEquals(List.of("net/minecraft/core/registries/Registries.RULE_TEST_TYPE:Lnet/minecraft/resources/ResourceKey;"),
                BridgeHarness.fields(mod.get("mod/Calls"), "ruleTests"));
    }

    @Test
    @DisplayName("A widened private call 26.4 reshaped goes through the reflective helper, and its result is cast back to the old type")
    void privateCallsAreReachedReflectively(@TempDir Path dir) throws Exception {
        Map<String, byte[]> mod = transformed(dir);
        assertEquals(List.of(LegacyWorldCommands264.PRIVATE_CALLS + ".registerPoi(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;II)Ljava/lang/Object;"),
                BridgeHarness.calls(mod.get("mod/Calls"), "poi"));
        assertTrue(java.util.Arrays.stream(BridgeHarness.method(mod.get("mod/Calls"), "poi").instructions.toArray())
                .anyMatch(insn -> insn instanceof org.objectweb.asm.tree.TypeInsnNode cast && cast.getOpcode() == org.objectweb.asm.Opcodes.CHECKCAST
                        && cast.desc.equals("net/minecraft/world/entity/ai/village/poi/PoiType")), "the result is cast back to the old type");
    }

    @Test
    @DisplayName("An old rule test extends the rebuilt base class, and its type is the rebuilt codec type")
    void ruleTestsRebaseOntoTheRebuiltClass(@TempDir Path dir) throws Exception {
        Map<String, byte[]> mod = transformed(dir);
        org.objectweb.asm.tree.ClassNode node = new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(mod.get("mod/MatterTest")).accept(node, 0);
        assertEquals(LegacyWorldCommands264.RULES + "LegacyRuleTest", node.superName);
        assertEquals("()L" + LegacyWorldCommands264.RULES + "LegacyRuleTestType;", BridgeHarness.method(mod.get("mod/MatterTest"), "getType").desc);
    }

    @Test
    @DisplayName("The rebuilt rule test type keeps 26.3's vanilla constants, which an old read reaches, and registers a parsed id")
    void ruleTestTypesKeepVanillaConstants(@TempDir Path dir) throws Exception {
        String type = LegacyWorldCommands264.RULES + "LegacyRuleTestType";
        assertEquals(List.of(type + ".BLOCK_TEST:L" + type + ";"), BridgeHarness.fields(transformed(dir).get("mod/Calls"), "blockTest"));
        org.objectweb.asm.tree.ClassNode node = new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(RebuiltApiClasses.read(type)).accept(node, 0);
        java.util.Set<String> constants = new java.util.TreeSet<>();
        for (org.objectweb.asm.tree.FieldNode field : node.fields) {
            boolean constant = (field.access & org.objectweb.asm.Opcodes.ACC_STATIC) != 0 && (field.access & org.objectweb.asm.Opcodes.ACC_PUBLIC) != 0;
            if (constant && field.desc.equals("L" + type + ";")) constants.add(field.name);
        }
        // The ten vanilla types 26.3's RuleTestType declared.
        assertEquals(new java.util.TreeSet<>(List.of("ALL_OF_TEST", "ALWAYS_TRUE_TEST", "ANY_OF_TEST", "BLOCK_TEST", "BLOCKSTATE_TEST",
                "NOT_TEST", "TAG_TEST", "HEIGHT_TEST", "RANDOM_BLOCK_TEST", "RANDOM_BLOCKSTATE_TEST")), constants);
        assertTrue(BridgeHarness.calls(RebuiltApiClasses.read(LegacyWorldCommands264.RULES + "LegacyRuleTestTypes"), "register")
                .contains("net/minecraft/resources/Identifier.parse(Ljava/lang/String;)Lnet/minecraft/resources/Identifier;"),
                "a name such as modid:test keeps its namespace, as 26.3's Registry.register parsed it");
    }

    @Test
    @DisplayName("The old dispatcher's execute unpacks the parse before 26.4 runs it, so a syntax error throws as brigadier's did")
    void dispatcherExecuteThrowsSyntaxErrors() {
        List<String> calls = BridgeHarness.calls(RebuiltApiClasses.read(RebuiltApiClasses.ROOT + "minecraft/commands/LegacyCommandDispatcherView264"),
                "execute");
        int unpack = calls.indexOf("net/minecraft/commands/ParseBox$Result.unpack()Lcom/mojang/brigadier/context/ContextChain;");
        int perform = calls.indexOf("net/minecraft/commands/Commands.performCommand(Lnet/minecraft/commands/CommandSourceStack;"
                + "Lnet/minecraft/commands/ParseBox$Result;Ljava/lang/String;)V");
        assertTrue(unpack >= 0 && perform > unpack, "unpack runs before performCommand: " + calls);
    }

    @Test
    @DisplayName("An old explosion packet keeps its particle, and a silenced one has no sound in 26.4's packet, which reads back as silent")
    void explodePacket(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertEquals("particle=smoke sound=boom playSound=true knockback=false", run.call("mod/Calls", "explosion", true));
        assertEquals("particle=smoke sound=generic playSound=false knockback=false", run.call("mod/Calls", "explosion", false));
    }

    @Test
    @DisplayName("Old status, position sync and server level constructors fill the parts 26.4 added and drop the ones it removed")
    void reshapedConstructors(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertEquals("status motd secure=true contact=Optional.empty", run.call("mod/Calls", "status"));
        assertEquals("sync 7 yRot=90.0 xRot=10.0 head=90.0 ground=true", run.call("mod/Calls", "sync"));
        assertEquals("level overworld ticks=true spawners=0", run.call("mod/Calls", "level"));
    }

    @Test
    @DisplayName("A discovery service is created for the running game version, and baby sounds read from the baby sound sets")
    void discoveryAndSounds(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertEquals("discovery online=true version=26.4", run.call("mod/Calls", "discovery"));
        assertEquals("entity.baby_pig.ambient entity.baby_pig.death", run.call("mod/Calls", "babySounds"));
    }

    @Test
    @DisplayName("26.4's null container for no pieces is empty, a container with a piece is not, and an old bootstrap fills the registry it is given")
    void piecesAndBootstraps(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertEquals("empty=true one=false filled=plains", run.call("mod/Calls", "piecesAndBootstrap"));
    }

    @Test
    @DisplayName("Reshaped constructors and moved members go to their 26.4 forms: noise chunks, slots, item parsers, coordinate errors and value outputs")
    void reshapedWorldAndCommandMembers(@TempDir Path dir) throws Exception {
        Map<String, byte[]> mod = transformed(dir);
        assertEquals(List.of(HELPER + ".newNoiseChunk(" + LegacyWorldCommands264.OLD_NOISE_CHUNK.substring(1)
                + "Lnet/minecraft/world/level/levelgen/NoiseChunk;"), BridgeHarness.calls(mod.get("mod/Shapes"), "noiseChunk"));
        assertEquals(List.of(HELPER + ".newSlot(Lnet/minecraft/world/Container;III)Lnet/minecraft/world/inventory/Slot;",
                HELPER + ".newItemParser(Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/commands/arguments/item/ItemParser;"),
                BridgeHarness.calls(mod.get("mod/Shapes"), "slotAndParser"));
        assertEquals(List.of("net/minecraft/commands/arguments/coordinates/WorldCoordinates.ERROR_NOT_COMPLETE_3D:Lcom/mojang/brigadier/exceptions/SimpleCommandExceptionType;",
                "net/minecraft/commands/arguments/coordinates/WorldCoordinates.ERROR_MIXED_TYPE:Lcom/mojang/brigadier/exceptions/SimpleCommandExceptionType;"),
                BridgeHarness.fields(mod.get("mod/Shapes"), "coordinateErrors"));
        assertEquals(List.of("net/minecraft/world/level/storage/TagValueOutput.createWithContext(Lnet/minecraft/util/ProblemReporter;"
                + "Lnet/minecraft/core/HolderGetter$Provider;)Lnet/minecraft/world/level/storage/TagValueOutput;",
                LegacyWorldCommands264.PRIVATE_CALLS + ".setTemplateAuthor(Ljava/lang/Object;Ljava/lang/String;)V"),
                BridgeHarness.calls(mod.get("mod/Shapes"), "outputAndAuthor"));
    }

    @Test
    @DisplayName("An interpolated function is a linear upscale with the old cell sizes, and an equipment predicate gains an empty saddle slot")
    void upscaleAndEquipment(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertEquals("upscale input x=INTERPOLATE_LINEAR/4 y=INTERPOLATE_LINEAR/8 z=INTERPOLATE_LINEAR/4 sizes=4,8 isUpscale=true",
                run.call("mod/Calls", "interpolated"));
        assertEquals("[head, chest, legs, feet, body, none, main, off]", run.call("mod/Calls", "equipment"));
    }

    @Test
    @DisplayName("Every old baby sound names an accessor of its animal's sound set")
    void babySoundAccessors() {
        assertEquals(25, LegacyWorldCommands264.BABY_SOUNDS.length);
        assertEquals("strayAmbientSound", LegacyWorldCommands264.accessorOf("STRAY_AMBIENT"));
        assertEquals("begForFoodSound", LegacyWorldCommands264.accessorOf("BEG_FOR_FOOD"));
    }

    private static Map<String, byte[]> transformed(Path dir) throws Exception {
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        return BridgeHarness.transform("26.4", LegacyWorldCommands264::register, BridgeHarness.only(old, "mod/"), old);
    }

    private static BridgeHarness.Run run(Path dir) throws Exception {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host(true));
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", LegacyWorldCommands264::register, BridgeHarness.only(old, "mod/"), host);
        return new BridgeHarness.Run(host, mod);
    }

    private static Map<String, String> oldMod() {
        Map<String, String> sources = host(false);
        sources.put("mod/MatterTest.java", """
                package mod;
                import net.minecraft.world.level.levelgen.structure.templatesystem.*;
                public class MatterTest extends RuleTest {
                    public boolean test(net.minecraft.world.level.block.state.BlockState state, Object pos, Object random) { return true; }
                    protected RuleTestType<?> getType() { return null; }
                }
                """);
        // Shapes only the transform checks read; the runtime host has none of their types.
        sources.put("mod/Shapes.java", """
                package mod;
                public class Shapes {
                    public static Object noiseChunk() { return new net.minecraft.world.level.levelgen.NoiseChunk(null, null, null, null, null, null); }
                    public static Object slotAndParser() {
                        return new Object[] {new net.minecraft.world.inventory.Slot(null, 0, 1, 2), new net.minecraft.commands.arguments.item.ItemParser(null)};
                    }
                    public static Object coordinateErrors() {
                        return new Object[] {net.minecraft.commands.arguments.coordinates.Vec3Argument.ERROR_NOT_COMPLETE,
                                net.minecraft.commands.arguments.coordinates.Vec3Argument.ERROR_MIXED_TYPE};
                    }
                    public static void outputAndAuthor(net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate template) {
                        net.minecraft.world.level.storage.TagValueOutput.createWithContext(null, null);
                        template.setAuthor("me");
                    }
                }
                """);
        sources.put("mod/Calls.java", """
                package mod;
                import java.util.Optional;
                import net.minecraft.commands.*;
                import net.minecraft.core.Holder;
                import net.minecraft.network.protocol.game.*;
                public class Calls {
                    public static Object registries(CommandBuildContext context) {
                        return new Object[] {context.lookupOrThrow(null), context.getOrThrow(null)};
                    }
                    public static Object dispatcher(CommandSourceStack source) { return source.dispatcher(); }
                    public static void rerun(Commands commands, com.mojang.brigadier.ParseResults<CommandSourceStack> results, CommandSourceStack source) {
                        commands.performCommand(Commands.mapSource(results, ignored -> source), "say hi");
                    }
                    public static Object suggestionRegistries(SharedSuggestionProvider provider) { return provider.registryAccess(); }
                    public static String stats(net.minecraft.world.level.Level level) { return level.gatherChunkSourceStats(); }
                    public static Object defaultBlock(net.minecraft.world.level.levelgen.NoiseGeneratorSettings settings) { return settings.defaultBlock(); }
                    public static void tune(net.minecraft.world.attribute.EnvironmentAttribute<?> attribute) { attribute.fullResolutionBiomes = false; }
                    public static Object ruleTests() { return net.minecraft.core.registries.Registries.RULE_TEST; }
                    public static Object blockTest() { return net.minecraft.world.level.levelgen.structure.templatesystem.RuleTestType.BLOCK_TEST; }
                    public static Object poi() { return net.minecraft.world.entity.ai.village.poi.PoiTypes.register(null, null, null, 1, 1); }
                    public static String explosion(boolean loud) {
                        ClientboundExplodePacket packet = new ClientboundExplodePacket(null, 4.0F, 3, Optional.empty(),
                                new net.minecraft.core.particles.ParticleOptions("smoke"), new Holder("boom"), null, loud);
                        return "particle=" + packet.explosionParticle() + " sound=" + packet.explosionSound()
                                + " playSound=" + packet.playSound() + " knockback=" + packet.playerKnockback().isPresent();
                    }
                    public static String status() {
                        net.minecraft.network.chat.Component motd = new net.minecraft.network.chat.Component() { public String toString() { return "motd"; } };
                        return new net.minecraft.network.protocol.status.ServerStatus(motd, Optional.empty(), Optional.empty(), Optional.empty(), true).toString();
                    }
                    public static String sync() { return new ClientboundEntityPositionSyncPacket(7, null, 90.0F, 10.0F, true).toString(); }
                    public static String level() {
                        net.minecraft.world.level.dimension.LevelStem stem = new net.minecraft.world.level.dimension.LevelStem("overworld");
                        return new net.minecraft.server.level.ServerLevel(null, null, null, null, null, stem, false, 42L, java.util.List.of(), true).toString();
                    }
                    public static String discovery() {
                        return com.mojang.authlib.services.MinecraftServicesDiscoveryService.create(null, true).toString();
                    }
                    public static String babySounds() {
                        return net.minecraft.sounds.SoundEvents.PIG_AMBIENT_BABY + " " + net.minecraft.sounds.SoundEvents.PIG_DEATH_BABY;
                    }
                    public static String interpolated() {
                        net.minecraft.world.level.levelgen.densityfunction.DensityFunction input = new net.minecraft.world.level.levelgen.densityfunction.DensityFunction() {
                            public String toString() { return "input"; }
                        };
                        Object made = new net.minecraft.world.level.levelgen.densityfunction.op.InterpolatedFunction(input, 4, 8);
                        net.minecraft.world.level.levelgen.densityfunction.op.InterpolatedFunction function =
                                (net.minecraft.world.level.levelgen.densityfunction.op.InterpolatedFunction) made;
                        return made + " sizes=" + function.cellSizeXz() + "," + function.cellSizeY()
                                + " isUpscale=" + (made instanceof net.minecraft.world.level.levelgen.densityfunction.op.InterpolatedFunction);
                    }
                    public static String equipment() {
                        return new net.minecraft.advancements.predicates.entity.EntityEquipmentPredicate(Optional.of("head"), Optional.of("chest"), Optional.of("legs"),
                                Optional.of("feet"), Optional.of("body"), Optional.of("main"), Optional.of("off")).toString();
                    }
                    public static String piecesAndBootstrap() {
                        net.minecraft.core.WritableRegistry registry = new net.minecraft.core.WritableRegistry();
                        net.minecraft.world.entity.npc.villager.VillagerType.bootstrap(registry);
                        net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer none = null;
                        return "empty=" + none.isEmpty()
                                + " one=" + new net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer(java.util.List.of("piece")).isEmpty()
                                + " filled=" + registry;
                    }
                }
                """);
        return sources;
    }

    // 26.3 (the old shapes) or 26.4 (the new ones), with the real descriptors the redirects name.
    private static Map<String, String> host(boolean is264) {
        Map<String, String> sources = new HashMap<>();
        put(sources, "com/mojang/brigadier/ParseResults", "public class ParseResults<S> {}");
        put(sources, "com/mojang/brigadier/CommandDispatcher", "public class CommandDispatcher<S> {}");
        put(sources, "net/minecraft/resources/ResourceKey", "public class ResourceKey<T> {}");
        put(sources, "net/minecraft/core/Holder", """
                public class Holder<T> {
                    private final String id;
                    public Holder(String id) { this.id = id; }
                    public String toString() { return id; }
                    public static class Reference<T> extends Holder<T> { public Reference(String id) { super(id); } }
                }
                """);
        put(sources, "net/minecraft/core/HolderGetter", "public interface HolderGetter<T> { interface Provider {} }");
        put(sources, "net/minecraft/core/HolderLookup",
                "public interface HolderLookup<T> { interface RegistryLookup<T> extends HolderLookup<T> {} interface Provider extends HolderGetter.Provider {} }");
        put(sources, "net/minecraft/core/RegistryAccess", "public interface RegistryAccess extends HolderLookup.Provider {}");
        put(sources, "net/minecraft/core/Registry", """
                public class Registry<T> {
                    private final StringBuilder entries = new StringBuilder();
                    public void add(String id) { entries.append(id); }
                    public String toString() { return entries.toString(); }
                }
                """);
        put(sources, "net/minecraft/core/WritableRegistry", "public class WritableRegistry<T> extends Registry<T> {}");
        put(sources, "net/minecraft/core/registries/Registries", is264 ? "public class Registries { public static final net.minecraft.resources.ResourceKey RULE_TEST_TYPE = null; }"
                : "public class Registries { public static final net.minecraft.resources.ResourceKey RULE_TEST = null; }");
        put(sources, "net/minecraft/commands/CommandSourceStack", is264 ? "public class CommandSourceStack {}"
                : "public class CommandSourceStack implements SharedSuggestionProvider { public com.mojang.brigadier.CommandDispatcher<CommandSourceStack> dispatcher() { return null; } "
                + "public net.minecraft.core.RegistryAccess registryAccess() { return null; } }");
        put(sources, "net/minecraft/commands/SharedSuggestionProvider", "public interface SharedSuggestionProvider { net.minecraft.core.RegistryAccess registryAccess(); }");
        put(sources, "net/minecraft/commands/CommandBuildContext", is264 ? "public interface CommandBuildContext {}" : """
                public interface CommandBuildContext {
                    default <T> net.minecraft.core.HolderLookup.RegistryLookup<T> lookupOrThrow(net.minecraft.resources.ResourceKey<?> key) { return null; }
                    default <T> net.minecraft.core.Holder.Reference<T> getOrThrow(net.minecraft.resources.ResourceKey<T> key) { return null; }
                }
                """);
        put(sources, "net/minecraft/commands/Commands", is264 ? "public class Commands {}" : """
                public class Commands {
                    public static <S> com.mojang.brigadier.ParseResults<S> mapSource(com.mojang.brigadier.ParseResults<S> results, java.util.function.UnaryOperator<S> mapper) { return results; }
                    public void performCommand(com.mojang.brigadier.ParseResults<CommandSourceStack> results, String command) {}
                }
                """);
        put(sources, "net/minecraft/world/level/Level", is264 ? "public class Level {}" : "public abstract class Level { public abstract String gatherChunkSourceStats(); }");
        put(sources, "net/minecraft/world/level/block/state/BlockState", "public class BlockState {}");
        put(sources, "net/minecraft/world/level/levelgen/NoiseGeneratorSettings", is264 ? "public final class NoiseGeneratorSettings {}"
                : "public final class NoiseGeneratorSettings { public net.minecraft.world.level.block.state.BlockState defaultBlock() { return null; } }");
        put(sources, "net/minecraft/world/attribute/EnvironmentAttribute", is264 ? "public class EnvironmentAttribute<V> {}"
                : "public class EnvironmentAttribute<V> { public boolean fullResolutionBiomes; }");
        put(sources, "net/minecraft/world/level/levelgen/structure/templatesystem/RuleTest", is264
                ? "public interface RuleTest {}"
                : """
                public abstract class RuleTest {
                    public abstract boolean test(net.minecraft.world.level.block.state.BlockState state, Object pos, Object random);
                    protected abstract RuleTestType<?> getType();
                }
                """);
        if (!is264) {
            put(sources, "net/minecraft/world/level/levelgen/structure/templatesystem/RuleTestType",
                    "public interface RuleTestType<P extends RuleTest> { RuleTestType<RuleTest> BLOCK_TEST = null; }");
        }
        put(sources, "net/minecraft/world/entity/ai/village/poi/PoiType", "public class PoiType {}");
        put(sources, "net/minecraft/world/entity/ai/village/poi/PoiTypes", is264 ? "public class PoiTypes {}" : """
                public class PoiTypes {
                    public static PoiType register(net.minecraft.core.Registry<PoiType> registry, net.minecraft.resources.ResourceKey<PoiType> key,
                            java.util.Set<net.minecraft.world.level.block.state.BlockState> states, int tickets, int range) { return null; }
                }
                """);
        put(sources, "net/minecraft/world/phys/Vec3", "public class Vec3 {}");
        put(sources, "net/minecraft/util/random/WeightedList", "public class WeightedList<E> {}");
        put(sources, "net/minecraft/core/particles/ParticleOptions", """
                public class ParticleOptions {
                    private final String name;
                    public ParticleOptions(String name) { this.name = name; }
                    public String toString() { return name; }
                }
                """);
        put(sources, "net/minecraft/core/particles/SimpleParticleType", "public class SimpleParticleType extends ParticleOptions { public SimpleParticleType(String name) { super(name); } }");
        put(sources, "net/minecraft/core/particles/ParticleTypes", "public class ParticleTypes { public static final SimpleParticleType EXPLOSION = new SimpleParticleType(\"explosion\"); }");
        put(sources, "net/minecraft/network/protocol/game/ClientboundExplodePacket", is264 ? """
                public final class ClientboundExplodePacket {
                    private final java.util.Optional<net.minecraft.core.particles.ParticleOptions> particle;
                    private final java.util.Optional<net.minecraft.core.Holder<?>> sound;
                    public ClientboundExplodePacket(net.minecraft.world.phys.Vec3 center, float radius, int blocks,
                            java.util.Optional<net.minecraft.core.particles.ParticleOptions> particle,
                            java.util.Optional<net.minecraft.core.Holder<?>> sound, net.minecraft.util.random.WeightedList<?> particles) {
                        this.particle = particle; this.sound = sound;
                    }
                    public java.util.Optional<net.minecraft.core.particles.ParticleOptions> explosionParticle() { return particle; }
                    public java.util.Optional<net.minecraft.core.Holder<?>> explosionSound() { return sound; }
                }
                """ : """
                public final class ClientboundExplodePacket {
                    public ClientboundExplodePacket(net.minecraft.world.phys.Vec3 center, float radius, int blocks, java.util.Optional<net.minecraft.world.phys.Vec3> knockback,
                            net.minecraft.core.particles.ParticleOptions particle, net.minecraft.core.Holder<?> sound, net.minecraft.util.random.WeightedList<?> particles, boolean playSound) {}
                    public net.minecraft.core.particles.ParticleOptions explosionParticle() { return null; }
                    public net.minecraft.core.Holder<?> explosionSound() { return null; }
                    public boolean playSound() { return false; }
                    public java.util.Optional<net.minecraft.world.phys.Vec3> playerKnockback() { return null; }
                }
                """);
        put(sources, "net/minecraft/network/chat/Component", "public interface Component {}");
        put(sources, "net/minecraft/network/protocol/status/ServerStatus", is264 ? """
                public final class ServerStatus {
                    private final String text;
                    public ServerStatus(net.minecraft.network.chat.Component motd, java.util.Optional<?> players, java.util.Optional<?> version, java.util.Optional<?> favicon,
                            boolean secure, java.util.Optional<String> contact) { this.text = "status " + motd + " secure=" + secure + " contact=" + contact; }
                    public String toString() { return text; }
                }
                """ : """
                public final class ServerStatus {
                    public ServerStatus(net.minecraft.network.chat.Component motd, java.util.Optional<?> players, java.util.Optional<?> version, java.util.Optional<?> favicon, boolean secure) {}
                }
                """);
        put(sources, "net/minecraft/world/entity/PositionPath", "public class PositionPath {}");
        put(sources, "net/minecraft/network/protocol/game/ClientboundEntityPositionSyncPacket", is264 ? """
                public final class ClientboundEntityPositionSyncPacket {
                    private final String text;
                    public ClientboundEntityPositionSyncPacket(int id, net.minecraft.world.entity.PositionPath path, float yRot, float xRot, float head, boolean ground) {
                        this.text = "sync " + id + " yRot=" + yRot + " xRot=" + xRot + " head=" + head + " ground=" + ground;
                    }
                    public String toString() { return text; }
                }
                """ : """
                public final class ClientboundEntityPositionSyncPacket {
                    public ClientboundEntityPositionSyncPacket(int id, net.minecraft.world.entity.PositionPath path, float yRot, float xRot, boolean ground) {}
                }
                """);
        String levelArgs = "net.minecraft.server.MinecraftServer server, java.util.concurrent.Executor executor, "
                + "net.minecraft.world.level.storage.LevelStorageSource.LevelStorageAccess storage, net.minecraft.world.level.storage.ServerLevelData data, "
                + "net.minecraft.resources.ResourceKey<?> key, net.minecraft.world.level.dimension.LevelStem stem, ";
        put(sources, "net/minecraft/server/MinecraftServer", "public class MinecraftServer {}");
        put(sources, "net/minecraft/world/level/storage/LevelStorageSource", "public class LevelStorageSource { public static class LevelStorageAccess {} }");
        put(sources, "net/minecraft/world/level/storage/ServerLevelData", "public interface ServerLevelData {}");
        put(sources, "net/minecraft/world/level/dimension/LevelStem",
                "public class LevelStem { private final String name; public LevelStem(String name) { this.name = name; } public String toString() { return name; } }");
        put(sources, "net/minecraft/server/level/ServerLevel", is264 ? """
                public class ServerLevel {
                    private final String text;
                    public ServerLevel(%s java.util.List<?> spawners, boolean ticks) { this.text = "level " + stem + " ticks=" + ticks + " spawners=" + spawners.size(); }
                    public String toString() { return text; }
                }
                """.formatted(levelArgs) : """
                public class ServerLevel {
                    public ServerLevel(%s boolean debug, long seed, java.util.List<?> spawners, boolean ticks) {}
                }
                """.formatted(levelArgs));
        put(sources, "com/mojang/authlib/services/MinecraftServicesDiscoveryService", is264 ? """
                public class MinecraftServicesDiscoveryService {
                    private final String text;
                    private MinecraftServicesDiscoveryService(String text) { this.text = text; }
                    public static MinecraftServicesDiscoveryService create(java.net.Proxy proxy, boolean online, String version) {
                        return new MinecraftServicesDiscoveryService("discovery online=" + online + " version=" + version);
                    }
                    public static MinecraftServicesDiscoveryService create(java.net.Proxy proxy, String version) { return create(proxy, true, version); }
                    public String toString() { return text; }
                }
                """ : """
                public class MinecraftServicesDiscoveryService {
                    public static MinecraftServicesDiscoveryService create(java.net.Proxy proxy, boolean online) { return null; }
                }
                """);
        put(sources, "net/minecraft/WorldVersion", "public interface WorldVersion { String id(); }");
        put(sources, "net/minecraft/SharedConstants", "public class SharedConstants { public static WorldVersion getCurrentVersion() { return () -> \"26.4\"; } }");
        put(sources, "net/minecraft/world/entity/animal/pig/PigSoundVariant", """
                public class PigSoundVariant {
                    public static final class PigSoundSet {
                        public java.util.Optional<net.minecraft.core.Holder<?>> ambientSound() { return sound("ambient"); }
                        public java.util.Optional<net.minecraft.core.Holder<?>> deathSound() { return sound("death"); }
                        private static java.util.Optional<net.minecraft.core.Holder<?>> sound(String kind) {
                            return java.util.Optional.of(new net.minecraft.core.Holder.Reference<>("entity.baby_pig." + kind));
                        }
                    }
                }
                """);
        put(sources, "net/minecraft/sounds/SoundEvents", is264 ? """
                public class SoundEvents {
                    public static final net.minecraft.core.Holder<?> GENERIC_EXPLODE = new net.minecraft.core.Holder<>("generic");
                    public static final net.minecraft.world.entity.animal.pig.PigSoundVariant.PigSoundSet BABY_PIG_SOUND_SET =
                            new net.minecraft.world.entity.animal.pig.PigSoundVariant.PigSoundSet();
                }
                """ : """
                public class SoundEvents {
                    public static final net.minecraft.core.Holder.Reference<?> PIG_AMBIENT_BABY = null;
                    public static final net.minecraft.core.Holder.Reference<?> PIG_DEATH_BABY = null;
                }
                """);
        put(sources, "net/minecraft/world/level/levelgen/structure/pieces/PiecesContainer", is264 ? """
                public final class PiecesContainer {
                    private final java.util.List<?> pieces;
                    public PiecesContainer(java.util.List<?> pieces) {
                        if (pieces.isEmpty()) throw new IllegalArgumentException("26.4 refuses a container with no pieces");
                        this.pieces = pieces;
                    }
                    public java.util.List<?> pieces() { return pieces; }
                }
                """ : """
                public final class PiecesContainer {
                    public PiecesContainer(java.util.List<?> pieces) {}
                    public boolean isEmpty() { return false; }
                }
                """);
        String levelgen = "net/minecraft/world/level/levelgen/";
        put(sources, levelgen + "densityfunction/DensityFunction", "public interface DensityFunction {}");
        if (is264) {
            put(sources, levelgen + "densityfunction/op/upscale/UpscaleFunction", """
                    public final class UpscaleFunction implements net.minecraft.world.level.levelgen.densityfunction.DensityFunction {
                        public enum Mode { INTERPOLATE_LINEAR }
                        public record Axis(Mode mode, int cellSize) { public String toString() { return mode + "/" + cellSize; } }
                        private final Object input; private final Axis x, y, z;
                        public UpscaleFunction(net.minecraft.world.level.levelgen.densityfunction.DensityFunction input, Axis x, Axis y, Axis z) {
                            this.input = input; this.x = x; this.y = y; this.z = z;
                        }
                        public Axis x() { return x; }
                        public Axis y() { return y; }
                        public String toString() { return "upscale " + input + " x=" + x + " y=" + y + " z=" + z; }
                    }
                    """);
        } else {
            put(sources, levelgen + "densityfunction/op/InterpolatedFunction", """
                    public final class InterpolatedFunction implements net.minecraft.world.level.levelgen.densityfunction.DensityFunction {
                        public InterpolatedFunction(net.minecraft.world.level.levelgen.densityfunction.DensityFunction input, int xz, int y) {}
                        public int cellSizeXz() { return 0; }
                        public int cellSizeY() { return 0; }
                    }
                    """);
        }
        put(sources, "net/minecraft/advancements/predicates/entity/EntityEquipmentPredicate", is264 ? """
                public final class EntityEquipmentPredicate {
                    private final java.util.List<String> slots = new java.util.ArrayList<>();
                    public EntityEquipmentPredicate(java.util.Optional<?> a, java.util.Optional<?> b, java.util.Optional<?> c, java.util.Optional<?> d,
                            java.util.Optional<?> e, java.util.Optional<?> f, java.util.Optional<?> g, java.util.Optional<?> h) {
                        for (java.util.Optional<?> slot : java.util.List.of(a, b, c, d, e, f, g, h)) slots.add(slot.map(Object::toString).orElse("none"));
                    }
                    public String toString() { return slots.toString(); }
                }
                """ : """
                public final class EntityEquipmentPredicate {
                    public EntityEquipmentPredicate(java.util.Optional<?> a, java.util.Optional<?> b, java.util.Optional<?> c, java.util.Optional<?> d,
                            java.util.Optional<?> e, java.util.Optional<?> f, java.util.Optional<?> g) {}
                }
                """);
        // Compile-only shapes for the transform checks; nothing runs them.
        if (!is264) {
            put(sources, levelgen + "NoiseChunk", "public class NoiseChunk { public NoiseChunk(RandomState r, Beardifier b, NoiseGeneratorSettings s, "
                    + "Aquifer.FluidPicker p, net.minecraft.world.level.levelgen.blending.Blender bl, "
                    + "net.minecraft.world.level.levelgen.densityfunction.DensityVolume v) {} }");
            put(sources, levelgen + "RandomState", "public class RandomState {}");
            put(sources, levelgen + "Beardifier", "public class Beardifier {}");
            put(sources, levelgen + "Aquifer", "public interface Aquifer { interface FluidPicker {} }");
            put(sources, levelgen + "blending/Blender", "public class Blender {}");
            put(sources, levelgen + "densityfunction/DensityVolume", "public class DensityVolume {}");
            put(sources, "net/minecraft/world/Container", "public interface Container {}");
            put(sources, "net/minecraft/world/inventory/Slot", "public class Slot { public Slot(net.minecraft.world.Container c, int i, int x, int y) {} }");
            put(sources, "net/minecraft/commands/arguments/item/ItemParser", "public class ItemParser { public ItemParser(net.minecraft.core.HolderLookup.Provider p) {} }");
            put(sources, "com/mojang/brigadier/exceptions/SimpleCommandExceptionType", "public class SimpleCommandExceptionType {}");
            put(sources, "net/minecraft/commands/arguments/coordinates/Vec3Argument", "public class Vec3Argument { public static final "
                    + "com.mojang.brigadier.exceptions.SimpleCommandExceptionType ERROR_NOT_COMPLETE = null, ERROR_MIXED_TYPE = null; }");
            put(sources, "net/minecraft/util/ProblemReporter", "public interface ProblemReporter {}");
            put(sources, "net/minecraft/world/level/storage/TagValueOutput", "public class TagValueOutput { public static TagValueOutput "
                    + "createWithContext(net.minecraft.util.ProblemReporter r, net.minecraft.core.HolderLookup.Provider p) { return null; } }");
            put(sources, "net/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate", "public class StructureTemplate { public void setAuthor(String a) {} }");
        }
        put(sources, "net/minecraft/world/entity/npc/villager/VillagerType", is264 ? """
                public class VillagerType {
                    public static void bootstrap(net.minecraft.core.WritableRegistry<VillagerType> registry) { registry.add("plains"); }
                }
                """ : """
                public class VillagerType {
                    public static VillagerType bootstrap(net.minecraft.core.Registry<VillagerType> registry) { return null; }
                }
                """);
        return sources;
    }

    // A stand-in's file, with the package its path names.
    private static void put(Map<String, String> sources, String name, String body) {
        String pkg = name.substring(0, name.lastIndexOf('/')).replace('/', '.');
        sources.put(name + ".java", "package " + pkg + ";\n" + body);
    }
}
