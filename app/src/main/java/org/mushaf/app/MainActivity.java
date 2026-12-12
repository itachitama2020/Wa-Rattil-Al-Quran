package org.mushaf.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.SeekBar;
import android.widget.ScrollView;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public final class MainActivity extends Activity {
    private static final int EXPORT_BACKUP = 41;
    private static final int IMPORT_BACKUP = 42;
    private static final int REMINDER_PERMISSION = 53;
    private static final int MIC_PERMISSION = 54;
    private enum Screen { HOME, READER, RESULTS }
    private final EnumMap<PrintIndex.Edition, PrintIndex> indexes = new EnumMap<>(PrintIndex.Edition.class);
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private SharedPreferences preferences;
    private final SharedPreferences.OnSharedPreferenceChangeListener backupListener =
        (prefs,key) -> ReadingSnapshot.changed(this,prefs);
    private ReadingJournal journal;
    private QuranRepository quran;
    private PageArtwork pages;
    private LinearLayout root;
    private PrintedPage pageView;
    private PrintedPage companionView;
    private VerseTextPane textPane;
    private Future<?> loading;
    private Future<?> loadingCompanion;
    private byte[] currentArtwork;
    private enum HafsStyle {
        PRINT("المدينة ١٤٤١هـ · حفص"),
        TAJWEED("حفص · تخطيط ترتيل · تجويد ملوّن"),
        INK("حفص · تخطيط ترتيل · حبر أسود");
        final String label;
        HafsStyle(String label) { this.label = label; }
    }
    private HafsStyle hafsStyle = HafsStyle.PRINT;
    private ReaderFrame currentPaperFrame;
    private LinearLayout readerMarkers;
    private RecitationDialog recitation;
    private RecitationBar playerBar;
    private VoicePractice voicePractice;
    private boolean needsPageRetry;
    private Screen screen = Screen.HOME;
    private PrintIndex.Edition edition = PrintIndex.Edition.HAFS;
    private PrintedPage.Paper paper = PrintedPage.Paper.IVORY;
    private int page = 1;
    private String query = "";
    private int homeTab = HomeIndex.SURAHS;
    private String homeQuery = "";
    private boolean reversed;
    private boolean glass;
    private boolean fillHeight;
    private boolean borderless;
    private PrintIndex.Address currentVerse;
    private PrintIndex.Address rangeAnchor;
    private VerseRange review;
    private Button reviewProgress;
    private EditText draftEditor;
    private ReadingJournal.Place draftNote;
    private boolean[] draftChecked;
    private int draftIndex;
    private AlertDialog editorDialog;
    private boolean handlingVolumeKey;
    private boolean splitReader;
    private int readerSection = 1;
    private List<PrintIndex.Division> hafsJuzPages;
    private List<PrintIndex.Division> hafsHizbPages;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        preferences = getSharedPreferences("reading", MODE_PRIVATE);
        journal = new ReadingJournal(preferences);
        voicePractice = new VoicePractice(this);
        loadPreferences();
        try {
            quran = new QuranRepository(this);
            for (PrintIndex.Edition variant : PrintIndex.Edition.values()) indexes.put(variant, new PrintIndex(this, variant));
            hafsJuzPages = indexes.get(PrintIndex.Edition.HAFS).hafsDivisions(this, "juz.json", 30);
            hafsHizbPages = indexes.get(PrintIndex.Edition.HAFS).hafsDivisions(this, "hizb.json", 60);
        } catch (Exception error) {
            android.util.Log.e("Mushaf", "Opening bundled Quran data failed", error);
            setContentView(text("تعذّر فتح بيانات المصحف.", 20));
            return;
        }
        pages = new PageArtwork(this);
        boolean recovered = preferences.getAll().isEmpty() && ReadingSnapshot.date(this)>0;
        if (!recovered && !preferences.contains("initialized"))
            preferences.edit().putBoolean("initialized",true).apply();
        if (!recovered) preferences.registerOnSharedPreferenceChangeListener(backupListener);
        if (saved == null && displayOption("startup_sound", false)) playOpeningTone();
        if (saved == null) {
            if (!recovered && getIntent().getBooleanExtra("resume_reading", false)) openReminderLocation();
            else showHome();
        } else {
            screen = enumValue(Screen.class, saved.getString("screen", ""), Screen.HOME);
            page = boundedPage(saved.getInt("page", 1));
            query = saved.getString("query", "");
            readerSection = saved.getInt("reader_section", 1);
            splitReader = saved.getBoolean("reader_split", false) && !isTextReader();
            homeTab = saved.getInt("home_tab", HomeIndex.SURAHS);
            homeQuery = saved.getString("home_query", "");
            if (saved.getInt("focus_surah") > 0) currentVerse =
                new PrintIndex.Address(saved.getInt("focus_surah"), saved.getInt("focus_verse"));
            if (edition.name().equals(saved.getString("range_edition"))) {
                int a = saved.getInt("range_surah"), b = saved.getInt("range_verse");
                if (index().pageFor(a, b) != 0) rangeAnchor = new PrintIndex.Address(a, b);
                if (screen == Screen.READER) review = VerseRange.restore(saved, index());
            }
            redraw();
        }
        if (saved!=null && !recovered) restoreDraft(saved);
        if (recovered) recoverSnapshot(true);
        else {
            if (ReadingSnapshot.date(this)==0) ReadingSnapshot.changed(this,preferences);
            AppUpdates.schedule(this);
            if (saved!=null && saved.containsKey("release_code")) {
                var release=new AppUpdates.Release(saved.getInt("release_code"),saved.getString("release_name"),saved.getString("release_hash"));
                if (saved.getBoolean("install_pending")) installUpdate(release);
                else pendingUpdate=release;
            }
            if (saved==null && getIntent().getBooleanExtra("updates",false)) {
                getIntent().removeExtra("updates");
                updateMenu();
            }
            else if (saved==null && AppUpdates.checkDue(this)) checkUpdates(false);
        }
    }

    private void playOpeningTone() {
        try {
            var sound = new android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION, 35);
            sound.startTone(android.media.ToneGenerator.TONE_PROP_ACK, 100);
            new android.os.Handler(getMainLooper()).postDelayed(sound::release, 180);
        } catch (RuntimeException error) {
            android.util.Log.w("Mushaf", "Opening tone unavailable", error);
        }
    }

    private void loadPreferences() {
        reversed = preferences.getBoolean("reversed_metals", false);
        glass = preferences.getBoolean("glass_finish", false);
        fillHeight = preferences.getBoolean("reader_fill_height", false);
        borderless = preferences.getBoolean("reader_borderless", false);
        edition = enumValue(PrintIndex.Edition.class, preferences.getString("edition", ""), edition);
        hafsStyle = enumValue(HafsStyle.class, preferences.getString("hafs_style", ""), HafsStyle.PRINT);
        splitReader = preferences.getBoolean("reader_split",false) && !isTextReader();
        paper = enumValue(PrintedPage.Paper.class, preferences.getString("paper", ""), paper);
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String name, E fallback) {
        try { return Enum.valueOf(type, name); }
        catch (IllegalArgumentException ex) { return fallback; }
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (draftEditor!=null && editorDialog!=null && editorDialog.isShowing()) {
            out.putString("draft_text",draftEditor.getText().toString());
            if (draftChecked!=null) {
                out.putBooleanArray("draft_checks",draftChecked.clone());
                out.putInt("draft_index",draftIndex);
            } else if (draftNote!=null) {
                out.putString("draft_edition",draftNote.edition().name());
                out.putInt("draft_page",draftNote.page());
                out.putBoolean("draft_chapter",draftNote.chapterNote());
                if (draftNote.verse()!=null) {
                    out.putInt("draft_surah",draftNote.verse().surah());
                    out.putInt("draft_verse",draftNote.verse().verse());
                }
            }
        }
        var release = installing != null ? installing : pendingUpdate;
        if (release != null) {
            out.putInt("release_code",release.code());
            out.putString("release_name",release.version());
            out.putString("release_hash",release.digest());
            out.putBoolean("install_pending",installing!=null);
        }
        out.putString("range_edition", edition.name());
        if (rangeAnchor != null) {
            out.putInt("range_surah", rangeAnchor.surah());
            out.putInt("range_verse", rangeAnchor.verse());
        }
        if (review != null) review.save(out);
        out.putString("screen", screen.name());
        out.putInt("page", page);
        out.putString("query", query);
        out.putInt("reader_section", readerSection);
        out.putBoolean("reader_split", splitReader);
        out.putInt("home_tab", homeTab);
        out.putString("home_query", homeQuery);
        if (currentVerse != null && screen == Screen.READER) {
            out.putInt("focus_surah", currentVerse.surah());
            out.putInt("focus_verse", currentVerse.verse());
        }
    }

    @Override protected void onStop() {
        voicePractice.close();
        if (recitation != null) {
            recitation.dismiss();
            recitation = null;
        }
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (editorDialog!=null) editorDialog.dismiss();
        preferences.unregisterOnSharedPreferenceChangeListener(backupListener);
        releasePage();
        worker.shutdownNow();
        super.onDestroy();
    }

    private void releasePage() {
        if (loading != null) loading.cancel(true);
        if (loadingCompanion != null) loadingCompanion.cancel(true);
        if (companionView != null) {
            ((ViewGroup) companionView.getParent()).removeView(companionView);
            companionView.destroy();
            companionView = null;
        }
        currentPaperFrame = null;
        textPane = null;
        readerMarkers = null;
        reviewProgress = null;
        if (pageView != null) {
            ((ViewGroup) pageView.getParent()).removeView(pageView);
            pageView.destroy();
            pageView = null;
        }
    }

    private void redraw() {
        switch (screen) {
            case HOME -> showHome();
            case READER -> openPage(page, currentVerse);
            case RESULTS -> showResults();
        }
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private int[] primary() { return GoldTheme.polished(reversed, glass); }
    private int[] secondary() { return GoldTheme.polished(!reversed, glass); }

    private TextView text(String content, int size) {
        TextView view = new TextView(this);
        view.setText(content);
        view.setTextSize(size);
        view.setTextColor(GoldTheme.INK);
        view.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        view.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        view.setTextDirection(View.TEXT_DIRECTION_RTL);
        return view;
    }

    private void strengthenLabel(TextView view) {
        var family = Typeface.create("sans-serif", Typeface.BOLD);
        if (android.os.Build.VERSION.SDK_INT >= 28) family = Typeface.create(family, 750, false);
        view.setTypeface(family);
        float density = getResources().getDisplayMetrics().density;
        view.setShadowLayer(.65f * density, 0f, .60f * density, 0xCCFFFCE9);
    }

    private void setup(String title, String subtitle) {
        if (screen != Screen.READER && recitation != null) recitation.dismiss();
        releasePage();
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackground(GoldTheme.surface(reversed ? GoldTheme.REVERSED_CANVAS : GoldTheme.CANVAS, 0, 0));
        int side = dp(title == null ? (borderless ? 0 : 4) : 14);
        int top = dp(title == null ? (borderless ? 0 : 2) : 8);
        int bottom = dp(title == null ? 2 : 6);
        root.setPadding(side, top, side, bottom);
        applyReaderWindow();
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(side + bars.left, top + bars.top, side + bars.right, bottom + bars.bottom);
                return insets;
            });
        }
        if (title == null) {
            setContentView(root);
            return;
        }
        TextView heading = text(title, 24);
        strengthenLabel(heading);
        root.addView(heading);
        TextView caption = text(subtitle, 13);
        caption.setTextColor(GoldTheme.MUTED);
        caption.setPadding(0, dp(2), 0, dp(7));
        root.addView(caption);
        setContentView(root);
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(row);
        return row;
    }

    private void button(LinearLayout row, String label, boolean main, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextColor(GoldTheme.INK);
        button.setTextSize(15);
        strengthenLabel(button);
        button.setAllCaps(false);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(dp(48));
        button.setPadding(dp(5), dp(5), dp(5), dp(5));
        button.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x225A4218),
            GoldTheme.surface(main ? primary() : secondary(), dp(13), dp(1)), null));
        button.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.setMargins(dp(2), dp(2), dp(2), dp(2));
        row.addView(button, params);
    }

    private void showHome() {
        screen = Screen.HOME;
        currentArtwork = null;
        setup(null, null);
        int latest = lastReadPage();
        var home = new HomeIndex(root, primary(), secondary());
        home.header("سورة " + Surahs.NAMES[index().verses(latest).get(0).surah() - 1] + " · ص " + arabicNumber(latest),
            this::resumeReading, this::showSettings, this::searchDialog, this::homeMenu);
        home.show(homeTab, homeQuery, this::homeEntries, chosen -> {
            homeTab = chosen;
            homeQuery = "";
        }, value -> homeQuery = value);
    }

    private void homeMenu() {
        String[] names = {"الانتقال السريع", "العلامة", "الطبعة", "عكس المعادن", "مكتبتي", "الأجزاء والأحزاب",
            "أدعية من القرآن عند الختم", "نسخ واستعادة", "تحديث التطبيق", "مشاركة التطبيق"};
        Runnable[] actions = {this::jumpDialog, this::openBookmark, this::chooseEdition, this::toggleMetals, this::showLibrary,
            this::chooseDivision, this::showClosingPrayers, this::backupMenu, this::updateMenu, this::shareApp};
        choose("المزيد", names, selected -> actions[selected].run());
    }

    private List<HomeIndex.Entry> homeEntries(int tab) {
        var rows = new ArrayList<HomeIndex.Entry>();
        if (tab == HomeIndex.SURAHS) {
            for (int surah = 1; surah <= Surahs.NAMES.length; surah++) {
                int firstPage = index().pageFor(surah, 1);
                var opening = new PrintIndex.Address(surah, 1);
                rows.add(new HomeIndex.Entry(arabicNumber(surah), "سورة " + Surahs.NAMES[surah - 1],
                    "ص " + arabicNumber(firstPage), () -> openPage(firstPage, opening)));
            }
        } else if (tab == HomeIndex.PARTS) {
            for (int i = 0; i < hafsJuzPages.size(); i++) {
                var start = hafsJuzPages.get(i);
                rows.add(new HomeIndex.Entry(arabicNumber(i + 1), "الجزء " + arabicNumber(i + 1) + " · حفص",
                    "ص " + arabicNumber(start.page()), () -> openPlace(
                        new ReadingJournal.Place(PrintIndex.Edition.HAFS, start.page(), start.start()))));
            }
        } else if (tab == HomeIndex.PLANS) {
            int first = preferences.getInt("plan_first", 0);
            String action = first == 0 ? "إضافة ختمة" : "ختمة القراءة";
            int next = preferences.getInt("plan_next", first);
            String progress = first == 0 ? "" : next > preferences.getInt("plan_end", 604)
                ? "مكتملة" : "ص " + arabicNumber(next);
            rows.add(new HomeIndex.Entry(first == 0 ? "+" : "◷", action, progress, this::showReadingPlan));
        } else if (tab == HomeIndex.NOTES) {
            rows.add(new HomeIndex.Entry("+","ملاحظة على سورة","",this::surahNote));
            homeShelf(rows, ReadingJournal.Shelf.NOTES, "الملاحظات");
        } else {
            rows.add(new HomeIndex.Entry("◇","مجموعات السور","",this::showGroups));
            homeShelf(rows, ReadingJournal.Shelf.RECENT, "آخر المتصفحات");
            homeShelf(rows, ReadingJournal.Shelf.BOOKMARKS, "الفواصل ومرجعيات الآيات");
            if (bookmarkPage() > 0) rows.add(new HomeIndex.Entry("◆", "العلامة", "ص " + arabicNumber(bookmarkPage()), this::openBookmark));
        }
        return rows;
    }

    private void homeShelf(List<HomeIndex.Entry> rows, ReadingJournal.Shelf shelf, String title) {
        var entries = journal.entries(shelf);
        if (entries.isEmpty()) return;
        rows.add(new HomeIndex.Entry("", title, "", () -> showShelf(shelf)));
        for (var item : entries) {
            var place = item.place();
            String label = placeLabel(place);
            if (!item.note().isEmpty()) label += "\n" + item.note();
            rows.add(new HomeIndex.Entry("◆", label, "", () -> {
                if (shelf==ReadingJournal.Shelf.NOTES) noteOptions(place);
                else openPlace(place);
            }));
        }
    }

    private PrintIndex index() { return indexes.get(edition); }

    private void openPage(int requested) { openPage(requested, null); }

    private void openPage(int requested, PrintIndex.Address verse) {
        if (recitation != null && (requested != page || !java.util.Objects.equals(verse, currentVerse))) {
            recitation.dismiss();
        }
        displayPage(requested, verse);
    }

    private void displayPage(int requested, PrintIndex.Address verse) {
        page = review == null ? boundedPage(requested) : review.clamp(requested);
        currentVerse = verse != null && index().verses(page).contains(verse) ? verse : null;
        screen = Screen.READER;
        currentArtwork = null;
        needsPageRetry = false;
        setup(null, null);
        FrameLayout slot = new FrameLayout(this);
        int target = page;
        boolean spread = showingSpread();
        FrameLayout secondarySlot = spread ? new FrameLayout(this) : null;
        if (spread) {
            var folio = new LinearLayout(this);
            folio.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            root.addView(folio, new LinearLayout.LayoutParams(-1, 0, 1));
            folio.addView(slot, new LinearLayout.LayoutParams(0, -1, 1));
            folio.addView(secondarySlot, new LinearLayout.LayoutParams(0, -1, 1));
        } else {
            root.addView(slot, new LinearLayout.LayoutParams(-1, 0, 1));
        }
        ReaderFrame paperFrame = new ReaderFrame(this, target, PrintIndex.PAGE_COUNT,
            readerPaperColor(), reversed, direction -> openPage(target + (spread && direction > 0 ? 2 : direction)));
        currentPaperFrame = paperFrame;
        paperFrame.setFillHeight(fillHeight && target > 2 && !spread && !isTextReader());
        paperFrame.setBorderless(borderless);
        paperFrame.setGlass(glass);
        paperFrame.setVerticalTurns(displayOption("vertical_turn", false));
        if (review == null) {
            paperFrame.setReaderGestures(this::toggleFrame, this::openVerseAt);
            paperFrame.setOnLongClickListener(view -> { chooseVerse(); return true; });
            paperFrame.setOnClickListener(view -> showReaderOptions());
        } else {
            paperFrame.setReviewTap(this::revealAt);
            paperFrame.setOnClickListener(view -> chooseReviewVerse());
        }
        slot.addView(paperFrame, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        if (isTextReader() || (review == null && splitReader && edition == PrintIndex.Edition.HAFS)) {
            textPane = createTextPane(target, isTextReader() ? 22 : 18);
            if (isTextReader()) paperFrame.setArtwork(textPane);
            else root.addView(textPane, new LinearLayout.LayoutParams(-1, dp(145)));
        }
        if (playerBar != null) playerBar.attach(root, null);
        if (review != null) reviewControls();
        else if (rangeAnchor != null) {
            var tools = row();
            sheetButton(tools, "من " + verseLabel(rangeAnchor), null, true, false, this::chooseVerse);
            sheetButton(tools, "إلى صفحة", null, false, false, this::jumpDialog);
            sheetButton(tools, "إلغاء التحديد", null, false, false, this::cancelRange);
        }
        readerMarkers = row();
        readerMarkers.setGravity(Gravity.CENTER);
        updateMarkers();

        PrintIndex.Edition selected = edition;
        if (isTextReader()) {
            recordReadingPage(selected, target);
            return;
        }
        TextView status = text("جارٍ فتح الصفحة…", 16);
        status.setGravity(Gravity.CENTER);
        paperFrame.addView(status, new FrameLayout.LayoutParams(-1, -1));
        List<PrintIndex.Address> addresses = index().verses(target);
        boolean tajweed = selected == PrintIndex.Edition.HAFS && hafsStyle != HafsStyle.PRINT && pages.includesTajweed();
        loading = worker.submit(() -> {
            byte[] svg;
            try { svg = pages.load(selected, target, addresses, tajweed); }
            catch (Exception error) {
                android.util.Log.w("Mushaf", "Printed page could not be loaded", error);
                runOnUiThread(() -> {
                    if (currentPaperFrame != paperFrame || isDestroyed()) return;
                    needsPageRetry = true;
                    if (review != null && selected == PrintIndex.Edition.HAFS) {
                        paperFrame.removeView(status);
                        textPane = createTextPane(target, 22);
                        paperFrame.setFillHeight(false);
                        paperFrame.setArtwork(textPane);
                    } else status.setText(review == null ? "تعذّر تحميل الصفحة. المس الورقة لخيارات القراءة."
                        : "تعذّر تحميل صفحة ورش. أعد المحاولة من قائمة المراجعة.");
                });
                return;
            }
            runOnUiThread(() -> {
                if (currentPaperFrame != paperFrame || isDestroyed()) return;
                currentArtwork = svg;
                recordReadingPage(selected, target);
                paperFrame.removeView(status);
                pageView = new PrintedPage(this);
                paperFrame.setArtwork(pageView);
                drawArtwork();
            });
        });
        if (secondarySlot != null) addCompanion(secondarySlot, target + 1);
    }

    private void recordReadingPage(PrintIndex.Edition selected, int target) {
        preferences.edit().putInt("read_page_" + selected.key, target).apply();
        journal.save(ReadingJournal.Shelf.RECENT, new ReadingJournal.Place(selected, target, null), "",
            preferences.getInt("recent_limit", 10));
    }

    private VerseTextPane createTextPane(int pageNumber, int size) {
        boolean night = displayOption("night_reading", false);
        var pane = new VerseTextPane(this, readerPaperColor(), night);
        for (var address : index().verses(pageNumber)) {
            boolean hidden = review != null && review.hidden(address);
            var row = text(hidden ? "إظهار " + verseLabel(address) : verseWithNumber(address), size);
            row.setTextColor(night ? Color.WHITE : GoldTheme.INK);
            row.setPadding(dp(8), dp(5), dp(8), dp(5));
            pane.addVerse(address, row, review == null ? this::showVerseActions : this::revealVerse);
            if (hidden) {
                row.setMinHeight(dp(52));
                row.setBackgroundColor(night ? 0xff384446 : 0xfff3e8d0);
                row.setOnClickListener(view -> revealVerse(address));
            }
        }
        pane.highlight(currentVerse);
        return pane;
    }

    private void highlightReaderVerse(PrintIndex.Address address) {
        if (pageView != null) pageView.highlightVerse(address);
        if (textPane != null) textPane.highlight(address);
    }

    private void addCompanion(FrameLayout slot, int target) {
        var selected = edition;
        var addresses = index().verses(target);
        var frame = new ReaderFrame(this, target, PrintIndex.PAGE_COUNT, readerPaperColor(), reversed,
            direction -> openPage(page + (direction > 0 ? 2 : -1)));
        frame.setBorderless(borderless);
        frame.setGlass(glass);
        frame.setVerticalTurns(displayOption("vertical_turn", false));
        frame.setReaderGestures(this::toggleFrame, (x, y) -> {
            var source = companionView;
            if (source != null) source.verseAt(x, y, address -> {
                if (source != companionView || address == null || !addresses.contains(address)) return;
                openPage(target, address);
                showVerseActions(address);
            });
        });
        frame.setOnClickListener(view -> {
            openPage(target);
            showReaderOptions();
        });
        slot.addView(frame, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        var status = text("جارٍ فتح الصفحة…", 14);
        status.setGravity(Gravity.CENTER);
        frame.addView(status, new FrameLayout.LayoutParams(-1, -1));
        boolean tajweed = selected == PrintIndex.Edition.HAFS && hafsStyle != HafsStyle.PRINT && pages.includesTajweed();
        boolean blackInk = tajweed && hafsStyle == HafsStyle.INK;
        loadingCompanion = worker.submit(() -> {
            try {
                byte[] svg = pages.load(selected, target, addresses, tajweed);
                runOnUiThread(() -> {
                    if (!frame.isAttachedToWindow() || isDestroyed()) return;
                    companionView = new PrintedPage(this);
                    frame.removeView(status);
                    frame.setArtwork(companionView);
                    companionView.display(svg, paper, target, false, null, displayOption("night_reading", false), "", blackInk);
                });
            } catch (Exception error) {
                runOnUiThread(() -> status.setText("تعذّر فتح الصفحة."));
            }
        });
    }

    private record ReaderOption(String label, Runnable action) { }

    private void showReaderOptions() {
        var sheet = new AlertDialog.Builder(this).create();
        var panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        panel.setPadding(dp(7), dp(2), dp(7), dp(5));
        var top = new FrameLayout(this);
        var grip = new View(this);
        grip.setBackground(GoldTheme.surface(secondary(), dp(4), 0));
        var gripSize = new FrameLayout.LayoutParams(dp(65), dp(4), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        gripSize.topMargin = dp(5);
        top.addView(grip, gripSize);
        var close = text("×", 19);
        close.setGravity(Gravity.CENTER);
        close.setTextColor(Color.WHITE);
        close.setContentDescription("إغلاق");
        var circle = new android.graphics.drawable.GradientDrawable();
        circle.setColor(GoldTheme.MUTED);
        circle.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        close.setBackground(new android.graphics.drawable.InsetDrawable(circle, dp(17), dp(4), dp(7), dp(20)));
        close.setPadding(dp(10), 0, 0, dp(16));
        close.setIncludeFontPadding(false);
        close.setFocusable(true);
        close.setOnClickListener(v -> sheet.dismiss());
        top.addView(close, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.RIGHT));
        panel.addView(top, new LinearLayout.LayoutParams(-1, -2));
        var verse = currentVerse == null ? index().verses(page).get(0) : currentVerse;
        var meta = new LinearLayout(this);
        meta.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        var surah = text("سورة " + Surahs.NAMES[verse.surah() - 1], 13);
        meta.addView(surah, new LinearLayout.LayoutParams(0, -2, 1));
        var number = text(arabicNumber(page), 16);
        number.setContentDescription("شريط الصفحات");
        number.setGravity(Gravity.CENTER);
        number.setFocusable(true);
        number.setMinWidth(dp(48));
        number.setMinHeight(dp(48));
        meta.addView(number);
        var divisions = text(edition == PrintIndex.Edition.HAFS
            ? divisionLabel("جزء", hafsJuzPages) + "، " + divisionLabel("حزب", hafsHizbPages) : edition.label, 12);
        divisions.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        meta.addView(divisions, new LinearLayout.LayoutParams(0, -2, 1));
        var metadataSize = new FrameLayout.LayoutParams(-1, -2);
        metadataSize.topMargin = dp(13);
        top.addView(meta, 0, metadataSize);
        var slider = pageSlider(sheet::dismiss);
        slider.setVisibility(View.GONE);
        var tabs = sheetRow(panel);
        var scroll = new ScrollView(this);
        var body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        var scrollContent = new LinearLayout(this);
        scrollContent.setOrientation(LinearLayout.VERTICAL);
        scrollContent.addView(slider);
        scrollContent.addView(body);
        scroll.addView(scrollContent);
        Runnable toggleSlider = () -> {
            slider.setVisibility(slider.getVisibility() == View.GONE ? View.VISIBLE : View.GONE);
            scroll.scrollTo(0, 0);
        };
        number.setOnClickListener(v -> toggleSlider.run());
        var names = new String[]{"التلاوة", "العرض", "المزيد"};
        var icons = new String[]{"♫", "▤", "•••"};
        java.util.function.IntConsumer activate = selected -> {
            readerSection = selected;
            for (int i = 0; i < tabs.getChildCount(); i++) {
                var tab = (Button) tabs.getChildAt(i);
                tab.setSelected(i == selected);
                tab.setBackground(GoldTheme.surface(i == selected ? primary() : secondary(), dp(7), dp(1)));
            }
            body.removeAllViews();
            if (selected == 0) addAudioSheet(body, sheet, verse);
            else if (selected == 1) addDisplaySheet(body, sheet);
            else addMoreSheet(body, sheet, () -> { slider.setVisibility(View.VISIBLE); scroll.scrollTo(0, 0); });
            scroll.scrollTo(0, 0);
            var window = sheet.getWindow();
            if (sheet.isShowing() && window != null) sizeReaderSheet(window, selected);
        };
        for (int i = 0; i < names.length; i++) {
            int section = i;
            var tab = sheetButton(tabs, names[i], icons[i], i == readerSection, false, () -> activate.accept(section));
            tab.setMinHeight(dp(44));
        }
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        activate.accept(readerSection);
        sheet.setView(panel, 0, 0, 0, 0);
        sheet.show();
        var window = sheet.getWindow();
        if (window == null) return;
        var surface = GoldTheme.surface(reversed ? GoldTheme.REVERSED_CANVAS : GoldTheme.CANVAS, 0, 0);
        float r = dp(18);
        surface.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
        window.setBackgroundDrawable(surface);
        window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        window.setDimAmount(.30f);
        sizeReaderSheet(window, readerSection);
    }

    private void sizeReaderSheet(android.view.Window window, int section) {
        float fraction = section == 0 ? .47f : section == 1 ? .52f : .60f;
        int height = root.getHeight() > 0 ? root.getHeight() : getResources().getDisplayMetrics().heightPixels;
        int availableWidth = root.getWidth() > 0 ? root.getWidth() : getResources().getDisplayMetrics().widthPixels;
        int width = Math.min(dp(640), availableWidth);
        int minimum = dp(getResources().getConfiguration().fontScale > 1.3f ? 340 : 260);
        window.setLayout(width, Math.min(height, Math.max(minimum, Math.round(height * fraction))));
    }

    private LinearLayout sheetRow(LinearLayout body) {
        var row = new LinearLayout(this);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        body.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    private Button sheetButton(LinearLayout row, String label, String symbol, boolean gold, boolean stacked, Runnable action) {
        button(row, label, gold, action == null ? () -> { } : action);
        var control = (Button) row.getChildAt(row.getChildCount() - 1);
        control.setTextSize(13);
        control.setMinHeight(dp(48));
        control.setPadding(dp(3), dp(3), dp(3), dp(3));
        if (symbol != null) {
            var icon = new android.graphics.drawable.Drawable() {
                final android.graphics.Paint ink = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                @Override public void draw(android.graphics.Canvas canvas) {
                    var b = getBounds();
                    ink.setColor(GoldTheme.INK);
                    ink.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
                    ink.setTextAlign(android.graphics.Paint.Align.CENTER);
                    ink.setTextSize(b.height() * .9f);
                    if (ink.measureText(symbol) > b.width()) ink.setTextSize(ink.getTextSize() * b.width() / ink.measureText(symbol));
                    canvas.drawText(symbol, b.exactCenterX(), b.exactCenterY() - (ink.ascent() + ink.descent()) / 2, ink);
                }
                @Override public void setAlpha(int alpha) { }
                @Override public void setColorFilter(android.graphics.ColorFilter filter) { }
                @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
            };
            icon.setBounds(0, 0, dp(stacked ? 19 : 17), dp(stacked ? 19 : 17));
            control.setCompoundDrawablesRelative(stacked ? null : icon, stacked ? icon : null, null, null);
        }
        if (action == null) { control.setEnabled(false); control.setAlpha(.45f); }
        return control;
    }

    private Runnable leaveSheet(AlertDialog sheet, Runnable next) {
        return () -> { sheet.dismiss(); next.run(); };
    }

    private void addDisplaySheet(LinearLayout body, AlertDialog sheet) {
        boolean hafs = edition == PrintIndex.Edition.HAFS;
        boolean textMode = isTextReader();
        var quick = sheetRow(body);
        sheetButton(quick, "انقسام الشاشة", "↕", hafs && splitReader, true,
            hafs ? leaveSheet(sheet, () -> setReadingMode(false, !splitReader)) : null);
        sheetButton(quick, "إضاءة مستمرة", "☼", displayOption("keep_screen_on", false), true,
            leaveSheet(sheet, () -> changeQuickDisplay("keep_screen_on")));
        sheetButton(quick, "القراءة الليلية", "☾", displayOption("night_reading", false), true,
            leaveSheet(sheet, () -> changeQuickDisplay("night_reading")));
        sheetButton(quick, "تكبير الصفحة", "⛶", fillHeight && page > 2 && !showingSpread() && !textMode, true,
            page > 2 && !showingSpread() && !textMode ? leaveSheet(sheet, this::togglePageFit) : null);
        var modes = sheetRow(body);
        sheetButton(modes, "القرآن مصوّر", "▣", !textMode, false,
            leaveSheet(sheet, () -> setReadingMode(false, false)));
        sheetButton(modes, "القرآن نصّي", "ت", textMode, false,
            hafs ? leaveSheet(sheet, () -> setReadingMode(true, false)) : null);
        var editions = sheetRow(body);
        String selectedEdition = edition == PrintIndex.Edition.HAFS && pages.includesTajweed()
            ? hafsStyle.label : edition.label;
        sheetButton(editions, selectedEdition, "▣", true, false, leaveSheet(sheet, this::chooseEdition));
        var caption = text("لون الخلفية", 13);
        strengthenLabel(caption);
        body.addView(caption);
        var swatches = sheetRow(body);
        for (var color : PrintedPage.Paper.values()) {
            var swatch = sheetButton(swatches, color == paper ? "✓" : "", null, false, false, leaveSheet(sheet, () -> {
                paper = color;
                preferences.edit().putString("paper", color.name()).apply();
                openPage(page, currentVerse);
            }));
            var chip = new android.graphics.drawable.GradientDrawable();
            chip.setColor(Color.parseColor(color.color));
            chip.setCornerRadius(dp(3));
            chip.setStroke(dp(color == paper ? 2 : 1), color == paper ? GoldTheme.GOLD_EDGE : 0xFFABA7A0);
            swatch.setBackground(chip);
            swatch.setSelected(color == paper);
            swatch.setContentDescription(color.label);
        }
        var extra = sheetRow(body);
        sheetButton(extra, "ثيمات اللمعان", null, true, false, leaveSheet(sheet, this::chooseFinish));
        sheetButton(extra, borderless ? "إظهار الإطار" : "إخفاء الإطار", null, false, false, leaveSheet(sheet, this::toggleFrame));
        sheetButton(sheetRow(body), "خصائص العرض", null, true, false, leaveSheet(sheet, this::showDisplaySettings));
    }

    private void addAudioSheet(LinearLayout body, AlertDialog sheet, PrintIndex.Address verse) {
        boolean hafs = edition == PrintIndex.Edition.HAFS;
        int first = hafs ? verse.verse() : 0;
        sheetButton(sheetRow(body), RecitationDialog.RECITER + " · حفص", "♫", true, false, leaveSheet(sheet, this::chooseReciter));
        var transport = sheetRow(body);
        int chapterLength = hafs ? quran.chapter(verse.surah()).size() : 0;
        var session = recitation;
        if (session == null) {
            sheetButton(transport, "السابق", "»", false, true, first > 1 ?
                leaveSheet(sheet, () -> playFromReader(verse.surah(), first - 1)) : null);
            sheetButton(transport, "تشغيل", "▷", true, true,
                hafs ? leaveSheet(sheet, () -> playFromReader(verse.surah(), first)) : null);
            sheetButton(transport, "إيقاف", "□", false, true, null);
            sheetButton(transport, "التالي", "«", true, true, first > 0 && first < chapterLength ?
                leaveSheet(sheet, () -> playFromReader(verse.surah(), first + 1)) : null);
        } else {
            sheetButton(transport, "السابق", "»", false, true,
                session.canMove(-1) ? leaveSheet(sheet, () -> session.move(-1)) : null);
            sheetButton(transport, session.paused() ? "استئناف" : "إيقاف مؤقت", session.paused() ? "▷" : "Ⅱ",
                true, true, leaveSheet(sheet, session::togglePause));
            sheetButton(transport, "إيقاف", "□", false, true, leaveSheet(sheet, session::dismiss));
            sheetButton(transport, "التالي", "«", true, true,
                session.canMove(1) ? leaveSheet(sheet, () -> session.move(1)) : null);
        }
        var settings = sheetRow(body);
        String[] names = {"فاصل زمني", "سرعة التلاوة", "تكرار الآية", "تكرار المقطع"};
        String[] values = {arabicNumber(preferences.getInt("audio_pause_seconds", 0)) + " ث",
            java.text.NumberFormat.getPercentInstance(new java.util.Locale("ar")).format(audioSpeed()),
            arabicNumber(audioRepeat()), arabicNumber(preferences.getInt("audio_rounds", 1))};
        int[] choices = {3, 0, 1, 4};
        for (int i = 0; i < names.length; i++) {
            int setting = choices[i];
            sheetButton(settings, names[i], values[i], i % 2 == 0, true,
                leaveSheet(sheet, () -> editAudioSetting(setting, this::showReaderOptions)));
        }
        var record = sheetRow(body);
        sheetButton(record, "تسجيل", "●", true, false, leaveSheet(sheet, this::recordReading));
        sheetButton(record, "استمع لتسجيلك", "♫", false, false, voicePractice.hasRecording() ? leaveSheet(sheet, this::playOwnRecording) : null);
        var range = sheetRow(body);
        sheetButton(range, "تشغيل السورة", null, true, false, leaveSheet(sheet, this::chooseSurahForPlayback));
        sheetButton(range, "مجموعة آيات", null, false, false, leaveSheet(sheet, () -> choose("اختر السورة · حفص", Surahs.NAMES, i -> chooseRecitationRange(i + 1))));
    }

    private void addMoreSheet(LinearLayout body, AlertDialog sheet, Runnable quickNavigation) {
        String[] names = {"التفسير والترجمة","أحكام التجويد","اختبار الحفظ","بحث الآيات","الانتقال السريع","أدعية من القرآن عند الختم","الإعدادات"};
        String[] icons = {"◎","س","؟","⌕","↗","◇","⚙"};
        int[] tools = {0,1,2,3,4,7,6};
        for (int i = 0; i < tools.length; i++) {
            int tool = tools[i];
            var action = sheetButton(sheetRow(body), names[i], icons[i], i % 2 == 0, false,
                tool == 4 ? quickNavigation : leaveSheet(sheet, () -> openReaderTool(tool)));
            action.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        }
        var release = sheetRow(body);
        addAppTool(release, "تحديث التطبيق", VerseIcon.UPDATE, true, leaveSheet(sheet,this::updateMenu));
        addAppTool(release, "مشاركة التطبيق", VerseIcon.SHARE, false, leaveSheet(sheet,this::shareApp));
        sheetButton(sheetRow(body), "مراجعة صفحات", "؟", true, false, leaveSheet(sheet, this::reviewPages));
        sheetButton(sheetRow(body), "النسخ الاحتياطي", null, false, false, leaveSheet(sheet,this::backupMenu));
        var navigation = java.util.Arrays.asList(new ReaderOption("فهرس السور", () -> { homeTab = HomeIndex.SURAHS; homeQuery = ""; showHome(); }),
            new ReaderOption("آيات الصفحة", this::chooseVerse), new ReaderOption("تغيير الفاصل", () -> chooseBookmark(page, currentVerse)),
            new ReaderOption("حفظ علامة", this::bookmarkCurrentPage), new ReaderOption("الانتقال إلى العلامة", this::openBookmark),
            new ReaderOption("الأجزاء والأحزاب", this::chooseDivision), new ReaderOption("مكتبتي", this::showLibrary));
        for (var item : navigation) sheetButton(sheetRow(body), item.label(), null, false, false, leaveSheet(sheet, item.action()));
        if (needsPageRetry) sheetButton(sheetRow(body), "إعادة تحميل الصفحة", null, true, false,
            leaveSheet(sheet, () -> openPage(page, currentVerse)));
    }

    private void addAppTool(LinearLayout row, String name, VerseIcon glyph, boolean main, Runnable action) {
        var button = sheetButton(row,name,null,main,false,action);
        var icon = glyph.drawable(GoldTheme.INK);
        icon.setBounds(0,0,dp(20),dp(20));
        button.setCompoundDrawablesRelative(icon,null,null,null);
        button.setCompoundDrawablePadding(dp(5));
        button.setMinHeight(dp(48));
    }

    private void shareApp() {
        shareText("وَرَتِّلِ الْقُرْآنَ · تحميل أحدث نسخة لأندرويد\n" + AppUpdates.APK);
    }

    private void updateMenu() {
        String version;
        try { version=getPackageManager().getPackageInfo(getPackageName(),0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException ignored) { version=""; }
        var choices=new ArrayList<ReaderOption>();
        var ready=AppUpdates.downloaded(this);
        if (ready!=null) choices.add(new ReaderOption("تثبيت التحديث المحمّل · "+ready.version(), ()->installUpdate(ready)));
        choices.add(new ReaderOption("التحقق من التحديثات", () -> checkUpdates(true)));
        choices.add(new ReaderOption("الوضع · " + AppUpdates.MODES[AppUpdates.mode(this)], this::updateMode));
        choices.add(new ReaderOption("تنزيل APK من GitHub", () -> openLink(AppUpdates.APK)));
        choices.add(new ReaderOption("مشاركة التطبيق", this::shareApp));
        chooseActions("تحديث التطبيق · " + version,choices);
    }

    private void updateMode() {
        choose("فحص يومي عند توفر الشبكة · التثبيت بموافقتك", AppUpdates.MODES, mode -> {
            preferences.edit().putInt("update_mode",mode).apply();
            if (!AppUpdates.schedule(this)) toast("تعذّرت الجدولة. يتوفر الفحص عند فتح التطبيق.");
            if (mode!=AppUpdates.MANUAL && android.os.Build.VERSION.SDK_INT>=33 && !ReadingReminder.notificationsAllowed(this))
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},73);
            updateMenu();
        });
    }

    private boolean checking;
    private void checkUpdates(boolean manual) {
        if (checking) { if(manual) toast("يجري التحقق من التحديثات."); return; }
        checking=true;
        if(manual) toast("جارٍ التحقق من GitHub…");
        AppUpdates.NETWORK.execute(()->{
            try {
                var release=AppUpdates.check(this);
                if (!manual && release!=null && AppUpdates.mode(this)==AppUpdates.AUTO)
                    AppUpdates.download(this,release,true);
                runOnUiThread(()->{
                    checking=false;
                    if(isFinishing() || isDestroyed() || (!manual && (AppUpdates.mode(this)==AppUpdates.MANUAL || screen!=Screen.HOME))) return;
                    if (release==null) { if(manual) toast("لديك أحدث إصدار."); return; }
                    show(dialog("إصدار جديد · " + release.version()).setMessage("يتحقق التطبيق من الملف والتوقيع قبل فتح مثبّت Android.")
                        .setPositiveButton("تحديث الآن",(d,i)->installUpdate(release)));
                });
            } catch (Exception error) {
                runOnUiThread(()->{
                    checking=false;
                    if(manual && !isDestroyed()) toast("تعذّر التحقق من GitHub. حاول مجددًا.");
                });
            }
        });
    }

    private AppUpdates.Release pendingUpdate;
    private AppUpdates.Release installing;
    private boolean installerReady;

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) launchInstallerIfReady();
    }

    private void launchInstallerIfReady() {
        if (!installerReady || isDestroyed() || isFinishing() || !hasWindowFocus()) return;
        installerReady=false;
        installing=null;
        try { startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(UpdateFile.URI,UpdateFile.TYPE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); }
        catch (RuntimeException error) { toast("تعذّر فتح مثبّت Android."); }
    }
    private void installUpdate(AppUpdates.Release release) {
        if (!getPackageManager().canRequestPackageInstalls()) {
            show(dialog("السماح بالتحديث").setMessage("اسمح لهذا التطبيق بتثبيت التحديث من إعدادات Android ثم ارجع للمتابعة.")
                .setPositiveButton("فتح الإعدادات",(d,i)->{
                    pendingUpdate=release;
                    try { startActivityForResult(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        android.net.Uri.parse("package:"+getPackageName())),74); }
                    catch (android.content.ActivityNotFoundException error) { pendingUpdate=null; toast("تعذّر فتح إعدادات التثبيت."); }
                }));
            return;
        }
        if (installing!=null) return;
        installing=release;
        toast("جارٍ تجهيز التحديث والتحقق من توقيعه…");
        AppUpdates.NETWORK.execute(()->{
            try {
                AppUpdates.download(this,release,false);
                runOnUiThread(()->{
                    installerReady=true;
                    launchInstallerIfReady();
                });
            } catch (Exception failure) {
                runOnUiThread(()->{installing=null;toast("تعذّر تنزيل التحديث أو التحقق منه.");});
            }
        });
    }

    private boolean isTextReader() {
        return edition == PrintIndex.Edition.HAFS && displayOption("text_reading", false);
    }

    private void setReadingMode(boolean text, boolean split) {
        if (edition != PrintIndex.Edition.HAFS || (text == isTextReader() && split == splitReader)) return;
        splitReader = split;
        preferences.edit().putBoolean("text_reading", text).putBoolean("reader_split",split).apply();
        openPage(page, currentVerse);
    }

    private void changeQuickDisplay(String key) {
        preferences.edit().putBoolean(key, !displayOption(key, false)).apply();
        openPage(page, currentVerse);
    }

    private void togglePageFit() {
        fillHeight = !fillHeight;
        preferences.edit().putBoolean("reader_fill_height", fillHeight).apply();
        if (currentPaperFrame != null) currentPaperFrame.setFillHeight(fillHeight && page > 2);
        drawArtwork();
    }

    private int readerPaperColor() {
        return displayOption("night_reading", false) ? 0xFF242620 : Color.parseColor(paper.color);
    }

    private boolean showingSpread() {
        return review == null && rangeAnchor == null && page < PrintIndex.PAGE_COUNT && !isTextReader() && (edition!=PrintIndex.Edition.HAFS || !splitReader) && displayOption("two_pages", false)
            && getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
    }

    private void drawArtwork() {
        if (pageView != null && currentArtwork != null) {
            if (review == null && displayOption("accessible_text", false) && edition == PrintIndex.Edition.HAFS) {
                var descriptions = new ArrayList<String>();
                for (var address : index().verses(page)) descriptions.add(verseLabel(address) + " " + verseContent(address));
                currentPaperFrame.setContentDescription(String.join("\n", descriptions));
            }
            pageView.display(currentArtwork, paper, page, fillHeight && !showingSpread(), currentVerse,
                displayOption("night_reading", false), review == null ? "" : review.masks(index().verses(page)),
                edition == PrintIndex.Edition.HAFS && hafsStyle == HafsStyle.INK && pages.includesTajweed());
        }
    }

    private void toggleFrame() {
        borderless = !borderless;
        preferences.edit().putBoolean("reader_borderless", borderless).apply();
        openPage(page, currentVerse);
    }

    private void openVerseAt(float x, float y) {
        if (isTextReader() && textPane != null) {
            var address = textPane.verseAt(x, y);
            if (address != null) {
                int[] origin = new int[2];
                textPane.getLocationOnScreen(origin);
                showVerseActions(address, new android.graphics.PointF(origin[0] + x, origin[1] + y));
            }
            return;
        }
        var source = pageView;
        if (source == null) return;
        source.verseAt(x, y, address -> {
            if (source == pageView && !isDestroyed() && address != null && index().verses(page).contains(address)) {
                int[] location = new int[2];
                source.getLocationOnScreen(location);
                showVerseActions(address, new android.graphics.PointF(location[0] + x, location[1] + y));
            }
        });
    }

    private String verseLabel(PrintIndex.Address address) {
        return Surahs.NAMES[address.surah() - 1] + " · الآية " + arabicNumber(address.verse());
    }

    private void showVerseActions(PrintIndex.Address address) { showVerseActions(address, null); }

    private void showVerseActions(PrintIndex.Address address, android.graphics.PointF touch) {
        currentVerse = address;
        highlightReaderVerse(address);
        if (rangeAnchor != null) { rangeOptions(address); return; }
        var place = new ReadingJournal.Place(edition, page, address);
        var bubble = new AlertDialog.Builder(this).create();
        var wheel = new FrameLayout(this);
        wheel.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        wheel.setContentDescription(verseLabel(address));
        wheel.setOnClickListener(view -> bubble.dismiss());
        boolean hafs = edition == PrintIndex.Edition.HAFS;
        verseWheelButton(wheel, bubble, VerseIcon.MARK, "تغيير الفاصل", 0,
            () -> chooseBookmark(place.page(), address));
        if (hafs) {
            verseWheelButton(wheel, bubble, VerseIcon.PLAY, "تشغيل الآية · ياسر سلامة", 1,
                () -> startPlayback(address.surah(), address.verse(), address.verse()));
            verseWheelButton(wheel, bubble, VerseIcon.SHARE, "مشاركة نص الآية", 2,
                () -> shareText(verseContent(address) + "\n" + verseLabel(address)));
            verseWheelButton(wheel, bubble, VerseIcon.COPY, "نسخ نص الآية", 3, () -> copyVerse(address));
            verseWheelButton(wheel, bubble, VerseIcon.BOOK, "التفسير والترجمة", 6, () -> showTranslations(address));
        }
        verseWheelButton(wheel, bubble, VerseIcon.QUIZ, "اختبار الحفظ", 4, this::reviewPage);
        verseWheelButton(wheel, bubble, VerseIcon.NOTE, "كتابة ملاحظة", 5, () -> editNote(place));
        verseWheelButton(wheel, bubble, VerseIcon.CLOSE, "إغلاق", -1, () -> {});
        var range = new LinearLayout(this);
        sheetButton(range, "بدء التحديد", null, true, false, () -> {
            bubble.dismiss();
            if (recitation != null) recitation.dismiss();
            rangeAnchor = address;
            openPage(page, address);
            toast("انتقل إلى آخر آية واضغط عليها مطولاً.");
        });
        var below = new FrameLayout.LayoutParams(-1, dp(52), Gravity.BOTTOM);
        wheel.addView(range, below);
        bubble.setView(wheel, 0, 0, 0, 0);
        bubble.show();
        var window = bubble.getWindow();
        if (window == null) return;
        window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        window.setDimAmount(0f);
        window.setElevation(0);
        int size = dp(VerseIcon.WHEEL_SIZE);
        window.setLayout(size, size + dp(52));
        if (touch == null) return;
        int[] origin = new int[2];
        root.getLocationOnScreen(origin);
        window.setGravity(Gravity.TOP | Gravity.LEFT);
        var attributes = window.getAttributes();
        // The dialog's gravity is relative to the app's available window, not to display pixels.
        attributes.x = Math.max(0, Math.min(root.getWidth() - size, Math.round(touch.x - origin[0]) - size / 2));
        attributes.y = Math.max(0, Math.min(root.getHeight() - size - dp(52), Math.round(touch.y - origin[1]) - size / 2));
        window.setAttributes(attributes);
    }

    private void verseWheelButton(FrameLayout wheel, AlertDialog bubble, VerseIcon glyph,
                                  String label, int slot, Runnable action) {
        var button = new android.widget.ImageButton(this);
        button.setImageDrawable(glyph.drawable(GoldTheme.INK));
        button.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        button.setPadding(dp(13), dp(13), dp(13), dp(13));
        button.setContentDescription(label);
        button.setTooltipText(label);
        var face = GoldTheme.surface(slot < 0 ? secondary() : primary(), dp(24), dp(1));
        var surface = new android.graphics.drawable.InsetDrawable(face, dp(4));
        button.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x33795A20), surface, null));
        button.setElevation(dp(2));
        button.setOnClickListener(view -> { bubble.dismiss(); action.run(); });
        int offset = dp(VerseIcon.WHEEL_SIZE - 48) / 2;
        double angle = 2 * Math.PI * slot / 7;
        var position = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.LEFT);
        position.leftMargin = offset + (slot < 0 ? 0 : (int) Math.round(dp(54) * Math.sin(angle)));
        position.topMargin = offset - (slot < 0 ? 0 : (int) Math.round(dp(54) * Math.cos(angle)));
        wheel.addView(button, position);
    }

    private String verseContent(PrintIndex.Address address) {
        var verses = quran.chapter(address.surah());
        return address.verse() <= verses.size() ? verses.get(address.verse() - 1).text() : "";
    }

    private void copyVerse(PrintIndex.Address address) {
        var clipboard = getSystemService(android.content.ClipboardManager.class);
        if (clipboard == null) {
            toast("تعذّر الوصول إلى الحافظة.");
            return;
        }
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(verseLabel(address), verseContent(address)));
        toast("نُسخ نص الآية.");
    }

    private void shareText(String content) {
        Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, content);
        startActivity(Intent.createChooser(share, "مشاركة"));
    }

    private void showTranslations(PrintIndex.Address address) {
        choose("التفسير والترجمة · حفص", new String[]{"التفسير الميسر", "الترجمة الإنجليزية"}, selected -> {
            String source = selected == 0 ? "arabic_moyassar" : "english_saheeh";
            openLink("https://quranenc.com/ar/browse/" + source + "/" + address.surah() + "-" + address.verse());
        });
    }

    private void openLink(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))); }
        catch (android.content.ActivityNotFoundException error) { toast("تعذّر فتح الرابط."); }
    }

    private LinearLayout pageSlider(Runnable dismiss) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(3), 0, dp(3), dp(2));
        TextView position = text("موضع الشريط · " + pageDescription(page), 15);
        strengthenLabel(position);
        panel.addView(position);
        SeekBar bar = new SeekBar(this);
        bar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        bar.setContentDescription("اختر رقم الصفحة");
        bar.setMax(PrintIndex.PAGE_COUNT - 1);
        bar.setProgress(page - 1);
        bar.setMinHeight(dp(48));
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(reversed ? GoldTheme.SILVER_EDGE : GoldTheme.GOLD_EDGE));
        panel.addView(bar);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar view, int progress, boolean user) { position.setText("موضع الشريط · " + pageDescription(progress + 1)); }
            public void onStartTrackingTouch(SeekBar view) { }
            public void onStopTrackingTouch(SeekBar view) { }
        });
        LinearLayout actions = new LinearLayout(this);
        panel.addView(actions);
        button(actions, "انتقال", true, () -> {
            dismiss.run();
            int target = bar.getProgress() + 1;
            if (target != page) openPage(target);
        });
        button(actions, "حفظ موضع الشريط", false, () -> {
            dismiss.run();
            int target = bar.getProgress() + 1;
            chooseBookmark(target, target == page ? currentVerse : null);
        });
        return panel;
    }

    private String pageDescription(int target) {
        return Surahs.NAMES[index().verses(target).get(0).surah() - 1] + " · ص " + arabicNumber(target);
    }

    private boolean saveBookmark(ReadingJournal.Place place) {
        if (!journal.save(ReadingJournal.Shelf.BOOKMARKS, place, "", 120)) {
            toast("وصلت إلى ١٢٠ فاصلاً. احذف فاصلاً قبل إضافة آخر.");
            return false;
        }
        var changes = preferences.edit().putInt("mark_page_" + place.edition().key, place.page());
        if (place.edition() == PrintIndex.Edition.HAFS) changes.remove("bookmark_chapter").remove("bookmark_verse");
        changes.apply();
        updateMarkers();
        return true;
    }

    private void chooseBookmark(int target, PrintIndex.Address verse) {
        var entries = journal.entries(ReadingJournal.Shelf.BOOKMARKS).stream()
            .filter(entry -> entry.place().edition() == edition).collect(java.util.stream.Collectors.toList());
        int legacy = bookmarkPage();
        if (legacy > 0 && entries.stream().noneMatch(entry -> entry.place().page() == legacy)) {
            entries.add(new ReadingJournal.Entry(new ReadingJournal.Place(edition, legacy, null), ""));
        }
        List<String> labels = new ArrayList<>();
        labels.add("فاصل جديد");
        for (var entry : entries) {
            var place = entry.place();
            labels.add("سورة " + (place.verse() == null ? pageDescription(place.page()) : verseLabel(place.verse())));
        }
        var rows = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, labels) {
            @Override public View getView(int index, View recycled, ViewGroup parent) {
                var row = text(getItem(index), 16);
                row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                row.setPadding(dp(16), dp(11), dp(16), dp(11));
                row.setMinHeight(dp(60));
                var ribbon = VerseIcon.MARK.drawable(index == 0 ? 0xFFE33737 : 0xFF4BA76A);
                ribbon.setBounds(0, 0, dp(22), dp(22));
                row.setCompoundDrawablesRelative(ribbon, null, null, null);
                row.setCompoundDrawablePadding(dp(12));
                var card = new android.graphics.drawable.GradientDrawable();
                card.setColor(Color.WHITE);
                card.setCornerRadius(dp(5));
                card.setStroke(dp(1), 0xFFEAE7E3);
                row.setBackground(new android.graphics.drawable.InsetDrawable(card, dp(10), dp(3), dp(10), dp(3)));
                return row;
            }
        };
        var chooser = show(dialog("تغيير الفاصل الحالي").setAdapter(rows, (d, selected) -> {
            if (selected == 0) {
                if (saveBookmark(new ReadingJournal.Place(edition, target, verse))) toast("حُفظ الفاصل.");
            } else {
                var saved = entries.get(selected - 1).place();
                saveBookmark(saved);
                openPlace(saved);
            }
        }));
        chooser.getListView().setDivider(null);
        chooser.getButton(AlertDialog.BUTTON_NEGATIVE).setBackgroundColor(Color.TRANSPARENT);
        if (chooser.getWindow() != null) chooser.getWindow().setDimAmount(.60f);

    }

    private void openPlace(ReadingJournal.Place place) {
        selectEdition(place.edition());
        openPage(place.page(), place.verse());
    }

    private String placeLabel(ReadingJournal.Place place) {
        if (place.chapterNote() && place.verse()!=null)
            return "سورة " + Surahs.NAMES[place.verse().surah()-1] + " · " + place.edition().label;
        String position = place.verse() == null
            ? Surahs.NAMES[indexes.get(place.edition()).verses(place.page()).get(0).surah() - 1]
            : verseLabel(place.verse());
        return position + " · ص " + arabicNumber(place.page()) + " · " + place.edition().label;
    }

    private boolean displayOption(String key, boolean fallback) {
        return preferences.getBoolean(key, fallback);
    }

    private void applyReaderWindow() {
        boolean reading = screen == Screen.READER;
        int keep = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        if (reading && displayOption("keep_screen_on", false)) getWindow().addFlags(keep);
        else getWindow().clearFlags(keep);
        boolean immersive = reading && displayOption("full_screen", false);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            var controller = getWindow().getDecorView().getWindowInsetsController();
            if (controller != null) {
                controller.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                if (immersive) controller.hide(WindowInsets.Type.systemBars());
                else controller.show(WindowInsets.Type.systemBars());
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(immersive ? View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY : 0);
        }
    }

    private void showSettings() {
        choose("الإعدادات", new String[]{"خصائص العرض", "إدارة التنزيلات", "التنبيهات", "إشعارات Android", "عن التطبيق", "نسخ واستعادة", "تحديث التطبيق", "مشاركة التطبيق"}, selected -> {
            switch (selected) {
                case 0 -> showDisplaySettings();
                case 1 -> showDownloads();
                case 2 -> showReminders();
                case 3 -> startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName()));
                case 4 -> show(dialog("عن التطبيق").setMessage(
                    "وَرَتِّلِ الْقُرْآنَ · قراءة حفص وورش\nالصفحات المصورة من Quran SVG · التلاوة للشيخ ياسر سلامة")
                    .setPositiveButton("تم", null));
                case 5 -> backupMenu();
                case 6 -> updateMenu();
                case 7 -> shareApp();
            }
        });
    }

    private void displayToggle(LinearLayout content, String label, String key, boolean fallback) {
        android.widget.CheckBox option = new android.widget.CheckBox(this);
        option.setText(label);
        option.setTextColor(GoldTheme.INK);
        option.setTextSize(15);
        strengthenLabel(option);
        option.setMinHeight(dp(48));
        option.setChecked(displayOption(key, fallback));
        option.setButtonTintList(android.content.res.ColorStateList.valueOf(reversed ? GoldTheme.SILVER_EDGE : GoldTheme.GOLD_EDGE));
        option.setOnCheckedChangeListener((view, enabled) -> {
            preferences.edit().putBoolean(key, enabled).apply();
            if ("reader_borderless".equals(key)) borderless = enabled;
            if ("text_reading".equals(key) && enabled) {
                splitReader=false;
                preferences.edit().putBoolean("reader_split",false).apply();
            }
            applyReaderWindow();
            if (screen == Screen.READER) openPage(page, currentVerse);
        });
        content.addView(option);
    }

    private void showDisplaySettings() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), 0, dp(12), dp(10));
        scroll.addView(content);
        var options = dialog("خصائص العرض").create();
        LinearLayout theme = new LinearLayout(this);
        content.addView(theme);
        button(theme, "عكس المعادن", true, () -> { options.dismiss(); toggleMetals(); });
        button(theme, "لون الورق", false, () -> { options.dismiss(); choosePaper(); });
        LinearLayout finish = new LinearLayout(this);
        content.addView(finish);
        button(finish, "ثيمات اللمعان", true, () -> { options.dismiss(); chooseFinish(); });
        LinearLayout editionOptions = new LinearLayout(this);
        content.addView(editionOptions);
        button(editionOptions, "طبعة المصحف", true, () -> { options.dismiss(); chooseEdition(); });
        button(editionOptions, "عدد المواضع الأخيرة", false, () -> {
            options.dismiss();
            choose("عدد المواضع الأخيرة", new String[]{"٥ صفحات", "١٠ صفحات", "٢٠ صفحة", "٥٠ صفحة"}, i ->
                preferences.edit().putInt("recent_limit", new int[]{5, 10, 20, 50}[i]).apply());
        });
        displayToggle(content, "إخفاء الإطار", "reader_borderless", false);
        displayToggle(content, "القراءة الليلية", "night_reading", false);
        displayToggle(content, "إبقاء الشاشة مضاءة أثناء القراءة", "keep_screen_on", false);
        displayToggle(content, "القراءة بكامل الشاشة", "full_screen", false);
        displayToggle(content, "تحديد الآية عند تلاوتها · حفص", "highlight_audio", true);
        displayToggle(content, "إظهار معلومات الصفحة", "show_page_info", true);
        displayToggle(content, "إظهار الجزء والحزب", "show_divisions", true);
        displayToggle(content, "التقليب بمفاتيح الصوت", "volume_turn", false);
        displayToggle(content, "التقليب الرأسي", "vertical_turn", false);
        displayToggle(content, "عرض صفحتين في الوضع الأفقي", "two_pages", false);
        displayToggle(content, "عرض نصي · حفص", "text_reading", false);
        displayToggle(content, "صوت عند فتح التطبيق", "startup_sound", false);
        displayToggle(content, "النص الميسّر لقارئ الشاشة · حفص", "accessible_text", false);
        options.setView(scroll);
        show(options);
    }

    private void openReaderTool(int selected) {
        var address = currentVerse == null ? index().verses(page).get(0) : currentVerse;
        switch (selected) {
            case 0 -> {
                if (edition == PrintIndex.Edition.HAFS) showTranslations(address);
                else toast("يتوفر ربط التفسير بترقيم حفص.");
            }
            case 1 -> show(dialog("أحكام التجويد")
                .setItems(new String[]{"أحكام النون الساكنة والتنوين", "أحكام الميم الساكنة", "المدود", "القلقلة"}, (d, i) -> {
                    String[] explanations = {
                        "الإظهار مع ء هـ ع ح غ خ. الإدغام مع يرملون، والغنة مع ينمو في مواضع الإدغام. الإقلاب عند الباء، والإخفاء عند بقية الحروف.",
                        "الإخفاء الشفوي عند الباء، والإدغام الشفوي مع الميم، والإظهار الشفوي مع بقية الحروف.",
                        "المد الطبيعي حركتان. يختلف مقدار المد الفرعي بحسب سببه وطريق القراءة.",
                        "حروفها ق ط ب ج د. تظهر القلقلة إذا سكن الحرف منها، وتقوى عند الوقف."
                    };
                    show(dialog("أحكام التجويد").setMessage(explanations[i]).setPositiveButton("تم", null));
                }));
            case 2 -> reviewPage();
            case 3 -> searchDialog();
            case 4 -> jumpDialog();
            case 5 -> showLibrary();
            case 6 -> showSettings();
            case 7 -> showClosingPrayers();
        }
    }

    private void showClosingPrayers() {
        String[] prayers = {"دعاء بخير الدنيا والآخرة", "دعاء بثبات القلب", "دعاء بالمغفرة"};
        var addresses = new PrintIndex.Address[]{new PrintIndex.Address(2, 201),
            new PrintIndex.Address(3, 8), new PrintIndex.Address(14, 41)};
        choose("أدعية من القرآن عند الختم", prayers, i -> show(dialog(verseLabel(addresses[i]))
            .setMessage(verseContent(addresses[i])).setPositiveButton("تم", null)));
    }

    private void showDownloads() {
        choose("إدارة التنزيلات", new String[]{"تنزيل صفحات المصحف", "تنزيل تلاوة سورة · ياسر سلامة", "التسجيلات المحمّلة"}, option -> {
            if (option == 0 && pages.includesCompleteEditions()) {
                show(dialog("صفحات المصحف").setMessage("جميع صفحات الطبعات المثبّتة جاهزة للقراءة دون إنترنت.")
                    .setPositiveButton("تم", null));
            } else if (option == 0) downloadPageRange();
            else if (option == 1) choose("تنزيل تلاوة سورة · حفص", Surahs.NAMES, item -> downloadRecitation(item + 1));
            else showOfflineAudio();
        });
    }

    private void showOfflineAudio() {
        var available = new ArrayList<Integer>();
        for (int i = 1; i <= Surahs.NAMES.length; i++) if (OfflineAudio.file(this, i).isFile()) available.add(i);
        if (available.isEmpty()) { toast("لا توجد تلاوات محمّلة."); return; }
        String[] names = available.stream().map(i -> Surahs.NAMES[i - 1]).toArray(String[]::new);
        choose("التسجيلات المحمّلة", names, selected -> {
            int surah = available.get(selected);
            choose(names[selected], new String[]{"تشغيل", "حذف التسجيل"}, i -> {
                if (i == 0) confirmPlayback(surah, 0);
                else show(dialog("حذف التسجيل؟").setPositiveButton("حذف", (d, which) -> {
                    new android.util.AtomicFile(OfflineAudio.file(this, surah)).delete();
                    showOfflineAudio();
                }));
            });
        });
    }

    private void downloadRecitation(int surah) {
        runDownload("تنزيل · " + Surahs.NAMES[surah - 1], progress -> {
            OfflineAudio.download(this, surah);
            return "اكتمل تنزيل التلاوة.";
        });
    }

    private void downloadPageRange() {
        PrintIndex.Edition selected = edition;
        var from = input("من الصفحة");
        var to = input("إلى الصفحة");
        for (var field : new EditText[]{from, to}) field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        from.setText(Integer.toString(page));
        to.setText(Integer.toString(Math.min(PrintIndex.PAGE_COUNT, page + 19)));
        var form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(16), 0, dp(16), 0);
        form.addView(text("من الصفحة", 14)); form.addView(from);
        form.addView(text("إلى الصفحة", 14)); form.addView(to);
        var picker = show(dialog("تنزيل صفحات · " + selected.label).setView(form).setPositiveButton("تنزيل", null));
        picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                int first = Integer.parseInt(from.getText().toString().trim());
                int last = Integer.parseInt(to.getText().toString().trim());
                if (first < 1 || last > PrintIndex.PAGE_COUNT || first > last) throw new NumberFormatException();
                picker.dismiss();
                runDownload("تنزيل صفحات المصحف", progress -> {
                    for (int current = first; current <= last; current++) {
                        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                        pages.keepOffline(selected, current, indexes.get(selected).verses(current));
                        int count = current - first + 1;
                        runOnUiThread(() -> { if (progress.isShowing()) progress.setMessage("تم تنزيل " + arabicNumber(count)
                            + " من " + arabicNumber(last - first + 1)); });
                    }
                    return "اكتمل تنزيل الصفحات.";
                });
            } catch (NumberFormatException error) {
                to.setError("اختر نطاقاً من ١ إلى ٦٠٤.");
            }
        });
    }

    private interface Download { String run(AlertDialog progress) throws Exception; }

    private void runDownload(String title, Download operation) {
        var progress = show(dialog(title).setMessage("جارٍ التنزيل…"));
        var job = worker.submit(() -> {
            String status;
            try { status = operation.run(progress); }
            catch (Exception error) { status = "تعذّر إكمال التنزيل. يمكنك إعادة المحاولة."; }
            String result = status;
            runOnUiThread(() -> {
                if (!isDestroyed() && progress.isShowing()) {
                    progress.dismiss();
                    toast(result);
                }
            });
        });
        progress.setOnDismissListener(ignored -> { if (!job.isDone()) job.cancel(true); });
    }

    private void openReminderLocation() {
        int surah = getIntent().getIntExtra("reminder_surah", 0);
        int target = index().pageFor(surah, 1);
        if (target > 0) openPage(target, new PrintIndex.Address(surah,1));
        else resumeReading();
    }

    private void showReminders() {
        boolean enabled = preferences.getBoolean("reminder_enabled", false);
        String[] labels = {"تنبيه يومي للقراءة", "تنبيه لقراءة سورة", enabled ? "إيقاف التنبيه الحالي" : "حالة التنبيه"};
        choose("التنبيهات", labels, selected -> {
            if (selected == 2) {
                preferences.edit().putBoolean("reminder_enabled", false).apply();
                ReadingReminder.schedule(this);
                toast(enabled ? "أُوقف التنبيه." : "لا يوجد تنبيه مفعّل.");
            } else if (selected == 0) pickReminderTime("وقت قراءة المصحف", 0);
            else choose("اختر سورة للتذكير", Surahs.NAMES, item -> pickReminderTime("وقت قراءة سورة " + Surahs.NAMES[item], item + 1));
        });
    }

    private void pickReminderTime(String title, int surah) {
        new android.app.TimePickerDialog(this, (view, hour, minute) -> {
            preferences.edit().putString("reminder_title", title).putInt("reminder_surah", surah).putInt("reminder_hour", hour)
                .putInt("reminder_minute", minute).putBoolean("reminder_enabled", true).apply();
            ReadingReminder.schedule(this);
            if (!ReadingReminder.notificationsAllowed(this) && android.os.Build.VERSION.SDK_INT >= 33) {
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REMINDER_PERMISSION);
            } else {
                toast("ضُبط التنبيه اليومي.");
            }
        }, preferences.getInt("reminder_hour", 20), preferences.getInt("reminder_minute", 0), true).show();
    }

    private void showReadingPlan() {
        int first = preferences.getInt("plan_first", 0);
        if (first == 0) {
            editReadingPlan();
            return;
        }
        int end = preferences.getInt("plan_end", PrintIndex.PAGE_COUNT);
        int next = preferences.getInt("plan_next", first);
        int days = preferences.getInt("plan_days", 30);
        int activeDays = ReadingJournal.activeReadingDays(preferences.getInt("plan_weekdays", 127), days,
            preferences.getLong("plan_started", java.time.LocalDate.now().toEpochDay()));
        int daily = (end - first + Math.max(1, activeDays)) / Math.max(1, activeDays);
        int target = Math.min(next, end);
        String message = next > end ? "اكتملت الختمة." : "ورد القراءة من ص " + arabicNumber(target)
            + " إلى ص " + arabicNumber(Math.min(end, target + daily - 1));
        var view = dialog("ختمة القراءة").setMessage(message).setNeutralButton("تعديل الخطة", (d, which) -> editReadingPlan());
        if (next <= end) {
            var planEdition = enumValue(PrintIndex.Edition.class, preferences.getString("plan_edition", "HAFS"), PrintIndex.Edition.HAFS);
            view.setPositiveButton("فتح الورد", (d, which) -> openPlace(new ReadingJournal.Place(planEdition, target, null)));
            view.setItems(new String[]{"تسجيل إتمام الورد"}, (d, which) -> {
                preferences.edit().putInt("plan_next", Math.min(end + 1, next + daily)).apply();
                if (screen == Screen.HOME) showHome();
                showReadingPlan();
            });
            // AlertDialog shows either a message or a list. Keep the progress in its title.
            view.setTitle(message).setMessage(null);
        }
        show(view);
    }

    private void editReadingPlan() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(16), 0, dp(16), 0);
        int[] defaults = {preferences.getInt("plan_first", 1), preferences.getInt("plan_end", 604), preferences.getInt("plan_days", 30)};
        EditText[] fields = new EditText[3];
        String[] labels = {"من الصفحة", "إلى الصفحة", "المدة بالأيام"};
        for (int i = 0; i < fields.length; i++) {
            form.addView(text(labels[i], 14));
            var field = input(labels[i]);
            field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            field.setText(Integer.toString(defaults[i]));
            form.addView(field);
            fields[i] = field;
        }
        form.addView(text("أيام القراءة الأسبوعية", 15));
        String[] weekdays = {"الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت", "الأحد"};
        var dayOptions = new android.widget.CheckBox[weekdays.length];
        int selectedDays = preferences.getInt("plan_weekdays", 127);
        for (int i = 0; i < weekdays.length; i++) {
            dayOptions[i] = new android.widget.CheckBox(this);
            dayOptions[i].setText(weekdays[i]);
            dayOptions[i].setChecked((selectedDays & (1 << i)) != 0);
            form.addView(dayOptions[i]);
        }
        var scroll = new ScrollView(this);
        scroll.addView(form);
        var plan = show(dialog("إعداد ختمة · " + edition.label).setView(scroll).setPositiveButton("حفظ", null));
        plan.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                int first = Integer.parseInt(fields[0].getText().toString().trim());
                int end = Integer.parseInt(fields[1].getText().toString().trim());
                int days = Integer.parseInt(fields[2].getText().toString().trim());
                if (first < 1 || end < first || end > PrintIndex.PAGE_COUNT || days < 1 || days > end - first + 1) {
                    throw new NumberFormatException();
                }
                int weekdaysMask = 0;
                for (int i = 0; i < dayOptions.length; i++) if (dayOptions[i].isChecked()) weekdaysMask |= 1 << i;
                long started = java.time.LocalDate.now().toEpochDay();
                if (weekdaysMask == 0 || ReadingJournal.activeReadingDays(weekdaysMask, days, started) == 0) {
                    fields[2].setError("اختر يوم قراءة يقع داخل مدة الختمة.");
                    return;
                }
                preferences.edit().putInt("plan_first", first).putInt("plan_end", end).putInt("plan_days", days)
                    .putInt("plan_next", first).putInt("plan_weekdays", weekdaysMask).putLong("plan_started", started)
                    .putString("plan_edition", edition.name()).apply();
                plan.dismiss();
                if (screen == Screen.HOME) showHome();
                showReadingPlan();
            } catch (NumberFormatException error) {
                fields[2].setError("تحقق من نطاق الصفحات وعدد الأيام.");
            }
        });
    }

    @Override public boolean onKeyDown(int keyCode, android.view.KeyEvent event) {
        if (screen == Screen.READER && recitation == null && displayOption("volume_turn", false)
                && (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP || keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN)) {
            handlingVolumeKey = true;
            if (event.getRepeatCount() == 0) openPage(page + (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP ? 1 : -1));
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override public boolean onKeyUp(int code, android.view.KeyEvent event) {
        if (handlingVolumeKey && (code == android.view.KeyEvent.KEYCODE_VOLUME_UP || code == android.view.KeyEvent.KEYCODE_VOLUME_DOWN)) {
            handlingVolumeKey = false;
            return true;
        }
        return super.onKeyUp(code, event);
    }

    private void restoreDraft(Bundle state) {
        if (!state.containsKey("draft_text")) return;
        if (state.containsKey("draft_checks")) {
            try {
                var groups=SurahGroups.read(preferences);
                int pos=state.getInt("draft_index",-1);
                boolean[] checks=state.getBooleanArray("draft_checks");
                if (pos>=groups.size() || checks==null || checks.length!=114) return;
                editGroup(groups,pos,checks);
            } catch (org.json.JSONException invalid) { return; }
        } else {
            var variant=enumValue(PrintIndex.Edition.class,state.getString("draft_edition",""),edition);
            var key=state.containsKey("draft_surah") ? new PrintIndex.Address(state.getInt("draft_surah"),state.getInt("draft_verse")) : null;
            editNote(new ReadingJournal.Place(variant,state.getInt("draft_page"),key,state.getBoolean("draft_chapter")));
        }
        draftEditor.setText(state.getString("draft_text"));
    }

    private void trackEditor(AlertDialog dialog,EditText editor, ReadingJournal.Place note,boolean[] checks,int position) {
        editorDialog=dialog;
        draftEditor=editor;
        draftNote=note;
        draftChecked=checks;
        draftIndex=position;
        dialog.setOnDismissListener(d->{
            if (editorDialog==dialog) { editorDialog=null;draftEditor=null;draftNote=null;draftChecked=null; }
        });
    }

    private void surahNote() {
        choose("ملاحظة على سورة",Surahs.NAMES,i -> editNote(new ReadingJournal.Place(
            edition,index().pageFor(i+1,1),new PrintIndex.Address(i+1,1),true)));
    }

    private void showGroups() {
        try {
            var groups=SurahGroups.read(preferences);
            var actions=new ArrayList<ReaderOption>();
            if (groups.size()<SurahGroups.MAX_GROUPS)
                actions.add(new ReaderOption("إنشاء مجموعة",()->editGroup(groups,-1)));
            for (int n=0;n<groups.size();n++) {
                int pos=n;
                var group=groups.get(n);
                actions.add(new ReaderOption(group.name()+" · "+arabicNumber(group.chapters().size()),
                    ()->openGroup(groups,pos)));
            }
            chooseActions("مجموعات السور",actions);
        } catch (org.json.JSONException error) { toast("تعذّرت قراءة المجموعات."); }
    }

    private void openGroup(List<SurahGroups.Group> groups,int position) {
        var group=groups.get(position);
        var actions=new ArrayList<ReaderOption>();
        actions.add(new ReaderOption("تعديل المجموعة",()->editGroup(groups,position)));
        actions.add(new ReaderOption("حذف المجموعة",()->show(dialog("حذف مجموعة «"+group.name()+"»؟")
            .setPositiveButton("حذف",(d,i)->{
                try {
                    groups.remove(position);
                    SurahGroups.write(preferences,groups);
                    showGroups();
                } catch (org.json.JSONException error) { toast("تعذّر حفظ التعديل."); }
            }))));
        for (int surah : group.chapters()) actions.add(new ReaderOption("سورة "+Surahs.NAMES[surah-1],
            ()->openPage(index().pageFor(surah,1),new PrintIndex.Address(surah,1))));
        chooseActions(group.name(),actions);
    }

    private void editGroup(List<SurahGroups.Group> groups,int position) {
        editGroup(groups,position,null);
    }

    private void editGroup(List<SurahGroups.Group> groups,int position,boolean[] restored) {
        EditText name=input("اسم المجموعة");
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});
        boolean[] checked=new boolean[Surahs.NAMES.length];
        if (position>=0) {
            var existing=groups.get(position);
            name.setText(existing.name());
            for (int surah:existing.chapters()) checked[surah-1]=true;
        }
        var heading=new LinearLayout(this);
        heading.setOrientation(LinearLayout.VERTICAL);
        heading.setPadding(dp(14),dp(8),dp(14),dp(4));
        if (restored!=null) System.arraycopy(restored,0,checked,0,checked.length);
        var count=text("",15);
        count.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        name.setId(View.generateViewId());
        var caption=text("اسم المجموعة",15);
        caption.setLabelFor(name.getId());
        heading.addView(caption);
        Runnable refreshCount=()->{
            int total=0;
            for (boolean selected:checked) if (selected) total++;
            count.setText("عدد السور المحددة " + arabicNumber(total));
        };
        refreshCount.run();
        heading.addView(name);
        heading.addView(count);
        var picker=show(new AlertDialog.Builder(this).setCustomTitle(heading)
            .setMultiChoiceItems(Surahs.NAMES,checked,(d,i,on)->{checked[i]=on; refreshCount.run();})
            .setPositiveButton("حفظ",null).setNegativeButton("إلغاء",null));
        if (picker.getWindow()!=null)
            picker.getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        for (int i=0;i<checked.length;i++) if (checked[i]) picker.getListView().setItemChecked(i,true);
        trackEditor(picker,name,null,checked,position);
        picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String title=name.getText().toString().trim();
            if (title.isEmpty()) { name.setError("أدخل اسم المجموعة."); return; }
            var chapters=new ArrayList<Integer>();
            for (int i=0;i<checked.length;i++) if (checked[i]) chapters.add(i+1);
            if (chapters.isEmpty()) { count.setText("اختر سورة واحدة على الأقل."); return; }
            var updated=new ArrayList<>(groups);
            var group=new SurahGroups.Group(title,chapters);
            if (position<0) updated.add(group); else updated.set(position,group);
            try {
                SurahGroups.write(preferences,updated);
                picker.dismiss();
                showGroups();
            } catch (org.json.JSONException invalid) { name.setError("اختر اسماً مختلفاً للمجموعة."); }
        });
    }

    private void showLibrary() {
        choose("مكتبتي", new String[]{"آخر المتصفحات", "الفواصل والمرجعيات", "الملاحظات", "الختمات", "مجموعات السور", "ملاحظة على سورة"}, option -> {
            if (option == 5) surahNote();
            else if (option == 4) showGroups();
            else if (option == 3) showReadingPlan();
            else showShelf(ReadingJournal.Shelf.values()[option]);
        });
    }

    private void showShelf(ReadingJournal.Shelf shelf) {
        var entries = journal.entries(shelf);
        String[] titles = {"آخر المتصفحات", "الفواصل والمرجعيات", "الملاحظات"};
        String title = titles[shelf.ordinal()];
        if (entries.isEmpty()) {
            show(dialog(title).setMessage("لا توجد عناصر محفوظة.").setPositiveButton("تم", null));
            return;
        }
        String[] labels = entries.stream().map(entry -> placeLabel(entry.place()) +
            (entry.note().isEmpty() ? "" : "\n" + entry.note())).toArray(String[]::new);
        choose(title, labels, option -> {
            var place = entries.get(option).place();
            if (shelf == ReadingJournal.Shelf.RECENT) {
                openPlace(place);
                return;
            }
            if (shelf==ReadingJournal.Shelf.NOTES) { noteOptions(place); return; }
            choose(placeLabel(place), new String[]{"فتح الموضع", "حذف الفاصل"}, item -> {
                    if (item == 0) openPlace(place);
                    else {
                        journal.remove(shelf, place);
                        if (shelf == ReadingJournal.Shelf.BOOKMARKS
                                && preferences.getInt("mark_page_" + place.edition().key, 0) == place.page()) {
                            int fallback = journal.entries(shelf).stream()
                                .filter(entry -> entry.place().edition() == place.edition()).findFirst()
                                .map(entry -> entry.place().page()).orElse(0);
                            var changes = preferences.edit().putInt("mark_page_" + place.edition().key, fallback);
                            if (place.edition() == PrintIndex.Edition.HAFS) changes.remove("bookmark_chapter").remove("bookmark_verse");
                            changes.apply();
                            updateMarkers();
                        }
                        if (screen == Screen.HOME) showHome();
                        showShelf(shelf);
                    }
                });
        });
    }

    private void noteOptions(ReadingJournal.Place place) {
        choose(placeLabel(place),new String[]{"فتح الموضع","تعديل الملاحظة","حذف الملاحظة"},item->{
            if (item==0) openPlace(place);
            else if (item==1) editNote(place);
            else show(dialog("حذف الملاحظة؟").setMessage(placeLabel(place)).setPositiveButton("حذف",(d,i)->{
                journal.remove(ReadingJournal.Shelf.NOTES,place);
                if (screen==Screen.HOME) showHome();
            }));
        });
    }

    private void editNote(ReadingJournal.Place place) {
        EditText note = input("اكتب ملاحظتك");
        note.setSingleLine(false);
        note.setMaxLines(6);
        note.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(ReadingJournal.NOTE_LIMIT)});
        journal.entries(ReadingJournal.Shelf.NOTES).stream().filter(entry -> entry.place().equals(place))
            .findFirst().ifPresent(entry -> note.setText(entry.note()));
        var dialog = show(dialog("ملاحظة · " + placeLabel(place)).setView(note).setPositiveButton("حفظ", null));
        trackEditor(dialog,note,place,null,-1);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String value = note.getText().toString().trim();
            if (value.isEmpty()) {
                note.setError("اكتب ملاحظة أولاً.");
                return;
            }
            if (!journal.save(ReadingJournal.Shelf.NOTES, place, value, 120)) {
                note.setError("وصلت إلى ١٢٠ ملاحظة. احذف ملاحظة قبل إضافة أخرى.");
                return;
            }
            dialog.dismiss();
            if (screen == Screen.HOME) showHome();
            toast("حُفظت الملاحظة.");
        });
    }

    private String verseWithNumber(PrintIndex.Address key) {
        return verseContent(key) + " ﴿" + arabicNumber(key.verse()) + "﴾";
    }

    private void cancelRange() {
        rangeAnchor = null;
        review = null;
        openPage(page);
    }

    private void rangeOptions(PrintIndex.Address end) {
        var range = new VerseRange(index(), rangeAnchor, end);
        var first = range.keys.get(0);
        String title = "من " + verseLabel(first) + "\nإلى " + verseLabel(range.keys.get(range.keys.size()-1))
            + "\nعدد الآيات " + arabicNumber(range.keys.size());
        var options = new ArrayList<ReaderOption>();
        options.add(new ReaderOption("إخفاء الآيات للمراجعة", () -> beginReview(range, range.startPage)));
        if (edition == PrintIndex.Edition.HAFS) {
            options.add(new ReaderOption("تشغيل التحديد · ياسر سلامة", () -> {
                rangeAnchor = null;
                openPage(range.startPage, first);
                playQueue(range.keys);
            }));
        }
        options.add(new ReaderOption("حفظ علامة عند البداية", () -> {
            if (saveBookmark(new ReadingJournal.Place(edition, range.startPage, first))) cancelRange();
        }));
        options.add(new ReaderOption("إلغاء التحديد", this::cancelRange));
        var names = new ArrayList<String>();
        for (var option : options) names.add(option.label());
        var heading = text(title,16);
        heading.setPadding(dp(20),dp(12),dp(20),dp(12));
        show(new AlertDialog.Builder(this).setCustomTitle(heading)
            .setAdapter(adapter(names,false,false,true),(d,i)->options.get(i).action().run())
            .setNegativeButton("تعديل النهاية",null));
    }

    private void chooseActions(String title, List<ReaderOption> options) {
        var names = new ArrayList<String>();
        for (var option : options) names.add(option.label());
        var heading = text(title,16);
        heading.setPadding(dp(20),dp(12),dp(20),dp(12));
        show(new AlertDialog.Builder(this).setCustomTitle(heading).setNegativeButton("إغلاق",null)
            .setAdapter(adapter(names, false, false, true), (d, which) -> options.get(which).action().run()));
    }

    private void reviewPages() {
        var from=input("من صفحة");
        var to=input("إلى صفحة");
        var panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16),0,dp(16),0);
        for (var field : new EditText[]{from,to}) {
            field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            field.setText(Integer.toString(page));
            field.setSelectAllOnFocus(true);
            panel.addView(text(field.getHint().toString(),15));
            panel.addView(field);
        }
        var dialog=show(dialog("مراجعة صفحات").setView(panel).setPositiveButton("بدء المراجعة",null));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try {
                int a=Integer.parseInt(from.getText().toString().trim()),b=Integer.parseInt(to.getText().toString().trim());
                if (a<1 || b<a || b>PrintIndex.PAGE_COUNT) throw new NumberFormatException();
                var last=index().verses(b);
                dialog.dismiss();
                beginReview(new VerseRange(index(),index().verses(a).get(0),last.get(last.size()-1)),a);
            } catch (NumberFormatException error) { to.setError("اختر صفحات متتابعة من ١ إلى ٦٠٤."); }
        });
    }

    private void reviewPage() {
        var verses = index().verses(page);
        beginReview(new VerseRange(index(), verses.get(0), verses.get(verses.size()-1)), page);
    }

    private void beginReview(VerseRange range, int target) {
        if (recitation != null) recitation.dismiss();
        rangeAnchor = null;
        review = range;
        openPage(target);
        toast("المس الآية لإظهارها كاملة.");
    }

    private void reviewControls() {
        var tools = row();
        reviewProgress = sheetButton(tools, reviewLabel(), null, true, false, this::reviewOptions);
        reviewProgress.setMinHeight(dp(48));
        reviewProgress.setContentDescription("خيارات المراجعة، " + reviewLabel());
        if (getResources().getConfiguration().fontScale > 1.3f || review.keys.size()>=100) tools=row();
        sheetButton(tools, "إخفاء الكل", null, false, false, () -> {
            review.reset();
            openPage(page);
        });
        sheetButton(tools, "إنهاء", null, false, false, this::cancelRange);
    }

    private String reviewLabel() {
        return "مراجعة · " + arabicNumber(review.count()) + " من " + arabicNumber(review.keys.size());
    }

    private void reviewOptions() {
        var options = new ArrayList<ReaderOption>();
        options.add(new ReaderOption("كشف آية من الصفحة", this::chooseReviewVerse));
        if (page < review.endPage) options.add(new ReaderOption("الصفحة التالية", () -> openPage(page+1)));
        if (page > review.startPage) options.add(new ReaderOption("الصفحة السابقة", () -> openPage(page-1)));
        if (review.startPage != review.endPage) options.add(new ReaderOption("إلى صفحة", this::jumpDialog));
        if (needsPageRetry) options.add(new ReaderOption("إعادة تحميل الصفحة", () -> openPage(page)));
        chooseActions(reviewLabel(), options);
    }

    private void chooseReviewVerse() {
        var options = new ArrayList<ReaderOption>();
        for (var key : index().verses(page)) {
            if (review.hidden(key)) options.add(new ReaderOption("إظهار " + verseLabel(key), () -> revealVerse(key)));
        }
        if (options.isEmpty()) toast("كشفت جميع آيات هذه الصفحة.");
        else chooseActions("آيات الصفحة", options);
    }

    private void revealAt(float x, float y) {
        if (textPane != null) { revealVerse(textPane.verseAt(x, y)); return; }
        var source = pageView;
        if (source != null) source.verseAt(x, y, address -> {
            if (source == pageView && !isDestroyed()) revealVerse(address);
        });
    }

    private void revealVerse(PrintIndex.Address address) {
        if (review == null || address == null || !index().verses(page).contains(address) || !review.reveal(address)) return;
        if (pageView != null) pageView.updateMasks(review.masks(index().verses(page)));
        if (textPane != null) {
            TextView row = textPane.findViewWithTag(address);
            row.setText(verseWithNumber(address));
            row.setBackgroundColor(Color.TRANSPARENT);
            row.setOnClickListener(null);
        }
        reviewProgress.setText(reviewLabel());
        reviewProgress.setContentDescription("خيارات المراجعة، " + reviewLabel());
        reviewProgress.announceForAccessibility(edition == PrintIndex.Edition.HAFS ? verseWithNumber(address) : verseLabel(address));
    }

    private void chooseRecitationRange(int surah) {
        var verses = quran.chapter(surah);
        var form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(16), 0, dp(16), 0);
        var first = input("من الآية");
        var last = input("إلى الآية");
        for (var field : new EditText[]{first, last}) {
            field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            form.addView(field);
        }
        first.setText("1");
        last.setText(Integer.toString(verses.size()));
        var range = show(dialog("نطاق التلاوة · " + Surahs.NAMES[surah - 1]).setView(form).setPositiveButton("متابعة", null));
        range.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                int a = Integer.parseInt(first.getText().toString());
                int b = Integer.parseInt(last.getText().toString());
                if (a < 1 || b < a || b > verses.size()) throw new NumberFormatException();
                range.dismiss();
                confirmPlayback(surah, a, b);
            } catch (NumberFormatException error) {
                last.setError("أدخل نطاقاً ضمن آيات السورة.");
            }
        });
    }

    private void recordReading() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, MIC_PERMISSION);
            return;
        }
        var capture = dialog("تسجيل التلاوة").setMessage("التسجيل محفوظ على جهازك. يمكنك إيقافه وحفظه خلال ثلاث دقائق.")
            .setPositiveButton("إيقاف وحفظ", null).create();
        try {
            if (recitation != null) recitation.dismiss();
            voicePractice.record(() -> finishRecording(capture));
            show(capture);
            capture.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> finishRecording(capture));
            capture.setOnDismissListener(ignored -> voicePractice.close());
        } catch (java.io.IOException | RuntimeException error) {
            voicePractice.close();
            toast("تعذّر بدء التسجيل.");
        }
    }

    private void finishRecording(AlertDialog capture) {
        if (!capture.isShowing()) return;
        try {
            voicePractice.save();
            toast("حُفظ التسجيل على الجهاز.");
        } catch (java.io.IOException | RuntimeException error) {
            toast("تعذّر حفظ التسجيل. حاول بتسجيل أطول.");
        }
        capture.dismiss();
    }

    private void playOwnRecording() {
        if (!voicePractice.hasRecording()) { toast("لا يوجد تسجيل محفوظ."); return; }
        choose("تسجيلك", new String[]{"تشغيل التسجيل", "حذف التسجيل"}, option -> {
            if (option == 1) {
                show(dialog("حذف التسجيل؟").setPositiveButton("حذف", (d, which) -> voicePractice.delete()));
                return;
            }
            if (recitation != null) recitation.dismiss();
            var playback = show(new AlertDialog.Builder(this).setTitle("تشغيل تسجيلك").setNegativeButton("إيقاف", null));
            playback.setOnDismissListener(ignored -> voicePractice.close());
            try { voicePractice.play(playback::dismiss); }
            catch (java.io.IOException | RuntimeException error) {
                playback.dismiss();
                toast("تعذّر فتح التسجيل.");
            }
        });
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (results.length == 0) return;
        boolean granted = results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (request == MIC_PERMISSION && granted) recordReading();
        if (request == MIC_PERMISSION && !granted) toast("يحتاج تسجيل التلاوة إلى إذن الميكروفون.");
        if (request == REMINDER_PERMISSION && granted) toast("ضُبط التنبيه اليومي.");
    }

    private void chooseReciter() {
        choose("قارئ التلاوة · حفص", new String[]{RecitationDialog.RECITER}, selected -> {
            if (edition == PrintIndex.Edition.HAFS) {
                choose("نطاق التلاوة", new String[]{"تشغيل سورة كاملة", "اختيار آية من الصفحة"}, scope -> {
                    if (scope == 0) chooseSurahForPlayback();
                    else chooseAyahForPlayback();
                });
            } else {
                chooseSurahForPlayback();
            }
        });
    }

    private void chooseSurahForPlayback() {
        var surahs = new java.util.LinkedHashSet<Integer>();
        for (PrintIndex.Address verse : index().verses(page)) surahs.add(verse.surah());
        if (surahs.size() == 1) {
            confirmPlayback(surahs.iterator().next(), 0);
        } else {
            List<Integer> numbers = new ArrayList<>(surahs);
            String[] names = new String[numbers.size()];
            for (int i = 0; i < names.length; i++) names[i] = Surahs.NAMES[numbers.get(i) - 1];
            choose("اختر السورة", names, item -> confirmPlayback(numbers.get(item), 0));
        }
    }

    private void chooseAyahForPlayback() {
        var addresses = index().verses(page);
        String[] labels = new String[addresses.size()];
        for (int i = 0; i < labels.length; i++) {
            var verse = addresses.get(i);
            labels[i] = Surahs.NAMES[verse.surah() - 1] + " · الآية " + arabicNumber(verse.verse());
        }
        choose("اختر الآية", labels, selected -> {
            var verse = addresses.get(selected);
            confirmPlayback(verse.surah(), verse.verse());
        });
    }

    private void confirmPlayback(int surah, int ayah) { confirmPlayback(surah, ayah, ayah); }

    private void confirmPlayback(int surah, int ayah, int last) {
        String name = Surahs.NAMES[surah - 1];
        String scope = ayah == 0 ? "السورة" : ayah == last ? "الآية" : "المقطع";
        String title = RecitationDialog.RECITER + " · " + name + (ayah == 0 ? "" : " · " + arabicNumber(ayah) + (last == ayah ? "" : "–" + arabicNumber(last)));
        show(dialog(title)
            .setMessage(ayah == 0 ? (OfflineAudio.file(this, surah).isFile()
                ? "السورة كاملة · التسجيل المحمّل" : "السورة كاملة برواية حفص عبر الإنترنت · MP3Quran")
                : "تلاوة برواية حفص عبر الإنترنت · EveryAyah")
            .setNeutralButton("إعدادات الصوت", (d, which) -> chooseAudioSettings(surah, ayah, last))
            .setPositiveButton("تشغيل " + scope, (d, which) -> startPlayback(surah, ayah, last)));
    }

    private void playFromReader(int surah, int ayah) {
        startPlayback(surah, ayah, ayah == 0 ? 0 : quran.chapter(surah).size());
    }

    private void startPlayback(int surah, int first, int last) {
        if (recitation != null) recitation.dismiss();
        if (first > 0 && edition != PrintIndex.Edition.HAFS) {
            selectEdition(PrintIndex.Edition.HAFS);
            openPage(index().pageFor(surah, first));
        } else if (screen != Screen.READER) {
            openPage(index().pageFor(surah, Math.max(1, first)));
        }
        var queue = new ArrayList<PrintIndex.Address>();
        for (int number = first; number <= last; number++) queue.add(new PrintIndex.Address(surah, number));
        playQueue(queue);
    }

    private void playQueue(List<PrintIndex.Address> queue) {
        if (recitation != null) recitation.dismiss();
        playerBar = new RecitationBar(this, primary(), secondary(), () -> {
            readerSection = 0;
            showReaderOptions();
        });
        playerBar.attach(root, readerMarkers);
        recitation = new RecitationDialog(this, playerBar, () -> {
            recitation = null;
            playerBar = null;
        }, queue, audioSpeed(), audioRepeat(),
            queue.size() > 1 ? preferences.getInt("audio_rounds", 1) : 1,
            preferences.getInt("audio_pause_seconds", 0) * 1000,
            key -> followRecitation(key.surah(), key.verse()));
        recitation.open();
    }

    private void followRecitation(int surah, int number) {
        if (number == 0 || screen != Screen.READER || edition != PrintIndex.Edition.HAFS) return;
        var address = new PrintIndex.Address(surah, number);
        int nextPage = index().verses(page).contains(address) ? page : index().pageFor(surah, number);
        if (nextPage == 0) return;
        boolean highlight = displayOption("highlight_audio", true);
        if (nextPage != page) displayPage(nextPage, highlight ? address : null);
        currentVerse = highlight ? address : null;
        highlightReaderVerse(currentVerse);
    }

    private float audioSpeed() {
        return preferences.getInt("audio_speed_percent", 100) / 100f;
    }

    private int audioRepeat() { return preferences.getInt("audio_repeat", 1); }

    private void chooseAudioSettings(int surah, int ayah, int last) {
        String speed = java.text.NumberFormat.getPercentInstance(new java.util.Locale("ar", "IQ")).format(audioSpeed());
        choose("إعدادات الصوت", new String[]{
            "سرعة التلاوة · " + speed,
            "مرات التشغيل · " + arabicNumber(audioRepeat()),
            "العودة إلى التلاوة",
            "فاصل بين الآيات",
            "تكرار المقطع"
        }, option -> {
            if (option == 2) confirmPlayback(surah, ayah, last);
            else editAudioSetting(option, () -> chooseAudioSettings(surah, ayah, last));
        });
    }

    private void editAudioSetting(int option, Runnable back) {
        if (option == 3) {
            choose("الفاصل الزمني", new String[]{"بلا فاصل", "ثانيتان", "٥ ثوانٍ", "١٠ ثوانٍ"}, i -> {
                preferences.edit().putInt("audio_pause_seconds", new int[]{0, 2, 5, 10}[i]).apply();
                back.run();
            });
            return;
        }
        if (option == 4) {
            choose("تكرار المقطع", new String[]{"مرة واحدة", "مرتان", "ثلاث مرات"}, i -> {
                preferences.edit().putInt("audio_rounds", i + 1).apply();
                back.run();
            });
            return;
        }
        if (option == 0) {
            choose("سرعة التلاوة", new String[]{"٧٥٪", "١٠٠٪", "١٢٥٪"}, selected -> {
                preferences.edit().putInt("audio_speed_percent", 75 + 25 * selected).apply();
                back.run();
            });
        } else {
            choose("مرات التشغيل", new String[]{"مرة واحدة", "مرتان", "ثلاث مرات"}, selected -> {
                preferences.edit().putInt("audio_repeat", selected + 1).apply();
                back.run();
            });
        }
    }

    private void bookmarkCurrentPage() {
        if (saveBookmark(new ReadingJournal.Place(edition, page, null))) toast("حُفظت الصفحة " + arabicNumber(page));
    }

    private void updateMarkers() {
        if (readerMarkers == null) return;
        readerMarkers.removeAllViews();
        readerMarkers.setVisibility(displayOption("show_page_info", true) ? View.VISIBLE : View.GONE);
        if (edition == PrintIndex.Edition.HAFS && displayOption("show_divisions", true)) {
            addMarker(divisionLabel("الجزء", hafsJuzPages));
            addMarker(divisionLabel("الحزب", hafsHizbPages));
        }
        addMarker("ص " + arabicNumber(page));
        if (bookmarkPage() == page) addMarker("علامة");
    }

    private String divisionLabel(String kind, List<PrintIndex.Division> boundaries) {
        PrintIndex.DivisionRange range = index().divisionRange(page, boundaries);
        String number = arabicNumber(range.first());
        if (range.first() != range.last()) number += "–" + arabicNumber(range.last());
        return kind + " " + number;
    }

    private void addMarker(String label) {
        TextView marker = text(label, 12);
        strengthenLabel(marker);
        marker.setGravity(Gravity.CENTER);
        marker.setPadding(dp(8), dp(5), dp(8), dp(5));
        marker.setBackground(markerOrnament());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.setMargins(dp(2), dp(3), dp(2), dp(1));
        readerMarkers.addView(marker, params);
    }

    private MetalOrnament markerOrnament() {
        var ornament = new MetalOrnament(getResources().getDisplayMetrics().density, true, 0xFFF9F3E6, reversed);
        ornament.setGlass(glass);
        return ornament;
    }

    private static String arabicNumber(int number) {
        return java.text.NumberFormat.getIntegerInstance(new java.util.Locale("ar", "IQ")).format(number);
    }

    private static int boundedPage(int value) { return Math.max(1, Math.min(PrintIndex.PAGE_COUNT, value)); }

    private void resumeReading() { openPage(lastReadPage()); }

    private int lastReadPage() {
        int saved = preferences.getInt("read_page_" + edition.key, 0);
        if (saved == 0 && edition == PrintIndex.Edition.HAFS) {
            saved = index().pageFor(preferences.getInt("last_chapter", 1), preferences.getInt("last_verse", 1));
        }
        return boundedPage(saved);
    }

    private int bookmarkPage() {
        int mark = preferences.getInt("mark_page_" + edition.key, 0);
        if (mark == 0 && edition == PrintIndex.Edition.HAFS) {
            mark = index().pageFor(preferences.getInt("bookmark_chapter", 0), preferences.getInt("bookmark_verse", 1));
        }
        return mark;
    }

    private void openBookmark() {
        int mark = bookmarkPage();
        if (mark == 0) toast("لم تحفظ علامة في هذه الطبعة.");
        else {
            var entries = journal.entries(ReadingJournal.Shelf.BOOKMARKS);
            var selected = entries.stream().filter(e -> e.place().edition() == edition && e.place().page() == mark).findFirst();
            openPage(mark, selected.map(e -> e.place().verse()).orElse(null));
        }
    }

    private void backupMenu() {
        boolean automatic = ReadingSnapshot.automatic(preferences);
        long date = ReadingSnapshot.date(this);
        String when = date == 0 ? "لا توجد نسخة على الهاتف" : "آخر حفظ على الهاتف " +
            java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT).format(new java.util.Date(date));
        var actions = new ArrayList<ReaderOption>();
        actions.add(new ReaderOption(automatic ? "الوضع تلقائي · التحويل إلى يدوي" : "الوضع يدوي · التحويل إلى تلقائي", () -> {
            preferences.edit().putBoolean("backup_auto", !automatic).apply();
            backupMenu();
        }));
        actions.add(new ReaderOption("حفظ الآن", () -> worker.submit(() -> {
            try {
                ReadingSnapshot.save(this,preferences,0);
                runOnUiThread(() -> toast("حُفظت البيانات على الهاتف دون صوتيات."));
            } catch (Exception error) { runOnUiThread(() -> toast("تعذّر الحفظ على الهاتف.")); }
        })));
        if (date > 0) actions.add(new ReaderOption("استعادة نسخة الهاتف", () -> recoverSnapshot(false)));
        actions.add(new ReaderOption("حفظ نسخة في ملف", () -> backupDocument(true)));
        actions.add(new ReaderOption("استعادة من ملف", () -> backupDocument(false)));
        actions.add(new ReaderOption("النسخ عبر Google", () -> show(dialog("نسخ بيانات التطبيق")
            .setMessage("عند تفعيل النسخ في إعدادات الهاتف يحدّد Android موعد نسخ ملف البيانات إلى حسابك. لا تشمل النسخة أي تسجيل أو صورة. قد تُحذف النسخة المحلية عند إلغاء التثبيت، لذا يمكنك تصدير ملف مستقل.")
            .setPositiveButton("إعدادات النسخ", (d,i) -> {
                try { startActivity(new Intent("android.settings.BACKUP_SETTINGS")); }
                catch (android.content.ActivityNotFoundException e) { startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS)); }
            }))));
        chooseActions("النسخ الاحتياطي · بيانات فقط\n" + when,actions);
    }

    private void recoverSnapshot(boolean firstLaunch) {
        worker.submit(() -> {
            try {
                var saved = ReadingSnapshot.read(this,indexes);
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    if (firstLaunch) preferences.registerOnSharedPreferenceChangeListener(backupListener);
                    show(dialog("استعادة بيانات القراءة").setMessage("ستحلّ الإعدادات والقوائم والفواصل والملاحظات والختمة والتذكيرات المحفوظة محل البيانات الحالية. لا تشمل النسخة أي تسجيل.")
                        .setPositiveButton("استعادة",(d,i) -> restoreBackup(saved))
                        .setNegativeButton("لاحقًا",(d,i) -> {
                            if (firstLaunch) preferences.edit().putBoolean("backup_auto",false).apply();
                        }).setCancelable(!firstLaunch));
                });
            } catch (Exception failure) {
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    if (firstLaunch) {
                        preferences.registerOnSharedPreferenceChangeListener(backupListener);
                        preferences.edit().putBoolean("backup_auto",false).apply();
                    }
                    toast("تعذّرت قراءة النسخة المحفوظة.");
                });
            }
        });
    }

    private void backupDocument(boolean export) {
            Intent intent = new Intent(export ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                .setType("application/json").addCategory(Intent.CATEGORY_OPENABLE);
            if (export) intent.putExtra(Intent.EXTRA_TITLE, "mushaf-backup.json");
            try { startActivityForResult(intent, export ? EXPORT_BACKUP : IMPORT_BACKUP); }
            catch (android.content.ActivityNotFoundException ex) { toast("تعذّر فتح منتقي الملفات."); }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request==74) {
            var release=pendingUpdate;
            pendingUpdate=null;
            if (getPackageManager().canRequestPackageInstalls() && release!=null) installUpdate(release);
            else toast("يمكن متابعة التحديث لاحقًا.");
            return;
        }
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        var uri = data.getData();
        if (request == EXPORT_BACKUP) {
            worker.submit(() -> {
                try {
                    byte[] bytes = ReadingBackup.export(preferences);
                    try (var output = getContentResolver().openOutputStream(uri, "wt")) {
                        if (output == null) throw new java.io.IOException("No document stream");
                        output.write(bytes);
                    }
                    runOnUiThread(() -> toast("تم حفظ نسخة بيانات القراءة."));
                } catch (Exception error) {
                    runOnUiThread(() -> toast("تعذّر حفظ النسخة."));
                }
            });
        } else if (request == IMPORT_BACKUP) {
            worker.submit(() -> {
                try (var input = getContentResolver().openInputStream(uri)) {
                    if (input == null) throw new java.io.IOException("No document stream");
                    var backup = ReadingBackup.parse(input, indexes);
                    runOnUiThread(() -> {
                        if (isDestroyed()) return;
                        show(dialog("استعادة بيانات القراءة")
                            .setMessage("ستحلّ بيانات القراءة والفواصل والملاحظات والختمة وإعدادات الصوت والعرض المحفوظة في النسخة محلّ بياناتك الحالية.")
                            .setPositiveButton("استعادة", (d, which) -> restoreBackup(backup)));
                    });
                } catch (Exception error) {
                    runOnUiThread(() -> toast("تعذّرت قراءة النسخة أو أن الملف غير صالح."));
                }
            });
        }
    }

    private void restoreBackup(org.json.JSONObject backup) {
        worker.submit(() -> {
            try {
                ReadingBackup.restore(backup, preferences);
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    rangeAnchor = null;
                    review = null;
                    loadPreferences();
                    ReadingReminder.schedule(this);
                    AppUpdates.schedule(this);
                    showHome();
                    toast("تمت الاستعادة.");
                });
            } catch (Exception failure) {
                runOnUiThread(() -> toast("تعذّرت استعادة البيانات."));
            }
        });
    }

    private void chooseFinish() {
        LinearLayout options = new LinearLayout(this);
        options.setOrientation(LinearLayout.VERTICAL);
        options.setPadding(dp(14), dp(4), dp(14), dp(12));
        var picker = dialog("ثيمات اللمعان").setView(options).create();
        var status = text("", 15);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        strengthenLabel(status);
        status.setPadding(dp(8), 0, dp(8), dp(8));
        options.addView(status);
        var finishes = new android.widget.RadioGroup(this);
        options.addView(finishes);
        var metals = new android.widget.RadioButton(this);
        var glazing = new android.widget.RadioButton(this);
        metals.setId(View.generateViewId());
        glazing.setId(View.generateViewId());
        metals.setText("لمعان معدني");
        glazing.setText("لمعان زجاجي");
        for (var choice : new android.widget.RadioButton[]{metals, glazing}) {
            strengthenLabel(choice);
            choice.setTextColor(GoldTheme.INK);
            choice.setTextSize(16);
            choice.setPadding(dp(10), 0, dp(10), 0);
            choice.setMinHeight(dp(52));
            finishes.addView(choice);
        }
        finishes.check(glass ? glazing.getId() : metals.getId());
        var reverse = new android.widget.Switch(this);
        reverse.setText("عكس ألوان الثيم");
        reverse.setTextColor(GoldTheme.INK);
        reverse.setMinHeight(dp(52));
        reverse.setPadding(dp(10), 0, dp(10), 0);
        strengthenLabel(reverse);
        reverse.setChecked(reversed);
        options.addView(reverse);
        Runnable updateSamples = () -> {
            status.setText("اللون الأساسي · " + (reversed ? "فضي" : "ذهبي"));
            metals.setBackground(GoldTheme.surface(GoldTheme.polished(reversed, false), dp(10), dp(1)));
            glazing.setBackground(GoldTheme.surface(GoldTheme.polished(reversed, true), dp(10), dp(1)));
        };
        updateSamples.run();
        finishes.setOnCheckedChangeListener((group, id) -> {
            glass = id == glazing.getId();
            preferences.edit().putBoolean("glass_finish", glass).apply();
            redraw();
        });
        reverse.setOnCheckedChangeListener((control, enabled) -> {
            toggleMetals();
            updateSamples.run();
        });
        show(picker);
    }

    private void toggleMetals() {
        reversed = !reversed;
        preferences.edit().putBoolean("reversed_metals", reversed).apply();
        redraw();
    }

    private void selectEdition(PrintIndex.Edition selected) {
        if (edition != selected && recitation != null) recitation.dismiss();
        if (edition != selected) { rangeAnchor = null; review = null; }
        edition = selected;
        preferences.edit().putString("edition", edition.name()).apply();
    }

    private void chooseEdition() {
        if (pages.includesTajweed()) {
            var choices = new ArrayList<ReaderOption>();
            for (HafsStyle style : HafsStyle.values()) {
                String label = edition == PrintIndex.Edition.HAFS && hafsStyle == style
                    ? style.label + " · محدّد" : style.label;
                choices.add(new ReaderOption(label, () -> selectHafsStyle(style)));
            }
            String warshLabel = PrintIndex.Edition.WARSH.label + (edition == PrintIndex.Edition.WARSH ? " · محدّد" : "");
            choices.add(new ReaderOption(warshLabel, () -> {
                if (edition == PrintIndex.Edition.WARSH) return;
                selectEdition(PrintIndex.Edition.WARSH);
                if (screen == Screen.READER) resumeReading();
                else redraw();
            }));
            chooseActions("طبعة المصحف", choices);
            return;
        }
        PrintIndex.Edition[] editions = PrintIndex.Edition.values();
        String[] names = new String[editions.length];
        for (int i = 0; i < names.length; i++) names[i] = editions[i].label;
        choose("طبعة المصحف", names, selected -> {
            if (edition == editions[selected]) return;
            selectEdition(editions[selected]);
            if (screen == Screen.READER) resumeReading();
            else redraw();
        });
    }

    private void selectHafsStyle(HafsStyle selected) {
        boolean alreadyHafs = edition == PrintIndex.Edition.HAFS;
        hafsStyle = selected;
        splitReader = false;
        preferences.edit().putString("hafs_style", selected.name())
            .putBoolean("text_reading", false).putBoolean("reader_split", false).apply();
        selectEdition(PrintIndex.Edition.HAFS);
        if (screen != Screen.READER) redraw();
        else if (alreadyHafs) openPage(page, currentVerse);
        else resumeReading();
    }

    private void choosePaper() {
        PrintedPage.Paper[] colors = PrintedPage.Paper.values();
        String[] names = new String[colors.length];
        for (int i = 0; i < names.length; i++) names[i] = colors[i].label;
        choose("لون الورق", names, selected -> {
            paper = colors[selected];
            preferences.edit().putString("paper", paper.name()).apply();
            if (screen == Screen.READER) openPage(page, currentVerse);
        });
    }

    private void chooseDivision() {
        choose("أجزاء القرآن وأحزابه · حفص", new String[]{"الأجزاء", "الأحزاب"}, selected -> {
            if (selected == 0) chooseDivisionPages("الجزء", hafsJuzPages);
            else chooseDivisionPages("الحزب", hafsHizbPages);
        });
    }

    private void chooseDivisionPages(String label, List<PrintIndex.Division> divisionPages) {
        String[] labels = new String[divisionPages.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = label + " " + arabicNumber(i + 1) + " · ص " + arabicNumber(divisionPages.get(i).page());
        }
        show(dialog(label + " · حفص").setAdapter(adapter(java.util.Arrays.asList(labels), false, true),
            (dialog, selected) -> {
                selectEdition(PrintIndex.Edition.HAFS);
                openPage(divisionPages.get(selected).page());
            }));
    }

    private void chooseVerse() {
        var addresses = index().verses(page);
        String[] labels = new String[addresses.size()];
        for (int i = 0; i < labels.length; i++) {
            var address = addresses.get(i);
            labels[i] = Surahs.NAMES[address.surah() - 1] + " · الآية " + address.verse();
        }
        choose("آيات الصفحة", labels, selected -> showVerseActions(addresses.get(selected)));
    }

    private void jumpDialog() {
        EditText input = input(review == null ? "١–٦٠٤" : arabicNumber(review.startPage) + "–" + arabicNumber(review.endPage));
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        AlertDialog dialog = show(dialog("اذهب إلى صفحة").setView(input).setPositiveButton("انتقال", null));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                int entered = Integer.parseInt(input.getText().toString().trim());
                if (entered < 1 || entered > PrintIndex.PAGE_COUNT) throw new NumberFormatException();
                if (review != null && review.clamp(entered) != entered) {
                    input.setError("اختر صفحة ضمن نطاق المراجعة.");
                    return;
                }
                dialog.dismiss();
                openPage(entered);
            } catch (NumberFormatException ex) {
                input.setError("أدخل رقم صفحة من ١ إلى ٦٠٤.");
            }
        });
    }

    private EditText input(String hint) {
        EditText value = new EditText(this);
        value.setSingleLine(true);
        value.setHint(hint);
        value.setTextDirection(View.TEXT_DIRECTION_RTL);
        value.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        return value;
    }

    private void searchDialog() {
        EditText value = input("كلمة أو جزء من آية");
        value.setText(query);
        show(dialog("البحث في رواية حفص").setView(value).setPositiveButton("بحث", (dialog, which) -> {
            query = value.getText().toString();
            showResults();
        }));
    }

    private void showResults() {
        screen = Screen.RESULTS;
        List<QuranRepository.Verse> results = quran.search(query);
        setup("نتائج البحث", "رواية حفص · " + results.size() + " نتيجة");
        LinearLayout controls = row();
        button(controls, "الفهرس", false, this::showHome);
        button(controls, "بحث جديد", true, this::searchDialog);
        if (results.isEmpty()) {
            root.addView(text("لا توجد نتائج مطابقة.", 16));
            return;
        }
        var rows = new ArrayList<String>(results.size());
        for (var verse : results) rows.add(Surahs.NAMES[verse.surah() - 1] + " · " + verse.number() + "\n" + verse.text());
        showList(rows, (parent, view, position, id) -> verseOptions(results.get(position), true), true);
    }

    private void verseOptions(QuranRepository.Verse verse, boolean fromSearch) {
        List<String> actions = new ArrayList<>();
        if (fromSearch) actions.add("فتح الصفحة في طبعة حفص");
        actions.add("تشغيل الآية · ياسر سلامة");
        actions.add("مشاركة نص الآية");
        choose(Surahs.NAMES[verse.surah() - 1] + " · الآية " + verse.number(), actions.toArray(new String[0]), position -> {
            if (fromSearch && position == 0) {
                selectEdition(PrintIndex.Edition.HAFS);
                openPage(index().pageFor(verse.surah(), verse.number()), new PrintIndex.Address(verse.surah(), verse.number()));
            } else if (position == (fromSearch ? 1 : 0)) {
                confirmPlayback(verse.surah(), verse.number());
            } else {
                Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain");
                share.putExtra(Intent.EXTRA_TEXT, verse.text() + "\n" + Surahs.NAMES[verse.surah() - 1] + " · " + verse.number());
                startActivity(Intent.createChooser(share, "مشاركة الآية"));
            }
        });
    }

    private AlertDialog.Builder dialog(String title) {
        return new AlertDialog.Builder(this).setTitle(title).setNegativeButton("إلغاء", null);
    }

    private AlertDialog show(AlertDialog.Builder builder) {
        return show(builder.create());
    }

    private AlertDialog show(AlertDialog dialog) {
        dialog.show();
        if (dialog.getWindow() != null) dialog.getWindow().setBackgroundDrawable(
            GoldTheme.surface(reversed ? GoldTheme.REVERSED_CANVAS : GoldTheme.CANVAS, dp(18), dp(1)));
        for (int id : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL}) {
            Button action = dialog.getButton(id);
            if (action == null || action.getVisibility() != View.VISIBLE) continue;
            action.setTextColor(GoldTheme.INK);
            strengthenLabel(action);
            action.setBackground(GoldTheme.surface(id == AlertDialog.BUTTON_POSITIVE ? primary() : secondary(), dp(10), dp(1)));
        }
        return dialog;
    }

    private void choose(String title, String[] rows, java.util.function.IntConsumer action) {
        show(dialog(title).setAdapter(adapter(java.util.Arrays.asList(rows), false), (d, which) -> action.accept(which)));
    }

    private ArrayAdapter<String> adapter(List<String> labels, boolean verse) {
        return adapter(labels, verse, false);
    }

    private ArrayAdapter<String> adapter(List<String> labels, boolean verse, boolean decorated) {
        return adapter(labels, verse, decorated, false);
    }

    private ArrayAdapter<String> adapter(List<String> labels, boolean verse, boolean decorated, boolean alternating) {
        return new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, labels) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                TextView line = recycled instanceof TextView value ? value : text("", verse ? 20 : 16);
                line.setText(getItem(position));
                line.setMinHeight(dp(48));
                line.setPadding(dp(12), dp(9), dp(12), dp(9));
                line.setLineSpacing(dp(3), 1f);
                if (verse) {
                    line.setTypeface(null, Typeface.NORMAL);
                    line.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT);
                } else {
                    strengthenLabel(line);
                }
                line.setBackground(decorated
                    ? markerOrnament()
                    : GoldTheme.surface(verse || (alternating && position % 2 != 0) ? secondary() : primary(), dp(10), dp(1)));
                return line;
            }
        };
    }

    private void showList(List<String> labels, android.widget.AdapterView.OnItemClickListener click, boolean verse) {
        showList(labels, click, verse, false);
    }

    private void showList(List<String> labels, android.widget.AdapterView.OnItemClickListener click, boolean verse, boolean alternating) {
        ListView list = new ListView(this);
        list.setDivider(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        list.setDividerHeight(dp(5));
        list.setAdapter(adapter(labels, verse, false, alternating));
        list.setOnItemClickListener(click);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }

    @Override public void onBackPressed() {
        if (screen == Screen.READER && (review != null || rangeAnchor != null)) cancelRange();
        else if (screen == Screen.HOME) super.onBackPressed();
        else showHome();
    }
}
