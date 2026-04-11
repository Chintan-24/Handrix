package com.logmanager.pool;

import com.jcraft.jsch.Session;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Wraps a raw JSch {@link Session} with the metadata the pool needs:
 * - when was it last used? (for idle eviction)
 * - is it still connected? (for health check before reuse)
 *
 * AtomicLong for lastUsedAt so concurrent touch() calls from different
 * threads don't corrupt the timestamp.
 */
public class PooledSession {

    private final Session    session;
    private final String     key;         // "user@host:port" — matches the pool map key
    private final Instant    createdAt;   // useful for debugging aged sessions
    private final AtomicLong lastUsedAt;  // epoch millis, updated on every borrow

    public PooledSession(Session session, String key) {
        this.session    = session;
        this.key        = key;
        this.createdAt  = Instant.now();
        this.lastUsedAt = new AtomicLong(System.currentTimeMillis());
    }

    public Session getSession()    { return session; }
    public String  getKey()        { return key; }
    public Instant getCreatedAt()  { return createdAt; }
    public long    getLastUsedAt() { return lastUsedAt.get(); }

    /** Call this every time the session is borrowed so idle eviction resets. */
    public void touch() {
        lastUsedAt.set(System.currentTimeMillis());
    }

    /**
     * True when JSch reports the session is still authenticated and connected.
     * JSch updates this flag asynchronously via the keepalive thread,
     * so it's a reliable indicator of real connectivity.
     */
    public boolean isAlive() {
        return session != null && session.isConnected();
    }

    /** Gracefully close the SSH connection, swallowing any errors. */
    public void disconnect() {
        try {
            if (session != null && session.isConnected()) {
                session.disconnect();
            }
        } catch (Exception ignored) {
            // Nothing to do — we're evicting it anyway
        }
    }
}
