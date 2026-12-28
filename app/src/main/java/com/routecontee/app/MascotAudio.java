package com.routecontee.app;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Observe l'énergie de la piste lue, sans micro, sans modifier la lecture ni son volume. */
final class MascotAudio {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Future<?> work;
    private Context context;
    private String source;
    private boolean asset, attempted;
    private int generation;
    private byte[] envelope;

    void source(Context c, String file, boolean isAsset) {
        clear();
        context = c.getApplicationContext();
        source = file;
        asset = isAsset;
    }
    void clear() {
        generation++;
        if (work != null) work.cancel(true);
        work = null;
        source = null;
        context = null;
        attempted = false;
        envelope = null;
    }
    void close() {
        clear();
        worker.shutdownNow();
        main.removeCallbacksAndMessages(null);
    }

    /** Appelé uniquement par une mascotte visible. La seconde lecture du fichier est hors UI. */
    int mouth(MediaPlayer player, boolean active) {
        if (!active || player == null || source == null) return -1;
        try {
            if (!player.isPlaying()) return -1;
            int ms = player.getCurrentPosition();
            if (!attempted) {
                attempted = true;
                final Context c = context;
                final String path = source;
                final boolean fromAsset = asset;
                final int request = generation;
                work = worker.submit(() -> {
                    byte[] levels = decode(c, path, fromAsset);
                    if (!Thread.currentThread().isInterrupted())
                        main.post(() -> { if (request == generation) envelope = levels; });
                });
            }
            return MascotMotion.mouth(envelope, ms);
        } catch (RuntimeException ignored) {
            // Le changement de piste, la pause ou une source non décodable ne doit jamais couper le récit.
            return -1;
        }
    }

    private static byte[] decode(Context context, String file, boolean asset) {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec decoder = null;
        MascotMotion.Energy energy = new MascotMotion.Energy();
        try {
            if (asset) {
                try (AssetFileDescriptor fd = context.getAssets().openFd(file)) {
                    extractor.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
                }
            } else extractor.setDataSource(file);
            MediaFormat format = null;
            for (int i=0; i<extractor.getTrackCount(); i++) {
                MediaFormat candidate = extractor.getTrackFormat(i);
                String mime = candidate.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    format = candidate; extractor.selectTrack(i); break;
                }
            }
            if (format == null) return new byte[0];
            String mime = format.getString(MediaFormat.KEY_MIME);
            if (mime == null) return new byte[0];
            int rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            int encoding = AudioFormat.ENCODING_PCM_16BIT;
            decoder = MediaCodec.createDecoderByType(mime);
            decoder.configure(format, null, null, 0);
            decoder.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inEnd = false, outEnd = false;
            long deadline = SystemClock.elapsedRealtime() + 10_000;
            long first = Long.MIN_VALUE;
            while (!outEnd && !Thread.currentThread().isInterrupted() && SystemClock.elapsedRealtime() < deadline) {
                if (!inEnd) {
                    int input = decoder.dequeueInputBuffer(3_000);
                    if (input >= 0) {
                        ByteBuffer buffer = decoder.getInputBuffer(input);
                        if (buffer == null) break;
                        buffer.clear();
                        int bytes = extractor.readSampleData(buffer, 0);
                        if (bytes < 0) {
                            decoder.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inEnd = true;
                        } else {
                            decoder.queueInputBuffer(input, 0, bytes, Math.max(0, extractor.getSampleTime()), 0);
                            extractor.advance();
                        }
                    }
                }
                int output = decoder.dequeueOutputBuffer(info, 3_000);
                if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat pcm = decoder.getOutputFormat();
                    rate = pcm.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    channels = pcm.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    if (pcm.containsKey(MediaFormat.KEY_PCM_ENCODING)) encoding = pcm.getInteger(MediaFormat.KEY_PCM_ENCODING);
                } else if (output >= 0) {
                    try {
                        ByteBuffer pcm = decoder.getOutputBuffer(output);
                        if (pcm != null && info.size > 0 && rate > 0 && channels > 0) {
                            if (first == Long.MIN_VALUE) first = info.presentationTimeUs;
                            long startUs = Math.max(0, info.presentationTimeUs - first);
                            if (startUs / 1000 >= MascotMotion.MAX_MS) break;
                            pcm.order(ByteOrder.LITTLE_ENDIAN);
                            int bytesPerSample = encoding == AudioFormat.ENCODING_PCM_FLOAT ? 4 :
                                    encoding == AudioFormat.ENCODING_PCM_16BIT ? 2 : 0;
                            if (bytesPerSample == 0) break;
                            int stride = channels * bytesPerSample;
                            int frames = info.size / stride;
                            // Un échantillon de chaque canal tous les quatre instants suffit pour l'énergie.
                            for (int frame=0; frame<frames; frame+=4) {
                                long timeUs = startUs + frame * 1_000_000L / rate;
                                for (int channel=0; channel<channels; channel++) {
                                    int at = info.offset + frame * stride + channel * bytesPerSample;
                                    if (at < 0 || at + bytesPerSample > pcm.limit()) break;
                                    float sample = bytesPerSample == 4 ? pcm.getFloat(at) : pcm.getShort(at) / 32768f;
                                    energy.add(timeUs, sample);
                                }
                            }
                        }
                    } finally { decoder.releaseOutputBuffer(output, false); }
                    outEnd = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                }
            }
        } catch (Exception ignored) {
            // En cas de codec absent ou de fichier incomplet, la lecture normale continue.
        } finally {
            if (decoder != null) try { decoder.release(); } catch (RuntimeException ignored) { }
            extractor.release();
        }
        return energy.finish();
    }
}
