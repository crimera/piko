/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.misc;

import android.graphics.Rect;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/**
 * Decodes every frame of a video file in presentation order into ARGB pixels.
 *
 * <p>Uses MediaExtractor and MediaCodec directly instead of MediaMetadataRetriever: X's GIF MP4s
 * report no frame count to the retriever, so its index-based frame access cannot be used, while
 * a plain decode loop needs neither a frame count nor seeking and yields real timestamps.
 */
final class VideoFrameDecoder {
    interface FrameSink {
        /**
         * Receives one frame. {@code argb} is reused for the next frame.
         */
        void onFrame(int index, long presentationTimeUs, int width, int height, int[] argb) throws IOException;
    }

    /** Duration of the video track in microseconds, or -1 when the container does not say. */
    static final class Result {
        final int frames;
        final long durationUs;

        Result(int frames, long durationUs) {
            this.frames = frames;
            this.durationUs = durationUs;
        }
    }

    private static final long TIMEOUT_US = 10_000;
    /** Give up when the codec makes no progress for this long. */
    private static final long STALL_LIMIT_MS = 15_000;

    private VideoFrameDecoder() {
    }

    static Result decode(File source, FrameSink sink, BooleanSupplier cancelled) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        try (FileInputStream input = new FileInputStream(source)) {
            extractor.setDataSource(input.getFD());
            int track = -1;
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat candidate = extractor.getTrackFormat(i);
                String mime = candidate.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) {
                    track = i;
                    format = candidate;
                    break;
                }
            }
            if (format == null) throw new IOException("The file has no video track");
            extractor.selectTrack(track);
            long durationUs = format.containsKey(MediaFormat.KEY_DURATION)
                    ? format.getLong(MediaFormat.KEY_DURATION) : -1;
            YuvConverter converter = new YuvConverter(colorStandard(format));

            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
            codec.configure(format, null, null, 0);
            codec.start();

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            int frames = 0;
            int[] argb = null;
            long lastProgress = System.currentTimeMillis();
            while (true) {
                if (cancelled.getAsBoolean()) throw new CancellationException("Video decoding cancelled");

                if (!inputDone) {
                    int inputIndex = codec.dequeueInputBuffer(TIMEOUT_US);
                    if (inputIndex >= 0) {
                        ByteBuffer buffer = codec.getInputBuffer(inputIndex);
                        int size = buffer == null ? -1 : extractor.readSampleData(buffer, 0);
                        if (size < 0) {
                            codec.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(inputIndex, 0, size, extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                        lastProgress = System.currentTimeMillis();
                    }
                }

                int outputIndex = codec.dequeueOutputBuffer(info, TIMEOUT_US);
                if (outputIndex >= 0) {
                    lastProgress = System.currentTimeMillis();
                    boolean end = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    if (info.size > 0) {
                        Image image = codec.getOutputImage(outputIndex);
                        if (image == null) throw new IOException("The decoder returned no image");
                        try {
                            Rect crop = image.getCropRect();
                            int width = crop.width();
                            int height = crop.height();
                            if (argb == null || argb.length != width * height) argb = new int[width * height];
                            converter.toArgb(image, crop, argb);
                            sink.onFrame(frames, info.presentationTimeUs, width, height, argb);
                            frames++;
                        } finally {
                            image.close();
                        }
                    }
                    codec.releaseOutputBuffer(outputIndex, false);
                    if (end) return new Result(frames, durationUs);
                } else if (System.currentTimeMillis() - lastProgress > STALL_LIMIT_MS) {
                    throw new IOException("The video decoder stalled after " + frames + " frames");
                }
            }
        } catch (IllegalStateException | IllegalArgumentException exception) {
            // MediaCodec and MediaExtractor report undecodable input with unchecked exceptions.
            throw new IOException("Could not decode the video: " + exception, exception);
        } finally {
            if (codec != null) {
                try {
                    codec.stop();
                } catch (RuntimeException ignored) {
                }
                codec.release();
            }
            extractor.release();
        }
    }

    private static int colorStandard(MediaFormat format) {
        if (format.containsKey(MediaFormat.KEY_COLOR_STANDARD)) {
            return format.getInteger(MediaFormat.KEY_COLOR_STANDARD);
        }
        // Untagged video: HD sizes are BT.709 by convention, smaller ones BT.601.
        int height = format.containsKey(MediaFormat.KEY_HEIGHT) ? format.getInteger(MediaFormat.KEY_HEIGHT) : 0;
        return height >= 720 ? MediaFormat.COLOR_STANDARD_BT709 : MediaFormat.COLOR_STANDARD_BT601_NTSC;
    }

    /** Limited-range YUV 4:2:0 to ARGB, for any plane layout MediaCodec's flexible format uses. */
    static final class YuvConverter {
        // Fixed-point (x1024) coefficients.
        private final int yScale = 1192; // 1.164
        private final int rV;
        private final int gU;
        private final int gV;
        private final int bU;
        private byte[] yData = new byte[0];
        private byte[] uData = new byte[0];
        private byte[] vData = new byte[0];

        YuvConverter(int colorStandard) {
            if (colorStandard == MediaFormat.COLOR_STANDARD_BT709) {
                rV = 1836; // 1.793
                gU = 218;  // 0.213
                gV = 546;  // 0.533
                bU = 2163; // 2.112
            } else {
                rV = 1634; // 1.596
                gU = 401;  // 0.391
                gV = 833;  // 0.813
                bU = 2066; // 2.018
            }
        }

        void toArgb(Image image, Rect crop, int[] out) {
            Image.Plane[] planes = image.getPlanes();
            yData = copy(planes[0].getBuffer(), yData);
            uData = copy(planes[1].getBuffer(), uData);
            vData = copy(planes[2].getBuffer(), vData);
            int yRow = planes[0].getRowStride();
            int yPixel = planes[0].getPixelStride();
            int uRow = planes[1].getRowStride();
            int uPixel = planes[1].getPixelStride();
            int vRow = planes[2].getRowStride();
            int vPixel = planes[2].getPixelStride();
            convert(yData, yRow, yPixel, uData, uRow, uPixel, vData, vRow, vPixel,
                    crop.left, crop.top, crop.width(), crop.height(), out);
        }

        void convert(byte[] y, int yRow, int yPixel, byte[] u, int uRow, int uPixel,
                     byte[] v, int vRow, int vPixel, int left, int top, int width, int height, int[] out) {
            int position = 0;
            for (int row = 0; row < height; row++) {
                int sy = top + row;
                int yBase = sy * yRow;
                int uBase = (sy >> 1) * uRow;
                int vBase = (sy >> 1) * vRow;
                for (int col = 0; col < width; col++) {
                    int sx = left + col;
                    int luma = (y[yBase + sx * yPixel] & 0xFF) - 16;
                    int cb = (u[uBase + (sx >> 1) * uPixel] & 0xFF) - 128;
                    int cr = (v[vBase + (sx >> 1) * vPixel] & 0xFF) - 128;
                    int base = (luma < 0 ? 0 : luma) * yScale + 512;
                    int r = (base + rV * cr) >> 10;
                    int g = (base - gU * cb - gV * cr) >> 10;
                    int b = (base + bU * cb) >> 10;
                    out[position++] = 0xFF000000
                            | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
                }
            }
        }

        private static int clamp(int value) {
            return value < 0 ? 0 : Math.min(value, 255);
        }

        private static byte[] copy(ByteBuffer buffer, byte[] reuse) {
            ByteBuffer view = buffer.duplicate();
            view.rewind();
            int size = view.remaining();
            byte[] target = reuse.length >= size ? reuse : new byte[size];
            view.get(target, 0, size);
            return target;
        }
    }
}
