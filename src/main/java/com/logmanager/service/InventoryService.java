package com.logmanager.service;

import com.logmanager.model.ServerEntry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

@Service
public class InventoryService {

    private static final Logger log = LoggerFactory.getLogger(InventoryService.class);

    private final AtomicReference<Map<String, ServerEntry>> storeRef = new AtomicReference<>(null);

    @Cacheable(cacheNames = "inventory", key = "'all'")
    public List<ServerEntry> getAllEntries() {
        return new ArrayList<>(getStore().values());
    }

    public List<String> getClients() {
        return getAllEntries().stream()
                .map(ServerEntry::getClient)
                .distinct().sorted().collect(Collectors.toList());
    }

    public List<String> getApplications(String client) {
        return getAllEntries().stream()
                .filter(e -> e.getClient().equalsIgnoreCase(client))
                .map(ServerEntry::getApplication)
                .sorted().collect(Collectors.toList());
    }

    public ServerEntry resolve(String client, String application) {
        String key    = storeKey(client, application);
        ServerEntry e = getStore().get(key);
        if (e == null) throw new NoSuchElementException(
                "No entry in inventory for client='" + client + "' app='" + application + "'. " +
                        "Check inventory.yml or call POST /api/admin/inventory/reload.");
        return e;
    }

    @CacheEvict(cacheNames = "inventory", allEntries = true)
    public int reload() {
        Map<String, ServerEntry> newStore = parseInventory();
        storeRef.set(newStore);
        log.info("Inventory reloaded — {} entries", newStore.size());
        return newStore.size();
    }

    private Map<String, ServerEntry> getStore() {
        Map<String, ServerEntry> existing = storeRef.get();
        if (existing != null) return existing;
        Map<String, ServerEntry> newStore = parseInventory();
        storeRef.compareAndSet(null, newStore);
        return storeRef.get();
    }

    @SuppressWarnings("unchecked")
    private Map<String, ServerEntry> parseInventory() {
        Resource resource = resolveResource();
        log.info("Parsing inventory from: {}", resource.getDescription());
        Map<String, ServerEntry> result = new LinkedHashMap<>();

        try (InputStream is = resource.getInputStream()) {
            Yaml yaml = new Yaml();
            Map<String, Object> root = yaml.load(is);

            if (root == null || !root.containsKey("clients")) {
                log.warn("inventory.yml has no 'clients' key — inventory will be empty");
                return result;
            }

            Map<String, Object> clients = (Map<String, Object>) root.get("clients");
            for (Map.Entry<String, Object> clientEntry : clients.entrySet()) {
                String clientName = clientEntry.getKey();
                Map<String, Object> apps = (Map<String, Object>) clientEntry.getValue();
                if (apps == null) continue;

                for (Map.Entry<String, Object> appEntry : apps.entrySet()) {
                    String appName = appEntry.getKey();
                    Map<String, Object> props = (Map<String, Object>) appEntry.getValue();
                    if (props == null) continue;

                    boolean isLocal = boolVal(props, "local", false);

                    // Parse fileType — default to "all" if missing or unrecognised
                    String fileTypeStr = str(props, "fileType");
                    ServerEntry.FileType fileType = ServerEntry.FileType.all;
                    if (fileTypeStr != null) {
                        try {
                            fileType = ServerEntry.FileType.valueOf(fileTypeStr.toLowerCase());
                        } catch (IllegalArgumentException ex) {
                            log.warn("Unknown fileType '{}' for {}/{} — defaulting to 'all'",
                                    fileTypeStr, clientName, appName);
                        }
                    }

                    ServerEntry se = ServerEntry.builder()
                            .client(clientName)
                            .application(appName)
                            .host(str(props, "host"))
                            .port(intVal(props, "port", 22))
                            .user(str(props, "user"))
                            .logsPath(str(props, "logsPath"))
                            .local(isLocal)
                            .fileType(fileType)
                            .build();

                    result.put(storeKey(clientName, appName), se);
                    log.debug("Loaded: {}", se);
                }
            }
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to parse inventory.yml — app cannot start", ex);
        }

        log.info("Inventory parse complete: {} entries across {} clients",
                result.size(), result.values().stream().map(ServerEntry::getClient).distinct().count());
        return Collections.unmodifiableMap(result);
    }

    private Resource resolveResource() {
        String external = System.getProperty("inventory.file");
        if (external != null) {
            FileSystemResource fsr = new FileSystemResource(external);
            if (fsr.exists()) return fsr;
            log.warn("External inventory path '{}' not found — falling back to classpath", external);
        }
        return new ClassPathResource("inventory.yml");
    }

    private static String storeKey(String client, String app) {
        return client.toLowerCase() + "::" + app.toLowerCase();
    }

    private static String str(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v == null ? null : v.toString().trim();
    }

    private static int intVal(Map<String, Object> m, String key, int defaultValue) {
        Object v = m.get(key);
        if (v == null) return defaultValue;
        try { return Integer.parseInt(v.toString().trim()); }
        catch (NumberFormatException ignored) { return defaultValue; }
    }

    private static boolean boolVal(Map<String, Object> m, String key, boolean defaultValue) {
        Object v = m.get(key);
        if (v == null) return defaultValue;
        return Boolean.parseBoolean(v.toString().trim());
    }
}