/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.data;

/**
 * Browse identity for catalog screens (plan §3): kind + parentId + term +
 * sort, without the page cursor — a screen's stable identity across paging.
 * Pure JVM, immutable, value-equality.
 */
public final class LibraryNode {

    private final LibraryQuery.Kind kind;
    private final String parentId;
    private final String term;
    private final LibraryQuery.Sort sort;

    public LibraryNode(LibraryQuery.Kind kind, String parentId, String term, LibraryQuery.Sort sort) {
        this.kind = kind;
        this.parentId = parentId;
        this.term = term;
        this.sort = sort == null ? LibraryQuery.Sort.NAME : sort;
    }

    public LibraryQuery.Kind getKind() {
        return kind;
    }

    public String getParentId() {
        return parentId;
    }

    public String getTerm() {
        return term;
    }

    public LibraryQuery.Sort getSort() {
        return sort;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof LibraryNode)) return false;
        LibraryNode other = (LibraryNode) o;
        return kind == other.kind
                && eq(parentId, other.parentId)
                && eq(term, other.term)
                && sort == other.sort;
    }

    @Override
    public int hashCode() {
        int result = kind.hashCode();
        result = 31 * result + (parentId == null ? 0 : parentId.hashCode());
        result = 31 * result + (term == null ? 0 : term.hashCode());
        result = 31 * result + sort.hashCode();
        return result;
    }

    @Override
    public String toString() {
        return "LibraryNode(" + kind + ", parent=" + parentId + ", term=" + term + ", sort=" + sort + ")";
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
}