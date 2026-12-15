package io.github.arielne.alp.ticket;

/**
 * Kết quả của POST /api/tickets/{id}/approve: status là APPROVED, hoặc REJECTED khi phiếu lô có dòng hỏng và hệ
 * thống đã trả phiếu về người tạo (spec import mục 8.2); message là câu để hiện cho kiểm soát viên, duyệt xong thì
 * rỗng.
 */
public record TicketReviewResult(String status, String message) {
}
