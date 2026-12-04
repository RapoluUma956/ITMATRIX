package org.example.agent.desktop;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Iterator;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Captures the employee's <em>entire desktop</em> (the union of all monitors) with Java Robot, downscales it
 * preserving aspect ratio and JPEG-encodes it.
 *
 * <p>Pacing: a frame is only produced when the previous one has left the machine. {@link FrameSink#offer}
 * returns false when the link is busy; the loop then backs off instead of piling frames up (which previously
 * produced multi-second latency and starved control messages).
 */
public class ScreenCaptureService {

    private static final Logger log = LoggerFactory.getLogger(ScreenCaptureService.class);

    /** Receives encoded frames. Return false if the frame could not be sent right now (link busy). */
    @FunctionalInterface
    public interface FrameSink {
        boolean offer(ByteBuffer jpegFrame);
    }

    private static final int MAX_WIDTH = Integer.getInteger("agent.desktop.maxWidth", 1600);
    private static final long MIN_FRAME_INTERVAL_MS = 70;   // ~14 FPS
    private static final long MAX_FRAME_INTERVAL_MS = 400;  // backoff ceiling on slow links
    private static final long CAPTURE_FAILURE_REPORT_MS = 5000;

    private final Robot robot;
    private final float compressionQuality = 0.55f;

    private volatile Rectangle bounds;
    private volatile int targetWidth;
    private volatile int targetHeight;

    private final AtomicBoolean isStreaming = new AtomicBoolean(false);
    private Thread captureThread;

    public ScreenCaptureService() throws AWTException {
        if (GraphicsEnvironment.isHeadless()) {
            throw new AWTException("GraphicsEnvironment is headless; cannot capture screen.");
        }
        this.robot = new Robot();
        updateBounds();
    }

    /** Union of every monitor (can start at negative coordinates when a monitor sits left of / above the primary). */
    public static Rectangle virtualDesktopBounds() {
        Rectangle union = new Rectangle();
        for (GraphicsDevice gd : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            union = union.union(gd.getDefaultConfiguration().getBounds());
        }
        if (union.isEmpty()) {
            union = new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
        }
        return union;
    }

    /** Recomputes bounds + output size; returns true if they changed. */
    private boolean updateBounds() {
        Rectangle b = virtualDesktopBounds();
        boolean changed = !b.equals(this.bounds);
        this.bounds = b;
        if (b.width > MAX_WIDTH) {
            this.targetWidth = MAX_WIDTH;
            this.targetHeight = Math.max(1, (int) Math.round(b.height * (MAX_WIDTH / (double) b.width)));
        } else {
            this.targetWidth = b.width;
            this.targetHeight = b.height;
        }
        return changed;
    }

    /** Desktop area that normalised admin mouse coordinates map onto. */
    public Rectangle getBounds() {
        return new Rectangle(bounds);
    }

    public int getScreenWidth() {
        return bounds.width;
    }

    public int getScreenHeight() {
        return bounds.height;
    }

    /**
     * Starts streaming on a daemon thread.
     *
     * @param sink              receives JPEG frames
     * @param onResolutionChange called (off the capture path) when the desktop size changes mid-session
     * @param onFailure         called once if capture keeps failing (e.g. locked workstation / secure desktop)
     */
    public synchronized void start(FrameSink sink, Consumer<Rectangle> onResolutionChange, Consumer<String> onFailure) {
        if (isStreaming.get()) {
            return;
        }
        isStreaming.set(true);

        captureThread = new Thread(() -> {
            long interval = MIN_FRAME_INTERVAL_MS;
            long failingSince = 0;
            boolean failureReported = false;

            while (isStreaming.get()) {
                long start = System.currentTimeMillis();
                try {
                    if (updateBounds() && onResolutionChange != null) {
                        onResolutionChange.accept(getBounds());
                    }
                    ByteBuffer frame = captureFrame();
                    if (frame != null && isStreaming.get()) {
                        boolean sent = sink.offer(frame);
                        interval = sent ? Math.max(MIN_FRAME_INTERVAL_MS, interval - 10)
                                : Math.min(MAX_FRAME_INTERVAL_MS, interval + 40);
                    }
                    if (failingSince != 0) {
                        log.info("Screen capture recovered.");
                    }
                    failingSince = 0;
                    failureReported = false;
                } catch (Exception e) {
                    long now = System.currentTimeMillis();
                    if (failingSince == 0) {
                        failingSince = now;
                        log.error("Error capturing screen frame", e);
                    }
                    if (!failureReported && now - failingSince >= CAPTURE_FAILURE_REPORT_MS) {
                        failureReported = true;
                        if (onFailure != null) {
                            onFailure.accept("Screen capture is failing (the workstation may be locked or showing a secure prompt): "
                                    + e.getMessage());
                        }
                    }
                }

                long sleepTime = interval - (System.currentTimeMillis() - start);
                if (sleepTime > 0) {
                    try {
                        Thread.sleep(sleepTime);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }, "ScreenCapture-Thread");

        captureThread.setDaemon(true);
        captureThread.start();
    }

    public synchronized void stop() {
        isStreaming.set(false);
        if (captureThread != null) {
            captureThread.interrupt();
            captureThread = null;
        }
    }

    public boolean isStreaming() {
        return isStreaming.get();
    }

    /** Captures a single frame, rescales if necessary, and compresses as JPEG. */
    public ByteBuffer captureFrame() throws Exception {
        final Rectangle rect = bounds;
        final int tw = targetWidth;
        final int th = targetHeight;

        BufferedImage rawImage = robot.createScreenCapture(rect);
        if (rawImage == null) return null;

        BufferedImage finalImage;
        if (rawImage.getWidth() == tw && rawImage.getHeight() == th) {
            finalImage = rawImage;
        } else {
            finalImage = new BufferedImage(tw, th, BufferedImage.TYPE_INT_RGB);
            Graphics2D g2d = finalImage.createGraphics();
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_SPEED);
            g2d.drawImage(rawImage, 0, 0, tw, th, null);
            g2d.dispose();
        }

        byte[] encoded = encodeJpeg(finalImage, compressionQuality);
        if (encoded.length > 1_500_000) {
            // Re-encode large complex frames at lower quality to prevent WebSocket buffer overflow (1009) over WAN
            encoded = encodeJpeg(finalImage, 0.35f);
        }
        return ByteBuffer.wrap(encoded);
    }

    private byte[] encodeJpeg(BufferedImage image, float quality) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(96 * 1024);
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpg");
        if (!writers.hasNext()) {
            ImageIO.write(image, "jpg", baos);
            return baos.toByteArray();
        }

        ImageWriter writer = writers.next();
        try (MemoryCacheImageOutputStream mcios = new MemoryCacheImageOutputStream(baos)) {
            writer.setOutput(mcios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(quality);
            }
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }

        return baos.toByteArray();
    }
}
