package com.hexvai.banglavoice;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Background-music mix: decodes a picked music file with the platform
 * codec (no library), resamples to 24 kHz mono, loops it under the
 * voice at a low volume with short fades. Call off the main thread.
 */
final class BgmMixer {

    static final String KEY_URI = "bgm_uri";
    static final String KEY_NAME = "bgm_name";
    static final String KEY_VOLUME = "bgm_volume";
    private static final int MAX_SECONDS = 600;

    private BgmMixer() {
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("bolo_prefs", Context.MODE_PRIVATE);
    }

    static boolean enabled(Context context) {
        return prefs(context).getString(KEY_URI, null) != null;
    }

    static String label(Context context) {
        String name = prefs(context).getString(KEY_NAME, null);
        return name == null ? "None" : name;
    }

    static int volumePercent(Context context) {
        int volume = prefs(context).getInt(KEY_VOLUME, 15);
        return volume >= 5 && volume <= 50 ? volume : 15;
    }

    /** Mixes the picked music under the voice WAV, in place. */
    static boolean mix(Context context, File voiceWav) {
        String uri = prefs(context).getString(KEY_URI, null);
        if (uri == null) {
            return true;
        }
        try {
            short[] music = decode(context, Uri.parse(uri));
            if (music.length == 0) {
                return false;
            }
            byte[] voice = Wav.readPcm(voiceWav);
            double gain = volumePercent(context) / 100.0;
            int samples = voice.length / 2;
            int fade = Math.min(Wav.RATE, samples / 2);
            for (int i = 0; i < samples; i++) {
                int sample = (short) ((voice[i * 2] & 0xff) | (voice[i * 2 + 1] << 8));
                double envelope = 1.0;
                if (i < fade) {
                    envelope = (double) i / fade;
                } else if (i > samples - fade) {
                    envelope = (double) (samples - i) / fade;
                }
                int mixed = sample + (int) (music[i % music.length] * gain * envelope);
                mixed = Math.max(-32768, Math.min(32767, mixed));
                voice[i * 2] = (byte) mixed;
                voice[i * 2 + 1] = (byte) (mixed >> 8);
            }
            File raw = new File(voiceWav.getParentFile(), voiceWav.getName() + ".mix.pcm");
            try (OutputStream out = new FileOutputStream(raw)) {
                out.write(voice);
            }
            Wav.wrap(raw, voiceWav);
            raw.delete();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Decodes any platform-supported audio file to 24 kHz mono samples. */
    private static short[] decode(Context context, Uri uri) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        try {
            extractor.setDataSource(context, uri, null);
            int track = -1;
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat candidate = extractor.getTrackFormat(i);
                String mime = candidate.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    track = i;
                    format = candidate;
                    break;
                }
            }
            if (track < 0) {
                throw new IOException("No audio track");
            }
            extractor.selectTrack(track);
            int rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            codec = MediaCodec.createDecoderByType(
                    format.getString(MediaFormat.KEY_MIME));
            codec.configure(format, null, null, 0);
            codec.start();

            java.io.ByteArrayOutputStream mono = new java.io.ByteArrayOutputStream();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            boolean outputDone = false;
            int pcmEncoding = android.media.AudioFormat.ENCODING_PCM_16BIT;
            while (!outputDone) {
                if (!inputDone) {
                    int index = codec.dequeueInputBuffer(10_000);
                    if (index >= 0) {
                        ByteBuffer input = codec.getInputBuffer(index);
                        int size = extractor.readSampleData(input, 0);
                        if (size < 0) {
                            codec.queueInputBuffer(index, 0, 0, 0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(index, 0, size,
                                    extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }
                int index = codec.dequeueOutputBuffer(info, 10_000);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat out = codec.getOutputFormat();
                    if (out.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        pcmEncoding = out.getInteger(MediaFormat.KEY_PCM_ENCODING);
                    }
                    if (out.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        rate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    }
                    if (out.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    }
                } else if (index >= 0) {
                    ByteBuffer output = codec.getOutputBuffer(index);
                    output.position(info.offset);
                    output.limit(info.offset + info.size);
                    output.order(ByteOrder.LITTLE_ENDIAN);
                    int frames = pcmEncoding
                            == android.media.AudioFormat.ENCODING_PCM_FLOAT
                            ? info.size / 4 / channels
                            : info.size / 2 / channels;
                    for (int frame = 0; frame < frames; frame++) {
                        double sum = 0;
                        for (int channel = 0; channel < channels; channel++) {
                            sum += pcmEncoding
                                    == android.media.AudioFormat.ENCODING_PCM_FLOAT
                                    ? output.getFloat() * 32767
                                    : output.getShort();
                        }
                        int sample = (int) (sum / channels);
                        mono.write(sample & 0xff);
                        mono.write((sample >> 8) & 0xff);
                    }
                    outputDone = (info.flags
                            & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    codec.releaseOutputBuffer(index, false);
                    if (mono.size() > MAX_SECONDS * rate * 2) {
                        break;
                    }
                }
            }
            return resample(mono.toByteArray(), rate);
        } finally {
            if (codec != null) {
                try {
                    codec.stop();
                } catch (Exception ignored) {
                }
                codec.release();
            }
            extractor.release();
        }
    }

    private static short[] resample(byte[] pcm, int rate) {
        int frames = pcm.length / 2;
        if (frames == 0) {
            return new short[0];
        }
        int outFrames = (int) Math.min((long) frames * Wav.RATE / rate,
                (long) MAX_SECONDS * Wav.RATE);
        short[] out = new short[outFrames];
        for (int i = 0; i < outFrames; i++) {
            double position = (double) i * rate / Wav.RATE;
            int index = (int) position;
            double fraction = position - index;
            int a = sample(pcm, Math.min(index, frames - 1));
            int b = sample(pcm, Math.min(index + 1, frames - 1));
            out[i] = (short) (a + (b - a) * fraction);
        }
        return out;
    }

    private static int sample(byte[] pcm, int frame) {
        return (short) ((pcm[frame * 2] & 0xff) | (pcm[frame * 2 + 1] << 8));
    }
}
