package io.github.arielne.alp.report;

/**
 * Định dạng file xuất (spec báo cáo mục 6) và số dòng tối đa của mỗi định dạng: PDF 2.000 dòng (CN-19), Excel 50.000
 * dòng (R1). File tạo trong bộ nhớ trong cùng 1 request, nên cần trần để 1 lần xuất không chiếm hết bộ nhớ.
 */
public enum ReportFormat {
    XLSX("Excel", "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", 50_000),
    PDF("PDF", "pdf", "application/pdf", 2_000);

    private final String label;
    private final String extension;
    private final String contentType;
    private final int maxRows;

    ReportFormat(String label, String extension, String contentType, int maxRows) {
        this.label = label;
        this.extension = extension;
        this.contentType = contentType;
        this.maxRows = maxRows;
    }

    public String getLabel() {
        return label;
    }

    public String getExtension() {
        return extension;
    }

    public String getContentType() {
        return contentType;
    }

    public int getMaxRows() {
        return maxRows;
    }
}
