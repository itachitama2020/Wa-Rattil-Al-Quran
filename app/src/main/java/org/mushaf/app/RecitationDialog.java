package org.mushaf.app;

import android.widget.Toast;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import java.util.Locale;

final class RecitationDialog implements AutoCloseable {
    static final String RECITER = "ياسر سلامة";
    private final RecitationBar controls;
    private final Runnable onDismiss;
    private final AudioManager audio;
    private final AudioFocusRequest focus;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable timeout = () -> finish("استغرق فتح التسجيل وقتاً طويلاً. تحقق من الاتصال.");
    private MediaPlayer player;
    private boolean requestedFocus;
    private boolean closed;
    private boolean prepared;
    private boolean paused;
    private final Context context;
    private final AudioAttributes attributes;
    private final java.util.List<PrintIndex.Address> queue;
    private int position;
    private final int verseRepeats;
    private final int pauseMillis;
    private final float speed;
    private final java.util.function.Consumer<PrintIndex.Address> verseStarted;
    private int playsRemaining;
    private int remainingRounds;

    RecitationDialog(Context context, RecitationBar controls, Runnable onDismiss, java.util.List<PrintIndex.Address> queue,
                     float speed, int verseRepeats, int rounds, int pauseMillis,
                     java.util.function.Consumer<PrintIndex.Address> verseStarted) {
        this.context = context;
        this.controls = controls;
        this.onDismiss = onDismiss;
        this.queue = queue;
        this.speed = speed;
        this.verseRepeats = verseRepeats;
        this.pauseMillis = pauseMillis;
        this.verseStarted = verseStarted;
        remainingRounds = rounds;
        playsRemaining = verseRepeats;
        controls.bind(this::togglePause, this::dismiss, this::move);
        audio = context.getSystemService(AudioManager.class);
        attributes = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener(change -> {
                if (change < 0 && !closed) finish("توقّفت التلاوة عند تغيّر أولوية الصوت.");
            }).build();
    }

    void open() {
        if (closed) return;
        controls.loading(canMove(-1), canMove(1));
        var key = queue.get(position);
        int surah = key.surah(), ayah = key.verse();
        prepared = false;
        paused = false;
        releasePlayer();
        try {
            player = new MediaPlayer();
            player.setAudioAttributes(attributes);
            var cached = OfflineAudio.file(context, surah);
            if (ayah == 0 && cached.isFile()) {
                try (var local = new java.io.FileInputStream(cached)) {
                    player.setDataSource(local.getFD());
                }
            } else {
                player.setDataSource(ayah == 0 ? source(surah) : ayahSource(surah, ayah));
            }
            player.setOnPreparedListener(ready -> {
                if (closed || ready != player) return;
                handler.removeCallbacks(timeout);
                if (!requestedFocus) requestedFocus = audio != null && audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
                if (!requestedFocus) { finish("تعذّر بدء الصوت. حاول مجدداً."); return; }
                try {
                    if (speed != 1f) ready.setPlaybackParams(ready.getPlaybackParams().setSpeed(speed));
                    ready.start();
                    prepared = true;
                    controls.playing(Surahs.NAMES[surah - 1], ayah);
                    verseStarted.accept(key);
                } catch (IllegalStateException | IllegalArgumentException failure) {
                    finish("تعذّر تشغيل التلاوة.");
                }
            });
            player.setOnCompletionListener(done -> {
                if (closed || done != player) return;
                if (--playsRemaining > 0) {
                    try { done.start(); }
                    catch (IllegalStateException failure) { finish("تعذّر تكرار التلاوة."); }
                    return;
                }
                playsRemaining = verseRepeats;
                if (position == queue.size() - 1 && --remainingRounds == 0) {
                    finish("انتهت التلاوة.");
                    return;
                }
                prepared = false;
                controls.loading(canMove(-1), canMove(1));
                handler.postDelayed(() -> {
                    if (closed || player != done) return;
                    position = (position + 1) % queue.size();
                    open();
                }, pauseMillis);
            });
            player.setOnErrorListener((failed, what, extra) -> {
                if (failed == player) finish("تعذّر تشغيل التلاوة. تحقق من الاتصال.");
                return true;
            });
            player.prepareAsync();
            handler.postDelayed(timeout, 20_000);
        } catch (java.io.IOException | RuntimeException failure) {
            finish("تعذّر فتح التسجيل. تحقق من الاتصال.");
        }
    }

    boolean canMove(int direction) {
        return !closed && position + direction >= 0 && position + direction < queue.size();
    }

    boolean paused() { return paused; }

    void move(int direction) {
        if (!canMove(direction)) return;
        position += direction;
        playsRemaining = verseRepeats;
        handler.removeCallbacksAndMessages(null);
        open();
    }

    static String source(int surah) {
        if (surah < 1 || surah > Surahs.NAMES.length) throw new IllegalArgumentException("Invalid surah");
        return String.format(Locale.ROOT, "https://cdn.mp3quran.net/audio/yasser-salama/r1/%03d.mp3", surah);
    }

    static String ayahSource(int surah, int ayah) {
        if (surah < 1 || surah > Surahs.NAMES.length || ayah < 1 || ayah > 286) {
            throw new IllegalArgumentException("Invalid ayah");
        }
        return String.format(Locale.ROOT, "https://everyayah.com/data/Yaser_Salamah_128kbps/%03d%03d.mp3", surah, ayah);
    }

    void togglePause() {
        if (closed || !prepared || player == null) return;
        try {
            if (player.isPlaying()) {
                player.pause();
                paused = true;
            } else {
                player.start();
                paused = false;
            }
            controls.paused(paused);
        } catch (IllegalStateException failure) {
            finish("تعذّر متابعة التلاوة.");
        }
    }

    private void finish(String message) {
        if (closed) return;
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
        dismiss();
    }

    void dismiss() { close(); }

    @Override public void close() {
        if (closed) return;
        closed = true;
        handler.removeCallbacksAndMessages(null);
        releasePlayer();
        if (requestedFocus) audio.abandonAudioFocusRequest(focus);
        controls.detach();
        onDismiss.run();
    }

    private void releasePlayer() {
        if (player != null) {
            player.release();
            player = null;
        }
    }
}
