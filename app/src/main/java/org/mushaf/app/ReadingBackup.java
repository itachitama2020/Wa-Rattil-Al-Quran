package org.mushaf.app;

import android.content.SharedPreferences;
import org.json.JSONObject;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

final class ReadingBackup {
    private static final int SCHEMA = 1;
    private static final int MAX_BYTES = 1_500_000;
    private static final String[] CHAPTER_KEYS = {"last_chapter", "bookmark_chapter"};
    private static final String[] VERSE_KEYS = {"last_verse", "bookmark_verse"};

    private static final String[] DISPLAY_FLAGS = {"reader_borderless", "reader_fill_height", "night_reading",
        "keep_screen_on", "full_screen", "show_page_info", "show_divisions", "volume_turn", "vertical_turn", "accessible_text",
        "reminder_enabled", "backup_auto", "two_pages", "reader_split", "text_reading", "highlight_audio", "startup_sound", "glass_finish"};

    private static final String[] PLAN_NUMBERS = {"plan_first", "plan_end", "plan_next", "plan_days", "plan_weekdays"};

    private ReadingBackup() { }

    static byte[] export(SharedPreferences prefs) throws Exception {
        JSONObject json = new JSONObject();
        json.put("schema", SCHEMA);
        json.put("backup_auto", ReadingSnapshot.automatic(prefs));
        json.put("reminder_enabled", prefs.getBoolean("reminder_enabled",false));
        json.put("hafs_style", prefs.getString("hafs_style", "PRINT"));
        json.put("edition", prefs.getString("edition", "HAFS"));
        json.put("paper", prefs.getString("paper", "IVORY"));
        json.put("reversed_metals", prefs.getBoolean("reversed_metals", false));
        json.put("audio_speed_percent", prefs.getInt("audio_speed_percent", 100));
        json.put("audio_repeat", prefs.getInt("audio_repeat", 1));
        json.put("audio_rounds", prefs.getInt("audio_rounds", 1));
        json.put("audio_pause_seconds", prefs.getInt("audio_pause_seconds", 0));
        json.put("recent_limit", prefs.getInt("recent_limit", 10));
        json.put("reminder_surah", prefs.getInt("reminder_surah", 0));
        json.put("reminder_hour", prefs.getInt("reminder_hour", 20));
        json.put("reminder_minute", prefs.getInt("reminder_minute", 0));
        json.put("update_mode", prefs.getInt("update_mode", 1));
        if (prefs.contains("plan_first")) {
            for (String key : PLAN_NUMBERS) json.put(key, prefs.getInt(key, 0));
            json.put("plan_started", prefs.getLong("plan_started", java.time.LocalDate.now().toEpochDay()));
            json.put("plan_edition", prefs.getString("plan_edition", "HAFS"));
        } else {
            json.put("plan_first", 0);
        }
        json.put(SurahGroups.KEY, SurahGroups.encode(SurahGroups.read(prefs)));
        json.put(ReadingJournal.KEY, ReadingJournal.read(prefs));
        for (String key : DISPLAY_FLAGS) if (prefs.contains(key)) json.put(key, prefs.getBoolean(key, false));
        for (PrintIndex.Edition edition : PrintIndex.Edition.values()) {
            for (String prefix : new String[]{"read_page_", "mark_page_"}) {
                String key = prefix + edition.key;
                json.put(key, prefs.getInt(key, 0));
            }
        }
        for (String key : CHAPTER_KEYS) json.put(key, prefs.getInt(key, 0));
        for (String key : VERSE_KEYS) json.put(key, prefs.getInt(key, 1));
        return json.toString(2).getBytes(StandardCharsets.UTF_8);
    }

    static JSONObject parse(InputStream input, java.util.Map<PrintIndex.Edition, PrintIndex> indexes) throws Exception {
        JSONObject json = new JSONObject(new String(PrintIndex.readBytes(input, MAX_BYTES), StandardCharsets.UTF_8));
        if (checkedInteger(json, "schema", SCHEMA, SCHEMA) != SCHEMA) throw new IOException("Invalid backup version");
        PrintIndex.Edition.valueOf(json.getString("edition"));
        if (json.has("hafs_style") && (!(json.get("hafs_style") instanceof String style)
                || !("PRINT".equals(style) || "TAJWEED".equals(style) || "INK".equals(style))))
            throw new IOException("Invalid Hafs style");
        PrintedPage.Paper.valueOf(json.getString("paper"));
        if (json.has("reminder_surah")) {
            checkedInteger(json, "reminder_surah", 0, 114);
            checkedInteger(json, "reminder_hour", 0, 23);
            checkedInteger(json, "reminder_minute", 0, 59);
        }
        if (json.has("update_mode")) checkedInteger(json, "update_mode", 0, 2);
        if (json.has("audio_speed_percent")) {
            int speed = checkedInteger(json, "audio_speed_percent", 75, 125);
            if (speed % 25 != 0) throw new IOException("Invalid playback speed");
        }
        if (json.has("audio_repeat")) checkedInteger(json, "audio_repeat", 1, 3);
        if (!(json.get("reversed_metals") instanceof Boolean)) throw new IOException("Invalid theme");
        for (PrintIndex.Edition edition : PrintIndex.Edition.values()) {
            checkedInteger(json, "read_page_" + edition.key, 0, PrintIndex.PAGE_COUNT);
            checkedInteger(json, "mark_page_" + edition.key, 0, PrintIndex.PAGE_COUNT);
        }
        for (String key : CHAPTER_KEYS) checkedInteger(json, key, 0, Surahs.NAMES.length);
        for (String key : VERSE_KEYS) checkedInteger(json, key, 1, 286);
        if (json.has(SurahGroups.KEY)) SurahGroups.decode(json.getJSONArray(SurahGroups.KEY));
        if (json.has(ReadingJournal.KEY)) ReadingJournal.validate(json.getJSONObject(ReadingJournal.KEY), indexes);
        if (json.has("audio_rounds")) checkedInteger(json, "audio_rounds", 1, 3);
        if (json.has("audio_pause_seconds")) {
            int gap = checkedInteger(json, "audio_pause_seconds", 0, 10);
            if (gap != 0 && gap != 2 && gap != 5 && gap != 10) throw new IOException("Invalid pause");
        }
        if (json.has("recent_limit")) {
            int limit = checkedInteger(json, "recent_limit", 5, 50);
            if (limit != 5 && limit != 10 && limit != 20 && limit != 50) throw new IOException("Invalid history limit");
        }
        if (json.has("plan_first")) {
            int first = checkedInteger(json, "plan_first", 0, PrintIndex.PAGE_COUNT);
            if (first > 0) {
                int end = checkedInteger(json, "plan_end", first, PrintIndex.PAGE_COUNT);
                checkedInteger(json, "plan_next", first, end + 1);
                int days = checkedInteger(json, "plan_days", 1, end - first + 1);
                int mask = checkedInteger(json, "plan_weekdays", 1, 127);
                int started = checkedInteger(json, "plan_started", Integer.MIN_VALUE, Integer.MAX_VALUE);
                PrintIndex.Edition.valueOf(json.getString("plan_edition"));
                if (ReadingJournal.activeReadingDays(mask, days, started) == 0) throw new IOException("No reading days");
            }
        }
        for (String key : DISPLAY_FLAGS) {
            if (json.has(key) && !(json.get(key) instanceof Boolean)) throw new IOException("Invalid display option " + key);
        }
        return json;
    }

    private static int checkedInteger(JSONObject json, String key, int min, int max) throws Exception {
        Object value = json.get(key);
        if (!(value instanceof Integer integer) || integer < min || integer > max) {
            throw new IOException("Invalid backup field: " + key);
        }
        return integer;
    }

    static void restore(JSONObject json, SharedPreferences prefs) throws Exception {
        var changes = prefs.edit()
            .putString("edition", json.getString("edition"))
            .putString("paper", json.getString("paper"))
            .putBoolean("reversed_metals", json.getBoolean("reversed_metals"))
            .putInt("audio_speed_percent", json.optInt("audio_speed_percent", 100))
            .putInt("audio_repeat", json.optInt("audio_repeat", 1));
        for (PrintIndex.Edition edition : PrintIndex.Edition.values()) {
            for (String prefix : new String[]{"read_page_", "mark_page_"}) {
                String key = prefix + edition.key;
                changes.putInt(key, json.getInt(key));
            }
        }
        for (String key : new String[]{"audio_rounds", "audio_pause_seconds", "recent_limit"}) {
            if (json.has(key)) changes.putInt(key, json.getInt(key));
        }
        // Older backups omitted the plan entirely. Only an explicit empty plan clears it.
        if (json.has("plan_first")) {
            if (json.getInt("plan_first") == 0) {
                for (String key : PLAN_NUMBERS) changes.remove(key);
                changes.remove("plan_started").remove("plan_edition");
            } else {
                for (String key : PLAN_NUMBERS) changes.putInt(key, json.getInt(key));
                changes.putLong("plan_started", json.getLong("plan_started"));
                changes.putString("plan_edition", json.getString("plan_edition"));
            }
        }
        for (String key : CHAPTER_KEYS) changes.putInt(key, json.getInt(key));
        for (String key : VERSE_KEYS) changes.putInt(key, json.getInt(key));
        if (json.has(SurahGroups.KEY)) changes.putString(SurahGroups.KEY,
            SurahGroups.encode(SurahGroups.decode(json.getJSONArray(SurahGroups.KEY))).toString());
        if (json.has(ReadingJournal.KEY)) changes.putString(ReadingJournal.KEY, json.getJSONObject(ReadingJournal.KEY).toString());
        else changes.remove(ReadingJournal.KEY);
        for (String key : DISPLAY_FLAGS) {
            if (json.has(key)) changes.putBoolean(key, json.getBoolean(key));
            else if (!key.equals("backup_auto") && !key.equals("reminder_enabled")) changes.remove(key);
        }
        if (json.has("reminder_surah")) {
            int surah = json.getInt("reminder_surah");
            changes.putInt("reminder_surah",surah)
                .putString("reminder_title",surah == 0 ? "وقت قراءة المصحف" : "وقت قراءة سورة " + Surahs.NAMES[surah-1])
                .putInt("reminder_hour",json.getInt("reminder_hour"))
                .putInt("reminder_minute",json.getInt("reminder_minute"));
        }
        if (json.has("hafs_style")) changes.putString("hafs_style", json.getString("hafs_style"));
        if (json.has("update_mode")) changes.putInt("update_mode",json.getInt("update_mode"));
        if (!changes.commit()) throw new IOException("Reading preferences could not be saved");
    }
}
