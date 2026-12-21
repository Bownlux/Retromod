package com.mojang.serialization;

import java.util.function.Function;

/** Just enough of a result for the codecs the resource condition helpers use; an interface, as in DataFixerUpper. */
public interface DataResult<R> {
    static <R> DataResult<R> success(R result) { return new Outcome<>(result, null); }

    static <R> DataResult<R> error(String message) { return new Outcome<>(null, message); }

    <E extends Throwable> R getOrThrow(Function<String, E> exception) throws E;

    record Outcome<R>(R result, String error) implements DataResult<R> {
        @Override
        public <E extends Throwable> R getOrThrow(Function<String, E> exception) throws E {
            if (error != null) throw exception.apply(error);
            return result;
        }
    }
}
