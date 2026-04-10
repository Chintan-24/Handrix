package com.logmanager.service;

import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import com.logmanager.model.ServerEntry;
import com.logmanager.pool.SshConnectionPool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Streams log files to the browser using Server-Sent Events (SSE).
 *
 * LOCAL mode:
 *   Reads the tail of the file on startup, then uses Java WatchService to
 *   detect new content and push it line by line. Works on Windows and Unix.
 *
 * SSH mode:
 *   Runs "tail -n N -F <file>" on the remote server over an exec channel.
 *   Pushes each line as an SSE "log" event.
 */
@Service
public class LogTailService {

    private static final Logger log = LoggerFactory.getLogger(LogTailService.class);

    private static final int DEFAULT_LAST_N_LINES = 200;
    private static final int BUFFER_SIZE          = 4096;

    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final SshConnectionPool pool;

    public LogTailService(SshConnectionPool pool) {
        this.pool = pool;
    }

    public SseEmitter tail(ServerEntry entry, String remotePath, int lastN, long timeoutMs) {
        SseEmitter emitter = new SseEmitter(timeoutMs == 0 ? 0L : timeoutMs);

        if (entry.isLocal()) {
            executor.submit(() -> runLocalTailLoop(emitter, remotePath, lastN));
        } else {
            executor.submit(() -> runSshTailLoop(emitter, entry, remotePath, lastN));
        }

        return emitter;
    }

    // ── Local tail (WatchService-based) ──────────────────────────────────────

    /**
     * Tails a local file using Java's WatchService (works on Windows + Unix).
     *
     * Strategy:
     *   1. Open the file and seek to the position that gives the last N lines.
     *   2. Read and emit everything from that position to EOF.
     *   3. Register the parent directory with WatchService for MODIFY events.
     *   4. On each MODIFY, read whatever new bytes appeared since last position.
     *   5. Repeat until the client disconnects (SSE send throws IOException).
     */
    private void runLocalTailLoop(SseEmitter emitter, String filePath, int lastN) {
        // Normalize path separators for the current OS
        Path path = Paths.get(filePath.replace('/', File.separatorChar));
        Path dir  = path.getParent();

        try (WatchService watcher = FileSystems.getDefault().newWatchService()) {
            dir.register(watcher, StandardWatchEventKinds.ENTRY_MODIFY);

            int lines = lastN > 0 ? lastN : DEFAULT_LAST_N_LINES;

            // Step 1: find byte offset for last N lines
            long startOffset = findTailOffset(path, lines);

            // Step 2: read from startOffset to EOF and emit
            long position = emitLocalLines(emitter, path, startOffset);

            log.info("Local SSE tail started: {}", path);

            // Step 3: watch for new content
            while (true) {
                // poll with 2s timeout so we don't block forever if file isn't changing
                java.util.concurrent.TimeUnit unit = java.util.concurrent.TimeUnit.MILLISECONDS;
                WatchKey key = watcher.poll(2000, unit);

                if (key != null) {
                    for (WatchEvent<?> event : key.pollEvents()) {
                        WatchEvent.Kind<?> kind = event.kind();
                        if (kind == StandardWatchEventKinds.OVERFLOW) continue;

                        @SuppressWarnings("unchecked")
                        Path changed = dir.resolve(((WatchEvent<Path>) event).context());

                        if (changed.equals(path)) {
                            // File was modified — read and emit new bytes
                            position = emitLocalLines(emitter, path, position);
                        }
                    }
                    key.reset();
                }
                // If key == null, poll timed out — loop again (keep-alive behaviour)
            }

        } catch (IOException ex) {
            // Normal disconnect path — client closed the tab
            log.debug("Local SSE client disconnected: path={} reason={}", filePath, ex.getMessage());
            safeComplete(emitter);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            safeComplete(emitter);
        } catch (Exception ex) {
            log.error("Local SSE tail error: path={} error={}", filePath, ex.getMessage());
            emitter.completeWithError(ex);
        }
    }

    /**
     * Reads from {@code startOffset} to EOF, emitting each complete line.
     * Returns the new file position (to resume from next time).
     */
    private long emitLocalLines(SseEmitter emitter, Path path, long startOffset) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(path.toFile(), "r")) {
            raf.seek(startOffset);
            StringBuilder line = new StringBuilder();
            long pos = startOffset;
            int b;

            while ((b = raf.read()) != -1) {
                pos++;
                char c = (char) b;
                if (c == '\n') {
                    emitter.send(SseEmitter.event().name("log").data(line.toString()));
                    line.setLength(0);
                } else if (c != '\r') { // skip CR in Windows CRLF
                    line.append(c);
                }
            }

            // Don't emit a partial line — wait for the \n to arrive on next poll
            return pos - line.length(); // rewind to start of incomplete line
        }
    }

    /**
     * Scans backwards from EOF to find the byte offset where the last N lines begin.
     * Falls back to 0 (start of file) if the file has fewer than N lines.
     */
    private long findTailOffset(Path path, int lastN) {
        try (RandomAccessFile raf = new RandomAccessFile(path.toFile(), "r")) {
            long length = raf.length();
            if (length == 0) return 0;

            int newlinesFound = 0;
            long pos = length - 1;

            while (pos >= 0) {
                raf.seek(pos);
                int b = raf.read();
                if (b == '\n') {
                    newlinesFound++;
                    if (newlinesFound > lastN) {
                        return pos + 1; // offset just after this newline
                    }
                }
                pos--;
            }
            return 0; // file has fewer than N lines — return from start
        } catch (IOException ex) {
            log.warn("Could not compute tail offset for {}: {}", path, ex.getMessage());
            return 0;
        }
    }

    // ── SSH tail (unchanged from original) ───────────────────────────────────

    private void runSshTailLoop(SseEmitter emitter, ServerEntry entry, String remotePath, int lastN) {
        ChannelExec channel = null;
        InputStream stdout  = null;

        try {
            Session session = pool.borrowSession(entry);
            channel = (ChannelExec) session.openChannel("exec");

            int    lines = lastN > 0 ? lastN : DEFAULT_LAST_N_LINES;
            String cmd   = "LC_ALL=C tail -n " + lines + " -F " + SshService.shellEscape(remotePath);

            channel.setCommand(cmd);
            channel.setInputStream(null);
            channel.setErrStream(System.err);

            stdout = channel.getInputStream();
            channel.connect();

            log.info("SSH SSE tail started: path={} server={}", remotePath, entry.connectionKey());

            byte[]        buf  = new byte[BUFFER_SIZE];
            StringBuilder line = new StringBuilder();

            while (!channel.isClosed()) {
                int available = stdout.available();

                if (available > 0) {
                    int read = stdout.read(buf, 0, Math.min(available, BUFFER_SIZE));
                    if (read > 0) {
                        String chunk = new String(buf, 0, read, StandardCharsets.UTF_8);
                        for (char c : chunk.toCharArray()) {
                            if (c == '\n') {
                                emitter.send(SseEmitter.event().name("log").data(line.toString()));
                                line.setLength(0);
                            } else {
                                line.append(c);
                            }
                        }
                    }
                } else {
                    //noinspection BusyWait
                    Thread.sleep(100);
                }
            }

            if (!line.isEmpty()) {
                emitter.send(SseEmitter.event().name("log").data(line.toString()));
            }

            emitter.complete();
            log.info("SSH SSE tail ended cleanly: path={} server={}", remotePath, entry.connectionKey());

        } catch (IOException ex) {
            log.debug("SSH SSE client disconnected: path={} server={} reason={}",
                    remotePath, entry.connectionKey(), ex.getMessage());
            safeComplete(emitter);

        } catch (JSchException ex) {
            log.error("SSH error during tail: path={} server={} error={}",
                    remotePath, entry.connectionKey(), ex.getMessage());
            pool.invalidate(entry.connectionKey());
            emitter.completeWithError(ex);

        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            safeComplete(emitter);

        } finally {
            if (stdout  != null) try { stdout.close(); } catch (IOException ignored) {}
            if (channel != null && channel.isConnected()) channel.disconnect();
            log.debug("SSH SSE tail cleanup done: path={} server={}", remotePath, entry.connectionKey());
        }
    }

    private static void safeComplete(SseEmitter emitter) {
        try { emitter.complete(); } catch (Exception ignored) {}
    }
}