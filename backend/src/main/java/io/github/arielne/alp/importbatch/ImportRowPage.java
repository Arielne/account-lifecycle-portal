package io.github.arielne.alp.importbatch;

import java.util.List;
import java.util.Map;

/**
 * Một trang dòng của lô: items (CCCD đã che), total là số dòng khớp bộ lọc, counts là số dòng của cả lô theo kết
 * quả (VALID, ERROR, EXCLUDED, CREATED; kết quả không có dòng nào thì không có khóa) cho số đếm của Segmented.
 */
public record ImportRowPage(List<ImportRowItem> items, long total, Map<String, Long> counts) {
}
