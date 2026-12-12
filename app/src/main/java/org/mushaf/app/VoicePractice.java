package org.mushaf.app;

import android.content.Context;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import java.io.File;
import java.io.IOException;

final class VoicePractice implements AutoCloseable {
    private final File saved;
    private final File session;
    private MediaRecorder recorder;
    private MediaPlayer player;

    VoicePractice(Context context) {
        saved = new File(context.getFilesDir(), "reading-practice.m4a");
        session = new File(context.getFilesDir(), "reading-practice-partial.m4a");
    }

    boolean hasRecording() { return saved.isFile(); }

    void record(Runnable limitReached) throws IOException {
        close();
        recorder = new MediaRecorder();
        recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
        recorder.setMaxDuration(180_000);
        recorder.setOutputFile(session.getAbsolutePath());
        recorder.setOnInfoListener((source, what, extra) -> {
            if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) limitReached.run();
        });
        recorder.prepare();
        recorder.start();
    }

    void save() throws IOException {
        if (recorder == null) throw new IOException("No recording");
        try { recorder.stop(); }
        finally { recorder.release(); recorder = null; }
        if (session.length() == 0 || !session.renameTo(saved)) throw new IOException("Could not save recording");
    }

    void play(Runnable completed) throws IOException {
        close();
        player = new MediaPlayer();
        try (var input = new java.io.FileInputStream(saved)) { player.setDataSource(input.getFD()); }
        player.setOnPreparedListener(MediaPlayer::start);
        player.setOnCompletionListener(ignored -> completed.run());
        player.setOnErrorListener((failed, what, extra) -> { completed.run(); return true; });
        player.prepareAsync();
    }

    @Override public void close() {
        if (recorder != null) {
            recorder.release();
            recorder = null;
        }
        if (player != null) {
            player.release();
            player = null;
        }
        if (session.isFile()) session.delete();
    }

    void delete() { close(); if (saved.isFile()) saved.delete(); }
}
