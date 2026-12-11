package net.fabricmc.fabric.api.client.screen.v1;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;

import java.util.IdentityHashMap;
import java.util.Map;

/** Per-screen render events in the 26.4 shape: the cursor and frame time ride on the graphics. */
public final class ScreenEvents {
    private static final Map<Screen, Event<BeforeExtract>> BEFORE = new IdentityHashMap<>();
    private static final Map<Screen, Event<AfterExtract>> AFTER = new IdentityHashMap<>();
    private static final Map<Screen, Event<AfterBackground>> BACKGROUND = new IdentityHashMap<>();
    private static final Map<Screen, Event<AfterForeground>> FOREGROUND = new IdentityHashMap<>();

    private ScreenEvents() {}

    public static Event<BeforeExtract> beforeExtract(Screen screen) {
        return BEFORE.computeIfAbsent(screen, ignored -> EventFactory.createArrayBacked(BeforeExtract.class,
                listeners -> (s, g) -> {
                    for (BeforeExtract listener : listeners) listener.beforeExtract(s, g);
                }));
    }

    public static Event<AfterExtract> afterExtract(Screen screen) {
        return AFTER.computeIfAbsent(screen, ignored -> EventFactory.createArrayBacked(AfterExtract.class,
                listeners -> (s, g) -> {
                    for (AfterExtract listener : listeners) listener.afterExtract(s, g);
                }));
    }

    public static Event<AfterBackground> afterBackground(Screen screen) {
        return BACKGROUND.computeIfAbsent(screen, ignored -> EventFactory.createArrayBacked(AfterBackground.class,
                listeners -> (s, g) -> {
                    for (AfterBackground listener : listeners) listener.afterBackground(s, g);
                }));
    }

    public static Event<AfterForeground> afterForeground(Screen screen) {
        return FOREGROUND.computeIfAbsent(screen, ignored -> EventFactory.createArrayBacked(AfterForeground.class,
                listeners -> (s, g) -> {
                    for (AfterForeground listener : listeners) listener.afterForeground(s, g);
                }));
    }

    // Only the two-argument methods, so a 26.3 callback Retromod did not bridge fails here as on a real 26.4 host.
    @FunctionalInterface
    public interface BeforeExtract {
        void beforeExtract(Screen screen, GuiGraphicsExtractor graphics);
    }

    @FunctionalInterface
    public interface AfterExtract {
        void afterExtract(Screen screen, GuiGraphicsExtractor graphics);
    }

    @FunctionalInterface
    public interface AfterBackground {
        void afterBackground(Screen screen, GuiGraphicsExtractor graphics);
    }

    @FunctionalInterface
    public interface AfterForeground {
        void afterForeground(Screen screen, GuiGraphicsExtractor graphics);
    }
}
