package io.github.arielne.alp.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Test nhanh cho tên file và chữ dùng chung của báo cáo (spec báo cáo mục 6, 9; test 4). */
class ReportTextsTest {

    // 23:30 ngày 18/10/2026 giờ UTC là 06:30 ngày 19/10/2026 giờ Việt Nam.
    private static final Instant LATE_EVENING_UTC = Instant.parse("2026-10-18T23:30:00Z");

    @Test
    @DisplayName("Test 4: tên file có chi nhánh bỏ dấu, bỏ khoảng trắng; ngày theo giờ Việt Nam")
    void fileNameUsesShortBranchAndVietnamDate() {
        // Chuẩn bị: chi nhánh Tân Phú, xuất lúc 23:30 ngày 18 giờ UTC

        // Chạy
        String fileName = ReportTexts.fileName(ReportType.ACCOUNTS, "Chi nhánh Tân Phú", ReportFormat.XLSX,
                LATE_EVENING_UTC);

        // Kiểm tra kết quả
        assertEquals("tai-khoan_TanPhu_19102026.xlsx", fileName);
    }

    @Test
    @DisplayName("Test 4: không lọc chi nhánh thì tên file bỏ phần chi nhánh")
    void fileNameWithoutBranch() {
        // Chuẩn bị, chạy, kiểm tra kết quả
        assertEquals("tai-khoan-ngu-dong_19102026.pdf",
                ReportTexts.fileName(ReportType.DORMANT_ACCOUNTS, null, ReportFormat.PDF, LATE_EVENING_UTC));
        assertEquals("phieu-da-duyet_19102026.xlsx",
                ReportTexts.fileName(ReportType.APPROVED_TICKETS, null, ReportFormat.XLSX, LATE_EVENING_UTC));
    }

    @Test
    @DisplayName("Chữ đ, Đ và dấu thanh đều bỏ; tên không có chữ Chi nhánh ở đầu giữ nguyên")
    void asciiWordRemovesVietnameseMarks() {
        // Chuẩn bị, chạy, kiểm tra kết quả
        assertEquals("DongDa", ReportTexts.asciiWord(ReportTexts.shortBranchName("Chi nhánh Đống Đa")));
        assertEquals("HoisoQuan1", ReportTexts.asciiWord(ReportTexts.shortBranchName("Hội sở (Quận 1)")));
        assertEquals("tai-khoan_HoisoQuan1_19102026.pdf", ReportTexts.fileName(ReportType.ACCOUNTS,
                "Hội sở (Quận 1)", ReportFormat.PDF, LATE_EVENING_UTC));
    }

    @Test
    @DisplayName("Khoảng ngày của bộ lọc: đủ 2 đầu, chỉ 1 đầu, không lọc")
    void dateRangeTexts() {
        // Chuẩn bị
        LocalDate from = LocalDate.of(2026, 10, 1);
        LocalDate to = LocalDate.of(2026, 10, 19);

        // Chạy, kiểm tra kết quả
        assertEquals("01/10/2026–19/10/2026", ReportTexts.dateRange(from, to));
        assertEquals("từ 01/10/2026", ReportTexts.dateRange(from, null));
        assertEquals("đến 19/10/2026", ReportTexts.dateRange(null, to));
        assertNull(ReportTexts.dateRange(null, null));
    }

    @Test
    @DisplayName("Số có dấu chấm ngăn hàng nghìn; ngày giờ đổi sang giờ Việt Nam")
    void countAndDateTimeTexts() {
        // Chuẩn bị
        OffsetDateTime reviewedAt = OffsetDateTime.of(2026, 10, 19, 3, 42, 0, 0, ZoneOffset.UTC);

        // Chạy, kiểm tra kết quả
        assertEquals("2.345", ReportTexts.count(2345));
        assertEquals("50.000", ReportTexts.count(50_000));
        assertEquals("19/10/2026 10:42", ReportTexts.dateTime(reviewedAt));
        assertEquals("", ReportTexts.date(null));
    }
}
