/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.transfer;

import java.util.Iterator;
import java.util.NoSuchElementException;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;

/** Fabric API's old {@code SingleViewIterator}: an iterator over one storage view, which 1.20.2 removed. */
public final class LegacySingleViewIterator<T> implements Iterator<StorageView<T>> {

    private final StorageView<T> view;
    private boolean returned;

    private LegacySingleViewIterator(StorageView<T> view) {
        this.view = view;
    }

    /** Old {@code SingleViewIterator.create(view, transaction)}; iterators no longer close with a transaction. */
    public static <T> Iterator<StorageView<T>> create(StorageView<T> view, TransactionContext transaction) {
        return new LegacySingleViewIterator<>(view);
    }

    @Override
    public boolean hasNext() {
        return !returned;
    }

    @Override
    public StorageView<T> next() {
        if (returned) throw new NoSuchElementException();
        returned = true;
        return view;
    }

    /** The old close callback, which had nothing to release. */
    public void onClose(TransactionContext transaction, TransactionContext.Result result) {}
}
