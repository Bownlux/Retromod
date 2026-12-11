// Compile-only stub of a 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.renderer.item.properties.select;

public interface SelectItemModelProperty<T> {
    record Type<P extends SelectItemModelProperty<T>, T>(Object switchCodec) {}
}
