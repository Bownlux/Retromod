/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.render264;

import java.util.ArrayList;
import java.util.List;

/** The test game's meshes, renderer and recorders: views hold named quads, and a mutable mesh collects what is output to it. */
public final class FakeMeshes {
    /** The renderer {@code Renderer.get()} answers. */
    public static final Renderer RENDERER = new Renderer();

    private FakeMeshes() {}

    /** Makes a mutable mesh per call, as the renderer API's does. */
    public static final class Renderer implements FakeRenderer {
        public int made;

        @Override
        public FakeMutableMesh mutableMesh() {
            made++;
            return new Mutable(List.of());
        }
    }

    /** A view holding named quads, which it outputs to an emitter. */
    public static class View implements FakeMeshView {
        public final List<String> quads;

        public View(List<String> quads) {
            this.quads = new ArrayList<>(quads);
        }

        @Override
        public void outputTo(FakeQuadEmitter emitter) {
            ((Emitter) emitter).quads.addAll(quads);
        }
    }

    /** An immutable mesh. */
    public static final class Immutable extends View implements FakeMesh {
        public Immutable(List<String> quads) {
            super(quads);
        }
    }

    /** A mutable mesh: its emitter collects quads, and its immutable copy holds them. */
    public static final class Mutable extends View implements FakeMutableMesh {
        private final Emitter emitter = new Emitter();

        public Mutable(List<String> quads) {
            super(quads);
        }

        @Override
        public FakeQuadEmitter emitter() {
            return emitter;
        }

        @Override
        public FakeMesh immutableCopy() {
            return new Immutable(emitter.quads);
        }
    }

    /** Collects the quads output to it. */
    public static final class Emitter implements FakeQuadEmitter {
        public final List<String> quads = new ArrayList<>();
    }

    /** A quad that keeps the arguments of the last buffer call. */
    public static final class Quad implements FakeQuadView {
        public int overlay;
        public FakePoseStack.Pose pose;
        public FakeVertexOut consumer;

        @Override
        public void buffer(int overlay, FakePoseStack.Pose pose, FakeVertexOut consumer) {
            this.overlay = overlay;
            this.pose = pose;
            this.consumer = consumer;
        }
    }

    /** A collector that keeps the arguments of the last submitItem call. */
    public static final class Collector implements FakeCollector {
        public FakePoseStack poseStack;
        public int light;
        public int[] tintLayers;
        public FakeMesh mesh;
        public int calls;

        @Override
        public void submitItem(FakePoseStack poseStack, FakeDisplayContext displayContext, int light, int overlay, int outlineColor,
                int[] tintLayers, FakeItemQuads quads, FakeMesh mesh, FakeFoilType foilType) {
            this.poseStack = poseStack;
            this.light = light;
            this.tintLayers = tintLayers;
            this.mesh = mesh;
            calls++;
        }
    }

    /** A consumer the quad passes on. */
    public static final class Out implements FakeVertexOut {}

    /** A fluid render handler. */
    public static final class Handler implements FakeFluidHandler {
        @Override
        public String toString() {
            return "handler";
        }
    }
}
