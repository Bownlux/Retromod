/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package fixture;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Builds fake host objects for the V1 to V4 helper tests and records what the host saw. */
public final class V0Fixtures {
    public static final List<String> EVENTS = new ArrayList<>();
    public static final List<Object> PROVIDERS = new ArrayList<>();

    private V0Fixtures() {}

    public static void record(String event) {
        EVENTS.add(event);
    }

    public static Identifier id(String text) {
        String[] parts = text.split(":", 2);
        return Identifier.fromNamespaceAndPath(parts[0], parts[1]);
    }

    /** A block state whose block is in each tag named in {@code tags}. */
    public static BlockState state(String[] tags) {
        Set<String> held = Set.of(tags);
        return new BlockState(tag -> held.contains(tag.location().toString()));
    }

    public static String tagId(TagKey<?> tag) {
        return tag.location().toString();
    }

    public static EntityType<Object> entityType(String id) {
        return new EntityType<>(id);
    }

    public static BlockEntityType<Object> blockEntityType(String id) {
        return new BlockEntityType<>(id);
    }

    public static EntityRendererProvider<Object> entityProvider(String renderer) {
        return context -> renderer;
    }

    public static BlockEntityRendererProvider<Object> blockEntityProvider(String renderer) {
        return context -> renderer;
    }

    /** What the provider registered at {@code index} builds for a host renderer context. */
    public static Object createRenderer(int index) {
        Object provider = PROVIDERS.get(index);
        if (provider instanceof EntityRendererProvider<?> entity) {
            return entity.create(new EntityRendererProvider.Context(new EntityRenderDispatcher()));
        }
        return ((BlockEntityRendererProvider<?>) provider)
                .create(new BlockEntityRendererProvider.Context(new BlockEntityRenderDispatcher()));
    }

    /** A block entity of an old mod that implemented BlockEntityClientSerializable, in a client or server level. */
    public static BlockEntity oldBlockEntity(boolean clientSide) {
        return new OldSyncedBlockEntity(new Level(clientSide), new BlockPos(1, 64, 2), new BlockState(tag -> false));
    }

    @SuppressWarnings("unchecked")
    public static void addLiteral(Object dispatcher, String name) {
        ((CommandDispatcher<Object>) dispatcher).getRoot().addChild(new LiteralCommandNode<>(name));
    }

    /** Fires the client command callback into a fresh host dispatcher, as each world join does. */
    public static CommandDispatcher<Object> joinWorld() {
        CommandDispatcher<Object> dispatcher = new CommandDispatcher<>();
        ClientCommandRegistrationCallback.EVENT.invoker().register(dispatcher, null);
        return dispatcher;
    }

    public static List<String> commandNames(CommandDispatcher<?> dispatcher) {
        List<String> names = new ArrayList<>();
        for (CommandNode<?> node : dispatcher.getRoot().getChildren()) names.add(node.getName());
        return names;
    }

    /** Fires the server command callback as the host builds the commands of one environment. */
    public static void buildServerCommands(String environment) {
        CommandRegistrationCallback.EVENT.invoker().register(new CommandDispatcher<>(), null,
                Commands.CommandSelection.valueOf(environment));
    }

    public static void startClient() {
        ClientLifecycleEvents.CLIENT_STARTED.invoker().onClientStarted(null);
    }
}
