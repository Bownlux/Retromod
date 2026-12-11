/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.model;

import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.MeshTransformer;
import net.minecraft.client.model.geom.builders.PartDefinition;

/** 26.3's baby model transform, which 26.4 replaced with separate baby models: it shrinks an old adult mesh into its baby. */
public final class LegacyBabyModelTransform implements MeshTransformer {

    // A baby head is drawn at this scale over the head scale it is built with, as 26.3 drew it.
    private static final float BABY_HEAD_SIZE = 1.5F;

    private final boolean scaleHead;
    private final float babyYHeadOffset;
    private final float babyZHeadOffset;
    private final float babyHeadScale;
    private final float babyBodyScale;
    private final float bodyYOffset;
    private final Set<String> headParts;

    public LegacyBabyModelTransform(Set<String> headParts) {
        this(false, 5.0F, 2.0F, headParts);
    }

    public LegacyBabyModelTransform(boolean scaleHead, float babyYHeadOffset, float babyZHeadOffset, Set<String> headParts) {
        this(scaleHead, babyYHeadOffset, babyZHeadOffset, 2.0F, 2.0F, 24.0F, headParts);
    }

    public LegacyBabyModelTransform(boolean scaleHead, float babyYHeadOffset, float babyZHeadOffset, float babyHeadScale,
            float babyBodyScale, float bodyYOffset, Set<String> headParts) {
        this.scaleHead = scaleHead;
        this.babyYHeadOffset = babyYHeadOffset;
        this.babyZHeadOffset = babyZHeadOffset;
        this.babyHeadScale = babyHeadScale;
        this.babyBodyScale = babyBodyScale;
        this.bodyYOffset = bodyYOffset;
        this.headParts = headParts;
    }

    /** A new mesh whose head parts move by the head offsets and whose other top parts drop by the body offset, each scaled down. */
    @Override
    public MeshDefinition apply(MeshDefinition adult) {
        float headScale = scaleHead ? BABY_HEAD_SIZE / babyHeadScale : 1.0F;
        float bodyScale = 1.0F / babyBodyScale;
        UnaryOperator<PartPose> head = pose -> pose.translated(0.0F, babyYHeadOffset, babyZHeadOffset).scaled(headScale);
        UnaryOperator<PartPose> body = pose -> pose.translated(0.0F, bodyYOffset, 0.0F).scaled(bodyScale);
        MeshDefinition baby = new MeshDefinition();
        for (Map.Entry<String, PartDefinition> part : adult.getRoot().getChildren()) {
            UnaryOperator<PartPose> move = headParts.contains(part.getKey()) ? head : body;
            baby.getRoot().addOrReplaceChild(part.getKey(), part.getValue().transformed(move));
        }
        return baby;
    }

    public boolean scaleHead() {
        return scaleHead;
    }

    public float babyYHeadOffset() {
        return babyYHeadOffset;
    }

    public float babyZHeadOffset() {
        return babyZHeadOffset;
    }

    public float babyHeadScale() {
        return babyHeadScale;
    }

    public float babyBodyScale() {
        return babyBodyScale;
    }

    public float bodyYOffset() {
        return bodyYOffset;
    }

    public Set<String> headParts() {
        return headParts;
    }
}
