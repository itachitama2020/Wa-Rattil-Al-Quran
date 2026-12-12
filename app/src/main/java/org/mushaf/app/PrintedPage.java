package org.mushaf.app;

import android.content.Context;
import android.util.Base64;
import android.webkit.WebView;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.function.Consumer;

final class PrintedPage extends WebView {
    enum Paper {
        IVORY("عاجي", "#fff4dd"), WHITE("أبيض", "#ffffff"),
        SAGE("أخضر هادئ", "#e4efd8"), PEARL("رمادي لؤلؤي", "#e9edf2");

        final String label;
        final String color;
        Paper(String label, String color) { this.label = label; this.color = color; }
    }

    private final String fitScript;
    private final String scriptPolicy;

    PrintedPage(Context context) {
        super(context);
        fitScript = readFitScript(context);
        scriptPolicy = fitScript.isEmpty() ? "" : "script-src 'sha256-" + sha256(fitScript) + "';";
        getSettings().setAllowFileAccess(false);
        getSettings().setAllowContentAccess(false);
        getSettings().setJavaScriptEnabled(!fitScript.isEmpty());
        getSettings().setBlockNetworkLoads(true);
        getSettings().setBuiltInZoomControls(true);
        getSettings().setDisplayZoomControls(false);
        getSettings().setUseWideViewPort(true);
        setOnLongClickListener(ignored -> true);
    }

    private static String readFitScript(Context context) {
        try (var input = context.getAssets().open("artwork-fit.js")) {
            return new String(PrintIndex.readBytes(input, 16_384), StandardCharsets.UTF_8)
                .replace("\r\n", "\n").replace('\r', '\n');
        } catch (IOException error) {
            android.util.Log.w("PrintedPage", "Could not load printed artwork fitting", error);
            return "";
        }
    }

    private static String sha256(String script) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(script.getBytes(StandardCharsets.UTF_8));
            return Base64.encodeToString(hash, Base64.NO_WRAP);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    void verseAt(float x, float y, Consumer<PrintIndex.Address> result) {
        float density = getResources().getDisplayMetrics().density;
        String script = String.format(Locale.ROOT, "nativeVerseAt(%.3f, %.3f)", x / density, y / density);
        evaluateJavascript(script, value -> {
            PrintIndex.Address address = null;
            if (value != null && value.matches("\"[0-9]{1,3}:[0-9]{1,3}\"")) {
                String[] parts = value.substring(1, value.length() - 1).split(":");
                address = new PrintIndex.Address(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
            }
            result.accept(address);
        });
    }

    void highlightVerse(PrintIndex.Address address) {
        String key = address == null ? "" : address.surah() + ":" + address.verse();
        evaluateJavascript("highlightPrintedVerse(printedPage, '" + key + "')", null);
    }

    void display(byte[] svg, Paper paper, int page, boolean fillHeight) {
        display(svg, paper, page, fillHeight, null, false);
    }

    void display(byte[] svg, Paper paper, int page, boolean fillHeight, PrintIndex.Address verse, boolean night) {
        display(svg, paper, page, fillHeight, verse, night, "");
    }

    void updateMasks(String keys) {
        evaluateJavascript("maskPrintedVerses(printedPage,'" + keys + "')", null);
    }

    void display(byte[] svg, Paper paper, int page, boolean fillHeight, PrintIndex.Address verse,
                 boolean night, String masks) {
        display(svg, paper, page, fillHeight, verse, night, masks, false);
    }

    void display(byte[] svg, Paper paper, int page, boolean fillHeight, PrintIndex.Address verse,
                 boolean night, String masks, boolean blackInk) {
        String data = Base64.encodeToString(svg, Base64.NO_WRAP);
        boolean expand = fillHeight && page > 2;
        String sizing = page <= 2 ? "data-keep-margins" : expand ? "data-fill-height" : "";
        String focus = verse == null ? "" : "data-verse='" + verse.surah() + ":" + verse.verse() + "'";
        if (!masks.isEmpty()) focus = "data-masks='" + masks + "' style='visibility:hidden'" + (night ? " data-dark" : "");
        String html = String.format(Locale.ROOT, """
            <!doctype html><html lang='ar' dir='ltr'><meta charset='utf-8'>
            <meta name='viewport' content='width=device-width, initial-scale=1'>
            <meta http-equiv='Content-Security-Policy' content="default-src 'none'; img-src data:; style-src 'unsafe-inline'; %s">
            <style>html,body{height:100%%;margin:0;background:%s}
            .artwork{position:relative;overflow:hidden;width:100%%;height:100%%}
            .artwork[data-pan]{overflow-x:auto;overflow-y:hidden;touch-action:pan-x pinch-zoom;scrollbar-width:none}
            .sheet{position:absolute;inset:0;overflow:hidden}
            img{position:absolute;display:block;width:100%%;height:100%%;object-fit:contain;pointer-events:none;%s}</style>
            <div class='artwork' %s><div class='sheet'><img id='printed-page' %s %s alt='صفحة %d من المصحف' src='data:image/svg+xml;base64,%s'></div></div>
            <script>%s</script></html>
            """, scriptPolicy, night ? "#242620" : paper.color, blackInk ? (night ? "filter:grayscale(1) brightness(.65) contrast(8) invert(1)" : "filter:grayscale(1) brightness(.65) contrast(8)") : night ? "filter:invert(1) hue-rotate(180deg)" : "",
                expand ? "data-pan" : "", sizing, focus, page, data, fitScript);
        setContentDescription("صفحة " + page + " من المصحف");
        loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
    }
}
