package com.hexvai.banglavoice;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * WAV -> M4A (AAC-LC, 64 kbps mono) with the platform codec only.
 * About 0.5 MB per minute instead of WAV's ~2.9 MB.
 * Call off the main thread.
 */
final class M4aEncoder {

    private static final int BIT_RATE = 64_000;
    private static final int CHUNK = 8192;

    private M4aEncoder() {
    }

    static void encode(File wav, File target) throws IOException {
        byte[] pcm = Wav.readPcm(wav);
        MediaFormat format = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC, Wav.RATE, 1);
        format.setInteger(MediaFormat.KEY_AAC_PROFILE,
                MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        format.setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE);
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, CHUNK);

        MediaCodec codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        MediaMuxer muxer = new MediaMuxer(target.getAbsolutePath(),
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int track = -1;
            boolean muxerStarted = false;
            int offset = 0;
            boolean inputDone = false;
            boolean outputDone = false;
            while (!outputDone) {
                if (!inputDone) {
                    int index = codec.dequeueInputBuffer(10_000);
                    if (index >= 0) {
                        ByteBuffer input = codec.getInputBuffer(index);
                        int size = Math.min(CHUNK, pcm.length - offset);
                        if (size > 0) {
                            input.put(pcm, offset, size);
                        }
                        long timeUs = (long) offset / 2 * 1_000_000L / Wav.RATE;
                        codec.queueInputBuffer(index, 0, Math.max(size, 0), timeUs,
                                size > 0 ? 0 : MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        offset += Math.max(size, 0);
                        inputDone = size <= 0;
                    }
                }
                int index = codec.dequeueOutputBuffer(info, 10_000);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.getOutputFormat());
                    muxer.start();
                    muxerStarted = true;
                } else if (index >= 0) {
                    ByteBuffer output = codec.getOutputBuffer(index);
                    if (muxerStarted && info.size > 0
                            && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        output.position(info.offset);
                        output.limit(info.offset + info.size);
                        muxer.writeSampleData(track, output, info);
                    }
                    outputDone = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    codec.releaseOutputBuffer(index, false);
                }
            }
        } finally {
            try {
                codec.stop();
            } catch (Exception ignored) {
            }
            codec.release();
            try {
                muxer.stop();
            } catch (Exception ignored) {
            }
            muxer.release();
        }
    }
}
