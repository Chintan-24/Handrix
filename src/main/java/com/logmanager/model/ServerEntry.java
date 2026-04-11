package com.logmanager.model;

/**
 * Represents one server entry from inventory.yml.
 *
 * fileType controls which files are visible when browsing this entry:
 *   logs        → .log .out .err .txt .gz and rotated variants (.log.1 etc.)
 *   jar         → .jar only
 *   properties  → .properties .yml .yaml .xml .conf .env
 *   all         → no filter (default)
 */
public class ServerEntry {

    public enum FileType { logs, jar, properties, all }

    private String   client;
    private String   application;
    private String   host;
    private int      port     = 22;
    private String   user;
    private String   logsPath;
    private boolean  local    = false;
    private FileType fileType = FileType.all;

    public ServerEntry() {}

    private ServerEntry(Builder b) {
        this.client      = b.client;
        this.application = b.application;
        this.host        = b.host;
        this.port        = b.port;
        this.user        = b.user;
        this.logsPath    = b.logsPath;
        this.local       = b.local;
        this.fileType    = b.fileType;
    }

    // ── Getters ───────────────────────────────────────────────────────────────

    public String   getClient()      { return client; }
    public String   getApplication() { return application; }
    public String   getHost()        { return host; }
    public int      getPort()        { return port; }
    public String   getUser()        { return user; }
    public String   getLogsPath()    { return logsPath; }
    public boolean  isLocal()        { return local; }
    public FileType getFileType()    { return fileType; }

    // ── Setters ───────────────────────────────────────────────────────────────

    public void setClient(String v)      { this.client = v; }
    public void setApplication(String v) { this.application = v; }
    public void setHost(String v)        { this.host = v; }
    public void setPort(int v)           { this.port = v; }
    public void setUser(String v)        { this.user = v; }
    public void setLogsPath(String v)    { this.logsPath = v; }
    public void setLocal(boolean v)      { this.local = v; }
    public void setFileType(FileType v)  { this.fileType = v; }

    /**
     * Returns true if a given filename should be shown for this entry's fileType.
     * Directories are always shown so the user can navigate into subdirectories.
     */
    public boolean isFileVisible(String filename, boolean isDirectory) {
        if (isDirectory) return true;
        if (fileType == null || fileType == FileType.all) return true;

        String lower = filename.toLowerCase();
        return switch (fileType) {
            case logs       -> lower.matches(".*\\.(log|out|err|txt|gz)(\\.[0-9]+)?$")
                    || lower.matches(".*\\.log\\.[0-9]{4}-[0-9]{2}-[0-9]{2}.*");
            case jar        -> lower.endsWith(".jar");
            case properties -> lower.matches(".*\\.(properties|yml|yaml|xml|conf|env)$");
            case all        -> true;
        };
    }

    public String connectionKey() {
        if (local) return "local://" + logsPath;
        return user + "@" + host + ":" + port;
    }

    public boolean isPathAllowed(String requestedPath) {
        if (requestedPath == null || requestedPath.isBlank()) return false;
        String normalised = requestedPath.replace('\\', '/').replaceAll("/+", "/").stripTrailing();
        String base       = logsPath.replace('\\', '/').replaceAll("/+", "/").stripTrailing();
        return normalised.startsWith(base);
    }

    @Override
    public String toString() {
        if (local) {
            return "ServerEntry{client='" + client + "', app='" + application
                    + "', local=true, logsPath='" + logsPath + "', fileType=" + fileType + "}";
        }
        return "ServerEntry{client='" + client + "', app='" + application
                + "', host='" + host + ":" + port + "', user='" + user + "', fileType=" + fileType + "}";
    }

    // ── Builder ───────────────────────────────────────────────────────────────

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private String   client, application, host, user, logsPath;
        private int      port     = 22;
        private boolean  local    = false;
        private FileType fileType = FileType.all;

        public Builder client(String v)       { client = v;      return this; }
        public Builder application(String v)  { application = v; return this; }
        public Builder host(String v)         { host = v;        return this; }
        public Builder port(int v)            { port = v;        return this; }
        public Builder user(String v)         { user = v;        return this; }
        public Builder logsPath(String v)     { logsPath = v;    return this; }
        public Builder local(boolean v)       { local = v;       return this; }
        public Builder fileType(FileType v)   { fileType = v;    return this; }
        public ServerEntry build()            { return new ServerEntry(this); }
    }
}