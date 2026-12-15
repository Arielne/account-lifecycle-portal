package io.github.arielne.alp.importbatch;

/** Đã gộp các dòng hợp lệ thành 1 phiếu lô: mã phiếu để mở trang 2.4 và số khách trong phiếu. */
public record ImportSubmitted(Long ticketId, String ticketCode, int rowCount) {
}
