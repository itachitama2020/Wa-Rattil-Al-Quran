package org.mushaf.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/** Index chrome and filtering. Navigation and storage belong to the activity. */
final class HomeIndex {
    static final int PARTS = 0, SURAHS = 1, BOOKMARKS = 2, PLANS = 3, NOTES = 4;
    private static final String[] TABS = {"الأجزاء", "السور", "المرجعيات", "الختمات", "الملاحظات"};
    record Entry(String number, String title, String page, Runnable open) { }

    private final LinearLayout root;
    private final Context context;
    private final int[] primary;
    private final int[] secondary;
    private final Button[] tabs = new Button[TABS.length];
    private final LinearLayout body;
    private final boolean compact;

    HomeIndex(LinearLayout root, int[] primary, int[] secondary) {
        this.root = root;
        this.context = root.getContext();
        this.primary = primary;
        this.secondary = secondary;
        var config = context.getResources().getConfiguration();
        compact = config.screenHeightDp < 480 || config.fontScale > 1.4f;
        body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
    }

    private int dp(int n) {
        return Math.round(n * context.getResources().getDisplayMetrics().density);
    }

    private TextView label(String title, int size) {
        var view = new TextView(context);
        view.setText(title);
        view.setTextSize(size);
        view.setTextColor(GoldTheme.INK);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(6), dp(5), dp(6), dp(5));
        return view;
    }

    private Button action(String title, String description, Runnable handler) {
        var button = new Button(context);
        button.setAllCaps(false);
        button.setText(title);
        button.setContentDescription(description);
        button.setTextSize(title.length() == 1 ? 23 : 14);
        button.setTextColor(GoldTheme.INK);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setShadowLayer(.65f, 0, .65f, 0xCCFFFCE9);
        button.setMinWidth(dp(48));
        button.setMinimumWidth(dp(48));
        button.setMinHeight(dp(48));
        button.setPadding(dp(7), 0, dp(7), 0);
        button.setBackgroundColor(Color.TRANSPARENT);
        button.setOnClickListener(ignored -> handler.run());
        return button;
    }

    void header(String latest, Runnable resume, Runnable settings, Runnable search, Runnable more) {
        var header = new LinearLayout(context);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackground(GoldTheme.surface(secondary, dp(12), dp(1)));
        var tools = new LinearLayout(context);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        tools.addView(action("⚙", "الإعدادات", settings));
        var heading = label("وَرَتِّلِ الْقُرْآنَ", compact ? 13 : 20);
        tools.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        tools.addView(action("⌕", "بحث الآيات", search));
        tools.addView(action("⋮", "المزيد", more));
        header.addView(tools);
        var card = new LinearLayout(context);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(8), 0, dp(8), dp(8));
        var follow = action("متابعة القراءة", "متابعة القراءة · " + latest, resume);
        follow.setBackground(new RippleDrawable(ColorStateList.valueOf(0x225A4218),
            GoldTheme.surface(primary, dp(20), dp(1)), null));
        if (!compact) {
            var info = label("آخر المتصفحات\n" + latest, 15);
            info.setGravity(Gravity.RIGHT);
            card.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
        }
        card.addView(follow, new LinearLayout.LayoutParams(compact ? -1 : -2, -2));
        header.addView(card);
        root.addView(header);
    }

    void show(int selected, String term, IntFunction<List<Entry>> entries, IntConsumer onTab, Consumer<String> onQuery) {
        var scroller = new HorizontalScrollView(context);
        scroller.setFillViewport(true);
        var strip = new LinearLayout(context);
        for (int i = 0; i < tabs.length; i++) {
            int tab = i;
            tabs[i] = action(TABS[i], TABS[i], () -> {
                onTab.accept(tab);
                display(tab, "", entries.apply(tab), onQuery);
            });
            tabs[i].setTextSize(13);
            tabs[i].setSingleLine(true);
            strip.addView(tabs[i], new LinearLayout.LayoutParams(-2, -2, 1));
        }
        scroller.addView(strip);
        root.addView(scroller);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        display(selected, term, entries.apply(selected), onQuery);
    }

    private void display(int selected, String term, List<Entry> entries, Consumer<String> onQuery) {
        body.removeAllViews();
        for (int i = 0; i < tabs.length; i++) {
            tabs[i].setSelected(i == selected);
            if (i == selected) tabs[i].setBackground(GoldTheme.surface(primary, dp(8), dp(1)));
            else tabs[i].setBackgroundColor(Color.TRANSPARENT);
        }
        tabs[selected].post(() -> tabs[selected].requestRectangleOnScreen(
            new android.graphics.Rect(0, 0, tabs[selected].getWidth(), tabs[selected].getHeight()), true));
        var list = new ListView(context);
        var adapter = new EntryAdapter();
        list.setAdapter(adapter);
        list.setDivider(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        list.setDividerHeight(dp(5));
        list.setOnItemClickListener((parent, view, position, id) -> adapter.getItem(position).open().run());
        if (selected == SURAHS || selected == PARTS) {
            var search = new EditText(context);
            search.setHint(selected == SURAHS ? "بحث باسم السورة أو رقمها" : "بحث برقم الجزء");
            search.setTextSize(16);
            search.setTextColor(GoldTheme.INK);
            search.setHintTextColor(GoldTheme.MUTED);
            search.setSingleLine(true);
            search.setMinHeight(dp(48));
            search.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
            search.setText(term);
            search.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
                @Override public void afterTextChanged(Editable text) {
                    onQuery.accept(text.toString());
                    adapter.filterEntries(entries, text.toString());
                    list.setSelection(0);
                }
            });
            body.addView(search);
        }
        var empty = label(selected == NOTES ? "لا توجد ملاحظات محفوظة." :
            selected == BOOKMARKS ? "لا توجد مواضع محفوظة." : "لا توجد نتائج مطابقة.", 16);
        body.addView(empty);
        list.setEmptyView(empty);
        body.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        adapter.filterEntries(entries, term);
    }

    private static String normalized(String input) {
        String term = QuranRepository.normalize(input);
        for (int i = 0; i < 10; i++) term = term.replace((char) ('٠' + i), (char) ('0' + i));
        return term;
    }

    private final class EntryAdapter extends ArrayAdapter<Entry> {
        EntryAdapter() { super(context, 0, new ArrayList<>()); }

        void filterEntries(List<Entry> rows, String input) {
            String query = normalized(input);
            setNotifyOnChange(false);
            clear();
            for (Entry row : rows) {
                if (query.isEmpty() || normalized(row.number()).equals(query)
                        || (!Character.isDigit(query.charAt(0)) && normalized(row.title()).contains(query))) add(row);
            }
            notifyDataSetChanged();
        }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            LinearLayout row;
            if (recycled instanceof LinearLayout old) row = old;
            else {
                row = new LinearLayout(context);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(dp(62));
                row.setPadding(dp(5), dp(5), dp(5), dp(5));
                row.addView(label("", 14));
                var title = label("", 16);
                title.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
                row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
                row.addView(label("", 13));
            }
            Entry entry = getItem(position);
            ((TextView) row.getChildAt(0)).setText(entry.number());
            ((TextView) row.getChildAt(1)).setText(entry.title());
            ((TextView) row.getChildAt(2)).setText(entry.page());
            row.setBackground(GoldTheme.surface(position % 2 == 0 ? primary : secondary, dp(8), dp(1)));
            return row;
        }
    }
}
