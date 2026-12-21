/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import java.util.Arrays;
import net.fabricmc.api.EnvType;
import net.fabricmc.fabric.api.renderer.v1.Renderer;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.mesh.MeshBuilder;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.loader.api.FabricLoader;

/** An old mod copies vanilla vertex data into a quad and back with the 1.20.1 renderer API, and sets its unit square. */
public final class Test124OldQuadVertexData implements Test {

    @Override
    public String description() {
        return "1.20.1 QuadEmitter.fromVanilla, QuadView.toVanilla and uvUnitSquare on the host's emitter";
    }

    @Override
    public TestResult run() {
        // The renderer API is client-only on 26.x; a server only proves the case links.
        if (FabricLoader.getInstance().getEnvironmentType() != EnvType.CLIENT) return TestResult.success();
        Renderer renderer = RendererAccess.INSTANCE.getRenderer();
        if (renderer == null) return TestResult.fail("no renderer");
        MeshBuilder builder = renderer.meshBuilder();
        QuadEmitter emitter = builder.getEmitter();
        int[] source = vanillaQuad();
        emitter.fromVanilla(source, 0);
        if (emitter.x(2) != 2f || emitter.y(2) != 2.5f) return TestResult.fail("positions read as " + emitter.x(2) + ", " + emitter.y(2));
        // Vanilla data holds ABGR colors and quads hold ARGB, so 0xFF332211 reads as 0xFF112233.
        if (emitter.color(0) != 0xFF112233) return TestResult.fail("color read as " + Integer.toHexString(emitter.color(0)));
        int[] target = new int[32];
        emitter.toVanilla(target, 0);
        for (int vertex = 0; vertex < 4; vertex++) {
            int[] wrote = Arrays.copyOfRange(target, vertex * 8, vertex * 8 + 7);
            int[] read = Arrays.copyOfRange(source, vertex * 8, vertex * 8 + 7);
            if (!Arrays.equals(wrote, read)) return TestResult.fail("vertex " + vertex + " wrote " + Arrays.toString(wrote));
        }
        emitter.uvUnitSquare();
        if (emitter.v(1) != 1f) return TestResult.fail("uvUnitSquare left v(1) at " + emitter.v(1));
        emitter.emit();
        return builder.build() != null ? TestResult.success() : TestResult.fail("the mesh did not build");
    }

    // Four vertices at (v, v + 0.5, 0) with ABGR color 0xFF332211, texture (v / 4, v / 4) and full light.
    private static int[] vanillaQuad() {
        int[] data = new int[32];
        for (int vertex = 0; vertex < 4; vertex++) {
            int at = vertex * 8;
            data[at] = Float.floatToRawIntBits(vertex);
            data[at + 1] = Float.floatToRawIntBits(vertex + 0.5f);
            data[at + 2] = Float.floatToRawIntBits(0f);
            data[at + 3] = 0xFF332211;
            data[at + 4] = Float.floatToRawIntBits(vertex / 4f);
            data[at + 5] = Float.floatToRawIntBits(vertex / 4f);
            data[at + 6] = 0xF000F0;
        }
        return data;
    }
}
