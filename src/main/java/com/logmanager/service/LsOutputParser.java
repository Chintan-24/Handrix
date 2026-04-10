package com.logmanager.service;

import com.logmanager.model.FileInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.time.Year;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses the text output of {@code LC_ALL=C ls -lh <path>} into FileInfo objects.
 *
 * WHY LC_ALL=C in the command: ls prints month names in the server's locale.
 * A French server prints "jan fév mar" instead of "Jan Feb Mar". By forcing
 * LC_ALL=C we always get English month abbreviations, making parsing reliable
 * regardless of what locale the remote server uses.
 * (FIX from previous version which silently dropped all rows on non-English servers)
 *
 * Example lines this handles:
 *   -rw-r--r--  1 deploy deploy  1.4M Jan 12 14:30 app.log
 *   drwxr-xr-x  2 deploy deploy  4.0K Feb  3  2023 archive
 *   lrwxrwxrwx  1 root   root      17 Mar  1 09:05 current -> app-1.2.jar
 */
public class LsOutputParser {

    private static final Logger log = LoggerFactory.getLogger(LsOutputParser.class);

    /**
     * Regex that matches a single ls -lh output line.
     *
     * Group breakdown:
     *   1  permissions  e.g. -rw-r--r--
     *   2  link count
     *   3  owner
     *   4  group
     *   5  size         e.g. 1.4M
     *   6  month        e.g. Jan
     *   7  day          e.g. 12
     *   8  time         HH:mm  (recent files — no year shown)
     *   9  year         yyyy   (old files — no time shown)
     *  10  name         rest of line (may include "-> target" for symlinks)
     */
    private static final Pattern LS_LINE = Pattern.compile(
        "^([\\-dlcbps][rwxstST\\-]{9})\\s+" // permissions (10 chars)
        + "(\\d+)\\s+"                        // hard link count
        + "(\\S+)\\s+"                        // owner
        + "(\\S+)\\s+"                        // group
        + "(\\S+)\\s+"                        // size (human-readable)
        + "(\\w{3})\\s+"                      // month (Jan..Dec)
        + "(\\d{1,2})\\s+"                    // day
        + "(?:(\\d{2}:\\d{2})|(\\d{4}))\\s+"  // time OR year (mutually exclusive)
        + "(.+)$"                             // filename (may have " -> target")
    );

    // Always parse with ENGLISH locale because we force LC_ALL=C on the remote command
    private static final DateTimeFormatter TIME_FMT =
        new DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern("MMM d HH:mm")
            .toFormatter(Locale.ENGLISH);

    private static final DateTimeFormatter YEAR_FMT =
        new DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern("MMM d yyyy")
            .toFormatter(Locale.ENGLISH);

    private LsOutputParser() {} // static utility class

    /**
     * Parse the full stdout of "LC_ALL=C ls -lh <basePath>".
     *
     * @param lsOutput  raw text from the command
     * @param basePath  the directory that was listed (used to build full paths)
     * @return          list of parsed entries; "total N" header line is skipped
     */
    public static List<FileInfo> parse(String lsOutput, String basePath) {
        List<FileInfo> result = new ArrayList<>();
        if (lsOutput == null || lsOutput.isBlank()) return result;

        for (String line : lsOutput.split("\n")) {
            line = line.stripTrailing();
            // Skip the "total 48" summary line at the top of ls output
            if (line.isBlank() || line.startsWith("total ")) continue;

            try {
                FileInfo fi = parseLine(line, basePath);
                if (fi != null) result.add(fi);
            } catch (Exception ex) {
                // Log and skip — don't let one bad line kill the whole listing
                log.debug("Skipping unparseable ls line [{}]: {}", line, ex.getMessage());
            }
        }
        return result;
    }

    private static FileInfo parseLine(String line, String basePath) {
        Matcher m = LS_LINE.matcher(line.trim());
        if (!m.matches()) {
            log.trace("ls line did not match pattern: {}", line);
            return null;
        }

        String  perms    = m.group(1);
        String  owner    = m.group(3);
        String  group    = m.group(4);
        String  sizeStr  = m.group(5);
        String  month    = m.group(6);
        String  day      = m.group(7);
        boolean hasTime  = m.group(8) != null;
        String  timePart = hasTime ? m.group(8) : m.group(9);
        String  nameRaw  = m.group(10).trim();

        // Strip symlink arrow — "current -> app-1.2.jar" becomes "current"
        String name = nameRaw.contains(" -> ")
                ? nameRaw.substring(0, nameRaw.indexOf(" -> "))
                : nameRaw;

        String fullPath = basePath.endsWith("/") ? basePath + name : basePath + "/" + name;

        return FileInfo.builder()
                .name(name)
                .path(fullPath)
                .size(sizeStr)
                .sizeBytes(toBytes(sizeStr))
                .modified(parseDate(month, day, timePart, hasTime))
                .permissions(perms)
                .type(typeFromChar(perms.charAt(0)))
                .owner(owner)
                .group(group)
                .build();
    }

    private static FileInfo.FileType typeFromChar(char c) {
        return switch (c) {
            case 'd' -> FileInfo.FileType.DIRECTORY;
            case 'l' -> FileInfo.FileType.SYMLINK;
            case '-' -> FileInfo.FileType.FILE;
            default  -> FileInfo.FileType.OTHER;
        };
    }

    private static LocalDateTime parseDate(String month, String day, String timePart, boolean hasTime) {
        try {
            if (hasTime) {
                // "Jan 12 14:30" — ls omits the year for recent files; assume current year
                String s = month + " " + day + " " + timePart;
                return LocalDateTime.parse(s, TIME_FMT).withYear(Year.now().getValue());
            } else {
                // "Jan 12 2023" — ls shows the year for files older than ~6 months
                String s = month + " " + day + " " + timePart;
                return LocalDateTime.parse(s, YEAR_FMT);
            }
        } catch (Exception ex) {
            log.trace("Could not parse date [{} {} {}]", month, day, timePart);
            return null;
        }
    }

    /**
     * Convert human-readable sizes like "1.4M", "512K", "2G" to approximate bytes.
     * ls uses 1024-based units (K=1024, M=1048576, etc.).
     */
    static long toBytes(String sizeStr) {
        if (sizeStr == null || sizeStr.isBlank()) return 0L;
        try {
            char suffix = Character.toUpperCase(sizeStr.charAt(sizeStr.length() - 1));
            double num  = Double.parseDouble(sizeStr.substring(0, sizeStr.length() - 1));
            return switch (suffix) {
                case 'K' -> (long)(num * 1_024L);
                case 'M' -> (long)(num * 1_048_576L);
                case 'G' -> (long)(num * 1_073_741_824L);
                case 'T' -> (long)(num * 1_099_511_627_776L);
                default  -> Long.parseLong(sizeStr); // plain number, no suffix
            };
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }
}
