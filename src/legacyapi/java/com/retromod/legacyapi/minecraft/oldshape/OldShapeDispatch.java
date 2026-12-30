/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.oldshape;

import java.lang.invoke.CallSite;
import java.lang.invoke.ConstantCallSite;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Sends a relinked old instance call to the receiver's own override of the old member, else to Retromod's rebuilt member. */
public final class OldShapeDispatch extends ClassValue<MethodHandle> {

    private static final MethodHandle CHOOSE;

    static {
        try {
            CHOOSE = MethodHandles.lookup().findVirtual(OldShapeDispatch.class, "choose",
                    MethodType.methodType(MethodHandle.class, Object.class));
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private final String name;
    private final MethodType type;
    private final MethodHandle rebuilt;

    private OldShapeDispatch(String name, MethodType type, MethodHandle rebuilt) {
        this.name = name;
        this.type = type;
        this.rebuilt = rebuilt;
    }

    /** Links one call site: {@code type} is the old call's shape, receiver first, and {@code rebuilt} stands in for the old member. */
    public static CallSite bootstrap(MethodHandles.Lookup caller, String name, MethodType type, MethodHandle rebuilt) {
        OldShapeDispatch dispatch = new OldShapeDispatch(name, type, rebuilt.asType(type));
        // The chooser reads only the receiver, then the chosen handle runs with every argument.
        MethodHandle choose = CHOOSE.bindTo(dispatch).asType(MethodType.methodType(MethodHandle.class, type.parameterType(0)));
        choose = MethodHandles.dropArguments(choose, 1, type.dropParameterTypes(0, 1).parameterList());
        return new ConstantCallSite(MethodHandles.foldArguments(MethodHandles.exactInvoker(type), choose));
    }

    private MethodHandle choose(Object receiver) {
        return receiver == null ? rebuilt : get(receiver.getClass());
    }

    @Override
    protected MethodHandle computeValue(Class<?> receiver) {
        Class<?>[] parameters = type.dropParameterTypes(0, 1).parameterArray();
        try {
            // The first class below the game that declares the old member wins, as the old game's dispatch chose.
            for (Class<?> c = receiver; c != null && !isGame(c); c = c.getSuperclass()) {
                Method own = overriding(c, parameters);
                if (own != null) return handle(own);
            }
            // A mod interface can still supply the old member as a default method.
            for (Class<?> c = receiver; c != null; c = c.getSuperclass()) {
                Method fromInterface = defaultIn(c.getInterfaces(), parameters);
                if (fromInterface != null) return handle(fromInterface);
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unreadable) {
            // A receiver whose old shape cannot be read has no override Retromod can call.
        }
        return rebuilt;
    }

    /** The concrete public or protected instance method {@code c} declares with the old name, parameters and return type. */
    private Method overriding(Class<?> c, Class<?>[] parameters) {
        Method method;
        try {
            method = c.getDeclaredMethod(name, parameters);
        } catch (NoSuchMethodException none) {
            return null;
        }
        int modifiers = method.getModifiers();
        if (Modifier.isStatic(modifiers) || Modifier.isAbstract(modifiers)) return null;
        if (!Modifier.isPublic(modifiers) && !Modifier.isProtected(modifiers)) return null;
        return method.getReturnType() == type.returnType() ? method : null;
    }

    private Method defaultIn(Class<?>[] interfaces, Class<?>[] parameters) {
        for (Class<?> candidate : interfaces) {
            if (isGame(candidate)) continue;
            Method method = overriding(candidate, parameters);
            if (method != null && method.isDefault()) return method;
            method = defaultIn(candidate.getInterfaces(), parameters);
            if (method != null) return method;
        }
        return null;
    }

    private MethodHandle handle(Method method) throws IllegalAccessException {
        // A protected override in another package is still the one the old game called.
        method.setAccessible(true);
        return MethodHandles.lookup().unreflect(method).asType(type);
    }

    /** Game and JDK classes end the search: their old member is the one Retromod's rebuilt member replaces. */
    private static boolean isGame(Class<?> c) {
        String name = c.getName();
        return name.startsWith("net.minecraft.") || name.startsWith("com.mojang.") || name.startsWith("java.")
                || name.startsWith("javax.") || name.startsWith("jdk.") || name.startsWith("sun.");
    }
}
