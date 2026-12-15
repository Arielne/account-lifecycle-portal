package io.github.arielne.alp.importbatch;

import java.util.List;

/**
 * Nhóm dòng cần xem ở GET /api/imports/{id}/rows: VALID, ERROR cho màn Import (3.11); TICKET là các dòng thuộc phiếu
 * lô (hợp lệ, đã bỏ, đã tạo) cho trang chi tiết phiếu (2.4). Không gửi là mọi dòng.
 */
public enum ImportRowScope {
    VALID(List.of(ImportRowResult.VALID)),
    ERROR(List.of(ImportRowResult.ERROR)),
    TICKET(List.of(ImportRowResult.VALID, ImportRowResult.EXCLUDED, ImportRowResult.CREATED));

    private final List<ImportRowResult> results;

    ImportRowScope(List<ImportRowResult> results) {
        this.results = results;
    }

    String[] resultNames() {
        String[] names = new String[results.size()];
        for (int index = 0; index < results.size(); index++) {
            names[index] = results.get(index).name();
        }
        return names;
    }
}
