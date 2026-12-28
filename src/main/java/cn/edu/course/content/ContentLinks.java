package cn.edu.course.content;

import java.net.URI;

final class ContentLinks {
    private ContentLinks() { }
    static String safe(String value) {
        if (value == null || value.isBlank() || value.length() > 2000) return null;
        try {
            URI uri = URI.create(value);
            if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null || uri.getUserInfo() != null || value.codePoints().anyMatch(Character::isISOControl)) return null;
            return value;
        } catch (IllegalArgumentException failure) { return null; }
    }
}
