package io.github.arielne.alp.report;

import java.util.List;

/**
 * Xem trước một báo cáo (spec báo cáo mục 6): 5 dòng đầu theo đúng thứ tự của file và tổng số dòng lúc xem. Lúc xuất
 * đếm lại, nên số dòng của file có thể khác nếu dữ liệu vừa đổi.
 */
public record ReportPreview<T>(List<T> rows, long total) {
}
