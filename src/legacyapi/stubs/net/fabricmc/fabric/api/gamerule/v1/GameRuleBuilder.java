// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.gamerule.v1;

public class GameRuleBuilder<T> {
    public static final class BooleanRuleBuilder extends GameRuleBuilder<Boolean> {}
    public abstract static class NumberRuleBuilder<T extends Number> extends GameRuleBuilder<T> {}
    public static final class IntegerRuleBuilder extends NumberRuleBuilder<Integer> {}
    public static final class DoubleRuleBuilder extends NumberRuleBuilder<Double> {}
    public static final class EnumRuleBuilder<E extends Enum<E>> extends GameRuleBuilder<E> {}
}
