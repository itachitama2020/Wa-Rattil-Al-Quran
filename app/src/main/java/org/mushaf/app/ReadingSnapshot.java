package org.mushaf.app;

import android.app.backup.BackupManager;
import android.content.Context;
import android.content.SharedPreferences;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.io.File;
import java.util.concurrent.Executors;

/** The system backup transport sees only this frozen, validated reading-data file. */
final class ReadingSnapshot {
    static final String FILE = "reading-data.json";
    private static final java.util.concurrent.ExecutorService writer = Executors.newSingleThreadExecutor();
    private static final java.util.concurrent.atomic.AtomicLong revision = new java.util.concurrent.atomic.AtomicLong();

    static boolean automatic(SharedPreferences prefs) { return prefs.getBoolean("backup_auto",true); }
    private static File file(Context context) { return new File(context.getFilesDir(),FILE); }
    static long date(Context context) { return file(context).lastModified(); }

    static void changed(Context context, SharedPreferences prefs) {
        long ticket = revision.incrementAndGet();
        if (!automatic(prefs)) return;
        Context app = context.getApplicationContext();
        writer.execute(() -> {
            if (revision.get()!=ticket || !automatic(prefs)) return;
            try { save(app,prefs,ticket); }
            catch (Exception failure) { android.util.Log.w("ReadingSnapshot","Automatic snapshot unavailable"); }
        });
    }

    static synchronized void save(Context context, SharedPreferences prefs, long ticket) throws Exception {
        byte[] bytes = ReadingBackup.export(prefs);
        if (ticket != 0 && (ticket!=revision.get() || !automatic(prefs))) return;
        // Keep the previous snapshot intact until a complete replacement is durable.
        File data = file(context);
        File staging = new File(context.getFilesDir(), FILE + ".tmp");
        try {
            try (var stream = new FileOutputStream(staging)) {
                stream.write(bytes);
                stream.getFD().sync();
            }
            if (ticket!=0 && (ticket!=revision.get() || !automatic(prefs))) return;
            Files.move(staging.toPath(),data.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(staging.toPath());
        }
        try { new BackupManager(context).dataChanged(); }
        catch (RuntimeException unavailable) {
            android.util.Log.w("ReadingSnapshot","Local snapshot saved, system notification unavailable");
        }
    }

    static synchronized org.json.JSONObject read(Context context,
            java.util.Map<PrintIndex.Edition,PrintIndex> indexes) throws Exception {
        try (var in = Files.newInputStream(file(context).toPath())) { return ReadingBackup.parse(in,indexes); }
    }
}
