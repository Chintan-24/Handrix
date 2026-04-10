package com.logmanager.audit;

import java.time.Instant;

/**
 * One audit record written whenever a user does something significant:
 * lists a directory, downloads a file, or tails a log.
 *
 * WHY: With 100 users and 100 clients you need to know who did what and when.
 * This is the minimum viable audit trail — stored in app logs as structured
 * lines so you can grep or ship to ELK/Splunk later.
 *
 * This application is READ-ONLY — no deploy or upload actions exist.
 */
public class AuditLog {

    public enum Action {
        FILE_LIST,          // user listed directory contents
        FILE_DOWNLOAD,      // user downloaded a file
        LOG_TAIL,           // user started a live tail session
        INVENTORY_RELOAD    // admin reloaded inventory
    }

    private final Instant instant;
    private final String  username;   // HTTP Basic username
    private final String  client;     // inventory client name
    private final String  application;
    private final Action  action;
    private final String  path;       // remote path involved (if any)
    private final String  detail;     // extra info (e.g. file size, error msg)

    public AuditLog(String username, String client, String application,
                    Action action, String path, String detail) {
        this.instant     = Instant.now();
        this.username    = username;
        this.client      = client;
        this.application = application;
        this.action      = action;
        this.path        = path;
        this.detail      = detail;
    }

    // ── Getters ───────────────────────────────────────────────────────────────

    public Instant getInstant()     { return instant; }
    public String  getUsername()    { return username; }
    public String  getClient()      { return client; }
    public String  getApplication() { return application; }
    public Action  getAction()      { return action; }
    public String  getPath()        { return path; }
    public String  getDetail()      { return detail; }

    @Override
    public String toString() {
        // Produces a single log line that's easy to grep:
        // AUDIT | 2024-01-15T10:30:00Z | admin | AcmeCorp/OrderService | FILE_DOWNLOAD | /opt/.../app.log
        return "AUDIT | " + instant + " | " + username + " | "
               + client + "/" + application + " | " + action + " | " + path
               + (detail != null && !detail.isBlank() ? " | " + detail : "");
    }
}
