// Compile-only stub of a 1.17 to 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.model.geom.builders;

import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import net.minecraft.client.model.geom.PartPose;

public class PartDefinition {
    private PartDefinition() {}
    public PartDefinition addOrReplaceChild(String name, PartDefinition child) { throw new UnsupportedOperationException(); }
    public Set<Map.Entry<String, PartDefinition>> getChildren() { throw new UnsupportedOperationException(); }
    public PartDefinition transformed(UnaryOperator<PartPose> transform) { throw new UnsupportedOperationException(); }
}
