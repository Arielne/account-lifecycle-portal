package io.github.arielne.alp.report;

import io.github.arielne.alp.account.AccountStatus;
import io.github.arielne.alp.ticket.TicketType;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * Câu SQL của 3 báo cáo (CN-19, spec báo cáo mục 3, 5). Chỉ có câu SELECT: JOIN bảng của các module khác để đọc, không
 * ghi gì. Mỗi báo cáo có 1 câu đếm và 1 câu đọc dòng; limit null là đọc hết (xuất file), 5 là xem trước.
 * Khoảng thời gian (dormantFrom, reviewedFrom...) đã đổi sang mốc giờ Việt Nam ở ReportService: từ 00:00 ngày đầu tới
 * trước 00:00 của ngày sau ngày cuối.
 */
@Mapper
public interface ReportMapper {

    long countAccounts(@Param("statuses") List<AccountStatus> statuses, @Param("branchId") Long branchId,
                       @Param("openedFrom") LocalDate openedFrom, @Param("openedTo") LocalDate openedTo);

    /** Xếp theo nhóm (trạng thái theo thứ tự vòng đời, hoặc tên chi nhánh), rồi theo số tài khoản. */
    List<AccountReportRow> findAccounts(@Param("statuses") List<AccountStatus> statuses,
                                        @Param("branchId") Long branchId,
                                        @Param("openedFrom") LocalDate openedFrom,
                                        @Param("openedTo") LocalDate openedTo,
                                        @Param("groupBy") String groupBy, @Param("limit") Integer limit);

    long countDormantAccounts(@Param("branchId") Long branchId, @Param("accountTypeId") Long accountTypeId,
                              @Param("dormantFrom") OffsetDateTime dormantFrom,
                              @Param("dormantTo") OffsetDateTime dormantTo);

    /** Xếp theo lần chuyển Ngủ đông gần nhất (cũ trước, tài khoản không có lịch sử lên đầu), rồi số tài khoản. */
    List<DormantReportRow> findDormantAccounts(@Param("branchId") Long branchId,
                                               @Param("accountTypeId") Long accountTypeId,
                                               @Param("dormantFrom") OffsetDateTime dormantFrom,
                                               @Param("dormantTo") OffsetDateTime dormantTo,
                                               @Param("limit") Integer limit);

    long countApprovedTickets(@Param("reviewedFrom") OffsetDateTime reviewedFrom,
                              @Param("reviewedTo") OffsetDateTime reviewedTo, @Param("type") TicketType type,
                              @Param("reviewerId") Long reviewerId);

    /** Phiếu Đã duyệt và Hoàn tất (R2), duyệt sớm nhất ở trên. */
    List<ApprovedTicketReportRow> findApprovedTickets(@Param("reviewedFrom") OffsetDateTime reviewedFrom,
                                                      @Param("reviewedTo") OffsetDateTime reviewedTo,
                                                      @Param("type") TicketType type,
                                                      @Param("reviewerId") Long reviewerId,
                                                      @Param("limit") Integer limit);

    /** Người đã từng duyệt ít nhất 1 phiếu Đã duyệt hoặc Hoàn tất, xếp theo họ tên. */
    List<ReportReviewer> findReviewers();

    /** Tên để in trên file và ghi vào audit; id không có thì null. */
    String findBranchName(@Param("id") Long id);

    String findAccountTypeName(@Param("id") Long id);

    String findEmployeeName(@Param("id") Long id);
}
