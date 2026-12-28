package cn.edu.course.content;

public final class ContentRows {
    private ContentRows() { }
    public record Course(String courseCode, String title, String introduction, boolean canRead, boolean canEdit) { }
    public record ChapterTitle(long chapterId, int position, String title) { }
    public record Chapter(long chapterId, String courseCode, int position, String title, String body, String externalUrl) {
        public String safeExternalUrl() { return ContentLinks.safe(externalUrl); }
    }
    public record Form(String position, String title, String body, String externalUrl) { }
}
