/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.loaderapi.fabric.v26.HostLink.Member;

import java.lang.invoke.MethodHandle;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** Calls on host members and listeners on host Fabric API events, for the v0 and v1 module helpers. */
public final class HostEvents {

    public static final String EVENT = "net/fabricmc/fabric/api/event/Event";
    private static final Member REGISTER = Member.virtual(EVENT, "register", "(Ljava/lang/Object;)V");

    /** What a listener does with the arguments the host passes it. */
    @FunctionalInterface
    public interface Listener {
        Object run(Object[] args) throws Throwable;
    }

    private HostEvents() {}

    /** Registers {@code listener} as a {@code callbackType} on the event in {@code owner.field}. */
    public static void listen(String owner, String field, String callbackType, String label, Listener listener) {
        Object event = call(new Member(owner, field, "L" + EVENT + ";", true));
        call(REGISTER, event, proxy(callbackType, label, listener));
    }

    /** Calls a host member, rethrowing what it threw as an unchecked exception. */
    public static Object call(Member member, Object... args) {
        MethodHandle handle = HostLink.require(member);
        try {
            // Fixed arity, so an array passed to a varargs member is not wrapped in another array.
            return handle.asFixedArity().invokeWithArguments(args);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException(member.owner() + "." + member.name() + " failed", e);
        }
    }

    /** A host callback whose single abstract method runs {@code listener}. */
    private static Object proxy(String callbackType, String label, Listener listener) {
        Class<?> type = HostLink.type(callbackType).orElseThrow(() -> new IllegalStateException(
                "This Minecraft host has no " + callbackType + ". The loader API runtime cannot bridge this call here."));
        InvocationHandler handler = (proxy, method, args) -> {
            if (method.getDeclaringClass() != Object.class && !method.isDefault()) return listener.run(args);
            return objectMethodOrDefault(proxy, method, args, label);
        };
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler);
    }

    /** Object methods by identity, and the host interface's own default for anything else. */
    private static Object objectMethodOrDefault(Object proxy, Method method, Object[] args, String label)
            throws Throwable {
        boolean noArgs = method.getParameterCount() == 0;
        if (method.getName().equals("equals") && method.getParameterCount() == 1) return proxy == args[0];
        if (method.getName().equals("hashCode") && noArgs) return System.identityHashCode(proxy);
        if (method.getName().equals("toString") && noArgs) return label;
        return InvocationHandler.invokeDefault(proxy, method, args);
    }
}
