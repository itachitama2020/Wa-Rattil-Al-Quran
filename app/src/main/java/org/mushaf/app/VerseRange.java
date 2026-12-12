package org.mushaf.app;

import android.os.Bundle;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;

/** Inclusive printed range. A verse carried over to another folio has a single reveal bit. */
final class VerseRange {
    final int startPage, endPage;
    final List<PrintIndex.Address> keys;
    private final BitSet revealed = new BitSet();

    VerseRange(PrintIndex index, PrintIndex.Address a, PrintIndex.Address b) {
        var first = a.compareTo(b) <= 0 ? a : b;
        var last = a.compareTo(b) <= 0 ? b : a;
        startPage = index.pageFor(first.surah(), first.verse());
        int end = index.pageFor(last.surah(), last.verse());
        if (startPage < 1 || end < startPage) throw new IllegalArgumentException("Unknown verse");
        while (end < PrintIndex.PAGE_COUNT && index.verses(end + 1).contains(last)) end++;
        endPage = end;
        var list = new ArrayList<PrintIndex.Address>();
        for (int page = startPage; page <= endPage; page++) {
            for (var verse : index.verses(page)) {
                if (verse.compareTo(first) < 0 || verse.compareTo(last) > 0) continue;
                if (list.isEmpty() || !list.get(list.size()-1).equals(verse)) list.add(verse);
            }
        }
        keys = Collections.unmodifiableList(list);
    }

    boolean hidden(PrintIndex.Address key) {
        int position = Collections.binarySearch(keys, key);
        return position >= 0 && !revealed.get(position);
    }

    boolean reveal(PrintIndex.Address key) {
        if (key == null || !hidden(key)) return false;
        revealed.set(Collections.binarySearch(keys, key));
        return true;
    }

    void reset() { revealed.clear(); }
    int count() { return revealed.cardinality(); }
    int clamp(int page) { return Math.min(endPage, Math.max(startPage, page)); }

    String masks(List<PrintIndex.Address> page) {
        var result = new ArrayList<String>();
        for (var key : page) if (hidden(key)) result.add(key.surah() + ":" + key.verse());
        return String.join(",", result);
    }

    void save(Bundle out) {
        var first = keys.get(0);
        var last = keys.get(keys.size()-1);
        out.putIntArray("review_edges", new int[]{first.surah(),first.verse(),last.surah(),last.verse()});
        out.putLongArray("review_visible", revealed.toLongArray());
    }

    static VerseRange restore(Bundle state, PrintIndex index) {
        var edges = state.getIntArray("review_edges");
        if (edges == null || edges.length != 4) return null;
        if (index.pageFor(edges[0],edges[1]) == 0 || index.pageFor(edges[2],edges[3]) == 0) return null;
        var range = new VerseRange(index, new PrintIndex.Address(edges[0], edges[1]),
            new PrintIndex.Address(edges[2],edges[3]));
        var bits = state.getLongArray("review_visible");
        if (bits != null) range.revealed.or(BitSet.valueOf(bits).get(0, range.keys.size()));
        return range;
    }
}
