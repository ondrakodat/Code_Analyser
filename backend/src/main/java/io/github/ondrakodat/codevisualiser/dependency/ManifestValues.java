package io.github.ondrakodat.codevisualiser.dependency;

import java.util.ArrayDeque;
import java.util.Locale;
import java.util.regex.Pattern;

final class ManifestValues {

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_.-]{1,128}");
    private static final Pattern VERSION = Pattern.compile("[A-Za-z0-9_.+(),\\[\\] -]{1,128}");
    private static final Pattern PATH = Pattern.compile("[A-Za-z0-9._/-]{1,1024}");

    private ManifestValues() {
    }

    static String name(String value) {
        return value != null && NAME.matcher(value).matches() ? value : null;
    }

    static String version(String value) {
        return value != null && VERSION.matcher(value).matches() ? value : null;
    }

    static boolean usableProperty(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return !lower.startsWith("env.") && !lower.startsWith("settings.") && !lower.contains("token")
                && !lower.contains("password") && !lower.contains("credential") && !lower.contains("secret");
    }

    static String directory(String path) {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? "" : path.substring(0, slash);
    }

    static String filename(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    static String resolvePath(String directory, String relative) {
        if (relative == null || !PATH.matcher(relative).matches() || relative.startsWith("/")) {
            return null;
        }
        var segments = new ArrayDeque<String>();
        String path = directory.isEmpty() ? relative : directory + "/" + relative;
        for (String segment : path.split("/")) {
            if (segment.isEmpty() || segment.equals(".")) {
                continue;
            }
            if (segment.equals("..")) {
                if (segments.isEmpty()) {
                    return null;
                }
                segments.removeLast();
            } else {
                segments.addLast(segment);
            }
        }
        return String.join("/", segments);
    }
}
