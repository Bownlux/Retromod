/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.common;

import java.util.OptionalInt;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.neoforged.neoforge.common.extensions.IMenuProviderExtension;

/** NeoForge 26.4.0.0's {@code openMenu} with extra client data, on later builds where the menu provider writes that data. */
public final class LegacyMenuData {

    private LegacyMenuData() {}

    /** {@code player.openMenu(provider, data)}: the menu opens with the data written after the provider's own. */
    public static OptionalInt openMenu(Player player, MenuProvider provider, Consumer<RegistryFriendlyByteBuf> data) {
        // Only a server player opens a menu; NeoForge answered nothing for any other player.
        if (!(player instanceof ServerPlayer server)) return OptionalInt.empty();
        return server.openMenu(data == null ? provider : new WithData(provider, data));
    }

    /** {@code player.openMenu(provider, pos)}: the position is the extra data. */
    public static OptionalInt openMenu(Player player, MenuProvider provider, BlockPos pos) {
        return openMenu(player, provider, buffer -> buffer.writeBlockPos(pos));
    }

    /** The mod's provider, which also writes the data the old call passed beside it. */
    static final class WithData implements MenuProvider {
        private final MenuProvider provider;
        private final Consumer<RegistryFriendlyByteBuf> data;

        WithData(MenuProvider provider, Consumer<RegistryFriendlyByteBuf> data) {
            this.provider = provider;
            this.data = data;
        }

        @Override
        public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
            return provider.createMenu(containerId, inventory, player);
        }

        @Override
        public Component getDisplayName() {
            return provider.getDisplayName();
        }

        @Override
        public boolean shouldTriggerClientSideContainerClosingOnOpen() {
            return ((IMenuProviderExtension) provider).shouldTriggerClientSideContainerClosingOnOpen();
        }

        // NeoForge 26.4.0.0 wrote the provider's data first and the call's data after it.
        @Override
        public void writeClientSideData(ServerPlayer player, AbstractContainerMenu menu, RegistryFriendlyByteBuf buffer) {
            ((IMenuProviderExtension) provider).writeClientSideData(player, menu, buffer);
            data.accept(buffer);
        }
    }
}
