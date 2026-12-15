package io.github.arielne.alp.importbatch;

import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Thân của POST /api/imports/{id}/resubmit: id các dòng người tạo bỏ khỏi phiếu trước khi gửi lại (I6). Danh sách
 * rỗng (hoặc không gửi) là gửi lại không bỏ dòng nào.
 */
public record ImportResubmitRequest(
        @Size(max = 1000, message = "Bỏ tối đa 1.000 dòng")
        List<Long> excludedRowIds) {

    List<Long> excludedRowIdsOrEmpty() {
        if (excludedRowIds == null) {
            return List.of();
        }
        return excludedRowIds;
    }
}
