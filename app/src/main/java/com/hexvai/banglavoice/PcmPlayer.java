package com.hexvai.banglavoice;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

import java.util.concurrent.LinkedBlockingQueue;

/**
 * Plays raw 24 kHz mono PCM chunks as they stream in. Receiving and
 * playing are separate threads: chunks queue up, so generation is not
 * slowed to playback speed and playback does not stutter between chunks.
 */
final class PcmPlayer {

    private final LinkedBlockingQueue<byte[]> queue = new LinkedBlockingQueue<>();
    private volatile boolean stopped;
    private AudioTrack track;
    private Thread thread;

    void start() {
        int min = AudioTrack.getMinBufferSize(Wav.RATE,
                AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(Wav.RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build())
                .setBufferSizeInBytes(Math.max(min * 2, Wav.RATE))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
        track.play();
        thread = new Thread(() -> {
            try {
                while (!stopped) {
                    byte[] chunk = queue.take();
                    if (chunk.length == 0) {
                        break; // End of stream: drain, then stop.
                    }
                    int offset = 0;
                    while (offset < chunk.length && !stopped) {
                        int written = track.write(chunk, offset, chunk.length - offset);
                        if (written < 0) {
                            return;
                        }
                        offset += written;
                    }
                }
            } catch (InterruptedException ignored) {
            }
        }, "bolo-pcm-player");
        thread.start();
    }

    void write(byte[] pcm) {
        if (!stopped && pcm.length > 0) {
            queue.offer(pcm);
        }
    }

    /** No more chunks: play out what is queued, then release. */
    void finish() {
        queue.offer(new byte[0]);
        new Thread(() -> {
            try {
                if (thread != null) {
                    thread.join();
                }
            } catch (InterruptedException ignored) {
            }
            release();
        }, "bolo-pcm-drain").start();
    }

    void stop() {
        stopped = true;
        queue.clear();
        if (thread != null) {
            thread.interrupt();
        }
        release();
    }

    private synchronized void release() {
        if (track != null) {
            try {
                track.stop();
            } catch (Exception ignored) {
            }
            track.release();
            track = null;
        }
    }
}
