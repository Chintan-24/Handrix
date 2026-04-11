package com.logmanager.controller;

import com.logmanager.audit.AuditLog;
import com.logmanager.audit.AuditService;
import com.logmanager.model.FileInfo;
import com.logmanager.model.ServerEntry;
import com.logmanager.service.InventoryService;
import com.logmanager.service.SshService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.util.List;

/**
 * REST endpoints for listing and downloading log files.
 *
 * GET /api/files/{client}/{app}/logs              — list root logsPath directory
 * GET /api/files/{client}/{app}/custom?path=...   — list any subdirectory under logsPath
 * GET /api/files/{client}/{app}/download?path=... — stream-download a file
 *
 * Path traversal protection lives in SshService / ServerEntry.isPathAllowed().
 */
@RestController
@RequestMapping("/api/files")
public class FileController {

    private final InventoryService inventoryService;
    private final SshService       sshService;
    private final AuditService     auditService;

    public FileController(InventoryService inventoryService,
                          SshService sshService,
                          AuditService auditService) {
        this.inventoryService = inventoryService;
        this.sshService       = sshService;
        this.auditService     = auditService;
    }

    /**
     * List the root logsPath directory for the given entry.
     */
    @GetMapping("/{client}/{app}/logs")
    public ResponseEntity<List<FileInfo>> listLogs(
            @PathVariable String client,
            @PathVariable String app,
            Authentication auth) throws Exception {

        ServerEntry entry = inventoryService.resolve(client, app);
        auditService.log(auth.getName(), client, app, AuditLog.Action.FILE_LIST, entry.getLogsPath());
        return ResponseEntity.ok(sshService.listLogs(entry));
    }

    /**
     * List an arbitrary path under the entry's logsPath.
     * Used by the frontend for subdirectory navigation.
     *
     * If no path param is provided, defaults to the entry's logsPath root.
     */
    @GetMapping("/{client}/{app}/custom")
    public ResponseEntity<List<FileInfo>> listCustomPath(
            @PathVariable String client,
            @PathVariable String app,
            @RequestParam(required = false) String path,
            Authentication auth) throws Exception {

        ServerEntry entry      = inventoryService.resolve(client, app);
        String      targetPath = (path != null && !path.isBlank()) ? path : entry.getLogsPath();

        auditService.log(auth.getName(), client, app, AuditLog.Action.FILE_LIST, targetPath);
        return ResponseEntity.ok(sshService.listFiles(entry, targetPath));
    }

    /**
     * Stream a log file to the browser without loading it into memory.
     * Only files under the entry's registered logsPath are accessible.
     */
    @GetMapping("/{client}/{app}/download")
    public ResponseEntity<StreamingResponseBody> downloadFile(
            @PathVariable String client,
            @PathVariable String app,
            @RequestParam String path,
            Authentication auth) {

        ServerEntry entry    = inventoryService.resolve(client, app);
        String      filename = path.contains("/") ? path.substring(path.lastIndexOf('/') + 1)
                : (path.contains("\\") ? path.substring(path.lastIndexOf('\\') + 1) : path);

        auditService.log(auth.getName(), client, app, AuditLog.Action.FILE_DOWNLOAD, path);

        StreamingResponseBody body = sshService.streamFile(entry, path);

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(body);
    }
}