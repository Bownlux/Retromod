package net.minecraft.commands.suggestions;

public interface SerializableCustomSuggestion extends CustomSuggestion {
    Type<? extends SerializableCustomSuggestion> type();
    @Override default SerializableCustomSuggestion serializable() { return this; }
    static <A extends SerializableCustomSuggestion> Type<A> singletonType(A value) { return new Type<>(value); }

    // The host's type holds the codecs; one that names its single value is enough here.
    record Type<A extends SerializableCustomSuggestion>(A value) {}
}
