package cn.edu.course.identity;

/** Authentication-only projection. Never add it to a view model or log it. */
public record AccountLoginRow(String username, String passwordHash, String role, boolean enabled, String displayName) {
    @Override
    public String toString() { return "AccountLoginRow[credentials redacted]"; }
}
