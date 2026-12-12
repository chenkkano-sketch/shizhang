package io.tallygarden.ledger;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Locale;
import java.util.regex.Pattern;

final class ScreenshotRules {
    static final long MAX_AGE_MS = 20_000;
    private static final DateTimeFormatter XIAOMI_TIME = DateTimeFormatter
            .ofPattern("uuuu-MM-dd-HH-mm-ss-SSS", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);

    // HyperOS may timestamp a media row when the preview closes. The timestamp
    // in the name records the capture itself. Ignore everything after it.
    static long captureTime(String name, long taken) {
        if (name != null && name.startsWith("Screenshot_") && name.length() >= 34) {
            try {
                return LocalDateTime.parse(name.substring(11, 34), XIAOMI_TIME)
                        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            } catch (DateTimeParseException ignored) {
                // Other devices use different naming conventions.
            }
        }
        // DATE_ADDED is publication time, not evidence that the user accepted this image.
        return taken < 10_000_000_000L ? taken * 1000 : taken;
    }

    // Match complete folder names or the first part of a generated screenshot filename.
    // An arbitrary substring (e.g. "my_screenshot_guide") is not a capture marker.
    private static final String MARKER =
            "(?:(?:(?:long|super|scroll(?:ing)?)[ _.-]*)?screen[ _.-]*(?:shots?|captures?|caps?)"
            + "|(?:long|scroll)[ _.-]*shot"
            + "|(?:超级|超級|长|長|滚动|捲動|区域|局部|智能|三指|手机|手機)?"
            + "(?:截屏|截[图圖]|屏幕截[图圖屏]|屏幕快照|屏幕捕获|螢幕截圖|螢幕快照|螢幕擷取(?:畫面)?))";
    private static final Pattern FILE = Pattern.compile(
            "^(?:[0-9][0-9_: .-]{7,24}[ _.-])?" + MARKER + "(?=$|[0-9 _().-])", Pattern.CASE_INSENSITIVE);
    private static final Pattern FOLDER = Pattern.compile(
            "(?:^|[/\\\\])" + MARKER + "(?:$|[/\\\\])", Pattern.CASE_INSENSITIVE);

    static boolean screenshotFolder(String folder) {
        return folder != null && FOLDER.matcher(folder).matches();
    }

    static boolean matches(String name, String album, long addedSeconds, long takenMillis,
                           long enteredMillis, long now) {
        return matches(name, album, null, addedSeconds, takenMillis, enteredMillis, now);
    }

    static boolean matches(String name, String album, String relativePath, long addedSeconds,
                           long takenMillis, long enteredMillis, long now) {
        long earliest = Math.max(enteredMillis, now - MAX_AGE_MS);
        if (earliest > now || !recent(addedSeconds, earliest, now)) return false;
        if (takenMillis > 0 && !recent(takenMillis, earliest, now + 1000)) return false;
        return (name != null && FILE.matcher(name.trim()).find())
                || (album != null && FOLDER.matcher(album.trim()).find())
                || (relativePath != null && FOLDER.matcher(relativePath.trim()).find());
    }

    // DATE_ADDED normally uses seconds. Some providers also give DATE_TAKEN in seconds
    // or truncate it to the start of the second. Preserve exact bounds for finer timestamps.
    private static boolean recent(long timestamp, long earliest, long latest) {
        if (timestamp <= 0) return false;
        if (timestamp < 10_000_000_000L) return timestamp >= earliest / 1000 && timestamp <= latest / 1000;
        long lower = timestamp % 1000 == 0 ? earliest / 1000 * 1000 : earliest;
        return timestamp >= lower && timestamp <= latest;
    }
}
