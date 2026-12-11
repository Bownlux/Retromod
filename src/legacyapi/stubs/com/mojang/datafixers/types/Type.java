// Compile-only stub of a DataFixerUpper type on 26.1 to 26.4 hosts for src/legacyapi; never packaged.
package com.mojang.datafixers.types;

import com.mojang.datafixers.Typed;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Dynamic;

public abstract class Type<A> {
    public <T> DataResult<Pair<Typed<A>, T>> readTyped(Dynamic<T> input) { throw new UnsupportedOperationException(); }
}
