package com.logmanager.service;

import com.jcraft.jsch.*;
import com.logmanager.model.FileInfo;
import com.logmanager.model.ServerEntry;
import com.logmanager.pool.SshConnectionPool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * Executes file operations — either locally (local=true) or over SSH.
 *
 * LOCAL mode (for dev/testing):
 *   Uses java.nio.file APIs to list and stream files from the local filesystem.
 *   No SSH configuration required. Supports Windows paths like D:/logs.
 *
 * SSH mode (for production):
 *   Borrows a session from SshConnectionPool, runs commands / SFTP on remote server.
 *
 * The routing is transparent to callers — just pass the ServerEntry and the
 * right implementation is used automatically based on entry.isLocal().
 */
@Service
public class SshService {

    private static final Logger log = LoggerFactory.getLogger(SshService.class);

    private static final int BUFFER_SIZE     = 32 * 1024;
    private static final int EXEC_TIMEOUT_MS = 30_000;

    private final SshConnectionPool pool;

    public SshService(SshConnectionPool pool) {
        this.pool = pool;
    }

    // ── Directory listing ─────────────────────────────────────────────────────

    public List<FileInfo> listFiles(ServerEntry entry, String path) throws JSchException, IOException {
        assertPathAllowed(entry, path);
        List<FileInfo> files;
        if (entry.isLocal()) {
            files = listLocalFiles(path);
        } else {
            String output = executeCommand(entry, "LC_ALL=C ls -lh " + shellEscape(path));
            files = LsOutputParser.parse(output, path);
        }
        // Apply fileType filter — directories always pass through for navigation
        return files.stream()
                .filter(f -> entry.isFileVisible(f.getName(), f.getType() == FileInfo.FileType.DIRECTORY))
                .collect(java.util.stream.Collectors.toList());
    }

    public List<FileInfo> listLogs(ServerEntry entry) throws JSchException, IOException {
        return listFiles(entry, entry.getLogsPath());
    }

    // ── Streaming file download ───────────────────────────────────────────────

    public org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody
    streamFile(ServerEntry entry, String remotePath) {

        assertPathAllowed(entry, remotePath);

        if (entry.isLocal()) {
            return outputStream -> {
                Path p = Paths.get(remotePath.replace('/', File.separatorChar));
                log.info("Local file download started: {}", p);
                long total = Files.copy(p, outputStream);
                outputStream.flush();
                log.info("Local file download done: {} bytes from {}", total, p);
            };
        }

        return outputStream -> {
            ChannelSftp sftp   = null;
            InputStream remote = null;
            try {
                Session session = pool.borrowSession(entry);
                sftp = (ChannelSftp) session.openChannel("sftp");
                sftp.connect();

                log.info("SFTP download started: {}:{}", entry.connectionKey(), remotePath);
                remote = sftp.get(remotePath);

                byte[] buf   = new byte[BUFFER_SIZE];
                int    read;
                long   total = 0;
                while ((read = remote.read(buf)) != -1) {
                    outputStream.write(buf, 0, read);
                    total += read;
                }
                outputStream.flush();
                log.info("SFTP download done: {} bytes from {}:{}", total, entry.connectionKey(), remotePath);

            } catch (JSchException | SftpException ex) {
                pool.invalidate(entry.connectionKey());
                log.error("SFTP download failed for {}:{} — {}", entry.connectionKey(), remotePath, ex.getMessage());
                throw new IOException("SFTP transfer failed: " + ex.getMessage(), ex);
            } finally {
                if (remote != null) try { remote.close(); } catch (IOException ignored) {}
                if (sftp   != null && sftp.isConnected()) sftp.disconnect();
            }
        };
    }

    // ── Generic command execution (SSH only) ──────────────────────────────────

    public String executeCommand(ServerEntry entry, String command) throws JSchException, IOException {
        if (entry.isLocal()) {
            throw new UnsupportedOperationException(
                    "executeCommand() is not supported for local entries. Use listLocalFiles() or streamFile() instead.");
        }

        ChannelExec channel = null;
        try {
            Session session = pool.borrowSession(entry);
            channel = (ChannelExec) session.openChannel("exec");
            channel.setCommand(command);
            channel.setInputStream(null);

            ByteArrayOutputStream stderrBuf = new ByteArrayOutputStream();
            channel.setErrStream(stderrBuf);

            InputStream stdout = channel.getInputStream();
            channel.connect();

            StringBuilder sb       = new StringBuilder();
            BufferedReader reader  = new BufferedReader(new InputStreamReader(stdout, StandardCharsets.UTF_8));
            long          deadline = System.currentTimeMillis() + EXEC_TIMEOUT_MS;
            String        line;

            while ((line = reader.readLine()) != null) {
                if (System.currentTimeMillis() > deadline) {
                    throw new IOException("Command timed out after " + EXEC_TIMEOUT_MS + "ms: " + command);
                }
                sb.append(line).append("\n");
            }

            while (!channel.isClosed()) {
                if (System.currentTimeMillis() > deadline) {
                    throw new IOException("Command did not finish within timeout: " + command);
                }
                Thread.sleep(50);
            }

            int    exitCode = channel.getExitStatus();
            String stderr   = stderrBuf.toString(StandardCharsets.UTF_8);

            if (!stderr.isBlank()) {
                log.debug("stderr from '{}' on {}: {}", command, entry.connectionKey(), stderr.trim());
            }
            if (exitCode != 0) {
                throw new IOException("Command failed (exit " + exitCode + "): " + command
                        + (stderr.isBlank() ? "" : " | stderr: " + stderr.trim()));
            }

            return sb.toString();

        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Command interrupted: " + command, ex);
        } finally {
            if (channel != null && channel.isConnected()) channel.disconnect();
        }
    }

    // ── Local filesystem helpers ──────────────────────────────────────────────

    /**
     * Lists files in a local directory and returns them as FileInfo objects.
     * Works on both Windows (D:/logs) and Unix (/var/log/app).
     */
    private List<FileInfo> listLocalFiles(String dirPath) throws IOException {
        Path dir = Paths.get(dirPath.replace('/', File.separatorChar));

        if (!Files.exists(dir)) {
            throw new IOException("Local directory does not exist: " + dirPath);
        }
        if (!Files.isDirectory(dir)) {
            throw new IOException("Local path is not a directory: " + dirPath);
        }

        List<FileInfo> files = new ArrayList<>();

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path entry : stream) {
                try {
                    BasicFileAttributes attrs = Files.readAttributes(entry, BasicFileAttributes.class);
                    String name     = entry.getFileName().toString();
                    boolean isDir   = attrs.isDirectory();
                    long    size    = attrs.size();
                    Instant modified = attrs.lastModifiedTime().toInstant();
                    LocalDateTime modifiedLdt = LocalDateTime.ofInstant(modified, ZoneId.systemDefault());

                    FileInfo fi = new FileInfo();
                    fi.setName(name);
                    fi.setPath(dirPath.replace('\\', '/') + "/" + name);
                    fi.setType(isDir ? FileInfo.FileType.DIRECTORY : FileInfo.FileType.FILE);
                    fi.setSizeBytes(size);
                    fi.setSize(humanReadableSize(size));
                    fi.setModified(modifiedLdt);
                    fi.setPermissions(isDir ? "drwxr-xr-x" : "-rw-r--r--"); // synthetic for local
                    files.add(fi);
                } catch (IOException e) {
                    log.warn("Skipping unreadable file {}: {}", entry, e.getMessage());
                }
            }
        }

        files.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        return files;
    }

    private static String humanReadableSize(long bytes) {
        if (bytes < 1024)              return bytes + " B";
        if (bytes < 1024 * 1024)      return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1024 * 1024 * 1024) return String.format("%.1f MB", bytes / (1024.0 * 1024));
        return String.format("%.1f GB", bytes / (1024.0 * 1024 * 1024));
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private static void assertPathAllowed(ServerEntry entry, String path) {
        if (!entry.isPathAllowed(path)) {
            throw new IllegalArgumentException(
                    "Access denied: path '" + path + "' is not under the registered logsPath for "
                            + entry.getClient() + "/" + entry.getApplication() + ". "
                            + "Allowed prefix: " + entry.getLogsPath());
        }
    }

    public static String shellEscape(String path) {
        return "'" + path.replace("'", "'\\''") + "'";
    }
}