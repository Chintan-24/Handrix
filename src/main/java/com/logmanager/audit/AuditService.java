package com.logmanager.audit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Writes audit events to a dedicated logger named "AUDIT".
 *
 * HOW TO USE IN LOGBACK/LOG4J:
 *   Add a file appender for the "AUDIT" logger that writes to audit.log.
 *   This separates audit records from noisy application DEBUG output.
 *
 * IN PRODUCTION:
 *   Ship audit.log to your SIEM (Splunk, ELK, CloudWatch) for retention
 *   and alerting.  The toString() format is grep-friendly out of the box.
 */
@Service
public class AuditService {

    // Separate named logger so audit lines can be routed to their own file
    private static final Logger audit = LoggerFactory.getLogger("AUDIT");

    /**
     * Record that a user performed an action.
     *
     * @param username    the authenticated HTTP Basic username
     * @param client      inventory client name (from URL path)
     * @param application inventory application name (from URL path)
     * @param action      what they did
     * @param path        the remote file path involved (may be null)
     * @param detail      any extra context (file size, error, etc.)
     */
    public void log(String username, String client, String application,
                    AuditLog.Action action, String path, String detail) {
        AuditLog record = new AuditLog(username, client, application, action, path, detail);
        audit.info(record.toString());
    }

    /** Convenience overload when there's no extra detail. */
    public void log(String username, String client, String application,
                    AuditLog.Action action, String path) {
        log(username, client, application, action, path, null);
    }
}
