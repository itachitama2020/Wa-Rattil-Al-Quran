package org.mushaf.app;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/** Group membership is by chapter number, independent of the current edition. */
final class SurahGroups {
    static final String KEY="surah_groups";
    static final int MAX_GROUPS=250;
    record Group(String name,List<Integer> chapters) {}

    static List<Group> decode(JSONArray array) throws JSONException {
        if (array.length()>MAX_GROUPS) throw new JSONException("Too many groups");
        var groups=new ArrayList<Group>();
        var names=new java.util.HashSet<String>();
        for (int i=0;i<array.length();i++) {
            var obj=array.getJSONObject(i);
            if (!(obj.get("name") instanceof String title)) throw new JSONException("Invalid group");
            String name=title.trim();
            if (name.isEmpty() || name.length()>80 || !names.add(name)) throw new JSONException("Invalid name");
            var items=obj.getJSONArray("chapters");
            if (items.length()==0 || items.length()>114) throw new JSONException("Invalid chapter count");
            var chapters=new TreeSet<Integer>();
            for (int n=0;n<items.length();n++) {
                if (!(items.get(n) instanceof Integer surah) || surah<1 || surah>114 || !chapters.add(surah))
                    throw new JSONException("Invalid or repeated chapter");
            }
            groups.add(new Group(name,new ArrayList<>(chapters)));
        }
        return groups;
    }

    static JSONArray encode(List<Group> groups) throws JSONException {
        var result=new JSONArray();
        for (var group:groups) result.put(new JSONObject().put("name",group.name()).put("chapters",new JSONArray(group.chapters())));
        return result;
    }

    static List<Group> read(SharedPreferences prefs) throws JSONException {
        return decode(new JSONArray(prefs.getString(KEY,"[]")));
    }

    static void write(SharedPreferences prefs,List<Group> groups) throws JSONException {
        var encoded=encode(groups);
        decode(encoded);
        prefs.edit().putString(KEY,encoded.toString()).apply();
    }
}
