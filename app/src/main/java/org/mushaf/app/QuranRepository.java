package org.mushaf.app;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class QuranRepository {
    record Verse(int surah, int number, String text) { }
    private final List<Verse> verses;

    QuranRepository(Context context) throws Exception {
        this(context.getAssets().open("quran.json"));
    }

    QuranRepository(InputStream source) throws Exception {
        try (InputStream input = source) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            JSONObject root = new JSONObject(output.toString(StandardCharsets.UTF_8.name()));
            JSONArray items = root.getJSONArray("ayahs");
            List<Verse> result = new ArrayList<>(items.length());
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.getJSONObject(i);
                String[] key = item.getString("verse_key").split(":");
                result.add(new Verse(Integer.parseInt(key[0]), Integer.parseInt(key[1]), item.getString("text")));
            }
            if (result.size() != 6236) throw new IllegalStateException("Unexpected Quran data size");
            verses = Collections.unmodifiableList(result);
        }
    }

    List<Verse> chapter(int chapter) {
        List<Verse> found = new ArrayList<>();
        for (Verse verse : verses) if (verse.surah() == chapter) found.add(verse);
        return found;
    }

    List<Verse> search(String query) {
        List<Verse> found = new ArrayList<>();
        String needle = normalize(query);
        if (needle.isEmpty()) return found;
        for (Verse verse : verses) if (normalize(verse.text()).contains(needle)) found.add(verse);
        return found;
    }

    static String normalize(String text) {
        return text.replaceAll("[\\u064B-\\u065F\\u0670\\u06D6-\\u06ED\\u0640]", "")
            .replace('ٱ', 'ا').replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').trim();
    }
}
