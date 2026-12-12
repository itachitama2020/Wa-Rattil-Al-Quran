package org.mushaf.app;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class PrintIndex {
    static final int PAGE_COUNT = 604;

    enum Edition {
        HAFS("hafs", "المدينة · حفص · ١٤٤١هـ"),
        WARSH("warsh", "المدينة · ورش");

        final String key;
        final String label;
        Edition(String key, String label) { this.key = key; this.label = label; }
        String folder() { return "mushaf/" + key + "/"; }
    }

    record Address(int surah, int verse) implements Comparable<Address> {
        @Override public int compareTo(Address other) {
            int chapter = Integer.compare(surah, other.surah);
            return chapter == 0 ? Integer.compare(verse, other.verse) : chapter;
        }
    }

    record Division(Address start, int page) { }

    record DivisionRange(int first, int last) { }

    private final Map<Address, Integer> firstPage = new HashMap<>();
    private final List<List<Address>> pageVerses = new ArrayList<>(PAGE_COUNT);

    PrintIndex(Context context, Edition edition) throws Exception {
        try (InputStream source = context.getAssets().open(edition.folder() + "index.json")) {
            JSONObject index = new JSONObject(new String(readBytes(source, 200_000), StandardCharsets.UTF_8));
            for (int page = 1; page <= PAGE_COUNT; page++) {
                JSONArray keys = index.getJSONArray(Integer.toString(page));
                List<Address> verses = new ArrayList<>();
                for (int i = 0; i < keys.length(); i++) {
                    String[] parts = keys.getString(i).split(":");
                    Address address = new Address(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
                    verses.add(address);
                    firstPage.putIfAbsent(address, page);
                }
                if (verses.isEmpty()) throw new IOException("Empty page " + page);
                pageVerses.add(java.util.Collections.unmodifiableList(verses));
            }
            for (int surah = 1; surah <= Surahs.NAMES.length; surah++) {
                if (!firstPage.containsKey(new Address(surah, 1))) throw new IOException("Missing surah " + surah);
            }
        }
    }

    List<Division> hafsDivisions(Context context, String asset, int count) throws Exception {
        try (InputStream source = context.getAssets().open(Edition.HAFS.folder() + asset)) {
            JSONArray starts = new JSONArray(new String(readBytes(source, 8192), StandardCharsets.UTF_8));
            if (starts.length() != count) throw new IOException("Invalid division index");
            List<Division> divisions = new ArrayList<>(starts.length());
            for (int i = 0; i < starts.length(); i++) {
                String[] parts = starts.getString(i).split(":");
                Address address = new Address(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
                int page = pageFor(address.surah(), address.verse());
                if (page == 0 || (i > 0 && address.compareTo(divisions.get(i - 1).start()) <= 0)) {
                    throw new IOException("Invalid division " + (i + 1));
                }
                divisions.add(new Division(address, page));
            }
            return java.util.Collections.unmodifiableList(divisions);
        }
    }

    DivisionRange divisionRange(int page, List<Division> divisions) {
        List<Address> addresses = verses(page);
        int first = divisionAt(addresses.get(0), divisions);
        int last = divisionAt(addresses.get(addresses.size() - 1), divisions);
        return new DivisionRange(first, last);
    }

    private int divisionAt(Address verse, List<Division> divisions) {
        int next = 1;
        while (next < divisions.size() && divisions.get(next).start().compareTo(verse) <= 0) next++;
        return next;
    }

    int pageFor(int surah, int verse) { return firstPage.getOrDefault(new Address(surah, verse), 0); }
    List<Address> verses(int page) { return pageVerses.get(page - 1); }

    static byte[] readBytes(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int count; (count = input.read(buffer)) != -1;) {
            if (output.size() + count > limit) throw new IOException("Mushaf asset too large");
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }
}
