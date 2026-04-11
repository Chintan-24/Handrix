package com.logmanager.pool;

import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import com.logmanager.config.SshProperties;
import com.logmanager.model.ServerEntry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Thread-safe pool of SSH sessions, keyed by "user@host:port".
 *
 * ── WHY A POOL? ──────────────────────────────────────────────────────────────
 * Opening an SSH session takes ~200-500ms (TCP + crypto handshake). With 100
 * users doing concurrent requests, we'd hammer the remote servers with new
 * connections on every click. The pool keeps sessions open and reuses them.
 *
 * ── DESIGN DECISIONS ─────────────────────────────────────────────────────────
 *
 * 1. ConcurrentHashMap<String, HostPool>
 *    One HostPool per "user@host:port". Each HostPool owns a ReentrantLock
 *    so locking is per-host — two threads targeting different servers never
 *    block each other.
 *
 * 2. Lazy creation
 *    Sessions are opened on first use. We don't pre-connect to all 100 servers
 *    at startup — most requests will only touch a handful of servers at a time.
 *
 * 3. isConnected() before reuse (keepalive check)
 *    JSch's keepalive thread updates this flag asynchronously. If a session
 *    dropped (network blip, server restart), we detect it here and reconnect.
 *
 * 4. ReentrantLock per host (FIX from previous version)
 *    The previous code used synchronized(slots). Under a burst of 50 threads
 *    hitting the same server simultaneously, all 50 could see an empty list
 *    and try to open 50 sessions before any of them finished. The ReentrantLock
 *    ensures only one thread opens a session at a time per host.
 *
 * 5. Scheduled eviction
 *    Sessions idle > 5 min are closed. This keeps the total open-connection
 *    count sane across 100 servers when users aren't actively using them.
 */
@Component
public class SshConnectionPool {

    private static final Logger log = LoggerFactory.getLogger(SshConnectionPool.class);

    private final SshProperties props;

    /**
     * One JSch instance shared across all sessions.
     * JSch is thread-safe after initial configuration (addIdentity, setKnownHosts).
     */
    private final JSch jsch;

    /**
     * The outer map is lock-free (ConcurrentHashMap).
     * Each HostPool has its own ReentrantLock for fine-grained locking.
     */
    private final ConcurrentHashMap<String, HostPool> pool = new ConcurrentHashMap<>();

    public SshConnectionPool(SshProperties props) throws JSchException {
        this.props = props;
        this.jsch  = buildJsch();
    }

    // ── Inner class: per-host session list + its own lock ─────────────────────

    private static class HostPool {
        // Lock is per host — threads targeting different hosts never contend
        final ReentrantLock     lock     = new ReentrantLock();
        final List<PooledSession> sessions = new ArrayList<>();
    }

    // ── Public API ────────────────────────────────────────────────────────────

    /**
     * Get a live session for the given server. Opens a new one if needed.
     *
     * Thread safety: ReentrantLock per host means only one thread at a time
     * can open/inspect sessions for a given server, but threads targeting
     * different servers run fully in parallel.
     */
    public Session borrowSession(ServerEntry entry) throws JSchException {
        String   key  = entry.connectionKey();
        HostPool hp   = pool.computeIfAbsent(key, k -> new HostPool());

        hp.lock.lock();
        try {
            // Step 1: Find an alive session and reuse it
            for (PooledSession ps : hp.sessions) {
                if (ps.isAlive()) {
                    ps.touch();  // reset idle timer
                    log.debug("Reusing SSH session for {}", key);
                    return ps.getSession();
                }
            }

            // Step 2: Remove any dead sessions (network dropped, server restarted, etc.)
            hp.sessions.removeIf(ps -> {
                if (!ps.isAlive()) {
                    ps.disconnect();
                    log.info("Removed dead session for {}", key);
                    return true;
                }
                return false;
            });

            // Step 3: If at capacity, return first alive session (round-robin)
            // We checked for alive ones above — if we're here and size >= max,
            // it means all slots are full of sessions we couldn't open.
            // This shouldn't happen normally but is a safety valve.
            if (hp.sessions.size() >= props.getMaxConnectionsPerHost()) {
                PooledSession first = hp.sessions.get(0);
                first.touch();
                return first.getSession();
            }

            // Step 4: Open a brand new session
            Session session = openSession(entry);
            hp.sessions.add(new PooledSession(session, key));
            log.info("Opened new SSH session for {} (total for host: {})", key, hp.sessions.size());
            return session;

        } finally {
            hp.lock.unlock();
        }
    }

    /**
     * Force-close all sessions for a given key.
     * Call this when a command keeps failing — forces a fresh connection next time.
     */
    public void invalidate(String key) {
        HostPool hp = pool.remove(key);
        if (hp == null) return;

        hp.lock.lock();
        try {
            hp.sessions.forEach(PooledSession::disconnect);
            hp.sessions.clear();
            log.info("Invalidated all sessions for {}", key);
        } finally {
            hp.lock.unlock();
        }
    }

    /**
     * Returns a snapshot of how many alive sessions exist per host key.
     * Used by the admin endpoint for diagnostics.
     */
    public Map<String, Integer> poolStats() {
        ConcurrentHashMap<String, Integer> stats = new ConcurrentHashMap<>();
        pool.forEach((key, hp) -> {
            hp.lock.lock();
            try {
                long alive = hp.sessions.stream().filter(PooledSession::isAlive).count();
                stats.put(key, (int) alive);
            } finally {
                hp.lock.unlock();
            }
        });
        return stats;
    }

    // ── Scheduled eviction ────────────────────────────────────────────────────

    /**
     * Runs every 60 seconds (configurable). Closes sessions that haven't been
     * used recently or are no longer connected.
     *
     * WHY: With 100 servers, leaving sessions open forever would waste
     * file descriptors and server resources. This keeps the pool lean.
     */
    @Scheduled(fixedDelayString = "${ssh.eviction-check-interval-ms:60000}")
    public void evictIdleSessions() {
        long idleThreshold = props.getSessionIdleTimeoutMs();
        long now           = System.currentTimeMillis();

        pool.forEach((key, hp) -> {
            hp.lock.lock();
            try {
                hp.sessions.removeIf(ps -> {
                    boolean idle = (now - ps.getLastUsedAt()) > idleThreshold;
                    boolean dead = !ps.isAlive();
                    if (idle || dead) {
                        ps.disconnect();
                        log.info("Evicted {} session for {}", dead ? "dead" : "idle", key);
                        return true;
                    }
                    return false;
                });
            } finally {
                hp.lock.unlock();
            }
        });

        // Remove empty HostPool entries from the outer map
        pool.entrySet().removeIf(e -> {
            e.getValue().lock.lock();
            try { return e.getValue().sessions.isEmpty(); }
            finally { e.getValue().lock.unlock(); }
        });
    }

    // ── Internal session opening ──────────────────────────────────────────────

    private JSch buildJsch() throws JSchException {
        JSch j = new JSch();

        String keyPath = props.resolvedPrivateKeyPath();
        if (keyPath != null) {
            java.io.File keyFile = new java.io.File(keyPath);
            if (keyFile.exists()) {
                // Load the private key. Passphrase is null/empty for passwordless keys.
                String pass = props.getPrivateKeyPassphrase();
                if (pass != null && !pass.isBlank()) {
                    j.addIdentity(keyPath, pass);
                } else {
                    j.addIdentity(keyPath);
                }
                log.info("SSH pool: loaded private key from {}", keyPath);
            } else {
                // Key file missing — OK for local dev where all entries use local=true.
                // SSH connections will fail if a remote entry is actually used.
                log.warn("SSH pool: private key not found at '{}' — SSH connections will fail if remote entries are used. " +
                        "This is fine for local-only testing.", keyPath);
            }
        }

        String knownHosts = props.resolvedKnownHostsPath();
        if (knownHosts != null) {
            j.setKnownHosts(knownHosts);
            log.info("SSH pool: using known_hosts at {}", knownHosts);
        } else {
            // PRODUCTION WARNING: set ssh.known-hosts-path in application.yml
            log.warn("SSH pool: known_hosts not configured — host key verification is DISABLED. " +
                    "Set ssh.known-hosts-path before deploying to production.");
        }

        return j;
    }

    private Session openSession(ServerEntry entry) throws JSchException {
        Session session = jsch.getSession(entry.getUser(), entry.getHost(), entry.getPort());

        if (props.resolvedKnownHostsPath() == null) {
            // Dev mode: skip host verification
            session.setConfig("StrictHostKeyChecking", "no");
        }

        // Only use public-key auth — avoids interactive password prompts hanging the thread
        session.setConfig("PreferredAuthentications", "publickey");

        // Keepalive: JSch sends a no-op packet every N ms to keep NAT entries alive.
        // Without this, a connection idle for >60s often gets silently dropped by firewalls.
        session.setServerAliveInterval(props.getKeepAliveIntervalMs());
        session.setServerAliveCountMax(3); // disconnect after 3 unanswered keepalives

        session.connect(props.getConnectTimeoutMs());
        return session;
    }
}