/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui.screens.inventory;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ScrollableLayout;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;

/** 26.3's merchant screen internals on 26.4, which lists every trade as a button in a scrolling layout. */
public final class LegacyMerchantScreens {

    private static final String BUTTON = "net.minecraft.client.gui.screens.inventory.MerchantScreen$TradeOfferButton";
    // 26.3 and 26.4 both draw each trade button 20 pixels high, so a scroll of one button is 20 pixels.
    private static final int BUTTON_HEIGHT = 20;
    private static final Map<String, Field> FIELDS = new ConcurrentHashMap<>();
    private static final Map<String, Method> METHODS = new ConcurrentHashMap<>();

    private LegacyMerchantScreens() {}

    /** {@code screen.shopItem}: the selected trade. */
    public static int shopItem(MerchantScreen screen) {
        Object index = read(MerchantScreen.class, "selectedOfferIndex", screen);
        return index instanceof Integer value ? value : 0;
    }

    /** {@code screen.shopItem = index}: selects the trade without telling the server, as the old write did. */
    public static void setShopItem(MerchantScreen screen, int index) {
        write(MerchantScreen.class, "selectedOfferIndex", screen, index);
    }

    /** {@code screen.postButtonClick()}: tells the menu and the server about the selected trade. */
    public static void postButtonClick(MerchantScreen screen) {
        call(MerchantScreen.class, "selectTrade", new Class<?>[] {int.class}, screen, shopItem(screen));
    }

    /** {@code screen.scrollOff}: how many trades are scrolled out of view above the list. */
    public static int scrollOff(MerchantScreen screen) {
        ScrollableLayout area = tradeArea(screen);
        return area == null ? 0 : (int) (area.getScrollAmount() / BUTTON_HEIGHT);
    }

    /** {@code screen.scrollOff = count}: scrolls the list so that many trades are above it. */
    public static void setScrollOff(MerchantScreen screen, int count) {
        ScrollableLayout area = tradeArea(screen);
        if (area != null) area.setScrollAmount((double) count * BUTTON_HEIGHT);
    }

    /** {@code screen.tradeOfferButtons}: the trade buttons from the first one in view, as 26.3 held them. */
    public static MerchantScreen.TradeOfferButton[] tradeOfferButtons(MerchantScreen screen) {
        List<Object> buttons = new ArrayList<>();
        ScrollableLayout area = tradeArea(screen);
        Class<?> type = buttonClass();
        // The buttons sit in the layout the area scrolls; visiting the area itself reaches only its scrolling widget.
        Object content = area == null ? null : read(ScrollableLayout.class, "content", area);
        if (content instanceof Layout layout && type != null) {
            layout.visitWidgets(widget -> {
                if (type.isInstance(widget)) buttons.add(widget);
            });
        }
        int first = Math.min(scrollOff(screen), buttons.size());
        List<Object> shown = buttons.subList(first, buttons.size());
        Object array = Array.newInstance(type == null ? Object.class : type, shown.size());
        for (int i = 0; i < shown.size(); i++) Array.set(array, i, shown.get(i));
        return (MerchantScreen.TradeOfferButton[]) array;
    }

    /** {@code button.index} and {@code getIndex()}: the button's row from the top of the list in view. */
    public static int index(Object button) {
        Object screen = read(button.getClass(), "this$0", button);
        Object offer = read(button.getClass(), "offer", button);
        if (!(screen instanceof MerchantScreen merchant)) return 0;
        List<?> offers = offers(merchant);
        // Offers are compared by identity, since two offers can be equal and still be separate rows.
        for (int i = 0; i < offers.size(); i++) {
            if (offers.get(i) == offer) return i - scrollOff(merchant);
        }
        return 0;
    }

    /** {@code button.extractToolTip(graphics, x, y)}: 26.4 draws the button's tooltip from the extractor's mouse. */
    public static void extractToolTip(Object button, GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        call(button.getClass(), "extractTooltip", new Class<?>[] {GuiGraphicsExtractor.class}, button, graphics);
    }

    private static List<?> offers(MerchantScreen screen) {
        Object menu = call(screen.getClass(), "getMenu", new Class<?>[0], screen);
        Object offers = menu == null ? null : call(menu.getClass(), "getOffers", new Class<?>[0], menu);
        return offers instanceof List<?> list ? list : List.of();
    }

    private static ScrollableLayout tradeArea(MerchantScreen screen) {
        Object area = read(MerchantScreen.class, "tradeArea", screen);
        return area instanceof ScrollableLayout layout ? layout : null;
    }

    private static Class<?> buttonClass() {
        try {
            return Class.forName(BUTTON, false, MerchantScreen.class.getClassLoader());
        } catch (ClassNotFoundException missing) {
            return null;
        }
    }

    // The screen's state is private on 26.4, and the old mod reached it from its own classes.
    private static Object read(Class<?> owner, String name, Object target) {
        Field field = field(owner, name);
        try {
            return field == null ? null : field.get(target);
        } catch (IllegalAccessException unreachable) {
            return null;
        }
    }

    private static void write(Class<?> owner, String name, Object target, Object value) {
        Field field = field(owner, name);
        try {
            if (field != null) field.set(target, value);
        } catch (IllegalAccessException unreachable) {
            LegacyLog.warnOnce("merchant " + name, "Retromod could not set the merchant screen's " + name + ": " + unreachable);
        }
    }

    private static Field field(Class<?> owner, String name) {
        return FIELDS.computeIfAbsent(owner.getName() + '.' + name, key -> {
            for (Class<?> type = owner; type != null; type = type.getSuperclass()) {
                try {
                    Field field = type.getDeclaredField(name);
                    field.setAccessible(true);
                    return field;
                } catch (NoSuchFieldException notHere) {
                    // Look one class up.
                }
            }
            LegacyLog.warnOnce("merchant " + name, "This Minecraft version has no merchant screen field " + name
                    + ", so an old mod's trade list reads as empty.");
            return null;
        });
    }

    private static Object call(Class<?> owner, String name, Class<?>[] types, Object target, Object... args) {
        Method method = METHODS.computeIfAbsent(owner.getName() + '.' + name + types.length, key -> find(owner, name, types));
        if (method == null) return null;
        try {
            return method.invoke(target, args);
        } catch (java.lang.reflect.InvocationTargetException failed) {
            if (failed.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new IllegalStateException(failed.getCause());
        } catch (IllegalAccessException unreachable) {
            return null;
        }
    }

    private static Method find(Class<?> owner, String name, Class<?>[] types) {
        for (Class<?> type = owner; type != null; type = type.getSuperclass()) {
            try {
                Method method = type.getDeclaredMethod(name, types);
                method.setAccessible(true);
                return method;
            } catch (NoSuchMethodException notHere) {
                // Look one class up.
            } catch (RuntimeException closed) {
                break;
            }
        }
        LegacyLog.warnOnce("merchant " + name, "This Minecraft version has no merchant screen method " + name
                + ", so an old mod's call to it is skipped.");
        return null;
    }
}
