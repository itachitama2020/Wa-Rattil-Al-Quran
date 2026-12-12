package org.mushaf.app;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

final class ReadingJournal {
    static final String KEY = "reading_journal";
    static final int NOTE_LIMIT = 1000;
    private static final int ENTRY_LIMIT = 120;
    private final SharedPreferences preferences;

    enum Shelf { RECENT, BOOKMARKS, NOTES }
    record Place(PrintIndex.Edition edition, int page, PrintIndex.Address verse, boolean chapterNote) {
        Place(PrintIndex.Edition edition,int page,PrintIndex.Address verse) { this(edition,page,verse,false); }
    }
    record Entry(Place place, String note) { }

    ReadingJournal(SharedPreferences preferences) { this.preferences = preferences; }

    static JSONObject read(SharedPreferences preferences) {
        try { return new JSONObject(preferences.getString(KEY, "{}")); }
        catch (JSONException | ClassCastException ignored) { return new JSONObject(); }
    }

    List<Entry> entries(Shelf shelf) {
        JSONArray entries = read(preferences).optJSONArray(shelf.name());
        return entries == null ? new ArrayList<>() : decode(entries);
    }

    boolean save(Shelf shelf, Place place, String note, int maximum) {
        if (note.length() > NOTE_LIMIT) throw new IllegalArgumentException();
        List<Entry> entries = entries(shelf);
        entries.removeIf(entry -> entry.place().equals(place));
        if (shelf!=Shelf.RECENT && entries.size()>=Math.min(ENTRY_LIMIT,maximum)) return false;
        entries.add(0, new Entry(place, note));
        write(shelf, entries.subList(0, Math.min(entries.size(), Math.min(ENTRY_LIMIT, maximum))));
        return true;
    }

    void remove(Shelf shelf, Place place) {
        List<Entry> entries = entries(shelf);
        entries.removeIf(entry -> entry.place().equals(place));
        write(shelf, entries);
    }

    private void write(Shelf shelf, List<Entry> entries) {
        JSONArray encoded = new JSONArray();
        try {
            for (Entry entry : entries) {
                Place place = entry.place();
                var row = new JSONObject().put("edition", place.edition().name()).put("page", place.page());
                if (place.verse() != null) row.put("surah", place.verse().surah()).put("ayah", place.verse().verse());
                if (place.chapterNote()) row.put("chapterNote",true);
                if (!entry.note().isEmpty()) row.put("note", entry.note());
                encoded.put(row);
            }
            preferences.edit().putString(KEY, read(preferences).put(shelf.name(), encoded).toString()).apply();
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static int activeReadingDays(int mask, int duration, long start) {
        var date = java.time.LocalDate.ofEpochDay(start);
        int days = 0;
        for (int i = 0; i < duration; i++) {
            int day = date.plusDays(i).getDayOfWeek().getValue() - 1;
            if ((mask & (1 << day)) != 0) days++;
        }
        return days;
    }

    static void validate(JSONObject journal, java.util.Map<PrintIndex.Edition, PrintIndex> indexes) throws JSONException {
        for (Shelf shelf : Shelf.values()) {
            if (!journal.has(shelf.name())) continue;
            JSONArray rows = journal.getJSONArray(shelf.name());
            var entries = decode(rows);
            if (rows.length() > ENTRY_LIMIT || entries.size() != rows.length()) {
                throw new JSONException("Invalid reading journal");
            }
            for (Entry entry : entries) {
                Place place = entry.place();
                if (place.chapterNote() && (shelf!=Shelf.NOTES || place.verse()==null ||
                        place.verse().verse()!=1 || indexes.get(place.edition()).pageFor(place.verse().surah(),1)!=place.page()))
                    throw new JSONException("Invalid chapter note");
                if (place.verse() != null && !indexes.get(place.edition()).verses(place.page()).contains(place.verse())) {
                    throw new JSONException("Verse outside the selected edition page");
                }
            }
        }
    }

    private static List<Entry> decode(JSONArray rows) {
        List<Entry> entries = new ArrayList<>();
        for (int i = 0; i < Math.min(rows.length(), ENTRY_LIMIT); i++) {
            try {
                var row = rows.getJSONObject(i);
                var edition = PrintIndex.Edition.valueOf(row.getString("edition"));
                int page = row.getInt("page");
                String note = row.optString("note");
                if (page < 1 || page > PrintIndex.PAGE_COUNT || note.length() > NOTE_LIMIT) continue;
                PrintIndex.Address verse = null;
                if (row.has("surah") || row.has("ayah")) {
                    int surah = row.getInt("surah"), ayah = row.getInt("ayah");
                    if (surah < 1 || surah > Surahs.NAMES.length || ayah < 1 || ayah > 286) continue;
                    verse = new PrintIndex.Address(surah, ayah);
                }
                if (row.has("chapterNote") && !(row.get("chapterNote") instanceof Boolean)) continue;
                entries.add(new Entry(new Place(edition, page, verse,row.optBoolean("chapterNote",false)), note));
            } catch (JSONException | IllegalArgumentException ignored) {
                // A damaged entry does not prevent opening the remaining local entries.
            }
        }
        return entries;
    }
}
