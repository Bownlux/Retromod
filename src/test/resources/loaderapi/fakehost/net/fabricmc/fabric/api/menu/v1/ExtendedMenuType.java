package net.fabricmc.fabric.api.menu.v1;

import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;

public class ExtendedMenuType<T extends AbstractContainerMenu, D> extends MenuType<T> {
    private final ExtendedFactory<T, D> factory;
    private final StreamCodec<?, D> codec;

    public ExtendedMenuType(ExtendedFactory<T, D> factory, StreamCodec<?, D> codec) {
        super((syncId, inventory) -> null, FeatureFlags.VANILLA_SET);
        this.factory = factory;
        this.codec = codec;
    }

    public T create(int syncId, Inventory inventory, D data) { return factory.create(syncId, inventory, data); }

    public StreamCodec<?, D> getStreamCodec() { return codec; }

    @FunctionalInterface
    public interface ExtendedFactory<T extends AbstractContainerMenu, D> {
        T create(int syncId, Inventory inventory, D data);
    }
}
