package org.mushaf.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** One fixed channel. Remote metadata cannot supply an alternate URL or package. */
public final class AppUpdates extends JobService {
    private static final String BASE = "https://raw.githubusercontent.com/itachitama2020/Wa-Rattil-Al-Quran/main/download/";
    static final String APK = "https://github.com/itachitama2020/Wa-Rattil-Al-Quran/releases/latest/download/Wa-Rattil-Al-Quran.apk";
    static final int MANUAL = 0, CHECK = 1, AUTO = 2;
    static final String[] MODES = {"يدوي", "فحص تلقائي", "فحص وتنزيل تلقائي"};
    private static final long MAX_APK_BYTES = 768L * 1024 * 1024;
    private static final int JOB = 49008;
    static final java.util.concurrent.ExecutorService NETWORK = Executors.newSingleThreadExecutor();
    private java.util.concurrent.Future<?> active;
    private JobParameters current;

    record Release(int code, String version, String digest) { }

    static int mode(Context c) {
        return c.getSharedPreferences("reading",MODE_PRIVATE).getInt("update_mode",CHECK);
    }

    static boolean checkDue(Context c) {
        long last = c.getSharedPreferences("update_status",MODE_PRIVATE).getLong("checked",0);
        return mode(c)!=MANUAL && System.currentTimeMillis()-last >= TimeUnit.DAYS.toMillis(1);
    }

    static boolean schedule(Context c) {
        try {
            var jobs = c.getSystemService(JobScheduler.class);
            if (jobs==null) return false;
            if (mode(c)==MANUAL) { jobs.cancel(JOB); return true; }
            if (jobs.getPendingJob(JOB)!=null) return true;
            return jobs.schedule(new JobInfo.Builder(JOB,new ComponentName(c,AppUpdates.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(TimeUnit.DAYS.toMillis(1)).setPersisted(true).build())==JobScheduler.RESULT_SUCCESS;
        } catch (RuntimeException unavailable) { return false; }
    }

    static Release parse(String body) throws Exception {
        var data = new JSONObject(body);
        String version = data.getString("versionName"), digest = data.getString("sha256");
        if (!(data.get("versionCode") instanceof Integer code) || code<1 ||
                !version.matches("[0-9]{1,5}([.][0-9]{1,5}){2}") || !digest.matches("[0-9a-f]{64}"))
            throw new IOException("Invalid release metadata");
        return new Release(code,version,digest);
    }

    private static HttpsURLConnection request(String url) throws IOException {
        var connection=(HttpsURLConnection)new URL(url).openConnection();
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(15000);
        connection.setUseCaches(false);
        // GitHub redirects release downloads from HTTPS to its release asset CDN.
        connection.setInstanceFollowRedirects(APK.equals(url));
        if (connection.getResponseCode()!=200) {
            connection.disconnect();
            throw new IOException("Channel unavailable");
        }
        return connection;
    }

    static Release check(Context c) throws Exception {
        var connection=request(BASE+"offline-version.json");
        try (var in=connection.getInputStream()) {
            var release=parse(new String(PrintIndex.readBytes(in,4096),StandardCharsets.UTF_8));
            var installed=c.getPackageManager().getPackageInfo(c.getPackageName(),0);
            c.getSharedPreferences("update_status",MODE_PRIVATE).edit().putLong("checked",System.currentTimeMillis()).apply();
            return release.code()>installed.versionCode ? release : null;
        } finally { connection.disconnect(); }
    }

    static Release downloaded(Context c) {
        if (!cached(c).isFile()) return null;
        try {
            var status=c.getSharedPreferences("update_status",MODE_PRIVATE);
            var info=parse(status.getString("ready",""));
            int current=c.getPackageManager().getPackageInfo(c.getPackageName(),0).versionCode;
            return info.code()>current ? info : null;
        } catch (Exception unavailable) { return null; }
    }

    static File cached(Context c) { return new File(c.getCacheDir(),"verified-update.apk"); }

    private static boolean valid(Context c,File file,Release release) throws Exception {
        if (!file.isFile() || file.length()>MAX_APK_BYTES) return false;
        var hash=MessageDigest.getInstance("SHA-256");
        try (var in=new java.io.FileInputStream(file)) {
            byte[] buf=new byte[32768];
            for (int n;(n=in.read(buf))!=-1;) hash.update(buf,0,n);
        }
        String digest=String.format(java.util.Locale.ROOT,"%064x",new java.math.BigInteger(1,hash.digest()));
        if (!release.digest().equals(digest)) return false;
        var info=c.getPackageManager().getPackageArchiveInfo(file.getPath(),0);
        return info!=null && info.versionCode==release.code() &&
            UpdateApk.verify(c.getPackageManager(),c.getPackageName(),file,release.version())==UpdateApk.Verification.VALID;
    }

    static void download(Context c,Release release,boolean automatic) throws Exception {
        if (valid(c,cached(c),release)) return;
        var temp=File.createTempFile("update-",".part",c.getCacheDir());
        try {
            var connection=request(APK);
            try (var in=connection.getInputStream();var out=new java.io.FileOutputStream(temp)) {
                byte[] buf=new byte[32768];
                long total=0;
                for (int n;(n=in.read(buf))!=-1;) {
                    total+=n;
                    if (total>MAX_APK_BYTES || Thread.currentThread().isInterrupted() || (automatic && mode(c)!=AUTO))
                        throw new IOException("Interrupted or oversized update");
                    out.write(buf,0,n);
                }
            } finally { connection.disconnect(); }
            if (!valid(c,temp,release)) throw new IOException("Untrusted update");
            java.nio.file.Files.move(temp.toPath(),cached(c).toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            c.getSharedPreferences("update_status",MODE_PRIVATE).edit().putString("ready",
                new JSONObject().put("versionCode",release.code()).put("versionName",release.version())
                    .put("sha256",release.digest()).toString()).apply();
        } finally { java.nio.file.Files.deleteIfExists(temp.toPath()); }
    }

    private void notifyUpdate(Release release) {
        if (!ReadingReminder.notificationsAllowed(this) || mode(this)==MANUAL) return;
        var manager=getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("updates","التحديثات",NotificationManager.IMPORTANCE_DEFAULT));
        Intent open=new Intent(this,MainActivity.class).putExtra("updates",true);
        var target=PendingIntent.getActivity(this,JOB,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        manager.notify(JOB,new Notification.Builder(this,"updates").setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("تحديث وَرَتِّلِ الْقُرْآنَ " + release.version())
            .setContentText("اضغط لمتابعة التحديث").setAutoCancel(true).setContentIntent(target).build());
    }

    @Override public boolean onStartJob(JobParameters job) {
        if (mode(this)==MANUAL) return false;
        current=job;
        active=NETWORK.submit(()->{
            try {
                var release=check(this);
                if (release!=null && !Thread.currentThread().isInterrupted()) {
                    if (mode(this)==AUTO) download(this,release,true);
                    if (!Thread.currentThread().isInterrupted()) notifyUpdate(release);
                }
            } catch (Exception unavailable) {
                android.util.Log.i("AppUpdates","Update check deferred");
            } finally {
                new Handler(Looper.getMainLooper()).post(()->{
                    if (current==job) { current=null; active=null; jobFinished(job,false); }
                });
            }
        });
        return true;
    }

    @Override public boolean onStopJob(JobParameters job) {
        current=null;
        if(active!=null) active.cancel(true);
        active=null;
        return false;
    }
}
