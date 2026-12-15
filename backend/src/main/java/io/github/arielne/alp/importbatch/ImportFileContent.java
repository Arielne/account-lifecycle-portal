package io.github.arielne.alp.importbatch;

/** Một file Excel để trả cho trình duyệt: tên tải về và nội dung. */
public record ImportFileContent(String fileName, byte[] content) {
}
