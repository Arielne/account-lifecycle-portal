package io.github.arielne.alp.importbatch;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Một lô cho màn Import (3.11) và card Nội dung lô ở trang 2.4 (GET /api/imports/{id}). Lô chưa gửi thì các trường
 * của phiếu rỗng. rowCounts: số dòng theo kết quả; accountTypes: số khách của phiếu lô theo loại tài khoản (lô chưa
 * gửi thì rỗng). Không có CCCD, điện thoại, email của khách nào.
 */
public record ImportBatchView(
        Long id,
        String status,
        String fileName,
        int totalRows,
        int checkedRows,
        int validRows,
        int errorRows,
        String creatorName,
        OffsetDateTime createdAt,
        OffsetDateTime checkedAt,
        String failureReason,
        Long ticketId,
        String ticketCode,
        String ticketStatus,
        String requestingUnit,
        Map<String, Long> rowCounts,
        List<ImportCount> accountTypes) {
}
