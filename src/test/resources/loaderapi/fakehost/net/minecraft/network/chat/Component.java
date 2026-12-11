package net.minecraft.network.chat;

public interface Component {
    static MutableComponent translatable(String key) {
        return new MutableComponent() {
            @Override public String toString() { return key; }
        };
    }

    static Component literal(String text) {
        return new Component() {
            @Override public String toString() { return text; }
        };
    }
}
