package com.logmanager.model;

import java.time.LocalDateTime;

/**
 * Represents one file or directory from a remote {@code ls -lh} listing.
 *
 * This is the object the API returns as JSON when you list a directory.
 * Every field maps directly to a column in ls output.
 */
public class FileInfo {

    public enum FileType {
        FILE,       // regular file (starts with '-' in ls)
        DIRECTORY,  // directory   (starts with 'd' in ls)
        SYMLINK,    // symlink     (starts with 'l' in ls)
        OTHER       // device, socket, pipe, etc.
    }

    private String        name;         // just the filename, e.g. "app.log"
    private String        path;         // full remote path, e.g. "/opt/app/logs/app.log"
    private String        size;         // human-readable from ls, e.g. "1.4M"
    private long          sizeBytes;    // approximate bytes (converted from human-readable)
    private LocalDateTime modified;     // last modified timestamp
    private String        permissions;  // e.g. "-rw-r--r--"
    private FileType      type;
    private String        owner;        // UNIX owner username
    private String        group;        // UNIX group name

    public FileInfo() {}

    private FileInfo(Builder b) {
        this.name        = b.name;
        this.path        = b.path;
        this.size        = b.size;
        this.sizeBytes   = b.sizeBytes;
        this.modified    = b.modified;
        this.permissions = b.permissions;
        this.type        = b.type;
        this.owner       = b.owner;
        this.group       = b.group;
    }

    // ── Getters / Setters ─────────────────────────────────────────────────────

    public String        getName()        { return name; }
    public String        getPath()        { return path; }
    public String        getSize()        { return size; }
    public long          getSizeBytes()   { return sizeBytes; }
    public LocalDateTime getModified()    { return modified; }
    public String        getPermissions() { return permissions; }
    public FileType      getType()        { return type; }
    public String        getOwner()       { return owner; }
    public String        getGroup()       { return group; }

    public void setName(String v)          { this.name = v; }
    public void setPath(String v)          { this.path = v; }
    public void setSize(String v)          { this.size = v; }
    public void setSizeBytes(long v)       { this.sizeBytes = v; }
    public void setModified(LocalDateTime v){ this.modified = v; }
    public void setPermissions(String v)   { this.permissions = v; }
    public void setType(FileType v)        { this.type = v; }
    public void setOwner(String v)         { this.owner = v; }
    public void setGroup(String v)         { this.group = v; }

    // ── Builder ───────────────────────────────────────────────────────────────

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private String name, path, size, permissions, owner, group;
        private long sizeBytes;
        private LocalDateTime modified;
        private FileType type = FileType.FILE;

        public Builder name(String v)            { name = v;        return this; }
        public Builder path(String v)            { path = v;        return this; }
        public Builder size(String v)            { size = v;        return this; }
        public Builder sizeBytes(long v)         { sizeBytes = v;   return this; }
        public Builder modified(LocalDateTime v) { modified = v;    return this; }
        public Builder permissions(String v)     { permissions = v; return this; }
        public Builder type(FileType v)          { type = v;        return this; }
        public Builder owner(String v)           { owner = v;       return this; }
        public Builder group(String v)           { group = v;       return this; }
        public FileInfo build()                  { return new FileInfo(this); }
    }
}
