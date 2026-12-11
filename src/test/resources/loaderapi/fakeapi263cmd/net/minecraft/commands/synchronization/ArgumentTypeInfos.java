package net.minecraft.commands.synchronization;

import com.mojang.brigadier.arguments.ArgumentType;

public class ArgumentTypeInfos {
    // NeoForge's addition, which mods call while their argument infos register.
    public static synchronized <A extends ArgumentType<?>, T extends ArgumentTypeInfo.Template<A>,
            I extends ArgumentTypeInfo<A, T>> I registerByClass(Class<A> infoClass, I argumentTypeInfo) {
        throw new UnsupportedOperationException();
    }
    public static boolean isClassRecognized(Class<?> argumentClass) { throw new UnsupportedOperationException(); }
    public static <A extends ArgumentType<?>> ArgumentTypeInfo<A, ?> byClass(A argument) { throw new UnsupportedOperationException(); }
}
