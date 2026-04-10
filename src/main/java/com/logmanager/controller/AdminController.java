package com.logmanager.controller;

import com.logmanager.pool.SshConnectionPool;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Internal admin endpoints for diagnosing the SSH connection pool.
 *
 * GET    /api/admin/pool/stats       — see how many sessions are alive per server
 * DELETE /api/admin/pool/{key}       — force-close all sessions for one server
 *                                      key format: user@host:port
 *                                      e.g. deploy@192.168.10.11:22
 *
 * Useful when a server was rebooted and you want to immediately drop stale
 * pool entries without waiting for the eviction timer.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final SshConnectionPool pool;

    public AdminController(SshConnectionPool pool) {
        this.pool = pool;
    }

    @GetMapping("/pool/stats")
    public ResponseEntity<Map<String, Integer>> poolStats() {
        return ResponseEntity.ok(pool.poolStats());
    }

    @DeleteMapping("/pool/{key}")
    public ResponseEntity<Map<String, String>> evict(@PathVariable String key) {
        pool.invalidate(key);
        return ResponseEntity.ok(Map.of("status", "evicted", "key", key));
    }
}
