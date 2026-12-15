package io.github.arielne.alp.importbatch;

import jakarta.validation.constraints.Size;

/**
 * Tham số của GET /api/imports/{id}/rows, ví dụ ?result=ERROR&q=nguyen&page=2. q là họ tên (gõ không dấu được)
 * hoặc đúng 4 số cuối CCCD. Tham số không gửi là null, tức không lọc theo điều kiện đó; page bắt đầu từ 1.
 */
public record ImportRowQuery(
        ImportRowScope result,

        @Size(max = 100, message = "Từ khóa tối đa 100 ký tự")
        String q,

        Integer page) {
}
