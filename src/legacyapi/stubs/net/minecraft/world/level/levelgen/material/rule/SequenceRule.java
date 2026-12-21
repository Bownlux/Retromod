// Compile-only stub of a 26.3 and 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.levelgen.material.rule;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.levelgen.material.MaterialRuleContext;

public record SequenceRule(java.util.List<MaterialRule> sequence) implements MaterialRule {
    public RuleEvaluator compile(MaterialRuleContext context) { throw new UnsupportedOperationException(); }
    @SuppressWarnings("rawtypes") public MapCodec codec() { throw new UnsupportedOperationException(); }
}
