package io.github.arielne.alp.importbatch;

import jakarta.validation.constraints.Size;

/** Thân của POST /api/imports/{id}/submit: đơn vị đề nghị, không bắt buộc, tối đa 150 ký tự (I8). */
public record ImportSubmitRequest(
        @Size(max = 150, message = "Đơn vị đề nghị tối đa 150 ký tự")
        String requestingUnit) {
}
