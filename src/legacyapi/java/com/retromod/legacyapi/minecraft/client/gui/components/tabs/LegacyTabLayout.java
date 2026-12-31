/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui.components.tabs;

import java.util.function.Consumer;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.layouts.LayoutElement;

/** The layout 26.2 asks a tab for, over a tab written before it that lists and places its own widgets. */
public final class LegacyTabLayout implements Layout {

    private final Tab tab;
    private boolean removed;

    private LegacyTabLayout(Tab tab) {
        this.tab = tab;
    }

    /** {@code tab.getLayout()} for an old tab: a layout of the widgets the tab lists, where its doLayout put them. */
    public static Layout getLayout(Tab tab) {
        return new LegacyTabLayout(tab);
    }

    @Override
    public void visitChildren(Consumer<LayoutElement> visitor) {
        if (!removed) tab.visitChildren(visitor::accept);
    }

    @Override
    public void visitWidgets(Consumer<AbstractWidget> visitor) {
        if (!removed) tab.visitChildren(visitor);
    }

    // The tab keeps its widgets, so this layout only stops listing them, as an emptied layout would.
    @Override
    public void removeChildren() {
        removed = true;
    }

    // The bounds are the widgets' own; moving the layout moves every widget by the same step, as AbstractLayout does.
    @Override
    public void setX(int x) {
        int step = x - getX();
        visitWidgets(widget -> widget.setX(widget.getX() + step));
    }

    @Override
    public void setY(int y) {
        int step = y - getY();
        visitWidgets(widget -> widget.setY(widget.getY() + step));
    }

    @Override
    public int getX() {
        return bounds()[0];
    }

    @Override
    public int getY() {
        return bounds()[1];
    }

    @Override
    public int getWidth() {
        int[] bounds = bounds();
        return bounds[2] - bounds[0];
    }

    @Override
    public int getHeight() {
        int[] bounds = bounds();
        return bounds[3] - bounds[1];
    }

    /** Left, top, right and bottom of the widgets; all zero when the tab lists none. */
    private int[] bounds() {
        int[] bounds = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        visitWidgets(widget -> {
            bounds[0] = Math.min(bounds[0], widget.getX());
            bounds[1] = Math.min(bounds[1], widget.getY());
            bounds[2] = Math.max(bounds[2], widget.getX() + widget.getWidth());
            bounds[3] = Math.max(bounds[3], widget.getY() + widget.getHeight());
        });
        return bounds[0] == Integer.MAX_VALUE ? new int[4] : bounds;
    }
}
