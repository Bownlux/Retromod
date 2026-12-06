/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.fabricmc.fabric.api.client.rendering.v1.world;

import org.joml.Matrix4fc;

/** Compile-time stand-in for Fabric API 1.21.9 to 1.21.11's extraction context, with the two matrices 26.1 dropped; not packaged. */
public interface WorldExtractionContext {

    Matrix4fc viewMatrix();

    Matrix4fc cullProjectionMatrix();
}
