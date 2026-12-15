package io.github.arielne.alp.report;

/** File báo cáo vừa tạo trong bộ nhớ: tên file (có dấu tiếng Việt thì giữ), kiểu nội dung, các byte của file. */
public record ReportFile(String fileName, String contentType, byte[] content) {
}
