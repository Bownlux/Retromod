package net.minecraft.network;

import java.util.ArrayDeque;
import java.util.Deque;

// A queue of values standing in for bytes, enough for a write and read round trip.
public class FriendlyByteBuf {
    private final Deque<Object> values = new ArrayDeque<>();
    public FriendlyByteBuf writeVarInt(int value) { values.add(value); return this; }
    public int readVarInt() { return (Integer) values.poll(); }
    public FriendlyByteBuf writeUtf(String value) { values.add(value); return this; }
    public String readUtf() { return (String) values.poll(); }
}
