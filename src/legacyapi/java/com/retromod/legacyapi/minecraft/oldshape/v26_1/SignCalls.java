/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.oldshape.v26_1;

import java.util.List;
import java.util.function.UnaryOperator;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;

/** 26.1 sign calls on 26.4, where front and back became a slot, line arrays became lists, and setters return copies. */
public final class SignCalls {

    private SignCalls() {}

    private static SignTextSlot slot(boolean front) {
        return front ? SignTextSlot.FRONT : SignTextSlot.BACK;
    }

    /** {@code new SignText()}: the empty text, which 26.1's constructor built. */
    public static SignText newSignText() {
        return SignText.EMPTY;
    }

    /** {@code new SignText(Component[], Component[], DyeColor, boolean)}. */
    public static SignText newSignText(Component[] messages, Component[] filtered, DyeColor color, boolean glowing) {
        return new SignText(List.of(messages), List.of(filtered), color, glowing);
    }

    /** {@code SignText.getMessage(int, boolean)}. */
    public static Component getMessage(SignText text, int line, boolean filtered) {
        return text.getMessages(filtered).get(line);
    }

    /** {@code SignText.getMessages(boolean)}, as the array 26.1 returned. */
    public static Component[] getMessages(SignText text, boolean filtered) {
        return text.getMessages(filtered).toArray(new Component[0]);
    }

    /** {@code SignText.setMessage(int, Component)}: 26.1 also returned a new text and left the old one alone. */
    public static SignText setMessage(SignText text, int line, Component message) {
        return text.asMutable().setLine(line, message).asImmutable();
    }

    /** {@code SignText.setMessage(int, Component, Component)}, with the filtered line too. */
    public static SignText setMessage(SignText text, int line, Component message, Component filtered) {
        return text.asMutable().setLine(line, message, filtered).asImmutable();
    }

    /** {@code SignText.setHasGlowingText(boolean)}, renamed. */
    public static SignText setHasGlowingText(SignText text, boolean glowing) {
        return text.withGlowingText(glowing);
    }

    /** {@code SignText.setColor(DyeColor)}, renamed. */
    public static SignText setColor(SignText text, DyeColor color) {
        return text.withColor(color);
    }

    /** {@code SignText.hasAnyClickCommands(Player)}. */
    public static boolean hasAnyClickCommands(SignText text, Player player) {
        return text.hasAnyClickCommands(player.isTextFilteringEnabled());
    }

    /** {@code SignText.hasMessage(Player)}: the player only chose filtered or plain lines. */
    public static boolean hasMessage(SignText text, Player player) {
        return text.hasMessage(player.isTextFilteringEnabled());
    }

    /** {@code SignBlockEntity.getFrontText()}, also named on a hanging sign. */
    public static SignText getFrontText(SignBlockEntity sign) {
        return sign.getText(SignTextSlot.FRONT);
    }

    /** {@code SignBlockEntity.getBackText()}, also named on a hanging sign. */
    public static SignText getBackText(SignBlockEntity sign) {
        return sign.getText(SignTextSlot.BACK);
    }

    /** {@code SignBlockEntity.getText(boolean)}. */
    public static SignText getText(SignBlockEntity sign, boolean front) {
        return sign.getText(slot(front));
    }

    /** {@code SignBlockEntity.isFacingFrontText(Player)}. */
    public static boolean isFacingFrontText(SignBlockEntity sign, Player player) {
        return sign.getSlotPlayerIsFacing(player) == SignTextSlot.FRONT;
    }

    /** {@code SignBlockEntity.setText(SignText, boolean)}, which always answers true. */
    public static boolean setText(SignBlockEntity sign, SignText text, boolean front) {
        // 26.4 no longer says whether the text changed; old callers used the answer only to decide on a block update.
        sign.setText(text, slot(front));
        return true;
    }

    /** {@code SignBlockEntity.updateText(UnaryOperator, boolean)}. */
    public static boolean updateText(SignBlockEntity sign, UnaryOperator<SignText> update, boolean front) {
        return sign.updateText(update, slot(front));
    }
}
