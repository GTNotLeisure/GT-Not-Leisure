package com.science.gtnl.common.me;

import java.util.Iterator;

import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;

public interface MEItemView {

    /**
     * Scan on the grid thread. Finish reading before extracting, firing callbacks or changing the list.
     * Keep AE's own ordering for sorted inventories and other list implementations.
     */
    static Iterable<IAEItemStack> readOnly(IMEMonitor<IAEItemStack> monitor) {
        var items = monitor.getStorageList();
        return items instanceof MEItemView view && !items.isSorted() ? view::gtnl$readOnlyIterator : items;
    }

    Iterator<IAEItemStack> gtnl$readOnlyIterator();
}
