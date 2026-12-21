/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.loaderapi.fabric.v26.V0FakeHost.Shape;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

import static com.retromod.loaderapi.fabric.v26.V0FakeHost.FIXTURES;
import static org.junit.jupiter.api.Assertions.*;

/** The batch V2 to V4 helpers on a fake 26.x host: commands, atlas callbacks, renderer registries, sync and mining levels. */
class V0HelpersTest {

    private static final String PACKAGE = "com.retromod.loaderapi.fabric.v26.";
    private static final String MINING = PACKAGE + "content.LegacyMiningLevels";
    private static final String SYNC = PACKAGE + "content.LegacyBlockEntitySync";
    private static final String CLIENT_COMMANDS = PACKAGE + "command.LegacyClientCommands";
    private static final String SERVER_COMMANDS = PACKAGE + "command.LegacyServerCommands";
    private static final String SPRITES = PACKAGE + "render.LegacySprites";
    private static final String RENDERERS = PACKAGE + "render.LegacyRendererRegistriesV1";
    private static final String SHARED_RENDER = PACKAGE + "render.shared.";

    private V0FakeHost host;

    @AfterEach
    void stop() throws Exception {
        if (host != null) host.close();
    }

    @Test
    @DisplayName("Mining levels come from the vanilla tool tags and fabric:needs_tool_level_N, -1 for no tool")
    void miningLevelsFromTags() throws Throwable {
        host = V0FakeHost.start(Shape.FABRIC_API_RENDERERS);
        assertEquals(-1, level(), "a block in no tool tag");
        assertEquals(1, level("minecraft:needs_stone_tool"));
        assertEquals(2, level("minecraft:needs_iron_tool"), "diamond ore");
        assertEquals(3, level("minecraft:needs_diamond_tool"), "obsidian");
        assertEquals(0, level("fabric:needs_tool_level_0"));
        assertEquals(4, level("fabric:needs_tool_level_4"), "a netherite level block");
        assertEquals(4, level("fabric:needs_tool_level_4", "minecraft:needs_iron_tool"), "the highest level wins");
        assertEquals(3, level("fabric:needs_tool_level_1", "minecraft:needs_diamond_tool"), "the highest level wins");
        assertEquals(2, level("minecraft:needs_iron_tool"), "a second call reads the same keys");
    }

    @Test
    @DisplayName("Each mining level's block tag is the vanilla tag for 1 to 3 and the fabric tag above, and 0 has none")
    void blockTagForEachLevel() throws Throwable {
        host = V0FakeHost.start(Shape.FABRIC_API_RENDERERS);
        assertSame(host.field("net.minecraft.tags.BlockTags", "NEEDS_STONE_TOOL"), host.call(MINING, "getBlockTag", 1));
        assertSame(host.field("net.minecraft.tags.BlockTags", "NEEDS_IRON_TOOL"), host.call(MINING, "getBlockTag", 2));
        assertSame(host.field("net.minecraft.tags.BlockTags", "NEEDS_DIAMOND_TOOL"), host.call(MINING, "getBlockTag", 3));
        assertEquals("fabric:needs_tool_level_4", tagId(host.call(MINING, "getBlockTag", 4)));
        assertEquals("fabric:needs_tool_level_12", tagId(host.call(MINING, "getBlockTag", 12)), "above the checked levels");
        assertThrows(IllegalArgumentException.class, () -> host.call(MINING, "getBlockTag", 0));
    }

    @Test
    @DisplayName("The old client DISPATCHER's commands join every fresh host tree, one per world join")
    void oldClientCommandsJoinEachHostTree() throws Throwable {
        host = V0FakeHost.start(Shape.FABRIC_API_RENDERERS);
        Object old = host.call(CLIENT_COMMANDS, "dispatcher");
        assertSame(old, host.call(CLIENT_COMMANDS, "dispatcher"), "one old dispatcher");
        host.call(FIXTURES, "addLiteral", old, "oldping");
        Object firstJoin = host.call(FIXTURES, "joinWorld");
        host.call(FIXTURES, "addLiteral", old, "oldpong");
        Object secondJoin = host.call(FIXTURES, "joinWorld");

        assertEquals(List.of("oldping"), host.call(FIXTURES, "commandNames", firstJoin));
        assertEquals(List.of("oldping", "oldpong"), host.call(FIXTURES, "commandNames", secondJoin),
                "a command added later reaches the next join");
    }

    @Test
    @DisplayName("A commands v0 dedicated-only command joins only a dedicated server's tree")
    void dedicatedOnlyCommands() throws Throwable {
        host = V0FakeHost.start(Shape.FABRIC_API_RENDERERS);
        List<String> ran = new ArrayList<>();
        Object registry = host.field(SERVER_COMMANDS, "INSTANCE");
        host.invoke(registry, "register", true, (Consumer<Object>) dispatcher -> ran.add("dedicated only"));
        host.invoke(registry, "register", false, (Consumer<Object>) dispatcher -> ran.add("everywhere"));

        host.call(FIXTURES, "buildServerCommands", "INTEGRATED");
        assertEquals(List.of("everywhere"), ran, "an integrated server");
        host.call(FIXTURES, "buildServerCommands", "DEDICATED");
        assertEquals(List.of("everywhere", "dedicated only", "everywhere"), ran, "then a dedicated server");
    }

    @Test
    @DisplayName("Old atlas callbacks run once at client start, with no atlas, and one that fails does not stop the rest")
    void atlasCallbacksRunAtClientStart() throws Throwable {
        host = V0FakeHost.start(Shape.FABRIC_API_RENDERERS);
        Object blocks = host.call(SPRITES, "blockAtlasEvent");
        assertSame(blocks, host.call(SPRITES, "event", id("minecraft:textures/atlas/blocks.png")), "one event per atlas id");
        List<String> ran = new ArrayList<>();
        host.invoke(blocks, "register", spriteCallback(ran, "first", "oldmod:block/ore"));
        host.invoke(blocks, "register", spriteCallback(ran, "broken"));
        host.call(SPRITES, "registerBlockAtlas", spriteCallback(ran, "third", "oldmod:item/gem"));

        host.call(FIXTURES, "startClient");
        assertEquals(List.of("first with atlas null", "broken with atlas null", "third with atlas null"), ran);
    }

    @Test
    @DisplayName("Only sprites in the folders a 26.x atlas lists count as stitched")
    void includedByDefault() throws Throwable {
        host = V0FakeHost.start(Shape.FABRIC_API_RENDERERS);
        String blocks = "minecraft:textures/atlas/blocks.png";
        assertEquals(true, host.call(SPRITES, "includedByDefault", blocks, "oldmod:block/ore"));
        assertEquals(false, host.call(SPRITES, "includedByDefault", blocks, "oldmod:item/gem"));
        assertEquals(true, host.call(SPRITES, "includedByDefault", "minecraft:textures/atlas/particles.png", "oldmod:particle/spark"));
        assertEquals(false, host.call(SPRITES, "includedByDefault", "oldmod:textures/atlas/custom.png", "oldmod:block/ore"));
    }

    @Test
    @DisplayName("On 26.1 to 26.3 old renderers go to Fabric API's registries, and the 1.16 shapes get the host dispatchers")
    void renderersGoToFabricApi() throws Throwable {
        host = V0FakeHost.start(Shape.FABRIC_API_RENDERERS);
        registerEveryShape();
        assertEquals(List.of("Fabric API entity renderer for pig", "Fabric API entity renderer for cow",
                "Fabric API block entity renderer for chest", "Fabric API block entity renderer for barrel"), host.events());
        assertBuiltRenderers();
    }

    @Test
    @DisplayName("On 26.4 old renderers go to the client registries, and a failing one is reported without stopping the next")
    void renderersGoToClientRegistries() throws Throwable {
        host = V0FakeHost.start(Shape.CLIENT_REGISTRIES);
        Object registries = host.field(RENDERERS, "INSTANCE");
        host.call(RENDERERS, "registerEntityRenderer", registries, entityType("broken"), host.call(FIXTURES, "entityProvider", "x"));
        registerEveryShape();
        assertEquals(List.of("client registry entity renderer for pig", "client registry entity renderer for cow",
                "client registry block entity renderer for chest", "client registry block entity renderer for barrel"),
                host.events());
        assertBuiltRenderers();
    }

    @Test
    @DisplayName("sync() sends a block update from a server level and refuses a client one; the client tag calls reach the block entity")
    void blockEntitySync() throws Throwable {
        host = V0FakeHost.start(Shape.FABRIC_API_RENDERERS);
        Object server = host.call(FIXTURES, "oldBlockEntity", false);
        host.call(SYNC, "sync", server);
        Object client = host.call(FIXTURES, "oldBlockEntity", true);
        assertThrows(IllegalStateException.class, () -> host.call(SYNC, "sync", client));
        assertEquals("tag", host.call(SYNC, "toClientTag", server, "tag"));
        host.call(SYNC, "fromClientTag", server, "other tag");

        assertEquals(List.of("block update at BlockPos[x=1, y=64, z=2], same state true", "toClientTag tag",
                "fromClientTag other tag"), host.events());
    }

    /** Registers one renderer of each old shape: 1.17 entity, 1.16 entity factory, 1.17 block entity, 1.16 function. */
    private void registerEveryShape() throws Throwable {
        Object registries = host.field(RENDERERS, "INSTANCE");
        host.call(RENDERERS, "registerEntityRenderer", registries, entityType("pig"),
                host.call(FIXTURES, "entityProvider", "pig renderer"));
        Class<?> contextType = host.type(SHARED_RENDER + "LegacyEntityRendererContext");
        Object factory = proxy(SHARED_RENDER + "LegacyEntityRendererFactory",
                args -> "cow renderer from " + args[0] + ", old context " + contextType.isInstance(args[1]));
        host.call(RENDERERS, "registerEntityFactory", registries, entityType("cow"), factory);
        host.call(RENDERERS, "registerBlockEntityRenderer", registries, host.call(FIXTURES, "blockEntityType", "chest"),
                host.call(FIXTURES, "blockEntityProvider", "chest renderer"));
        host.call(RENDERERS, "registerBlockEntityFunction", registries, host.call(FIXTURES, "blockEntityType", "barrel"),
                (Function<Object, Object>) dispatcher -> "barrel renderer from " + dispatcher);
    }

    private void assertBuiltRenderers() throws Throwable {
        assertEquals("pig renderer", host.call(FIXTURES, "createRenderer", 0));
        assertEquals("cow renderer from the entity dispatcher, old context true", host.call(FIXTURES, "createRenderer", 1));
        assertEquals("chest renderer", host.call(FIXTURES, "createRenderer", 2));
        assertEquals("barrel renderer from the block entity dispatcher", host.call(FIXTURES, "createRenderer", 3));
    }

    private int level(String... tags) throws Throwable {
        return (int) host.call(MINING, "getRequiredMiningLevel", host.call(FIXTURES, "state", (Object) tags));
    }

    private String tagId(Object tag) throws Throwable {
        return (String) host.call(FIXTURES, "tagId", tag);
    }

    private Object id(String text) throws Throwable {
        return host.call(FIXTURES, "id", text);
    }

    private Object entityType(String id) throws Throwable {
        return host.call(FIXTURES, "entityType", id);
    }

    /** An old atlas callback that notes its run, then asks for {@code sprites}; one named "broken" throws instead. */
    private Object spriteCallback(List<String> ran, String name, String... sprites) throws Throwable {
        return proxy(SHARED_RENDER + "LegacySpriteRegistryCallback", args -> {
            ran.add(name + " with atlas " + args[0]);
            if (name.equals("broken")) throw new IllegalStateException("a broken old callback");
            for (String sprite : sprites) host.invoke(args[1], "registerLegacySprite", id(sprite));
            return null;
        });
    }

    /** An old mod's implementation of a shared runtime interface, which only the fake host's loader can see. */
    private Object proxy(String interfaceName, ProxyBody body) throws ClassNotFoundException {
        Class<?> type = host.type(interfaceName);
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> switch (method.getName()) {
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == args[0];
            case "toString" -> "old " + type.getSimpleName();
            default -> body.run(args);
        });
    }

    @FunctionalInterface
    private interface ProxyBody {
        Object run(Object[] args) throws Throwable;
    }
}
