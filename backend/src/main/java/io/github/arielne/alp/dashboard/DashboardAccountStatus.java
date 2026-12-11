package io.github.arielne.alp.dashboard;

import java.util.List;

/**
 * JSON của GET /api/dashboard/account-status, khối 6 của Tổng quan (CN-06, spec Tổng quan mục 5): số tài khoản theo 5
 * trạng thái, luôn đủ 5 phần tử theo thứ tự mục 2.1 của file chức năng, và tổng của 5 số.
 */
public record DashboardAccountStatus(long total, List<DashboardAccountStatusCount> counts) {
}