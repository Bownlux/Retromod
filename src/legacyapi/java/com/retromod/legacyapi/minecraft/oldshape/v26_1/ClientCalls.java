/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.oldshape.v26_1;

import java.util.List;
import java.util.function.Consumer;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.client.ClientClockManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.tabs.MenuTabBar;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.components.tabs.TabManager;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.advancements.AdvancementTab;
import net.minecraft.client.gui.screens.advancements.AdvancementWidget;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.multiplayer.chat.ChatListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.resources.SplashManager;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.clock.WorldClock;

/** 26.1 client calls on 26.4; it names client classes, so only client code reaches it. */
public final class ClientCalls {

    private ClientCalls() {}

    /** {@code Minecraft.getChatListener()}: chat moved to the in-game interface. */
    public static ChatListener getChatListener(Minecraft minecraft) {
        return minecraft.gui.chatListener();
    }

    /** {@code Minecraft.getSplashManager()}. */
    public static SplashManager getSplashManager(Minecraft minecraft) {
        return minecraft.gui.splashManager();
    }

    /** {@code Minecraft.openChatScreen(ChatMethod)}. */
    public static void openChatScreen(Minecraft minecraft, ChatComponent.ChatMethod method) {
        minecraft.gui.openChatScreen(method);
    }

    /** {@code ClientClockManager.getTotalTicks(Holder)}. */
    public static long getTotalTicks(ClientClockManager clocks, Holder<WorldClock> clock) {
        return clocks.getInstance(clock).totalTicks();
    }

    /** {@code KeyEvent.scancode()}: 26.4 has no scancode, so the key code stands in, Retromod's rule for this call. */
    public static int scancode(KeyEvent event) {
        return event.keycode();
    }

    /** {@code OptionInstance.createBoolean(String, TooltipSupplier, boolean, Consumer)}: the listener became its own type. */
    public static OptionInstance<Boolean> createBoolean(String caption, OptionInstance.TooltipSupplier<Boolean> tooltip,
            boolean value, Consumer<Boolean> onChange) {
        return OptionInstance.createBoolean(caption, tooltip, value, changed -> onChange.accept(changed));
    }

    /** {@code OptionInstance.createBoolean(String, TooltipSupplier, CaptionBasedToString, boolean, Consumer)}. */
    public static OptionInstance<Boolean> createBoolean(String caption, OptionInstance.TooltipSupplier<Boolean> tooltip,
            OptionInstance.CaptionBasedToString<Boolean> toString, boolean value, Consumer<Boolean> onChange) {
        return OptionInstance.createBoolean(caption, tooltip, toString, value, changed -> onChange.accept(changed));
    }

    /** {@code new OptionsScreen(Screen, Options, boolean)}: 26.4 decides whether a world is open by itself. */
    public static OptionsScreen newOptionsScreen(Screen previous, Options options, boolean inWorld) {
        return new OptionsScreen(previous, options);
    }

    /** {@code TabNavigationBar.builder(TabManager, int)}: the menu tab bar is the old full-width bar. */
    public static TabNavigationBar.Builder tabBarBuilder(TabManager tabs, int width) {
        return MenuTabBar.builder(tabs, width);
    }

    /** {@code TabNavigationBar.arrangeElements()}: 26.4 arranges for a given width. */
    public static void arrangeElements(TabNavigationBar bar) {
        bar.arrangeElements(bar.getWidth());
    }

    /** {@code TabNavigationBar.updateWidth(int)}. */
    public static void updateWidth(TabNavigationBar bar, int width) {
        bar.arrangeElements(width);
    }

    /** {@code TabNavigationBar.Builder.addTabs(Tab...)}. */
    public static TabNavigationBar.Builder addTabs(TabNavigationBar.Builder builder, Tab[] tabs) {
        if (!(builder instanceof MenuTabBar.Builder menu)) {
            throw new UnsupportedOperationException("Retromod can add old tabs only to the menu tab bar, not " + builder.getClass().getName());
        }
        // 26.4 tabs carry no title, so each comes from the old getTabTitle() the tab class still declares, or is empty.
        for (Tab tab : tabs) menu.addTab(oldTitle(tab), tab);
        return builder;
    }

    private static Component oldTitle(Tab tab) {
        try {
            if (tab.getClass().getMethod("getTabTitle").invoke(tab) instanceof Component title) return title;
        } catch (ReflectiveOperationException | RuntimeException noTitle) {
            // A tab written for 26.4 has no title method.
        }
        return Component.empty();
    }

    /** {@code GuiGraphicsExtractor.tooltip(Font, List, int, int, ClientTooltipPositioner, Identifier)}. */
    public static void tooltip(GuiGraphicsExtractor graphics, Font font, List<ClientTooltipComponent> lines, int x, int y,
            ClientTooltipPositioner positioner, Identifier style) {
        // 26.1 always left a 2-pixel gap after the first line; 26.4 asks how many lines come before the gap, and 1 is that layout.
        graphics.tooltip(font, lines, x, y, positioner, style, 1);
    }

    /** {@code LocalPlayer.drop(boolean)}: dropping moved to the game mode. */
    public static boolean drop(LocalPlayer player, boolean fullStack) {
        boolean held = !player.getInventory().getSelectedItem().isEmpty();
        // The game mode also swings the arm, so a caller that swings after a true answer swings twice.
        Minecraft.getInstance().gameMode.dropItem(player, fullStack);
        return held;
    }

    /** {@code new AdvancementWidget(AdvancementTab, Minecraft, AdvancementNode, DisplayInfo)}: the widget reads its display from the node. */
    public static AdvancementWidget newAdvancementWidget(AdvancementTab tab, Minecraft minecraft, AdvancementNode node, DisplayInfo display) {
        return AdvancementWidget.createWidget(minecraft, node);
    }

    /** {@code Renderable.extractRenderState(GuiGraphicsExtractor, int, int, float)}: the extractor carries the mouse and tick now. */
    public static void extractRenderState(Renderable renderable, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        renderable.extractRenderState(graphics);
    }

    /** The render state's {@code attackTime} field, renamed {@code swingAnimation} and filled the same way. */
    public static float getAttackTime(ArmedEntityRenderState state) {
        return state.swingAnimation;
    }

    /** A write of the render state's {@code attackTime} field. */
    public static void setAttackTime(ArmedEntityRenderState state, float value) {
        state.swingAnimation = value;
    }
}
