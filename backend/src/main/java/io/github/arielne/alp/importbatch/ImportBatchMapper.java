package io.github.arielne.alp.importbatch;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * Mapper MyBatis của module import (CN-18): ghi bảng import_batch, import_batch_row; đọc chéo customer, ticket,
 * account_type, account, employee (chỉ đọc). Câu SQL nằm trong ImportBatchMapper.xml.
 */
@Mapper
public interface ImportBatchMapper {

    /** Thêm lô Đang kiểm tra; id database sinh được gán lại vào record. */
    int insertBatch(ImportBatchRecord record);

    /** Một lô kèm người tải lên và phiếu lô; không có thì null. */
    ImportBatchRow findBatch(Long id);

    /** Khóa dòng lô tới hết transaction (SELECT ... FOR UPDATE) cho bước gửi; đọc lô bằng findBatch sau khi khóa. */
    Long lockBatch(Long id);

    /** Số dòng đã kiểm, cho thanh tiến độ. */
    int updateProgress(@Param("id") Long id, @Param("checkedRows") int checkedRows);

    /** Kiểm tra xong: Kiểm tra xong, các số đếm, lúc xong; chỉ đổi lô còn Đang kiểm tra. */
    int finishCheck(@Param("id") Long id, @Param("totalRows") int totalRows, @Param("validRows") int validRows,
                    @Param("errorRows") int errorRows);

    /** Lô còn Đang kiểm tra sang Lỗi kiểm tra kèm lý do. */
    int failBatch(@Param("id") Long id, @Param("reason") String reason);

    /** Mọi lô còn Đang kiểm tra sang Lỗi kiểm tra (lúc backend khởi động); trả số lô đã đổi. */
    int failAllChecking(String reason);

    int insertRow(ImportRowRecord row);

    /** Các số CCCD trong danh sách đã có hồ sơ khách hàng (kể cả hồ sơ chưa từng mở được tài khoản, I4). */
    List<String> findExistingCustomerCccds(@Param("cccds") String[] cccds);

    /** Các số CCCD trong danh sách đang ở dòng hợp lệ của phiếu lô Chờ duyệt hoặc Bị từ chối (QT-13, I1). */
    List<ImportCccdHolder> findOpenBatchHolders(@Param("cccds") String[] cccds);

    /** Mã của mọi loại tài khoản đang có trong danh mục. */
    List<String> findAccountTypeCodes();

    /** Dòng hợp lệ của lô theo thứ tự dòng, để kiểm lại lúc gửi, lúc duyệt và để bỏ dòng khi gửi lại. */
    List<ImportRecheckRow> findValidRows(Long batchId);

    /** Đổi kết quả một dòng (dòng vừa thành lỗi lúc gửi, dòng hệ thống bỏ lúc duyệt) kèm lý do. */
    int updateRowResult(@Param("id") Long id, @Param("result") String result,
                        @Param("errorReason") String errorReason);

    /** Đếm lại số dòng hợp lệ, số dòng lỗi của lô sau khi đổi kết quả dòng. */
    int refreshCounts(Long batchId);

    /** Lô đã gộp thành phiếu: Đã gửi, kèm đơn vị đề nghị (rỗng được). */
    int markSubmitted(@Param("id") Long id, @Param("requestingUnit") String requestingUnit);

    /** Khóa advisory tới hết transaction: mọi lần gửi lô xếp hàng qua 1 khóa (spec import mục 7 bước 2). */
    int lockSubmissions(@Param("key") long key);

    /** Một trang dòng của lô khớp điều kiện lọc, theo thứ tự dòng. */
    List<ImportRowItem> findRows(ImportRowFilter filter);

    long countRows(ImportRowFilter filter);

    /** Số dòng và lý do của mọi dòng lỗi của lô, theo thứ tự dòng (cho file lỗi). */
    List<ImportRowItem> findErrorRows(Long batchId);

    /** Số dòng của lô theo từng kết quả; kết quả không có dòng nào thì không có dòng. */
    List<ImportCount> countByResult(Long batchId);

    /** Số khách của phiếu lô (dòng hợp lệ, đã tạo) theo tên loại tài khoản, nhiều nhất ở trên. */
    List<ImportCount> countByAccountType(Long batchId);

    /** Bỏ các dòng hợp lệ được chọn khỏi phiếu (gửi lại); trả số dòng đã bỏ. */
    int excludeRows(@Param("batchId") Long batchId, @Param("rowIds") Long[] rowIds, @Param("reason") String reason);

    /** Sau khi tạo cả lô: dòng hợp lệ sang Đã tạo kèm tài khoản mới của khách có cùng CCCD; trả số dòng. */
    int markRowsCreated(Long batchId);

    /** Đã gửi mail cho khách của dòng này (CN-24); chỉ ghi lần đầu. */
    int markRowMailSent(Long rowId);

    /** Phiếu lô theo mã, cho bước tạo cả lô lúc duyệt; không có thì null. */
    ImportTicketRef findTicketRef(String ticketCode);
}
