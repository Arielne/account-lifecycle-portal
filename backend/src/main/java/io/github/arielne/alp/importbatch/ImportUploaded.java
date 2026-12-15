package io.github.arielne.alp.importbatch;

/** Kết quả tải file lên (POST /api/imports): mã lô vừa tạo, để màn 3.11 hỏi tiến độ và giữ trên URL ?lo=. */
public record ImportUploaded(Long id) {
}
