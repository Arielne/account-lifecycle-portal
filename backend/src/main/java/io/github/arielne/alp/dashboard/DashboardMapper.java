package io.github.arielne.alp.dashboard;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * Câu SQL của màn Tổng quan (CN-06, spec Tổng quan mục 4, 5). Chỉ có câu SELECT: số đếm gọi 3 Function của V17, danh
 * sách JOIN bảng của module khác để đọc (đọc chéo được, ghi chéo không). Không có câu nào ghi dữ liệu.
 */
@Mapper
public interface DashboardMapper {

    /** Số phiếu chờ người xem duyệt và số phiếu quá 24 giờ trong đó (Function app.dashboard_review_counts). */
    DashboardReviewCounts countReview(@Param("branchId") Long branchId, @Param("reviewerId") Long reviewerId);

    /** Phiếu chờ người xem duyệt đã quá 24 giờ (overdue true) hoặc chưa (false), gửi sớm nhất ở trên. */
    List<DashboardReviewTicket> findReviewTickets(@Param("branchId") Long branchId,
                                                  @Param("reviewerId") Long reviewerId,
                                                  @Param("overdue") boolean overdue, @Param("limit") int limit);

    /** Số phiếu Bị từ chối và Chờ duyệt do người xem tạo (Function app.dashboard_my_ticket_counts). */
    DashboardMyTicketCounts countMyTickets(@Param("creatorId") Long creatorId);

    /** Phiếu Bị từ chối do người xem tạo, bị từ chối sớm nhất ở trên. */
    List<DashboardRejectedTicket> findRejectedTickets(@Param("creatorId") Long creatorId, @Param("limit") int limit);

    /** Phiếu Chờ duyệt do người xem tạo, gửi sớm nhất ở trên. */
    List<DashboardWaitingTicket> findWaitingTickets(@Param("creatorId") Long creatorId, @Param("limit") int limit);

    /** Phiếu Đã duyệt hoặc Hoàn tất do người xem tạo, duyệt gần nhất ở trên (E5). */
    List<DashboardDoneTicket> findRecentDoneTickets(@Param("creatorId") Long creatorId, @Param("limit") int limit);

    /** Số tài khoản theo 5 trạng thái, mọi chi nhánh (Function app.dashboard_account_status_counts). */
    List<DashboardAccountStatusCount> countAccountsByStatus();
}