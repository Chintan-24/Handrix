package com.logmanager.controller;

import com.logmanager.audit.AuditLog;
import com.logmanager.audit.AuditService;
import com.logmanager.model.ServerEntry;
import com.logmanager.service.InventoryService;
import com.logmanager.service.LogTailService;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Server-Sent Events endpoint for live log tailing.
 *
 * GET /api/logs/{client}/{app}/tail?path=/opt/app/logs/app.log&lines=200
 *
 * HOW TO USE FROM JAVASCRIPT:
 *   const es = new EventSource('/api/logs/AcmeCorp/OrderService/tail?path=/opt/.../app.log');
 *   es.addEventListener('log', e => console.log(e.data));
 *   es.onerror = () => es.close();   // reconnect logic optional
 *
 * The browser keeps the connection open. The server pushes each new log line
 * as an SSE event named "log". Closing the browser tab kills the remote tail
 * process automatically (handled by LogTailService).
 */
@RestController
@RequestMapping("/api/logs")
public class LogTailController {

    private final InventoryService inventoryService;
    private final LogTailService   logTailService;
    private final AuditService     auditService;

    public LogTailController(InventoryService inventoryService,
                             LogTailService logTailService,
                             AuditService auditService) {
        this.inventoryService = inventoryService;
        this.logTailService   = logTailService;
        this.auditService     = auditService;
    }

    /**
     * @param path      full remote path to the log file
     * @param lines     how many existing lines to replay before streaming live (default 200)
     * @param timeoutMs SSE connection timeout in ms; 0 = no timeout (default 0)
     */
    @GetMapping(value = "/{client}/{app}/tail", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter tailLog(
            @PathVariable String client,
            @PathVariable String app,
            @RequestParam String path,
            @RequestParam(defaultValue = "200") int lines,
            @RequestParam(defaultValue = "0")   long timeoutMs,
            Authentication auth) {

        ServerEntry entry = inventoryService.resolve(client, app);
        auditService.log(auth.getName(), client, app, AuditLog.Action.LOG_TAIL, path);
        return logTailService.tail(entry, path, lines, timeoutMs);
    }
}
