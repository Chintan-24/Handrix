package com.logmanager.controller;

import com.logmanager.audit.AuditLog;
import com.logmanager.audit.AuditService;
import com.logmanager.model.ServerEntry;
import com.logmanager.service.InventoryService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * REST API for browsing the server inventory.
 *
 * This application is READ-ONLY.
 *
 * GET  /api/inventory                        — all entries (full list)
 * GET  /api/inventory/clients                — just the client names (for sidebar)
 * GET  /api/inventory/clients/{client}/apps  — apps under a client
 * GET  /api/inventory/{client}/{app}         — one resolved entry
 * POST /api/admin/inventory/reload           — reload inventory.yml from disk
 */
@RestController
public class InventoryController {

    private final InventoryService inventoryService;
    private final AuditService     auditService;

    public InventoryController(InventoryService inventoryService, AuditService auditService) {
        this.inventoryService = inventoryService;
        this.auditService     = auditService;
    }

    @GetMapping("/api/inventory")
    public ResponseEntity<List<ServerEntry>> listAll() {
        return ResponseEntity.ok(inventoryService.getAllEntries());
    }

    @GetMapping("/api/inventory/clients")
    public ResponseEntity<List<String>> listClients() {
        return ResponseEntity.ok(inventoryService.getClients());
    }

    @GetMapping("/api/inventory/clients/{client}/apps")
    public ResponseEntity<List<String>> listApps(@PathVariable String client) {
        return ResponseEntity.ok(inventoryService.getApplications(client));
    }

    @GetMapping("/api/inventory/{client}/{application}")
    public ResponseEntity<ServerEntry> getEntry(
            @PathVariable String client,
            @PathVariable String application) {
        return ResponseEntity.ok(inventoryService.resolve(client, application));
    }

    /**
     * Force reload of inventory.yml without restarting the app.
     * Useful after adding/removing a client server.
     */
    @PostMapping("/api/admin/inventory/reload")
    public ResponseEntity<Map<String, Object>> reload(Authentication auth) {
        int count = inventoryService.reload();

        auditService.log(
            auth.getName(), "SYSTEM", "SYSTEM",
            AuditLog.Action.INVENTORY_RELOAD, null,
            "Reloaded " + count + " entries"
        );

        return ResponseEntity.ok(Map.of(
            "status",  "reloaded",
            "entries", count
        ));
    }
}
