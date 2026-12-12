package org.mushaf.app;

import android.content.Context;
import android.util.AtomicFile;
import android.util.Xml;
import org.xmlpull.v1.XmlPullParser;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import javax.net.ssl.HttpsURLConnection;

final class PageArtwork {
    private static final String CDN = "https://cdn.quran.ws/svg/pages/v1.1.1/";
    private static final int MAX_BYTES = 2_000_000;
    private static final int TIMEOUT_MS = 12_000;
    private final Context context;

    PageArtwork(Context context) { this.context = context.getApplicationContext(); }

    void keepOffline(PrintIndex.Edition edition, int page, List<PrintIndex.Address> verses) throws Exception {
        byte[] artwork = load(edition, page, verses);
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        AtomicFile file = offlineFile(edition, filename(page));
        FileOutputStream out = null;
        try {
            out = file.startWrite();
            out.write(artwork);
            file.finishWrite(out);
        } catch (IOException failure) {
            if (out != null) file.failWrite(out);
            throw failure;
        }
    }

    boolean includesCompleteEditions() {
        try (InputStream marker = context.getAssets().open("mushaf/offline.txt")) {
            return marker.read() >= 0;
        } catch (IOException absent) { return false; }
    }

    boolean includesTajweed() {
        try (InputStream marker = context.getAssets().open("mushaf/tajweed/604.svg")) {
            return marker.read() >= 0;
        } catch (IOException absent) { return false; }
    }

    private AtomicFile offlineFile(PrintIndex.Edition edition, String filename) {
        return new AtomicFile(new File(new File(context.getFilesDir(), "printed-v1.1.1-" + edition.key), filename));
    }

    private static String filename(int page) { return String.format(Locale.ROOT, "%03d.svg", page); }

    byte[] load(PrintIndex.Edition edition, int page, List<PrintIndex.Address> verses) throws Exception {
        return load(edition, page, verses, false);
    }

    byte[] load(PrintIndex.Edition edition, int page, List<PrintIndex.Address> verses, boolean tajweed) throws Exception {
        if (tajweed && edition == PrintIndex.Edition.HAFS) {
            try (InputStream source = context.getAssets().open("mushaf/tajweed/" + filename(page))) {
                return validate(PrintIndex.readBytes(source, MAX_BYTES), verses);
            }
        }
        String filename = filename(page);
        try (InputStream asset = context.getAssets().open(edition.folder() + filename)) {
            return validate(PrintIndex.readBytes(asset, MAX_BYTES), verses);
        } catch (java.io.FileNotFoundException ignored) {
            // Pages outside the small bundled set are fetched and then available in the cache.
        }

        try (InputStream source = offlineFile(edition, filename).openRead()) {
            return validate(PrintIndex.readBytes(source, MAX_BYTES), verses);
        } catch (IOException | IllegalArgumentException missing) {
            // Check the cache or recover an invalid local image from the publisher.
        }

        File directory = new File(context.getCacheDir(), "printed-v1.1.1-" + edition.key);
        AtomicFile cached = new AtomicFile(new File(directory, filename));
        try (InputStream source = cached.openRead()) {
            return validate(PrintIndex.readBytes(source, MAX_BYTES), verses);
        } catch (IOException | IllegalArgumentException miss) {
            // Re-fetch an absent or invalid cache entry.
        }

        URL url = new URL(CDN + edition.key + "-kfqc/" + filename);
        HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(TIMEOUT_MS);
        connection.setReadTimeout(TIMEOUT_MS);
        byte[] pageData;
        try {
            if (connection.getResponseCode() != 200) throw new IOException("Mushaf image unavailable");
            try (InputStream stream = connection.getInputStream()) {
                pageData = validate(PrintIndex.readBytes(stream, MAX_BYTES), verses);
            }
        } finally {
            connection.disconnect();
        }
        FileOutputStream out = null;
        try {
            out = cached.startWrite();
            out.write(pageData);
            cached.finishWrite(out);
        } catch (IOException failure) {
            cached.failWrite(out);
            android.util.Log.w("PageArtwork", "Could not cache verified page", failure);
        }
        return pageData;
    }

    private static byte[] validate(byte[] bytes, List<PrintIndex.Address> verses) throws IOException {
        var found = new HashSet<PrintIndex.Address>();
        try {
            XmlPullParser parser = Xml.newPullParser();
            parser.setInput(new ByteArrayInputStream(bytes), "UTF-8");
            if (parser.nextTag() != XmlPullParser.START_TAG || !"svg".equals(parser.getName())
                    || parser.getAttributeValue(null, "viewBox") == null) {
                throw new IOException("Invalid Mushaf artwork");
            }
            for (int event = parser.next(); event != XmlPullParser.END_DOCUMENT; event = parser.next()) {
                if (event != XmlPullParser.START_TAG) continue;
                if (!"ayahPolygon".equals(parser.getAttributeValue(null, "class"))) continue;
                found.add(new PrintIndex.Address(
                    Integer.parseInt(parser.getAttributeValue(null, "surah")),
                    Integer.parseInt(parser.getAttributeValue(null, "ayah"))
                ));
            }
        } catch (org.xmlpull.v1.XmlPullParserException | NumberFormatException invalid) {
            throw new IOException("Invalid Mushaf artwork", invalid);
        }
        if (!found.equals(new HashSet<>(verses))) throw new IOException("Page and index do not match");
        return bytes;
    }
}
