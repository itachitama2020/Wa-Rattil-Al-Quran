package org.mushaf.app;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.annotation.Config;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, qualifiers = "ar-rIQ-w360dp-h800dp")
public class RobolectricCheck {
    @Before public void installAssets() throws Exception {
        Path root = Path.of("app/src/main/assets");
        Path archive = Path.of("build-check/mushaf-test-assets.zip");
        String[] names = {"artwork-fit.js", "quran.json", "mushaf/hafs/index.json", "mushaf/hafs/juz.json", "mushaf/hafs/hizb.json",
            "mushaf/hafs/001.svg", "mushaf/hafs/002.svg", "mushaf/hafs/042.svg",
            "mushaf/warsh/index.json", "mushaf/warsh/001.svg", "mushaf/warsh/002.svg",
            "mushaf/hafs/sample.png", "mushaf/warsh/sample.png"};
        try (var output = new ZipOutputStream(Files.newOutputStream(archive))) {
            for (String name : names) {
                output.putNextEntry(new ZipEntry("assets/" + name));
                Files.copy(root.resolve(name), output);
                output.closeEntry();
            }
        }
        Object assets = RuntimeEnvironment.getApplication().getAssets();
        int cookie = (Integer) assets.getClass().getMethod("addAssetPath", String.class)
            .invoke(assets, archive.toAbsolutePath().toString());
        Assert.assertNotEquals(0, cookie);
    }

    @Test public void verifiesEditionSpecificPageMappingAndRealArtwork() throws Exception {
        var context = RuntimeEnvironment.getApplication();
        var hafs = new PrintIndex(context, PrintIndex.Edition.HAFS);
        var warsh = new PrintIndex(context, PrintIndex.Edition.WARSH);
        Assert.assertEquals(42, hafs.pageFor(2, 255));
        Assert.assertEquals(604, warsh.pageFor(114, 1));
        Assert.assertNotEquals(hafs.verses(42), warsh.verses(42));
        Assert.assertEquals(604, hafs.pageFor(112, 1));
        var juz = hafs.hafsDivisions(context, "juz.json", 30);
        var hizb = hafs.hafsDivisions(context, "hizb.json", 60);
        Assert.assertEquals(30, juz.size());
        Assert.assertEquals(60, hizb.size());
        Assert.assertEquals(new PrintIndex.DivisionRange(3, 4), hafs.divisionRange(62, juz));
        Assert.assertEquals(new PrintIndex.DivisionRange(6, 7), hafs.divisionRange(62, hizb));
        Assert.assertTrue(warsh.verses(86).contains(new PrintIndex.Address(4, 44)));
        Assert.assertTrue(new PageArtwork(context).load(PrintIndex.Edition.HAFS, 42, hafs.verses(42)).length > 100_000);
        Assert.assertThrows(java.io.IOException.class, () ->
            new PageArtwork(context).load(PrintIndex.Edition.HAFS, 42, warsh.verses(42)));
    }

    @Test public void inclusiveRangeAcrossPrintsAndRotation() throws Exception {
        var context = RuntimeEnvironment.getApplication();
        var hafs = new PrintIndex(context, PrintIndex.Edition.HAFS);
        var warsh = new PrintIndex(context, PrintIndex.Edition.WARSH);
        var first = new PrintIndex.Address(1,1);
        var last = new PrintIndex.Address(114,6);
        var all = new VerseRange(hafs, last, first);
        Assert.assertEquals(6236, all.keys.size());
        Assert.assertEquals(604, all.endPage);
        Assert.assertEquals(new PrintIndex.Address(2,1), all.keys.get(7));
        Assert.assertTrue(all.reveal(first));
        Assert.assertFalse(all.reveal(first));
        Assert.assertTrue(all.reveal(last));
        Bundle state = new Bundle();
        all.save(state);
        var restored = VerseRange.restore(state, hafs);
        Assert.assertEquals(2, restored.count());
        Assert.assertFalse(restored.hidden(last));
        Assert.assertTrue(restored.hidden(new PrintIndex.Address(2,255)));
        var key = new PrintIndex.Address(4,44);
        var shared = new VerseRange(warsh,key,key);
        Assert.assertEquals(85, shared.startPage);
        Assert.assertEquals(86, shared.endPage);
        Assert.assertEquals(1, shared.keys.size());
        Assert.assertEquals("4:44", shared.masks(warsh.verses(86)));
        shared.reveal(key);
        Assert.assertEquals("", shared.masks(warsh.verses(85)));
        Assert.assertEquals("", shared.masks(warsh.verses(86)));
        shared.reset();
        Assert.assertTrue(shared.hidden(key));
        Assert.assertFalse(shared.reveal(first));
    }

    @Test public void textReviewAndCrossPageSelection() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            var activity = controller.get();
            var root = activity.findViewById(android.R.id.content);
            var prefs = activity.getSharedPreferences("reading", Context.MODE_PRIVATE);
            prefs.edit().putBoolean("text_reading",true).putInt("read_page_hafs",1).apply();
            label(root, "متابعة القراءة").performClick();
            var frame = find(root, ReaderFrame.class);
            frame.performLongClick();
            clickOption(6);
            label(ShadowAlertDialog.getLatestAlertDialog().getWindow().getDecorView(),"بدء التحديد").performClick();
            swipe(find(root,ReaderFrame.class),70,150,240,150);
            find(root,ReaderFrame.class).performLongClick();
            clickOption(1);
            clickOption(0);
            Assert.assertNotNull(label(root, "مراجعة · ٠ من ٣"));
            var key = new PrintIndex.Address(1,7);
            android.widget.TextView last = root.findViewWithTag(key);
            Assert.assertTrue(last.getText().toString().startsWith("إظهار"));
            last.performClick();
            Assert.assertFalse(last.getText().toString().startsWith("إظهار"));
            Assert.assertNotNull(label(root,"مراجعة · ١ من ٣"));
            swipe(find(root,ReaderFrame.class),70,150,240,150);
            var next = new PrintIndex.Address(2,1);
            Assert.assertTrue(((android.widget.TextView)root.findViewWithTag(next)).getText().toString().startsWith("إظهار"));
            Assert.assertFalse(((android.widget.TextView)root.findViewWithTag(new PrintIndex.Address(2,3))).getText().toString().startsWith("إظهار"));
            swipe(find(root,ReaderFrame.class),240,150,70,150);
            Assert.assertFalse(((android.widget.TextView)root.findViewWithTag(key)).getText().toString().startsWith("إظهار"));
            label(root,"إخفاء الكل").performClick();
            Assert.assertTrue(((android.widget.TextView)root.findViewWithTag(key)).getText().toString().startsWith("إظهار"));
            label(root,"إنهاء").performClick();
            find(root,ReaderFrame.class).performLongClick();
            clickOption(1);
            described(ShadowAlertDialog.getLatestAlertDialog().getWindow().getDecorView(),"اختبار الحفظ").performClick();
            Assert.assertNotNull(label(root,"مراجعة · ٠ من ٧"));
        }
    }

    @Test public void flipsMetalsKeepsPaperAndRestoresEditionBookmark() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            View root = activity.findViewById(android.R.id.content);
            Assert.assertArrayEquals(GoldTheme.GOLD, colors(label(root, "متابعة القراءة")));
            described(root, "المزيد").performClick();
            clickOption("عكس المعادن");
            Assert.assertArrayEquals(GoldTheme.SILVER, colors(label(root, "متابعة القراءة")));
            described(root, "المزيد").performClick();
            clickOption("الطبعة");
            clickOption(1);
            label(root, "متابعة القراءة").performClick();
            ReaderFrame frame = find(root, ReaderFrame.class);
            Assert.assertTrue(frame.getContentDescription().toString().contains("الصفحة 1 "));
            Assert.assertNull(find(frame, android.widget.Button.class));
            swipe(frame, 120, 150, 120, 150);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(310));
            described(ShadowAlertDialog.getLatestAlertDialog().getWindow().getDecorView(), "أخضر هادئ").performClick();
            swipe(frame, 70, 150, 240, 150);
            ReaderFrame turned = find(root, ReaderFrame.class);
            Assert.assertTrue(turned.getContentDescription().toString().contains("الصفحة 2 "));
            Assert.assertNull(find(turned, android.widget.Button.class));
            turned.performClick();
            clickOption("حفظ علامة");
            Bundle state = new Bundle();
            controller.saveInstanceState(state);
            var prefs = activity.getSharedPreferences("reading", Context.MODE_PRIVATE);
            Assert.assertEquals("SAGE", prefs.getString("paper", null));
            Assert.assertEquals("WARSH", prefs.getString("edition", null));
            Assert.assertEquals(2, prefs.getInt("mark_page_warsh", 0));
            Assert.assertFalse(prefs.contains("mark_page_hafs"));
            Assert.assertTrue(prefs.getBoolean("reversed_metals", false));
            var resumed = Robolectric.buildActivity(MainActivity.class).setup(state);
            var restored = find(resumed.get().findViewById(android.R.id.content), ReaderFrame.class);
            Assert.assertTrue(restored.getContentDescription().toString().contains("الصفحة 2 "));
            resumed.pause().stop().destroy();
        }
    }

    @Test public void homeIndexFindsChapterAndOpensSelectedPart() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            var activity = controller.get();
            var root = activity.findViewById(android.R.id.content);
            Assert.assertTrue(label(root, "السور").isSelected());
            var filter = find(root, EditText.class);
            var chapters = find(root, ListView.class);
            Assert.assertEquals(114, chapters.getCount());
            filter.setText("ال عمران");
            Assert.assertEquals(1, chapters.getCount());
            Assert.assertEquals("سورة آل عمران", ((HomeIndex.Entry) chapters.getItemAtPosition(0)).title());
            filter.setText("١١٤");
            Assert.assertEquals(1, chapters.getCount());
            Assert.assertEquals("سورة الناس", ((HomeIndex.Entry) chapters.getItemAtPosition(0)).title());
            clickItem(chapters, 0);
            find(root, ReaderFrame.class).performClick();
            var sheet = ShadowAlertDialog.getLatestAlertDialog();
            Assert.assertNotNull(label(sheet.getWindow().getDecorView(), "سورة الناس"));
            sheet.dismiss();
            activity.onBackPressed();
            filter = find(root, EditText.class);
            chapters = find(root, ListView.class);
            filter.setText("غير موجود");
            Assert.assertEquals(0, chapters.getCount());
            label(root, "الأجزاء").performClick();
            var parts = find(root, ListView.class);
            Assert.assertEquals(30, parts.getCount());
            find(root, EditText.class).setText("3");
            Assert.assertEquals(1, parts.getCount());
            clickItem(parts, 0);
            Assert.assertTrue(find(root, ReaderFrame.class).getContentDescription().toString().contains("الصفحة 42 "));
            activity.onBackPressed();
            Assert.assertTrue(label(root, "الأجزاء").isSelected());
            Assert.assertEquals("3", find(root, EditText.class).getText().toString());
            for (String name : new String[]{"المرجعيات", "الختمات", "الملاحظات"}) {
                label(root, name).performClick();
                Assert.assertTrue(label(root, name).isSelected());
            }
        }
    }

    @Test public void searchOpensHafsPrintedPage() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            View root = activity.findViewById(android.R.id.content);
            described(root, "بحث الآيات").performClick();
            AlertDialog search = ShadowAlertDialog.getLatestAlertDialog();
            find(search.getWindow().getDecorView(), EditText.class).setText("الْحَمْدُ لِلَّهِ رَبِّ");
            search.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Assert.assertNotNull(label(root, "نتائج البحث"));
            clickItem(find(root, ListView.class), 0);
            clickOption(0);
            Assert.assertTrue(find(root, ReaderFrame.class).getContentDescription().toString().contains("الصفحة 1 "));
        }
    }

    @Test public void backsUpAndRestoresKnownFieldsAndRejectsBadPageNumbers() throws Exception {
        var context = RuntimeEnvironment.getApplication();
        var indexes = new java.util.EnumMap<PrintIndex.Edition, PrintIndex>(PrintIndex.Edition.class);
        for (var edition : PrintIndex.Edition.values()) indexes.put(edition, new PrintIndex(context, edition));
        var prefs = context.getSharedPreferences("backup-test", Context.MODE_PRIVATE);
        prefs.edit().putString("edition", "WARSH").putString("paper", "SAGE")
            .putBoolean("reversed_metals", true).putInt("mark_page_warsh", 86)
            .putInt("audio_rounds", 3).putInt("audio_pause_seconds", 5).putInt("recent_limit", 20)
            .putInt("plan_first", 10).putInt("plan_end", 50).putInt("plan_next", 31)
            .putInt("plan_weekdays", 127).putString("plan_edition", "WARSH")
            .putLong("plan_started", 20500L).putInt("plan_days", 30).commit();
        new ReadingJournal(prefs).save(ReadingJournal.Shelf.BOOKMARKS,
            new ReadingJournal.Place(PrintIndex.Edition.HAFS, 42, new PrintIndex.Address(2, 255)), "", 120);
        prefs.edit().putBoolean("reminder_enabled",true).putInt("reminder_surah",114)
            .putInt("reminder_hour",21).putInt("reminder_minute",47).putBoolean("backup_auto",false)
            .putInt("update_mode",2).putString("unrelated","not-exported.mp3").commit();
        var collections=new java.util.ArrayList<SurahGroups.Group>();
        collections.add(new SurahGroups.Group("سور المراجعة",java.util.Arrays.asList(1,18,36,114)));
        SurahGroups.write(prefs,collections);
        var notePlace=new ReadingJournal.Place(PrintIndex.Edition.HAFS,604,new PrintIndex.Address(114,1));
        new ReadingJournal(prefs).save(ReadingJournal.Shelf.NOTES,notePlace,"ملاحظة الآية الأولى",120);
        var chapterPlace=new ReadingJournal.Place(PrintIndex.Edition.HAFS,604,new PrintIndex.Address(114,1),true);
        new ReadingJournal(prefs).save(ReadingJournal.Shelf.NOTES,chapterPlace,"سورة الناس",120);
        prefs.edit().putBoolean("glass_finish",true).putBoolean("reader_split",true).putString("hafs_style","INK").commit();
        byte[] bytes = ReadingBackup.export(prefs);
        Assert.assertFalse(new String(bytes,java.nio.charset.StandardCharsets.UTF_8).contains("not-exported"));
        ReadingSnapshot.save(context,prefs,0);
        prefs.edit().putInt("reminder_hour",6).commit();
        ReadingSnapshot.changed(context,prefs);
        Assert.assertEquals(21, ReadingSnapshot.read(context,indexes).getInt("reminder_hour"));
        var parsed = ReadingBackup.parse(new java.io.ByteArrayInputStream(bytes), indexes);
        Assert.assertEquals("INK",parsed.getString("hafs_style"));
        var unknownStyle = new org.json.JSONObject(parsed.toString()).put("hafs_style","unknown");
        Assert.assertThrows(java.io.IOException.class, () -> ReadingBackup.parse(
            new java.io.ByteArrayInputStream(unknownStyle.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)), indexes));
        prefs.edit().clear().putInt("mark_page_warsh", 2).putString("paper", "WHITE").commit();
        ReadingBackup.restore(parsed, prefs);
        Assert.assertEquals(86, prefs.getInt("mark_page_warsh", 0));
        Assert.assertEquals("SAGE", prefs.getString("paper", ""));
        Assert.assertEquals("INK", prefs.getString("hafs_style", ""));
        Assert.assertTrue(prefs.getBoolean("reader_split",false));
        Assert.assertTrue(prefs.getBoolean("glass_finish",false));
        Assert.assertEquals(collections,SurahGroups.read(prefs));
        Assert.assertEquals("سورة الناس",new ReadingJournal(prefs).entries(ReadingJournal.Shelf.NOTES).get(0).note());
        var notes=new ReadingJournal(prefs).entries(ReadingJournal.Shelf.NOTES);
        Assert.assertTrue(notes.get(0).place().chapterNote());
        Assert.assertFalse(notes.get(1).place().chapterNote());
        Assert.assertEquals("ملاحظة الآية الأولى",notes.get(1).note());
        var malformed=new org.json.JSONObject(parsed.toString());
        malformed.getJSONArray(SurahGroups.KEY).getJSONObject(0).getJSONArray("chapters").put(115);
        Assert.assertThrows(org.json.JSONException.class,()->ReadingBackup.parse(
            new java.io.ByteArrayInputStream(malformed.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)),indexes));
        Assert.assertEquals(21,prefs.getInt("reminder_hour",0));
        Assert.assertEquals(47,prefs.getInt("reminder_minute",0));
        Assert.assertFalse(ReadingSnapshot.automatic(prefs));
        Assert.assertEquals(2,prefs.getInt("update_mode",0));
        var legacy=new org.json.JSONObject(parsed.toString());
        for(String key:new String[]{"backup_auto","reminder_enabled","reminder_hour","reminder_minute","reminder_surah","update_mode"}) legacy.remove(key);
        legacy.remove("hafs_style");
        var oldSnapshot = ReadingBackup.parse(new java.io.ByteArrayInputStream(
            legacy.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)), indexes);
        ReadingBackup.restore(oldSnapshot,prefs);
        Assert.assertEquals("INK",prefs.getString("hafs_style",""));
        Assert.assertFalse(ReadingSnapshot.automatic(prefs));
        Assert.assertTrue(prefs.getBoolean("reminder_enabled",false));
        Assert.assertEquals(31, prefs.getInt("plan_next", 0));
        Assert.assertEquals(20500L, prefs.getLong("plan_started", 0));
        Assert.assertEquals(5, prefs.getInt("audio_pause_seconds", 0));
        Assert.assertEquals(3, prefs.getInt("audio_rounds", 0));
        Assert.assertEquals(20, prefs.getInt("recent_limit", 0));
        var row = parsed.getJSONObject(ReadingJournal.KEY).getJSONArray("BOOKMARKS").getJSONObject(0);
        row.put("page", 1);
        byte[] wrongPage = parsed.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Assert.assertThrows(org.json.JSONException.class,
            () -> ReadingBackup.parse(new java.io.ByteArrayInputStream(wrongPage), indexes));
        row.put("page", 42);
        parsed.put("mark_page_warsh", 605);
        byte[] invalid = parsed.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Assert.assertThrows(java.io.IOException.class,
            () -> ReadingBackup.parse(new java.io.ByteArrayInputStream(invalid), indexes));
        Assert.assertEquals(86, prefs.getInt("mark_page_warsh", 0));
    }

    @Test public void rotationKeepsGroupAndNoteDrafts() {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var app=controller.get();
            described(app.findViewById(android.R.id.content),"المزيد").performClick();
            clickOption("مكتبتي"); clickOption("مجموعات السور"); clickOption("إنشاء مجموعة");
            var picker=ShadowAlertDialog.getLatestAlertDialog();
            find(picker.getWindow().getDecorView(),EditText.class).setText("يوم الجمعة");
            clickItem(picker.getListView(),17);
            controller.recreate();
            var restored=ShadowAlertDialog.getLatestAlertDialog();
            Assert.assertEquals("يوم الجمعة",find(restored.getWindow().getDecorView(),EditText.class).getText().toString());
            Assert.assertTrue(restored.getListView().isItemChecked(17));
            restored.dismiss();
            described(controller.get().findViewById(android.R.id.content),"المزيد").performClick();
            clickOption("مكتبتي");clickOption("ملاحظة على سورة");clickOption(17);
            var dialog=ShadowAlertDialog.getLatestAlertDialog();
            find(dialog.getWindow().getDecorView(),EditText.class).setText("مسودة");
            controller.recreate();
            var note=ShadowAlertDialog.getLatestAlertDialog();
            Assert.assertEquals("مسودة",find(note.getWindow().getDecorView(),EditText.class).getText().toString());
        }
    }

    @Test public void groupEditorFeedsAutomaticBackup() throws Exception {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var app=controller.get();
            var prefs=app.getSharedPreferences("reading",Context.MODE_PRIVATE);
            var root=app.findViewById(android.R.id.content);
            described(root,"المزيد").performClick();
            clickOption("مكتبتي");
            clickOption("مجموعات السور");
            clickOption("إنشاء مجموعة");
            var picker=ShadowAlertDialog.getLatestAlertDialog();
            var name=find(picker.getWindow().getDecorView(),EditText.class);
            Assert.assertNotNull(name);
            Assert.assertEquals(0,picker.getWindow().getAttributes().flags & android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
            name.setText("سور اليوم");
            clickItem(picker.getListView(),0);
            clickItem(picker.getListView(),113);
            prefs.edit().putString("recording","private.m4a").apply();
            picker.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            var groups=SurahGroups.read(prefs);
            Assert.assertEquals(java.util.Arrays.asList(1,114),groups.get(0).chapters());
            var indexes=new java.util.EnumMap<PrintIndex.Edition,PrintIndex>(PrintIndex.Edition.class);
            for (var edition:PrintIndex.Edition.values()) indexes.put(edition,new PrintIndex(app,edition));
            long timeout=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(4);
            while (System.nanoTime()<timeout) {
                if (ReadingSnapshot.date(app)>0) {
                    var snapshot=ReadingSnapshot.read(app,indexes);
                    if (SurahGroups.decode(snapshot.getJSONArray(SurahGroups.KEY)).equals(groups)) {
                        Assert.assertFalse(snapshot.toString().contains("private.m4a"));
                        return;
                    }
                }
                Thread.sleep(20);
            }
            Assert.fail("The new group did not replace the previous snapshot.");
        }
    }

    @Test public void snapshotReplacesExistingDataAndSurvivesWriteFailure() throws Exception {
        var context=RuntimeEnvironment.getApplication();
        var prefs=context.getSharedPreferences("replacement-test",Context.MODE_PRIVATE);
        var indexes=new java.util.EnumMap<PrintIndex.Edition,PrintIndex>(PrintIndex.Edition.class);
        for (var edition:PrintIndex.Edition.values()) indexes.put(edition,new PrintIndex(context,edition));
        var staging=context.getFilesDir().toPath().resolve(ReadingSnapshot.FILE+".tmp");
        for (String paper:new String[]{"WHITE","SAGE"}) {
            prefs.edit().putString("paper",paper).commit();
            ReadingSnapshot.save(context,prefs,0);
            Assert.assertEquals(paper,ReadingSnapshot.read(context,indexes).getString("paper"));
            Assert.assertFalse(Files.exists(staging));
        }
        prefs.edit().putString("paper","IVORY").commit();
        Files.createDirectory(staging);
        Assert.assertThrows(java.io.IOException.class,()->ReadingSnapshot.save(context,prefs,0));
        Assert.assertEquals("SAGE",ReadingSnapshot.read(context,indexes).getString("paper"));
        Assert.assertFalse(Files.exists(staging));
    }

    @Test public void automaticallyCapturesGroupEditsWithoutMedia() throws Exception {
        var context=RuntimeEnvironment.getApplication();
        var prefs=context.getSharedPreferences("group-snapshot-test",Context.MODE_PRIVATE);
        var indexes=new java.util.EnumMap<PrintIndex.Edition,PrintIndex>(PrintIndex.Edition.class);
        for (var edition:PrintIndex.Edition.values()) indexes.put(edition,new PrintIndex(context,edition));
        prefs.edit().putBoolean("backup_auto",true).putString("paper","WHITE").commit();
        var collections=java.util.Collections.singletonList(new SurahGroups.Group("الفجر",java.util.Arrays.asList(89,112)));
        SurahGroups.write(prefs,collections);
        ReadingSnapshot.changed(context,prefs);
        long timeout=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(4);
        while (System.nanoTime()<timeout) {
            if (ReadingSnapshot.date(context)>0) {
                var snapshot=ReadingSnapshot.read(context,indexes);
                if (snapshot.has(SurahGroups.KEY) && SurahGroups.decode(snapshot.getJSONArray(SurahGroups.KEY)).equals(collections)) {
                    Assert.assertEquals("WHITE",snapshot.getString("paper"));
                    return;
                }
            }
            Thread.sleep(15);
        }
        Assert.fail("Automatic save did not persist groups");
    }

    @Test public void updateChannelAndFrozenSnapshot() throws Exception {
        var context = RuntimeEnvironment.getApplication();
        var metadata = new org.json.JSONObject().put("versionCode",8).put("versionName","0.8.0")
            .put("sha256","b".repeat(64)).put("url","https://invalid.example/other");
        Assert.assertEquals(8,AppUpdates.parse(metadata.toString()).code());
        Assert.assertTrue(AppUpdates.APK.endsWith("/Wa-Rattil-Al-Quran/releases/latest/download/Wa-Rattil-Al-Quran.apk"));
        metadata.put("sha256","malformed");
        Assert.assertThrows(java.io.IOException.class,()->AppUpdates.parse(metadata.toString()));
        var prefs=context.getSharedPreferences("reading",Context.MODE_PRIVATE);
        prefs.edit().putInt("update_mode",0).commit();
        Assert.assertFalse(AppUpdates.checkDue(context));
        Assert.assertTrue(AppUpdates.schedule(context));
        prefs.edit().putInt("update_mode",2).commit();
        Assert.assertTrue(AppUpdates.schedule(context));
        var jobs=context.getSystemService(android.app.job.JobScheduler.class);
        Assert.assertNotNull(jobs.getPendingJob(49008));
        prefs.edit().putInt("update_mode",0).commit();
        AppUpdates.schedule(context);
        Assert.assertNull(jobs.getPendingJob(49008));
        var provider=new UpdateFile();
        Assert.assertThrows(java.io.FileNotFoundException.class,()->provider.openFile(UpdateFile.URI,"w"));
        Assert.assertThrows(java.io.FileNotFoundException.class,()->provider.openFile(android.net.Uri.parse("content://org.mushaf.app.updates/reading-data.json"),"r"));
    }

    @Test public void openingTwiceDoesNotOfferLocalSnapshotAsCloudRestore() throws Exception {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var app=controller.get();
            var prefs=app.getSharedPreferences("reading",Context.MODE_PRIVATE);
            Assert.assertTrue(prefs.getBoolean("initialized",false));
            ReadingSnapshot.save(app,prefs,0);
        }
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var app=controller.get();
            Assert.assertTrue(app.getSharedPreferences("reading",Context.MODE_PRIVATE).getBoolean("initialized",false));
            described(app.findViewById(android.R.id.content),"الإعدادات").performClick();
            clickOption("تحديث التطبيق");
            Assert.assertNotNull(ShadowAlertDialog.getLatestAlertDialog());
        }
    }

    @Test public void distinguishesTapFromTwoDirectionsAndVerticalPan() {
        var context = RuntimeEnvironment.getApplication();
        var turns = new java.util.ArrayList<Integer>();
        var taps = new java.util.concurrent.atomic.AtomicInteger();
        ReaderFrame first = new ReaderFrame(context, 1, 604, 0xFFFFFFFF, false, turns::add);
        first.setOnClickListener(view -> taps.incrementAndGet());
        swipe(first, 220, 150, 40, 150);
        Assert.assertTrue(turns.isEmpty());
        swipe(first, 40, 150, 220, 150);
        Assert.assertEquals(java.util.Collections.singletonList(1), turns);
        swipe(first, 100, 150, 100, 300);
        Assert.assertEquals(0, taps.get());
        swipe(first, 100, 150, 100, 150);
        Assert.assertEquals(1, taps.get());
        first.setFillHeight(true);
        swipe(first, 40, 150, 220, 150);
        Assert.assertEquals(java.util.Collections.singletonList(1), turns);
        swipe(first, 100, 150, 100, 150);
        Assert.assertEquals(2, taps.get());

        ReaderFrame last = new ReaderFrame(context, 604, 604, 0xFFFFFFFF, false, turns::add);
        swipe(last, 40, 150, 220, 150);
        Assert.assertEquals(1, turns.size());
        swipe(last, 220, 150, 40, 150);
        Assert.assertEquals(java.util.Arrays.asList(1, -1), turns);
        Assert.assertTrue(last.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null));
        Assert.assertEquals(java.util.Arrays.asList(1, -1, -1), turns);
    }

    @Test public void readerSliderSavesAndReopensExactVerseAndSeparatesTaps() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            var activity = controller.get();
            var root = activity.findViewById(android.R.id.content);
            var prefs = activity.getSharedPreferences("reading", Context.MODE_PRIVATE);
            var clock = Shadows.shadowOf(Looper.getMainLooper());
            label(root, "متابعة القراءة").performClick();
            ReaderFrame frame = find(root, ReaderFrame.class);
            swipe(frame, 120, 150, 120, 150);
            swipe(frame, 120, 150, 120, 150);
            clock.idleFor(java.time.Duration.ofMillis(310));
            Assert.assertTrue(prefs.getBoolean("reader_borderless", false));
            frame = find(root, ReaderFrame.class);
            Assert.assertEquals(0, frame.getPaddingLeft());
            frame.performClick();
            var popup = ShadowAlertDialog.getLatestAlertDialog();
            var decor = popup.getWindow().getDecorView();
            Assert.assertTrue(label(decor, "العرض").isSelected());
            Assert.assertNotNull(label(decor, PrintIndex.Edition.HAFS.label));
            Assert.assertNull(label(decor, PrintIndex.Edition.WARSH.label));
            Assert.assertTrue(described(decor, "عاجي").isSelected());
            Assert.assertArrayEquals(GoldTheme.GOLD, colors(label(decor, "القرآن مصوّر")));
            Assert.assertArrayEquals(GoldTheme.SILVER, colors(label(decor, "القرآن نصّي")));
            label(decor, "التلاوة").performClick();
            Assert.assertNotNull(label(decor, "ياسر سلامة · حفص"));
            Assert.assertNull(label(decor, "القرآن مصوّر"));
            var sliderTrigger = described(decor, "شريط الصفحات");
            Assert.assertFalse(find(decor, android.widget.SeekBar.class).isShown());
            sliderTrigger.performClick();
            var bar = find(popup.getWindow().getDecorView(), android.widget.SeekBar.class);
            Assert.assertNotNull(bar);
            bar.setProgress(41);
            label(popup.getWindow().getDecorView(), "حفظ موضع الشريط").performClick();
            clickOption(0);
            Assert.assertEquals(42, prefs.getInt("mark_page_hafs", 0));
            frame.performClick();
            clickOption("الانتقال إلى العلامة");
            Assert.assertTrue(find(root, ReaderFrame.class).getContentDescription().toString().contains("الصفحة 42 "));
            find(root, ReaderFrame.class).performLongClick();
            clickOption(0);
            var wheel = ShadowAlertDialog.getLatestAlertDialog().getWindow().getDecorView();
            var actions = new java.util.ArrayList<View>();
            wheel.findViewsWithText(actions, "تغيير الفاصل", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            Assert.assertEquals(1, actions.size());
            Assert.assertTrue(actions.get(0) instanceof android.widget.ImageButton);
            actions.get(0).performClick();
            clickOption(0);
            var entries = new ReadingJournal(prefs).entries(ReadingJournal.Shelf.BOOKMARKS);
            Assert.assertEquals(new PrintIndex.Address(2, 253), entries.get(0).place().verse());
        }
    }

    @Test public void textLongPressAndSliderKeepTheSameVerseWithoutPageDownload() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            var activity = controller.get();
            var root = activity.findViewById(android.R.id.content);
            var prefs = activity.getSharedPreferences("reading", Context.MODE_PRIVATE);
            prefs.edit().putBoolean("text_reading", true).putInt("read_page_hafs", 3).apply();
            label(root, "متابعة القراءة").performClick();
            var pane = find(root, VerseTextPane.class);
            Assert.assertNotNull(pane);
            var rows = (android.widget.LinearLayout) pane.getChildAt(0);
            var verse = rows.getChildAt(1);
            Assert.assertEquals(new PrintIndex.Address(2, 7), verse.getTag());
            int fixed = View.MeasureSpec.EXACTLY;
            var frame = find(root, ReaderFrame.class);
            frame.measure(View.MeasureSpec.makeMeasureSpec(360, fixed), View.MeasureSpec.makeMeasureSpec(700, fixed));
            frame.layout(0, 0, frame.getMeasuredWidth(), frame.getMeasuredHeight());
            var clock = Shadows.shadowOf(Looper.getMainLooper());
            var y = pane.getTop() + verse.getTop() + 1;
            dispatch(frame, MotionEvent.ACTION_DOWN, 120, y);
            clock.idleFor(java.time.Duration.ofMillis(android.view.ViewConfiguration.getLongPressTimeout() + 30));
            dispatch(frame, MotionEvent.ACTION_UP, 120, y);
            var wheel = ShadowAlertDialog.getLatestAlertDialog().getWindow().getDecorView();
            described(wheel, "إغلاق").performClick();
            Assert.assertNotNull(verse.getBackground());
            frame.performClick();
            var drawer = ShadowAlertDialog.getLatestAlertDialog().getWindow().getDecorView();
            described(drawer, "شريط الصفحات").performClick();
            label(drawer, "حفظ موضع الشريط").performClick();
            clickOption(0);
            var saved = new ReadingJournal(prefs).entries(ReadingJournal.Shelf.BOOKMARKS).get(0).place();
            Assert.assertEquals(3, saved.page());
            Assert.assertEquals(verse.getTag(), saved.verse());
            swipe(frame, 30, 180, 240, 180);
            Assert.assertEquals(4, prefs.getInt("read_page_hafs", 0));
            find(root, ReaderFrame.class).performClick();
            clickOption("الانتقال إلى العلامة");
            Assert.assertNotNull(root.findViewWithTag(saved.verse()).getBackground());
        }
    }

    @Test public void readerSheetSwitchesBetweenSplitTextAndPrintedModes() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            var activity = controller.get();
            var root = activity.findViewById(android.R.id.content);
            var prefs = activity.getSharedPreferences("reading", Context.MODE_PRIVATE);
            prefs.edit().putInt("read_page_hafs", 42).apply();
            label(root, "متابعة القراءة").performClick();
            find(root, ReaderFrame.class).performClick();
            clickOption("انقسام الشاشة");
            var frame = find(root, ReaderFrame.class);
            Assert.assertNotNull(find(root, VerseTextPane.class));
            Assert.assertNull(find(frame, VerseTextPane.class));
            frame.performClick();
            clickOption("القرآن نصّي");
            frame = find(root, ReaderFrame.class);
            Assert.assertNotNull(find(frame, VerseTextPane.class));
            Assert.assertTrue(prefs.getBoolean("text_reading", false));
            frame.performClick();
            var sheet = ShadowAlertDialog.getLatestAlertDialog().getWindow().getDecorView();
            Assert.assertFalse(label(sheet, "تكبير الصفحة").isEnabled());
            clickOption("القرآن مصوّر");
            Assert.assertNull(find(root, VerseTextPane.class));
            Assert.assertFalse(prefs.getBoolean("text_reading", true));
        }
    }

    @Test public void glassFinishAndInversionPersistIndependentlyOfPaper() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            var activity = controller.get();
            var root = activity.findViewById(android.R.id.content);
            var prefs = activity.getSharedPreferences("reading", Context.MODE_PRIVATE);
            label(root, "متابعة القراءة").performClick();
            find(root, ReaderFrame.class).performClick();
            clickOption("ثيمات اللمعان");
            var picker = ShadowAlertDialog.getLatestAlertDialog();
            var content = picker.getWindow().getDecorView();
            label(content, "لمعان زجاجي").performClick();
            label(content, "عكس ألوان الثيم").performClick();
            Assert.assertTrue(prefs.getBoolean("glass_finish", false));
            Assert.assertTrue(prefs.getBoolean("reversed_metals", false));
            Assert.assertEquals("IVORY", prefs.getString("paper", "IVORY"));
            picker.dismiss();
            find(root, ReaderFrame.class).performClick();
            var drawer = ShadowAlertDialog.getLatestAlertDialog().getWindow().getDecorView();
            Assert.assertArrayEquals(GoldTheme.GLASS_SILVER, colors(label(drawer, "القرآن مصوّر")));
            Assert.assertArrayEquals(GoldTheme.GLASS_GOLD, colors(label(drawer, "القرآن نصّي")));
        }
    }

    @Test public void restrictsReaderWebViewAndSupportsFullHeight() throws Exception {
        var context = RuntimeEnvironment.getApplication();
        byte[] svg = Files.readAllBytes(Path.of("app/src/main/assets/mushaf/hafs/042.svg"));
        PrintedPage reader = new PrintedPage(context);
        var settings = reader.getSettings();
        Assert.assertTrue(settings.getJavaScriptEnabled());
        Assert.assertTrue(settings.getBlockNetworkLoads());
        Assert.assertFalse(settings.getAllowFileAccess());
        Assert.assertFalse(settings.getAllowContentAccess());
        var view = Shadows.shadowOf(reader);
        reader.display(svg, PrintedPage.Paper.IVORY, 42, true);
        var document = view.getLastLoadDataWithBaseURL();
        Assert.assertNull(document.baseUrl);
        Assert.assertTrue(document.data.contains("default-src 'none'"));
        Assert.assertTrue(document.data.contains("script-src 'sha256-"));
        Assert.assertTrue(document.data.contains("id='printed-page' data-fill-height"));
        String original = java.util.Base64.getEncoder().encodeToString(svg);
        Assert.assertTrue(document.data.contains("data:image/svg+xml;base64," + original));
        Files.writeString(Path.of("build-check/reader-webview.html"), document.data);
        reader.display(svg, PrintedPage.Paper.IVORY, 42, false, null, false, "2:253,2:254,2:255,2:256");
        Files.writeString(Path.of("build-check/review-webview.html"), view.getLastLoadDataWithBaseURL().data);
        reader.display(svg, PrintedPage.Paper.IVORY, 1, true);
        Assert.assertTrue(view.getLastLoadDataWithBaseURL().data.contains("id='printed-page' data-keep-margins"));
        reader.destroy();
    }

    @Test public void savesRecitationSettingsWithoutStartingNetworkPlayback() {
        Assert.assertTrue(RecitationDialog.source(1).endsWith("/001.mp3"));
        Assert.assertTrue(RecitationDialog.source(114).endsWith("/114.mp3"));
        Assert.assertTrue(RecitationDialog.ayahSource(2, 255).endsWith("/002255.mp3"));
        Assert.assertThrows(IllegalArgumentException.class, () -> RecitationDialog.source(0));
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            View root = activity.findViewById(android.R.id.content);
            label(root, "متابعة القراءة").performClick();
            find(root, ReaderFrame.class).performClick();
            clickOption("ياسر سلامة · حفص");
            clickOption(0);
            clickOption("اختيار آية من الصفحة");
            clickOption(0);
            var dialog = ShadowAlertDialog.getLatestAlertDialog();
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            clickOption(0);
            clickOption("١٢٥٪");
            clickOption(1);
            clickOption("ثلاث مرات");
            var prefs = activity.getSharedPreferences("reading", Context.MODE_PRIVATE);
            Assert.assertEquals(125, prefs.getInt("audio_speed_percent", 0));
            Assert.assertEquals(3, prefs.getInt("audio_repeat", 0));
        }
    }

    private static void swipe(ReaderFrame frame, float x1, float y1, float x2, float y2) {
        dispatch(frame, MotionEvent.ACTION_DOWN, x1, y1);
        dispatch(frame, MotionEvent.ACTION_MOVE, x2, y2);
        dispatch(frame, MotionEvent.ACTION_UP, x2, y2);
    }

    private static void dispatch(ReaderFrame frame, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(100, 150, action, x, y, 0);
        frame.dispatchTouchEvent(event);
        event.recycle();
    }

    private static void clickOption(String title) {
        var shown = ShadowAlertDialog.getLatestAlertDialog();
        ListView menu = shown.getListView();
        if (menu == null) {
            var window = shown.getWindow().getDecorView();
            TextView action = label(window, title);
            if (action == null && label(window, "العرض") != null) {
                String tab = "ياسر سلامة · حفص".equals(title) ? "التلاوة" : "المزيد";
                label(window, tab).performClick();
                action = label(window, title);
            }
            Assert.assertNotNull("Missing option: " + title, action);
            action.performClick();
            return;
        }
        for (int i = 0; i < menu.getCount(); i++) {
            if (title.equals(menu.getAdapter().getItem(i))) {
                clickItem(menu, i);
                return;
            }
        }
        Assert.fail("Missing option: " + title);
    }

    private static int[] colors(TextView button) {
        RippleDrawable ripple = (RippleDrawable) button.getBackground();
        return ((GradientDrawable) ripple.getDrawable(0)).getColors();
    }

    private static void clickOption(int index) {
        clickItem(ShadowAlertDialog.getLatestAlertDialog().getListView(), index);
    }

    private static void clickItem(ListView list, int index) {
        list.performItemClick(list.getAdapter().getView(index, null, list), index, index);
    }

    private static View described(View view, String name) {
        var matches = new java.util.ArrayList<View>();
        view.findViewsWithText(matches, name, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        Assert.assertFalse("Missing control: " + name, matches.isEmpty());
        return matches.get(0);
    }

    private static TextView label(View view, String text) {
        if (view instanceof TextView line && line.getText().toString().equals(text)) return line;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView match = label(group.getChildAt(i), text);
                if (match != null) return match;
            }
        }
        return null;
    }

    private static <T extends View> T find(View view, Class<T> type) {
        if (type.isInstance(view)) return type.cast(view);
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                T match = find(group.getChildAt(i), type);
                if (match != null) return match;
            }
        }
        return null;
    }
}
