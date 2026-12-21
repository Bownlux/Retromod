// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.commands.suggestions;

public interface SerializableCustomSuggestion extends CustomSuggestion {
    Type<? extends SerializableCustomSuggestion> type();
    default SerializableCustomSuggestion serializable() { throw new UnsupportedOperationException(); }
    static <A extends SerializableCustomSuggestion> Type<A> singletonType(A value) { throw new UnsupportedOperationException(); }

    // A record of the suggestion's codecs on the host.
    final class Type<A extends SerializableCustomSuggestion> {
    }
}
