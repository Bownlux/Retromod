/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.common.Mc26_3To26_4CoreMoves;
import com.retromod.shim.common.RebuiltApiClasses;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rebuilt block set and wood type helpers, as a 26.4 host embeds them, build, name, register and serialize like 26.3. */
class HostCode264R1RuntimeTest {

    private static final String HELPERS = RebuiltApiClasses.ROOT + "minecraft/world/level/block/state/properties/";
    private static final String SET_HELPER = HELPERS + "LegacyBlockSetTypes";
    private static final String WOOD_HELPER = HELPERS + "LegacyWoodTypeRegistry";
    private static final String SOUND_TYPE = RebuiltApiClasses.ROOT + "minecraft/world/level/block/LegacySoundType";
    private static final String SET_TYPE = "net/minecraft/world/level/block/state/properties/BlockSetType";
    private static final String SENSITIVITY = SET_TYPE + "$PressurePlateSensitivity";
    private static final String WOOD_TYPE = "net/minecraft/world/level/block/state/properties/WoodType";
    private static final String SOUND_SETS = "net/minecraft/world/level/block/sounds/BlockSoundSets";
    // values() lists each distinct set once: 26.4's polished blackstone set equals stone's, and warped equals crimson.
    private static final List<String> LISTED_VANILLA_SETS = List.of("iron", "copper", "gold", "stone", "oak", "cherry", "crimson",
            "bamboo");
    private static final List<String> VANILLA_WOODS = List.of("oak", "spruce", "birch", "acacia", "cherry", "jungle", "dark_oak",
            "pale_oak", "poplar", "crimson", "warped", "mangrove", "bamboo");
    // Where every copy of the helpers keeps its shared registry; cleared so no test sees another's registrations.
    private static final List<String> SHARED_SLOTS = List.of("retromod.shared.minecraft.block_set_types.v1",
            "retromod.shared.minecraft.wood_types.v1");

    @TempDir
    static Path standIns;
    private static Map<String, byte[]> host;

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String previousHost = RetromodVersion.TARGET_MC_VERSION;
    private Map<String, byte[]> helpers;

    @BeforeAll
    static void compileHost() throws Exception {
        host = compile(standIns, host264());
    }

    @BeforeEach
    void embedHelpersFor264() {
        clearSharedSlots();
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        transformer.clearRedirectsForTesting();
        Mc26_3To26_4CoreMoves.register(transformer);
        // Only Retromod's rebuilt classes, after the 26.4 host-code rewrite, as a translated jar carries them.
        helpers = new HashMap<>();
        transformer.getSyntheticClassesForHost().forEach((name, bytes) -> {
            if (name.startsWith(RebuiltApiClasses.ROOT)) helpers.put(name, bytes);
        });
        assertNotNull(helpers.get(SET_HELPER), "26.4 embeds the set type helper");
        assertNotNull(helpers.get(WOOD_HELPER), "26.4 embeds the wood type registry");
    }

    @AfterEach
    void reset() {
        clearSharedSlots();
        RetromodVersion.TARGET_MC_VERSION = previousHost;
        transformer.clearRedirectsForTesting();
    }

    @Test
    void namedSetsAreEqualRecordsThatKeepTheirOwnNames() throws Throwable {
        Loader game = game();
        Loader mod = modCopy(game);
        Object x = mod.call(SET_HELPER, "create", "a:x");
        Object y = mod.call(SET_HELPER, "create", "b:y");
        Object oak = game.constant(SET_TYPE, "DEFAULT_WOOD");

        assertEquals(x, y, "26.4's records compare by value, and both are plain wooden sets");
        assertEquals(oak, x, "a named set has 26.3's oak settings and sounds");
        assertNotSame(x, y);
        assertEquals("a:x", mod.call(SET_HELPER, "name", x));
        assertEquals("b:y", mod.call(SET_HELPER, "name", y));
        assertEquals("oak", mod.call(SET_HELPER, "name", oak), "an equal mod set does not rename vanilla's");
        assertSame(mod.constant(SOUND_TYPE, "WOOD"), mod.call(SET_HELPER, "soundType", x), "it sounds like 26.3's wood");
    }

    @Test
    void registeredSetsFollowVanillaOnePerName() throws Throwable {
        Loader game = game();
        Loader mod = modCopy(game);
        Object x = mod.call(SET_HELPER, "create", ownSounds(game, mod, "a:x"));
        assertSame(x, mod.call(SET_HELPER, "register", x), "register hands the type back");
        mod.call(SET_HELPER, "register", mod.call(SET_HELPER, "create", ownSounds(game, mod, "b:y")));
        // A second set under a taken name replaces the first in its place, as 26.3's map did.
        Object again = mod.call(SET_HELPER, "register", mod.call(SET_HELPER, "create", ownSounds(game, mod, "a:x")));

        List<?> values = mod.values(SET_HELPER);
        List<String> expected = new ArrayList<>(LISTED_VANILLA_SETS);
        expected.addAll(List.of("a:x", "b:y"));
        assertEquals(expected, names(mod, values));
        assertSame(again, values.get(LISTED_VANILLA_SETS.size()), "the later a:x is the one listed");
        assertSame(game.constant(SET_TYPE, "IRON"), values.get(0), "vanilla's own objects come first");
        assertSame(game.constant(SET_TYPE, "DEFAULT_WOOD"), values.get(LISTED_VANILLA_SETS.indexOf("oak")));
    }

    @Test
    void valuesListEqualSetsOnceUnderTheirFirstName() throws Throwable {
        Loader game = game();
        Loader mod = modCopy(game);
        // A plain wooden mod set is 26.4's default wooden set by value, as Biomes O' Plenty's fir is.
        Object fir = mod.call(SET_HELPER, "register", mod.call(SET_HELPER, "create", "biomesoplenty:fir"));

        List<?> values = mod.values(SET_HELPER);
        assertEquals(LISTED_VANILLA_SETS, names(mod, values));
        assertEquals(values.size(), new java.util.HashSet<>(values).size(),
                "no two listed sets are equal, so a two-way map such as Polytone's takes them all");
        // Every name still reads back, through name() and the codec.
        assertEquals("polished_blackstone", mod.call(SET_HELPER, "name", game.constant(SET_TYPE, "POLISHED_BLACKSTONE")));
        assertEquals("biomesoplenty:fir", mod.call(SET_HELPER, "name", fir));
        assertSame(game.constant(SET_TYPE, "WARPED"), game.decoded(mod.call(SET_HELPER, "codec"), "warped"));
        assertSame(fir, game.decoded(mod.call(SET_HELPER, "codec"), "biomesoplenty:fir"));
    }

    @Test
    void polytoneFindsEvery26_3NameThroughItsRegistryOrTheCodec() throws Throwable {
        Loader game = game();
        Loader mod = modCopy(game);
        Object fir = mod.call(SET_HELPER, "register", mod.call(SET_HELPER, "create", "fir"));
        // Polytone files each listed set under Identifier.parse(name()), refusing a second equal value, and decodes a
        // name its registry lacks through BlockSetType.CODEC (its "vanilla" alternative).
        Map<String, Object> registry = new HashMap<>();
        for (Object set : mod.values(SET_HELPER)) {
            assertFalse(registry.containsValue(set), "a two-way map refuses a second equal set");
            registry.put(namespaced((String) mod.call(SET_HELPER, "name", set)), set);
        }
        Object codec = mod.call(SET_HELPER, "codec");
        Map<String, Object> expected = new HashMap<>();
        for (String name : List.of("iron", "copper", "gold", "stone", "polished_blackstone", "oak", "cherry", "crimson", "warped",
                "bamboo")) {
            expected.put(name, game.constant(SET_TYPE, name.equals("oak") ? "DEFAULT_WOOD" : name.toUpperCase(Locale.ROOT)));
        }
        for (String wood : List.of("spruce", "birch", "acacia", "jungle", "dark_oak", "pale_oak", "poplar", "mangrove")) {
            expected.put(wood, game.constant(SET_TYPE, "DEFAULT_WOOD"));
        }
        expected.put("fir", fir);
        for (Map.Entry<String, Object> entry : expected.entrySet()) {
            // A pack may write a name either way: 26.3's registry keys parsed both to the same identifier.
            for (String spelling : List.of(entry.getKey(), "minecraft:" + entry.getKey())) {
                Object found = registry.get(namespaced(spelling));
                if (found == null) found = game.decoded(codec, spelling);
                assertEquals(entry.getValue(), found, spelling + " finds its 26.3 set");
            }
        }
        assertSame(game.constant(SET_TYPE, "POLISHED_BLACKSTONE"), game.decoded(codec, "minecraft:polished_blackstone"));
        assertSame(fir, game.decoded(codec, "minecraft:fir"), "a set registered without a namespace reads back with one");
        assertTrue(game.decodeError(codec, "other:warped").contains("other:warped"), "only the minecraft namespace is implied");
        assertEquals("warped", game.encoded(codec, game.constant(SET_TYPE, "WARPED")), "names are written as 26.3 wrote them");
    }

    @Test
    void vanillaSetsKeepTheir26_3NamesThoughSomeAreEqual() throws Throwable {
        Loader game = game();
        Loader mod = modCopy(game);
        Object stone = game.constant(SET_TYPE, "STONE");
        Object blackstone = game.constant(SET_TYPE, "POLISHED_BLACKSTONE");
        Object crimson = game.constant(SET_TYPE, "CRIMSON");
        Object warped = game.constant(SET_TYPE, "WARPED");

        assertEquals(stone, blackstone, "26.4 builds stone and polished blackstone from the same values");
        assertEquals(crimson, warped, "and crimson and warped");
        assertEquals("stone", mod.call(SET_HELPER, "name", stone));
        assertEquals("polished_blackstone", mod.call(SET_HELPER, "name", blackstone));
        assertEquals("crimson", mod.call(SET_HELPER, "name", crimson));
        assertEquals("warped", mod.call(SET_HELPER, "name", warped));
        // A set 26.4 code built takes the name of an equal vanilla set, else its sound set's id.
        assertEquals("stone", mod.call(SET_HELPER, "name", game.withSoundSet(stone, null)));
        assertEquals("mymod:glass", mod.call(SET_HELPER, "name", game.withSoundSet(stone, game.soundSetKey("mymod", "glass"))));
    }

    @Test
    void setCodecReadsMergedWoodsAsTheDefaultSet() throws Throwable {
        Loader game = game();
        Loader mod = modCopy(game);
        Object codec = mod.call(SET_HELPER, "codec");
        Object oak = game.constant(SET_TYPE, "DEFAULT_WOOD");

        assertSame(oak, game.decoded(codec, "spruce"), "26.4 merged spruce into the default wooden set");
        assertSame(oak, game.decoded(codec, "oak"));
        assertEquals("oak", game.encoded(codec, oak), "the merged set is written as oak");
        assertSame(game.constant(SET_TYPE, "POLISHED_BLACKSTONE"), game.decoded(codec, "polished_blackstone"));
        assertEquals("polished_blackstone", game.encoded(codec, game.constant(SET_TYPE, "POLISHED_BLACKSTONE")));
        // A registered set reads and writes by its own name.
        Object fir = mod.call(SET_HELPER, "register", mod.call(SET_HELPER, "create", "biomesoplenty:fir"));
        assertSame(fir, game.decoded(codec, "biomesoplenty:fir"));
        assertEquals("biomesoplenty:fir", game.encoded(codec, fir));
        assertTrue(game.decodeError(codec, "mymod:nothing").contains("mymod:nothing"), "an unknown name is an error");
        assertSame(codec, mod.call(SET_HELPER, "codec"), "one codec, as CODEC was one field");
    }

    @Test
    void woodTypeCodecAndRegistryWorkLike26_3() throws Throwable {
        Loader game = game();
        Loader mod = modCopy(game);
        Object codec = mod.call(WOOD_HELPER, "codec");

        assertSame(game.constant(WOOD_TYPE, "SPRUCE"), game.decoded(codec, "spruce"), "26.4 keeps every vanilla wood type");
        assertEquals("cherry", game.encoded(codec, game.constant(WOOD_TYPE, "CHERRY")));
        assertTrue(game.decodeError(codec, "mymod:ebony").contains("mymod:ebony"), "an unknown wood is an error, not a null");
        // A registered wood type joins values() after vanilla's and reads back by name.
        Object ebony = game.newInstance(WOOD_TYPE, "mymod:ebony", game.constant(SET_TYPE, "DEFAULT_WOOD"));
        assertSame(ebony, mod.call(WOOD_HELPER, "register", ebony));
        List<String> expected = new ArrayList<>(VANILLA_WOODS);
        expected.add("mymod:ebony");
        assertEquals(expected, woodNames(mod.values(WOOD_HELPER)));
        assertSame(ebony, game.decoded(codec, "mymod:ebony"));
    }

    @Test
    void setsNameTheSoundSetOfTheirSoundType() throws Throwable {
        Loader game = game();
        Loader mod = modCopy(game);
        Object stoneSounds = mod.constant(SOUND_TYPE, "STONE");
        Object stone = mod.call(SET_HELPER, "create", eightSounds(game, "m:s", true, true, false,
                game.constant(SENSITIVITY, "MOBS"), stoneSounds));
        assertEquals(game.constant(SOUND_SETS, "STONE"), game.read(stone, "blockSoundSet"));
        assertSame(stoneSounds, mod.call(SET_HELPER, "soundType", stone));
        assertSame(stoneSounds, mod.call(SET_HELPER, "soundType", game.constant(SET_TYPE, "STONE")),
                "vanilla's stone set answers the rebuilt stone sound type a 26.3 mod compares with");

        // 1.20.1's constructor had only hand opening; an iron-like set gets none of the later settings either.
        List<Object> oldArgs = new ArrayList<>(List.of("m:old", false, mod.constant(SOUND_TYPE, "METAL")));
        for (int i = 0; i < 8; i++) oldArgs.add(game.sound("old_" + i));
        Object old = mod.call(SET_HELPER, "create", oldArgs.toArray());
        assertEquals(List.of(false, false, false), List.of(game.read(old, "canOpenByHand"), game.read(old, "canOpenByWindCharge"),
                game.read(old, "canButtonBeActivatedByArrows")));
        assertEquals(game.constant(SOUND_SETS, "METAL"), game.read(old, "blockSoundSet"));
        assertEquals("m:old", mod.call(SET_HELPER, "name", old));

        // A mod's own sounds match no vanilla set, so the block plays wood while soundType() still answers the mod's own.
        Object own = mod.newInstance(SOUND_TYPE, 1.0F, 1.2F, game.sound("a"), game.sound("b"), game.sound("c"), game.sound("d"),
                game.sound("e"));
        Object custom = mod.call(SET_HELPER, "create", eightSounds(game, "m:own", true, true, true,
                game.constant(SENSITIVITY, "EVERYTHING"), own));
        assertEquals(game.constant(SOUND_SETS, "WOOD"), game.read(custom, "blockSoundSet"));
        assertSame(own, mod.call(SET_HELPER, "soundType", custom));
    }

    @Test
    void everyModCopySharesOneRegistry() throws Throwable {
        Loader game = game();
        Loader first = modCopy(game);
        Loader second = modCopy(game);
        assertNotSame(first.loadClass(SET_HELPER.replace('/', '.')), second.loadClass(SET_HELPER.replace('/', '.')),
                "each translated jar carries its own copy");

        Object fir = first.call(SET_HELPER, "register", first.call(SET_HELPER, "create", ownSounds(game, first, "biomesoplenty:fir")));
        assertEquals("biomesoplenty:fir", second.call(SET_HELPER, "name", fir), "another copy names it from the shared registry");
        assertSame(fir, second.values(SET_HELPER).get(LISTED_VANILLA_SETS.size()));
        assertSame(fir, game.decoded(second.call(SET_HELPER, "codec"), "biomesoplenty:fir"));

        Object ebony = game.newInstance(WOOD_TYPE, "mymod:ebony", game.constant(SET_TYPE, "DEFAULT_WOOD"));
        first.call(WOOD_HELPER, "register", ebony);
        assertSame(ebony, game.decoded(second.call(WOOD_HELPER, "codec"), "mymod:ebony"));
    }

    private Loader game() {
        return new Loader(HostCode264R1RuntimeTest.class.getClassLoader(), host);
    }

    /** One translated mod's copy of the embedded helpers, over the shared game classes. */
    private Loader modCopy(Loader game) {
        return new Loader(game, helpers);
    }

    private static void clearSharedSlots() {
        for (String slot : SHARED_SLOTS) System.getProperties().remove(slot);
    }

    /** 26.3's long constructor arguments: name, three settings, sensitivity, sound type, then eight fresh sounds. */
    private static Object[] eightSounds(Loader game, String name, boolean hand, boolean windCharge, boolean arrows,
            Object sensitivity, Object soundType) throws Exception {
        List<Object> args = new ArrayList<>(List.of(name, hand, windCharge, arrows, sensitivity, soundType));
        for (int i = 0; i < 8; i++) args.add(game.sound(name.replace(':', '.') + "." + i));
        return args.toArray();
    }

    /** A wooden set with sounds of its own, so it equals no other set. */
    private static Object[] ownSounds(Loader game, Loader mod, String name) throws Throwable {
        return eightSounds(game, name, true, true, true, game.constant(SENSITIVITY, "EVERYTHING"), mod.constant(SOUND_TYPE, "WOOD"));
    }

    private static List<String> names(Loader mod, List<?> sets) throws Throwable {
        List<String> names = new ArrayList<>();
        for (Object set : sets) names.add((String) mod.call(SET_HELPER, "name", set));
        return names;
    }

    // Identifier.parse's reading of a name: a name without a namespace is in minecraft's.
    private static String namespaced(String name) {
        return name.contains(":") ? name : "minecraft:" + name;
    }

    private static List<String> woodNames(List<?> woods) throws Exception {
        List<String> names = new ArrayList<>();
        for (Object wood : woods) names.add((String) wood.getClass().getMethod("name").invoke(wood));
        return names;
    }

    // 26.4's shapes for what the helpers touch, with 26.4's constant values; WoodType leaves out the sound keys nothing reads.
    private static Map<String, String> host264() {
        Map<String, String> s = new HashMap<>();
        s.put("net/minecraft/resources/Identifier.java", """
                package net.minecraft.resources;
                public record Identifier(String namespace, String path) {
                    public static Identifier withDefaultNamespace(String path) { return new Identifier("minecraft", path); }
                    @Override public String toString() { return namespace + ":" + path; }
                }""");
        s.put("net/minecraft/resources/ResourceKey.java", """
                package net.minecraft.resources;
                public record ResourceKey<T>(Identifier registry, Identifier identifier) {
                    public static <T> ResourceKey<T> create(ResourceKey<?> registry, Identifier identifier) {
                        return new ResourceKey<>(registry.identifier(), identifier);
                    }
                }""");
        s.put("net/minecraft/core/registries/Registries.java", """
                package net.minecraft.core.registries;
                import net.minecraft.resources.Identifier;
                import net.minecraft.resources.ResourceKey;
                public final class Registries {
                    public static final ResourceKey<Object> BLOCK_SOUND_SET = new ResourceKey<>(
                            Identifier.withDefaultNamespace("root"), Identifier.withDefaultNamespace("block_sound_set"));
                }""");
        s.put("net/minecraft/sounds/SoundEvent.java", """
                package net.minecraft.sounds;
                public record SoundEvent(net.minecraft.resources.Identifier location) {}""");
        s.put("net/minecraft/world/level/block/sounds/BlockSoundSet.java", """
                package net.minecraft.world.level.block.sounds;
                public final class BlockSoundSet {}""");
        s.put("net/minecraft/world/level/block/sounds/BlockSoundSets.java", """
                package net.minecraft.world.level.block.sounds;
                import net.minecraft.core.registries.Registries;
                import net.minecraft.resources.Identifier;
                import net.minecraft.resources.ResourceKey;
                public final class BlockSoundSets {
                    public static final ResourceKey<BlockSoundSet> WOOD = key("wood"), STONE = key("stone"), METAL = key("metal"),
                            COPPER = key("copper"), IRON = key("iron"), CHERRY_WOOD = key("cherry_wood"),
                            NETHER_WOOD = key("nether_wood"), BAMBOO_WOOD = key("bamboo_wood");
                    private static ResourceKey<BlockSoundSet> key(String path) {
                        return ResourceKey.create(Registries.BLOCK_SOUND_SET, Identifier.withDefaultNamespace(path));
                    }
                }""");
        s.put("net/minecraft/world/level/block/state/properties/BlockSetType.java", """
                package net.minecraft.world.level.block.state.properties;
                import net.minecraft.resources.Identifier;
                import net.minecraft.resources.ResourceKey;
                import net.minecraft.sounds.SoundEvent;
                import net.minecraft.world.level.block.sounds.BlockSoundSet;
                import net.minecraft.world.level.block.sounds.BlockSoundSets;
                import static net.minecraft.world.level.block.state.properties.BlockSetType.PressurePlateSensitivity.*;
                public record BlockSetType(boolean canOpenByHand, boolean canOpenByWindCharge, boolean canButtonBeActivatedByArrows,
                        PressurePlateSensitivity pressurePlateSensitivity, ResourceKey<BlockSoundSet> blockSoundSet,
                        SoundEvent doorClose, SoundEvent doorOpen, SoundEvent trapdoorClose, SoundEvent trapdoorOpen,
                        SoundEvent pressurePlateClickOff, SoundEvent pressurePlateClickOn, SoundEvent buttonClickOff,
                        SoundEvent buttonClickOn) {
                    public static final BlockSetType DEFAULT_WOOD =
                            of(true, true, true, EVERYTHING, BlockSoundSets.WOOD, "wooden", "wooden", "wooden");
                    public static final BlockSetType IRON =
                            of(false, false, false, EVERYTHING, BlockSoundSets.IRON, "iron", "metal", "stone");
                    public static final BlockSetType COPPER =
                            of(true, true, false, EVERYTHING, BlockSoundSets.COPPER, "copper", "metal", "stone");
                    public static final BlockSetType GOLD =
                            of(false, true, false, EVERYTHING, BlockSoundSets.METAL, "iron", "metal", "stone");
                    public static final BlockSetType STONE =
                            of(true, true, false, MOBS, BlockSoundSets.STONE, "iron", "stone", "stone");
                    public static final BlockSetType POLISHED_BLACKSTONE =
                            of(true, true, false, MOBS, BlockSoundSets.STONE, "iron", "stone", "stone");
                    public static final BlockSetType CHERRY =
                            of(true, true, true, EVERYTHING, BlockSoundSets.CHERRY_WOOD, "cherry_wood", "cherry_wood", "cherry_wood");
                    public static final BlockSetType CRIMSON =
                            of(true, true, true, EVERYTHING, BlockSoundSets.NETHER_WOOD, "nether_wood", "nether_wood", "nether_wood");
                    public static final BlockSetType WARPED =
                            of(true, true, true, EVERYTHING, BlockSoundSets.NETHER_WOOD, "nether_wood", "nether_wood", "nether_wood");
                    public static final BlockSetType BAMBOO =
                            of(true, true, true, EVERYTHING, BlockSoundSets.BAMBOO_WOOD, "bamboo_wood", "bamboo_wood", "bamboo_wood");
                    public enum PressurePlateSensitivity { EVERYTHING, MOBS }
                    private static BlockSetType of(boolean hand, boolean windCharge, boolean arrows, PressurePlateSensitivity sensitivity,
                            ResourceKey<BlockSoundSet> sounds, String door, String plate, String button) {
                        return new BlockSetType(hand, windCharge, arrows, sensitivity, sounds, sound(door + "_door.close"),
                                sound(door + "_door.open"), sound(door + "_trapdoor.close"), sound(door + "_trapdoor.open"),
                                sound(plate + "_pressure_plate.click_off"), sound(plate + "_pressure_plate.click_on"),
                                sound(button + "_button.click_off"), sound(button + "_button.click_on"));
                    }
                    private static SoundEvent sound(String name) {
                        return new SoundEvent(Identifier.withDefaultNamespace("block." + name));
                    }
                }""");
        s.put("net/minecraft/world/level/block/state/properties/WoodType.java", """
                package net.minecraft.world.level.block.state.properties;
                public record WoodType(String name, BlockSetType setType) {
                    public static final WoodType OAK = new WoodType("oak", BlockSetType.DEFAULT_WOOD);
                    public static final WoodType SPRUCE = new WoodType("spruce", BlockSetType.DEFAULT_WOOD);
                    public static final WoodType BIRCH = new WoodType("birch", BlockSetType.DEFAULT_WOOD);
                    public static final WoodType ACACIA = new WoodType("acacia", BlockSetType.DEFAULT_WOOD);
                    public static final WoodType CHERRY = new WoodType("cherry", BlockSetType.CHERRY);
                    public static final WoodType JUNGLE = new WoodType("jungle", BlockSetType.DEFAULT_WOOD);
                    public static final WoodType DARK_OAK = new WoodType("dark_oak", BlockSetType.DEFAULT_WOOD);
                    public static final WoodType PALE_OAK = new WoodType("pale_oak", BlockSetType.DEFAULT_WOOD);
                    public static final WoodType POPLAR = new WoodType("poplar", BlockSetType.DEFAULT_WOOD);
                    public static final WoodType CRIMSON = new WoodType("crimson", BlockSetType.CRIMSON);
                    public static final WoodType WARPED = new WoodType("warped", BlockSetType.WARPED);
                    public static final WoodType MANGROVE = new WoodType("mangrove", BlockSetType.DEFAULT_WOOD);
                    public static final WoodType BAMBOO = new WoodType("bamboo", BlockSetType.BAMBOO);
                }""");
        // DataFixerUpper's string resolver: a name or element nobody knows is an error result, never a null.
        s.put("com/mojang/serialization/DataResult.java", """
                package com.mojang.serialization;
                public record DataResult<R>(R result, String error) {
                    public static <R> DataResult<R> success(R result) { return new DataResult<>(result, null); }
                    public static <R> DataResult<R> error(String message) { return new DataResult<>(null, message); }
                }""");
        s.put("com/mojang/serialization/Codec.java", """
                package com.mojang.serialization;
                import java.util.Optional;
                import java.util.function.Function;
                public interface Codec<A> {
                    DataResult<A> decode(String name);
                    DataResult<String> encode(A element);
                    static <E> Codec<E> stringResolver(Function<E, String> toString, Function<String, E> fromString) {
                        return new Codec<E>() {
                            public DataResult<E> decode(String name) {
                                return Optional.ofNullable(fromString.apply(name)).map(DataResult::success)
                                        .orElseGet(() -> DataResult.error("Unknown element name:" + name));
                            }
                            public DataResult<String> encode(E element) {
                                return Optional.ofNullable(toString.apply(element)).map(DataResult::success)
                                        .orElseGet(() -> DataResult.error("Element with unknown name: " + element));
                            }
                        };
                    }
                }""");
        return s;
    }

    /** Compiles sources keyed by file path into classes keyed by internal name. */
    private static Map<String, byte[]> compile(Path dir, Map<String, String> sources) throws Exception {
        Path src = dir.resolve("src");
        Path out = dir.resolve("out");
        List<String> args = new ArrayList<>(List.of("-d", out.toString(), "--release", "17", "-nowarn"));
        for (Map.Entry<String, String> source : sources.entrySet()) {
            Path file = src.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            args.add(file.toString());
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "the tests need a JDK to compile the stand-ins");
        assertEquals(0, compiler.run(null, null, null, args.toArray(new String[0])), "the stand-ins must compile");
        Map<String, byte[]> classes = new HashMap<>();
        try (var files = Files.walk(out)) {
            for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".class"))::iterator) {
                String name = out.relativize(file).toString().replace(java.io.File.separatorChar, '/');
                classes.put(name.substring(0, name.length() - ".class".length()), Files.readAllBytes(file));
            }
        }
        return classes;
    }

    /** A loader that defines its own classes first; the game's holds the stand-ins, each mod copy the helpers. */
    private static final class Loader extends ClassLoader {
        private final Map<String, byte[]> classes = new HashMap<>();

        Loader(ClassLoader parent, Map<String, byte[]> classes) {
            super(parent);
            classes.forEach((name, bytes) -> this.classes.put(name.replace('/', '.'), bytes));
        }

        @Override
        protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            Class<?> loaded = findLoadedClass(name);
            if (loaded != null) return loaded;
            byte[] bytes = classes.get(name);
            return bytes == null ? super.loadClass(name, resolve) : defineClass(name, bytes, 0, bytes.length);
        }

        private Class<?> type(String owner) throws ClassNotFoundException {
            return loadClass(owner.replace('/', '.'));
        }

        /** Calls the public static method of {@code owner} named {@code name} that takes {@code args.length} arguments. */
        Object call(String owner, String name, Object... args) throws Throwable {
            for (Method method : type(owner).getMethods()) {
                if (!method.getName().equals(name) || method.getParameterCount() != args.length) continue;
                try {
                    return method.invoke(null, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
            throw new AssertionError("no method " + owner + "." + name + " takes " + args.length + " arguments");
        }

        List<?> values(String helper) throws Throwable {
            return ((Stream<?>) call(helper, "values")).toList();
        }

        Object constant(String owner, String name) throws Exception {
            return type(owner).getField(name).get(null);
        }

        Object newInstance(String owner, Object... args) throws Exception {
            for (Constructor<?> constructor : type(owner).getConstructors()) {
                if (constructor.getParameterCount() == args.length) return constructor.newInstance(args);
            }
            throw new AssertionError("no constructor of " + owner + " takes " + args.length + " arguments");
        }

        Object read(Object record, String accessor) throws Exception {
            return record.getClass().getMethod(accessor).invoke(record);
        }

        Object sound(String path) throws Exception {
            return newInstance("net/minecraft/sounds/SoundEvent", newInstance("net/minecraft/resources/Identifier", "mymod", path));
        }

        Object soundSetKey(String namespace, String path) throws Throwable {
            return call("net/minecraft/resources/ResourceKey", "create", constant("net/minecraft/core/registries/Registries",
                    "BLOCK_SOUND_SET"), newInstance("net/minecraft/resources/Identifier", namespace, path));
        }

        /** A copy of the record {@code set}, as 26.4 code would build it, with another sound set when one is given. */
        Object withSoundSet(Object set, Object soundSet) throws Exception {
            RecordComponent[] components = set.getClass().getRecordComponents();
            Object[] args = new Object[components.length];
            Class<?>[] types = new Class<?>[components.length];
            for (int i = 0; i < components.length; i++) {
                types[i] = components[i].getType();
                boolean replaced = soundSet != null && components[i].getName().equals("blockSoundSet");
                args[i] = replaced ? soundSet : components[i].getAccessor().invoke(set);
            }
            Object copy = set.getClass().getConstructor(types).newInstance(args);
            assertNotSame(set, copy);
            return copy;
        }

        Object decoded(Object codec, String name) throws Exception {
            Object result = type("com/mojang/serialization/Codec").getMethod("decode", String.class).invoke(codec, name);
            assertNull(read(result, "error"), "decoding " + name);
            return read(result, "result");
        }

        String decodeError(Object codec, String name) throws Exception {
            Object result = type("com/mojang/serialization/Codec").getMethod("decode", String.class).invoke(codec, name);
            assertNull(read(result, "result"), name + " decodes to nothing");
            Object error = read(result, "error");
            assertNotNull(error, name + " gives an error");
            return (String) error;
        }

        String encoded(Object codec, Object element) throws Exception {
            Object result = type("com/mojang/serialization/Codec").getMethod("encode", Object.class).invoke(codec, element);
            assertNull(read(result, "error"), "encoding " + element);
            return (String) read(result, "result");
        }
    }
}
