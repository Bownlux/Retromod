// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.network;

public class FriendlyByteBuf {
    public FriendlyByteBuf writeBlockPos(net.minecraft.core.BlockPos pos) { throw new UnsupportedOperationException(); }
    public boolean readBoolean() { throw new UnsupportedOperationException(); }
    public FriendlyByteBuf writeBoolean(boolean value) { throw new UnsupportedOperationException(); }
    public String readUtf() { throw new UnsupportedOperationException(); }
    public FriendlyByteBuf writeUtf(String value) { throw new UnsupportedOperationException(); }
    public net.minecraft.nbt.CompoundTag readNbt() { throw new UnsupportedOperationException(); }
    public FriendlyByteBuf writeNbt(net.minecraft.nbt.Tag tag) { throw new UnsupportedOperationException(); }
    public String readUtf(int maxLength) { throw new UnsupportedOperationException(); }
    public FriendlyByteBuf writeUtf(String value, int maxLength) { throw new UnsupportedOperationException(); }
    public net.minecraft.nbt.Tag readNbt(net.minecraft.nbt.NbtAccounter accounter) { throw new UnsupportedOperationException(); }
    public int readVarInt() { throw new UnsupportedOperationException(); }
    public <T> T readById(java.util.function.IntFunction<T> byId) { throw new UnsupportedOperationException(); }
    public FriendlyByteBuf writeVarInt(int value) { throw new UnsupportedOperationException(); }
    public long readLong() { throw new UnsupportedOperationException(); }
    public FriendlyByteBuf writeLong(long value) { throw new UnsupportedOperationException(); }
    public byte[] readByteArray(int maxSize) { throw new UnsupportedOperationException(); }
    public FriendlyByteBuf writeByteArray(byte[] bytes) { throw new UnsupportedOperationException(); }
}
