package fixture;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.class_2540;

import java.util.ArrayList;
import java.util.List;

/** What the old mod's handlers received, and buffers for it to send. */
public final class Wire {
    public static final List<String> EVENTS = new ArrayList<>();

    private Wire() {}

    public static class_2540 buf(int value) {
        class_2540 buf = new class_2540(Unpooled.buffer());
        buf.writeInt(value);
        return buf;
    }

    public static void record(String what, ByteBuf buf) {
        EVENTS.add(what + " " + buf.readInt());
    }

    public static void note(String what) {
        EVENTS.add(what);
    }
}
