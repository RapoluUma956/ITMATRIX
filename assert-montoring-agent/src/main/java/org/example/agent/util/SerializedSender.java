package org.example.agent.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * Serialises outbound frames on a {@link WebSocket}.
 *
 * <p>{@code java.net.http.WebSocket} rejects a send ({@code IllegalStateException: Send pending})
 * while a previous send has not completed. The agent used to ignore that failure, which meant that
 * control messages (consent response, session terminated, terminal output) were silently lost
 * whenever a screen frame was in flight. This class chains every send behind the previous one so
 * nothing is dropped, and lets the frame producer use {@link #trySendBinary} so that it is
 * naturally throttled (stale frames are dropped, never queued) when the link is slow.
 */
public final class SerializedSender {

    private static final Logger log = LoggerFactory.getLogger(SerializedSender.class);

    private final String tag;
    private WebSocket socket;
    private CompletableFuture<Void> tail = CompletableFuture.completedFuture(null);
    private final AtomicInteger framesPending = new AtomicInteger();
    private volatile long lastErrorLogAt = 0;

    public SerializedSender(String tag) {
        this.tag = tag;
    }

    /** Binds the sender to a freshly opened socket (or {@code null} when disconnected). */
    public synchronized void setSocket(WebSocket ws) {
        this.socket = ws;
        this.tail = CompletableFuture.completedFuture(null);
        this.framesPending.set(0);
    }

    public synchronized boolean isConnected() {
        return socket != null && !socket.isOutputClosed();
    }

    /** Queues a text frame behind everything already queued. Never dropped unless disconnected. */
    public boolean sendText(String text) {
        return enqueue(ws -> ws.sendText(text, true)) != null;
    }

    /**
     * Sends a binary frame only if no other frame is pending. Returns {@code false} when the frame
     * was dropped (link busy) so the caller can pace itself.
     */
    public boolean trySendBinary(ByteBuffer data) {
        if (framesPending.get() > 0) {
            return false;
        }
        framesPending.incrementAndGet();
        CompletableFuture<Void> f = enqueue(ws -> ws.sendBinary(data, true));
        if (f == null) {
            framesPending.decrementAndGet();
            return false;
        }
        f.whenComplete((v, t) -> framesPending.decrementAndGet());
        return true;
    }

    /** Sends an RFC 6455 ping behind queued frames. */
    public void sendPing() {
        enqueue(ws -> ws.sendPing(ByteBuffer.allocate(0)));
    }

    /** Returns a future that completes when everything queued so far has been written. */
    public synchronized CompletableFuture<Void> flushFuture() {
        return tail;
    }

    private synchronized CompletableFuture<Void> enqueue(Function<WebSocket, CompletionStage<WebSocket>> op) {
        final WebSocket ws = socket;
        if (ws == null || ws.isOutputClosed()) {
            return null;
        }
        CompletableFuture<Void> next = tail
                .handle((r, e) -> (Void) null)
                .thenCompose(x -> {
                    try {
                        return op.apply(ws).thenApply(w -> (Void) null);
                    } catch (Throwable t) {
                        return CompletableFuture.<Void>failedFuture(t);
                    }
                });
        next.whenComplete((v, t) -> {
            if (t != null) {
                long now = System.currentTimeMillis();
                if (now - lastErrorLogAt > 5000) {
                    lastErrorLogAt = now;
                    log.error("[{}] WebSocket send failed: {}", tag, t.toString());
                }
            }
        });
        tail = next;
        return next;
    }
}
