package io.github.arielne.alp.importbatch;

/**
 * Kết quả bước tạo cả lô lúc duyệt (ImportBatchService.createAccountsForTicket): createdRows tài khoản đã tạo, hoặc
 * returnNote khác null là có returnedRows dòng hỏng, chưa tạo gì và phiếu phải trả về người tạo kèm ghi chú này
 * (spec import mục 8.2). Ghi chú chỉ có số dòng và lý do, không có họ tên, CCCD.
 */
public record BatchApprovalResult(int createdRows, String returnNote, int returnedRows) {

    boolean returned() {
        return returnNote != null;
    }
}
