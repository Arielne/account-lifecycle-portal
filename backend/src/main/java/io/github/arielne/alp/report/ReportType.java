package io.github.arielne.alp.report;

/**
 * 3 báo cáo của màn Xuất báo cáo (CN-19, spec báo cáo mục 5): mã mẫu (in trên PDF, ghi vào audit), tên báo cáo, phần
 * đầu của tên file, file mẫu PDF.
 */
public enum ReportType {
    ACCOUNTS("BC-TK-01", "Danh sách tài khoản", "tai-khoan"),
    DORMANT_ACCOUNTS("BC-TK-02", "Tài khoản ngủ đông", "tai-khoan-ngu-dong"),
    APPROVED_TICKETS("BC-PYC-01", "Phiếu đã duyệt", "phieu-da-duyet");

    private final String templateCode;
    private final String title;
    private final String fileNamePrefix;

    ReportType(String templateCode, String title, String fileNamePrefix) {
        this.templateCode = templateCode;
        this.title = title;
        this.fileNamePrefix = fileNamePrefix;
    }

    public String getTemplateCode() {
        return templateCode;
    }

    public String getTitle() {
        return title;
    }

    public String getFileNamePrefix() {
        return fileNamePrefix;
    }

    /** File mẫu PDF trong classpath, ví dụ reports/bc-tk-01.jrxml (spec báo cáo mục 6.2). */
    public String getTemplatePath() {
        return "reports/" + templateCode.toLowerCase() + ".jrxml";
    }
}
