/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every bundled-jar class pass that runs with the outer mod's libraries reads the bundled jar's own requirements. */
class NestedJarRequirementsWiringTest {

    private static final String TRANSFORMER = "com/retromod/core/RetromodTransformer";
    private static final String SCOPE = "requireLibrariesOfNestedJar";

    @Test
    @DisplayName("Fabric, Forge and NeoForge, CLI and AOT bundled-jar passes each open the bundled jar's own requirements")
    void everyNestedPassOpensTheScope() throws IOException {
        // Fabric on 26.1 and newer hosts links the outer mod's libraries again for each bundled jar.
        assertOpensScope("com.retromod.core.FabricModTransformer", "remapNestedJar");
        // Forge and NeoForge, in rewrite and in-place mode alike.
        assertOpensScope("com.retromod.core.ForgeModTransformer", "patchSingleJijJar");
        // The CLI batch and AOT run bundled jars inside the outer mod's library window.
        assertOpensScope("com.retromod.cli.RetromodCli", "transformNestedJarChecked");
        assertOpensScope("com.retromod.aot.AotCompiler", "transformNestedJarAot");
    }

    private static void assertOpensScope(String className, String methodName) throws IOException {
        Set<String> callers = new HashSet<>();
        new ClassReader(className).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String called,
                            String calledDescriptor, boolean isInterface) {
                        if (TRANSFORMER.equals(owner) && SCOPE.equals(called)) callers.add(name);
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);

        assertTrue(callers.contains(methodName), className + "." + methodName
                + " must check a bundled jar against the libraries its own metadata requires; callers: " + callers);
    }
}
