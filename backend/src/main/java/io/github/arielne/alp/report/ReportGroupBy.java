package io.github.arielne.alp.report;

/** Cách chia nhóm của báo cáo Danh sách tài khoản (spec báo cáo mục 5.1). */
public enum ReportGroupBy {
    STATUS("Trạng thái"),
    BRANCH("Chi nhánh");

    private final String label;

    ReportGroupBy(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
