// Compile-only stub of a 26.1 to 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.client.multiplayer;

public abstract class ClientCommonPacketListenerImpl {
    public String serverBrand() { throw new UnsupportedOperationException(); }
    public void send(net.minecraft.network.protocol.Packet<?> packet) { throw new UnsupportedOperationException(); }
    // 26.4
    public net.minecraft.commands.SuggestionBox commandSuggestions() { throw new UnsupportedOperationException(); }
}
