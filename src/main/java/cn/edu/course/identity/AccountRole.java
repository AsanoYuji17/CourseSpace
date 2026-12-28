package cn.edu.course.identity;

public enum AccountRole {
    ADMIN("管理员", "/admin", "账号"),
    TEACHER("教师", "/teacher", "工号"),
    STUDENT("学生", "/student", "学号");

    private final String label;
    private final String homePath;
    private final String identifierLabel;

    AccountRole(String label, String homePath, String identifierLabel) {
        this.label = label;
        this.homePath = homePath;
        this.identifierLabel = identifierLabel;
    }

    public String getLabel() { return label; }
    public String getHomePath() { return homePath; }
    public String getIdentifierLabel() { return identifierLabel; }
}
