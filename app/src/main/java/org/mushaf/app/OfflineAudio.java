package org.mushaf.app;

import android.content.Context;
import android.util.AtomicFile;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;

final class OfflineAudio {
    private static final long MAX_BYTES = 450L * 1024 * 1024;

    static File file(Context context, int surah) {
        return new File(context.getFilesDir(), "recitation/" + surah + ".mp3");
    }

    static void download(Context context, int surah) throws IOException {
        var target = new AtomicFile(file(context, surah));
        try (var existing = target.openRead()) { if (existing.available() > 0) return; }
        catch (java.io.FileNotFoundException ignored) { }
        var connection = (HttpsURLConnection) new URL(RecitationDialog.source(surah)).openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(15000);
        connection.setInstanceFollowRedirects(false);
        java.io.FileOutputStream out = null;
        try {
            if (connection.getResponseCode() != 200) throw new IOException("Recording unavailable");
            long expected = connection.getContentLengthLong();
            if (expected > MAX_BYTES) throw new IOException("Recording size exceeds limit");
            out = target.startWrite();
            try (var input = connection.getInputStream()) {
                byte[] bytes = new byte[65536];
                long total = 0;
                for (int n; (n = input.read(bytes)) != -1; ) {
                    total += n;
                    if (Thread.currentThread().isInterrupted() || total > MAX_BYTES) throw new IOException("Download cancelled or too large");
                    out.write(bytes, 0, n);
                }
                if (total == 0 || (expected != -1 && expected != total)) throw new IOException("Incomplete recording");
            }
            target.finishWrite(out);
            out = null;
        } finally {
            if (out != null) target.failWrite(out);
            connection.disconnect();
        }
    }
}
