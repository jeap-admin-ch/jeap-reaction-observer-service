package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import java.util.List;

/**
 * Paging over the entries of a tool result.
 */
final class ResultPage {

    private ResultPage() {
    }

    /**
     * The offset of the next page, or null if this is the last page. There is no next page after an empty page, so
     * a caller following it can never loop forever.
     */
    static Long nextOffset(int pageSize, long total, long offset) {
        long end = offset + pageSize;
        return pageSize > 0 && end < total ? end : null;
    }

    /** The entries of the page starting at {@code offset}. */
    static <T> List<T> slice(List<T> all, long offset, int limit) {
        return all.stream().skip(offset).limit(limit).toList();
    }
}
