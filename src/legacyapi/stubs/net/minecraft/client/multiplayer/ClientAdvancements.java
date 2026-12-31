// Compile-only stub of a 26.3 and 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.multiplayer;

import java.util.Map;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementProgress;

public class ClientAdvancements {
    public net.minecraft.advancements.AdvancementTree tree() { throw new UnsupportedOperationException(); }
    public Map<AdvancementHolder, AdvancementProgress> progress() { throw new UnsupportedOperationException(); }
    public void setListener(Listener listener) { throw new UnsupportedOperationException(); }

    public interface Listener {
        void onAdvancementsUpdated();
        void onAdvancementsCleared();
        void onSelectedTabChanged(AdvancementHolder tab);
    }
}
