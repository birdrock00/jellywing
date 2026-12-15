/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One page of catalog results (plan §3 PageResult). Pure JVM, immutable.
 * Mirrors apiclient ItemsResult (items + TotalRecordCount) plus the
 * StartIndex the caller asked for, so paging UI can tell "more pages exist".
 */
public final class PageResult<T> {

    private final List<T> items;
    private final int totalCount;
    private final int startIndex;

    public PageResult(List<T> items, int totalCount, int startIndex) {
        this.items = items == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(items));
        this.totalCount = totalCount;
        this.startIndex = startIndex;
    }

    public List<T> getItems() {
        return items;
    }

    /** Server-reported total record count (or items.size() when unknown). */
    public int getTotalCount() {
        return totalCount;
    }

    public int getStartIndex() {
        return startIndex;
    }

    public boolean hasNextPage() {
        return startIndex + items.size() < totalCount;
    }
}