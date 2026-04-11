package com.logmanager.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Typed wrapper for all {@code ssh.*} properties in application.yml.
 *
 * Spring automatically reads application.yml and populates this class.
 * Inject it anywhere you need SSH settings — no magic strings required.
 */
@Component
@ConfigurationProperties(prefix = "ssh")
public class SshProperties {

    /** Path to the private key file. Supports ~ expansion. */
    private String privateKeyPath = "~/.ssh/id_rsa";

    /** Passphrase for the private key. Leave null/blank if none. */
    private String privateKeyPassphrase;

    /**
     * Maximum live SSH sessions per unique "user@host:port".
     * 2 is enough for most use cases — one for commands, one for SFTP.
     */
    private int maxConnectionsPerHost = 2;

    /** Milliseconds to wait when opening a new SSH connection before giving up. */
    private int connectTimeoutMs = 10_000;

    /**
     * How often (ms) to send a keepalive packet to the remote server.
     * This prevents NAT routers/firewalls from killing idle SSH connections.
     */
    private int keepAliveIntervalMs = 30_000;

    /**
     * Sessions idle longer than this (ms) are closed by the eviction task.
     * Default: 5 minutes. With 100 clients you don't want 200 idle sockets open.
     */
    private long sessionIdleTimeoutMs = 300_000;

    /**
     * Path to known_hosts file for SSH host key verification.
     * PRODUCTION: always set this to prevent man-in-the-middle attacks.
     * DEV: leave blank to disable verification (StrictHostKeyChecking=no).
     */
    private String knownHostsPath;

    // ── Getters / Setters ─────────────────────────────────────────────────────

    public String getPrivateKeyPath()                      { return privateKeyPath; }
    public void   setPrivateKeyPath(String v)              { this.privateKeyPath = v; }

    public String getPrivateKeyPassphrase()                { return privateKeyPassphrase; }
    public void   setPrivateKeyPassphrase(String v)        { this.privateKeyPassphrase = v; }

    public int  getMaxConnectionsPerHost()                 { return maxConnectionsPerHost; }
    public void setMaxConnectionsPerHost(int v)            { this.maxConnectionsPerHost = v; }

    public int  getConnectTimeoutMs()                      { return connectTimeoutMs; }
    public void setConnectTimeoutMs(int v)                 { this.connectTimeoutMs = v; }

    public int  getKeepAliveIntervalMs()                   { return keepAliveIntervalMs; }
    public void setKeepAliveIntervalMs(int v)              { this.keepAliveIntervalMs = v; }

    public long getSessionIdleTimeoutMs()                  { return sessionIdleTimeoutMs; }
    public void setSessionIdleTimeoutMs(long v)            { this.sessionIdleTimeoutMs = v; }

    public String getKnownHostsPath()                      { return knownHostsPath; }
    public void   setKnownHostsPath(String v)              { this.knownHostsPath = v; }

    // ── Path resolution helpers ───────────────────────────────────────────────

    /** Expands leading ~ to the JVM process home directory. */
    public String resolvedPrivateKeyPath() {
        if (privateKeyPath == null) return null;
        return privateKeyPath.startsWith("~/")
                ? System.getProperty("user.home") + privateKeyPath.substring(1)
                : privateKeyPath;
    }

    /** Returns null when knownHostsPath is blank (signals: skip verification). */
    public String resolvedKnownHostsPath() {
        if (knownHostsPath == null || knownHostsPath.isBlank()) return null;
        return knownHostsPath.startsWith("~/")
                ? System.getProperty("user.home") + knownHostsPath.substring(1)
                : knownHostsPath;
    }
}
