/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.synth;

import com.retromod.core.RedirectKey;
import com.retromod.core.RetromodTransformer;
import com.retromod.loaderapi.LoaderApiRegistration;
import com.retromod.loaderapi.fabric.v26.synth.SamBridgeSpec.Arg;
import com.retromod.loaderapi.fabric.v26.synth.SamBridgeSpec.ConvertedArg;
import com.retromod.loaderapi.fabric.v26.synth.SamBridgeSpec.HostArg;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * An old callback shape the host still serves through its own interface, renamed or reshaped.
 *
 * @param oldNames    names a mod may use for the type; any that differ from {@code hostName} are
 *                    redirected to it
 * @param hostName    the host interface
 * @param oldSam      the old method name, which mods implement and call
 * @param oldDesc     the old method descriptor, in 26.x names
 * @param hostSam     the host method name
 * @param hostDesc    the host method descriptor
 * @param args        for each old parameter, the host parameter it comes from, directly or through a
 *                    converter
 * @param bridgeName  internal name of the per-mod bridge interface
 * @param typedCall   the static helper a call to the old method goes to, receiver first, or null
 *                    when the host method takes the old arguments in order
 * @param result      the static method that turns the old result into the host's, or null when it is the same type
 * @param aliases     other names of the old method, with the same descriptor, that mods built for
 *                    another version implement and call
 */
public record HostSamSpec(List<String> oldNames, String hostName, String oldSam, String oldDesc,
        String hostSam, String hostDesc, List<Arg> args, String bridgeName, Target typedCall,
        SamBridgeSpec.Converter result, List<String> aliases) {

    /** A static method, as {@code owner.name(desc)}. */
    public record Target(String owner, String name, String desc) {}

    /** A spec whose old result is the host's. */
    public HostSamSpec(List<String> oldNames, String hostName, String oldSam, String oldDesc, String hostSam,
            String hostDesc, List<Arg> args, String bridgeName, Target typedCall) {
        this(oldNames, hostName, oldSam, oldDesc, hostSam, hostDesc, args, bridgeName, typedCall, null);
    }

    /** A spec whose old method has no other name. */
    public HostSamSpec(List<String> oldNames, String hostName, String oldSam, String oldDesc, String hostSam,
            String hostDesc, List<Arg> args, String bridgeName, Target typedCall, SamBridgeSpec.Converter result) {
        this(oldNames, hostName, oldSam, oldDesc, hostSam, hostDesc, args, bridgeName, typedCall, result, List.of());
    }

    public HostSamSpec {
        oldNames = List.copyOf(oldNames);
        args = List.copyOf(args);
        aliases = aliases == null ? List.of() : List.copyOf(aliases);
        Objects.requireNonNull(hostName, "hostName");
        if (args.stream().anyMatch(arg -> !(arg instanceof HostArg) && !(arg instanceof ConvertedArg))) {
            throw new IllegalArgumentException(bridgeName + ": every old argument must come from a "
                    + "host argument, directly or through a converter");
        }
        // The compact constructor reads its parameters; the fields are not assigned yet.
        if (!oldDesc.equals(hostDesc) && typedCall == null) {
            throw new IllegalArgumentException(bridgeName + ": the host method takes other arguments, "
                    + "so a typed call needs a helper");
        }
        // An alias is built as the bridge, which only a reshaped callback has.
        if (!aliases.isEmpty() && (oldDesc.equals(hostDesc) || aliases.contains(oldSam))) {
            throw new IllegalArgumentException(bridgeName + ": aliases need a reshaped callback and a name "
                    + "other than " + oldSam);
        }
    }

    /** This spec with {@code names} as other names of the old method. */
    public HostSamSpec withAliases(String... names) {
        return new HostSamSpec(oldNames, hostName, oldSam, oldDesc, hostSam, hostDesc, args, bridgeName, typedCall,
                result, List.of(names));
    }

    /** Whether the host method takes the old arguments unchanged. */
    public boolean sameShape() {
        return oldDesc.equals(hostDesc);
    }

    /** The per-mod wrap class for lambdas of a reshaped callback. */
    public String wrapName() {
        return bridgeName + "Wrap";
    }

    /** The per-mod bridge interface: the old method stays abstract and the host method calls it. */
    public byte[] generateBridge() {
        byte[] bridge = new SamBridgeSpec(bridgeName, List.of(hostName), oldSam, oldDesc, hostSam, hostDesc,
                args, resultMode(), result).generate();
        return aliases.isEmpty() ? bridge : withAliasDefaults(bridge);
    }

    /** Adds a default for each alias that calls the old method, so a class or caller that uses either name reaches it. */
    private byte[] withAliasDefaults(byte[] bridge) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        new ClassReader(bridge).accept(new ClassVisitor(Opcodes.ASM9, cw) {
            @Override
            public void visitEnd() {
                for (String alias : aliases) aliasDefault(cv, alias);
                super.visitEnd();
            }
        }, 0);
        return cw.toByteArray();
    }

    private void aliasDefault(ClassVisitor cv, String alias) {
        Type[] params = Type.getArgumentTypes(oldDesc);
        int[] slots = SynthBytecode.slots(params, 1);
        MethodVisitor mv = cv.visitMethod(Opcodes.ACC_PUBLIC, alias, oldDesc, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        for (int i = 0; i < params.length; i++) mv.visitVarInsn(params[i].getOpcode(Opcodes.ILOAD), slots[i]);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, bridgeName, oldSam, oldDesc, true);
        mv.visitInsn(Type.getReturnType(oldDesc).getOpcode(Opcodes.IRETURN));
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** How the bridge returns: converted, the host's default where the old method returned nothing, or as is. */
    private SamBridgeSpec.Result resultMode() {
        if (result != null) return SamBridgeSpec.Result.CONVERTED;
        return gainsResult() ? SamBridgeSpec.Result.DEFAULT : SamBridgeSpec.Result.SAME;
    }

    /** Whether the old method returned nothing and the host method returns a value. */
    private boolean gainsResult() {
        return Type.getReturnType(oldDesc).getSort() == Type.VOID
                && Type.getReturnType(hostDesc).getSort() != Type.VOID;
    }

    /**
     * A class whose {@code wrap} returns its bridge argument typed as the host interface, so a
     * lambda built as the bridge stays the host type wherever the mod stores it.
     */
    public byte[] generateWrap() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, wrapName(), null,
                "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "wrap", wrapDesc(), null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private String wrapDesc() {
        return "(L" + bridgeName + ";)L" + hostName + ";";
    }

    /** Registers the spec. */
    public void register(LoaderApiRegistration registration) {
        Set<String> names = new LinkedHashSet<>(oldNames);
        names.add(hostName);

        // Every claim comes first: a type claim clears all registrations keyed on the type, and a
        // method claim clears the lambda adapter on the same key.
        for (String name : names) registration.claim(RedirectKey.type(name));
        for (String name : names) registration.claim(RedirectKey.method(name, oldSam, oldDesc));
        for (String name : names) {
            for (String alias : aliases) registration.claim(RedirectKey.method(name, alias, oldDesc));
        }
        registerOn(registration.transformer(), registration::registerPerModSynthetic);
    }

    /** Registers the spec outside the loader API runtime, for a callback every build must bridge. */
    public void registerAlwaysOn(RetromodTransformer transformer) {
        registerOn(transformer, transformer::registerSyntheticClass);
    }

    private void registerOn(RetromodTransformer transformer, java.util.function.BiConsumer<String, byte[]> perModSynthetic) {
        Set<String> names = new LinkedHashSet<>(oldNames);
        names.add(hostName);
        perModSynthetic.accept(bridgeName, generateBridge());
        if (!sameShape()) perModSynthetic.accept(wrapName(), generateWrap());

        // Every mod names the host type, so a library and its caller agree on it.
        for (String name : oldNames) {
            if (!name.equals(hostName)) transformer.registerClassRedirect(name, hostName);
        }
        // Classes and mod interfaces that implement the old shape implement the bridge instead.
        for (String name : names) transformer.registerInterfaceReplacement(name, bridgeName);

        for (String name : names) {
            // Typed calls go to the host method, or to a helper that supplies what the host adds.
            if (typedCall == null) {
                transformer.registerMethodRedirect(name, oldSam, oldDesc, hostName, hostSam, hostDesc);
            } else {
                transformer.registerMethodRedirect(name, oldSam, oldDesc, typedCall.owner(),
                        typedCall.name(), typedCall.desc(), true);
            }
            // A rename keeps a lambda on the host type; a reshape builds it as the bridge.
            if (sameShape()) {
                transformer.registerLambdaSamRetype(name, oldSam, oldDesc, hostSam, hostDesc);
            } else {
                transformer.registerLambdaAdapter(name, oldSam, oldDesc, new RetromodTransformer.LambdaAdapter(
                        bridgeName, oldSam, oldDesc, wrapName(), "wrap", wrapDesc()));
            }
        }

        // Each class gets its own host method, which wins over two jars' bridge defaults. A converted result, a
        // converted argument or a gained result has no such method yet, so its classes take the bridge's default.
        if (result == null && !gainsResult() && args.stream().allMatch(arg -> arg instanceof HostArg)) {
            transformer.registerImplementedMethodBridge(bridgeName, hostSam, hostDesc, oldSam, oldDesc,
                    sameShape() ? null : sources());
        }
        registerAliases(transformer, names);
    }

    /** Sends each alias where the old method goes: lambdas are built as the bridge and typed calls reach the helper. */
    private void registerAliases(RetromodTransformer transformer, Set<String> names) {
        for (String alias : aliases) {
            for (String name : names) {
                transformer.registerMethodRedirect(name, alias, oldDesc, typedCall.owner(), typedCall.name(),
                        typedCall.desc(), true);
                transformer.registerLambdaAdapter(name, alias, oldDesc, new RetromodTransformer.LambdaAdapter(
                        bridgeName, oldSam, oldDesc, wrapName(), "wrap", wrapDesc()));
            }
            // A class that declares only the alias gets the old method, which calls it through the bridge's default.
            transformer.registerImplementedMethodBridge(bridgeName, oldSam, oldDesc, alias, oldDesc);
        }
    }

    /** For each old parameter, the index of the host parameter passed to it. */
    private List<Integer> sources() {
        List<Integer> sources = new ArrayList<>();
        for (Arg arg : args) sources.add(((HostArg) arg).index());
        if (sources.size() != Type.getArgumentTypes(oldDesc).length) {
            throw new IllegalStateException(bridgeName + ": one source per old parameter expected");
        }
        return sources;
    }
}
