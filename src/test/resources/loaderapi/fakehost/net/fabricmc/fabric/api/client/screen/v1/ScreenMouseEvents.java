package net.fabricmc.fabric.api.client.screen.v1;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;

/** The screen mouse callbacks 26.x reshaped around MouseButtonEvent, as Fabric API 26.x keeps them. */
public final class ScreenMouseEvents {
    private ScreenMouseEvents() {}

    @FunctionalInterface public interface AllowMouseClick { boolean allowMouseClick(Screen screen, MouseButtonEvent event); }
    @FunctionalInterface public interface BeforeMouseClick { void beforeMouseClick(Screen screen, MouseButtonEvent event); }
    @FunctionalInterface public interface AfterMouseClick {
        boolean afterMouseClick(Screen screen, MouseButtonEvent event, boolean consumed);
    }
    @FunctionalInterface public interface AllowMouseRelease { boolean allowMouseRelease(Screen screen, MouseButtonEvent event); }
    @FunctionalInterface public interface BeforeMouseRelease { void beforeMouseRelease(Screen screen, MouseButtonEvent event); }
    @FunctionalInterface public interface AfterMouseRelease {
        boolean afterMouseRelease(Screen screen, MouseButtonEvent event, boolean consumed);
    }
    @FunctionalInterface public interface AllowMouseDrag {
        boolean allowMouseDrag(Screen screen, MouseButtonEvent event, double dx, double dy);
    }
    @FunctionalInterface public interface BeforeMouseDrag {
        void beforeMouseDrag(Screen screen, MouseButtonEvent event, double dx, double dy);
    }
    @FunctionalInterface public interface AfterMouseDrag {
        boolean afterMouseDrag(Screen screen, MouseButtonEvent event, double dx, double dy, boolean consumed);
    }
    @FunctionalInterface public interface AfterMouseScroll {
        boolean afterMouseScroll(Screen screen, double x, double y, double horizontal, double vertical, boolean consumed);
    }
}
