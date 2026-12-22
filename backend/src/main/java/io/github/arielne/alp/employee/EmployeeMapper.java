package io.github.arielne.alp.employee;

import java.time.OffsetDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * Mapper MyBatis cho bảng app.employee. Câu SQL nằm trong EmployeeMapper.xml.
 * Hàm có từ 2 tham số trở lên thì đặt @Param để file XML gọi được #{tên}.
 */
@Mapper
public interface EmployeeMapper {

    /**
     * Lần đăng nhập đầu: thêm hồ sơ với status ACTIVE, chưa có chi nhánh.
     * Các lần sau: chỉ cập nhật email và họ tên. Trả về số dòng bị thay đổi.
     */
    int upsertFromLogin(@Param("keycloakId") String keycloakId,
                        @Param("email") String email,
                        @Param("fullName") String fullName);

    /** Hồ sơ kèm chi nhánh; trả null khi chưa có hồ sơ. */
    Employee findByKeycloakId(@Param("keycloakId") String keycloakId);

    /** Mọi hồ sơ kèm chi nhánh (màn Nhân viên, CN-22). */
    List<Employee> findAll();

    /** Hồ sơ kèm chi nhánh theo id; null khi không có. */
    Employee findById(Long id);

    /**
     * Khóa dòng của nhân viên này và của Admin đang thao tác tới hết transaction (SELECT ... FOR UPDATE). Xếp theo id
     * để hai Admin thao tác lên nhau không chờ chéo nhau.
     */
    List<Long> lockWithAdmin(@Param("id") Long id, @Param("adminKeycloakId") String adminKeycloakId);

    /** Giữ dòng của nhân viên này tới hết transaction (SELECT ... FOR SHARE): lockWithAdmin phải chờ, đọc thì không. */
    List<Long> holdByKeycloakId(String keycloakId);

    /** Hồ sơ đang dùng email này; null khi chưa ai dùng. */
    Employee findByEmail(String email);

    /** Trạng thái và mốc thu hồi phiên theo keycloak_id; null khi chưa có hồ sơ. Bộ lọc phiên gọi mỗi request. */
    EmployeeSessionState findSessionStateByKeycloakId(String keycloakId);

    /** Tên chi nhánh theo id (đọc bảng branch của module catalog); null khi không có chi nhánh này. */
    String findBranchNameById(Long branchId);

    /**
     * Số phiếu đang Chờ duyệt hoặc Bị từ chối do nhân viên này tạo (đọc bảng ticket của module ticket).
     * Dùng để chặn bỏ role Giao dịch viên của người còn phiếu mở (spec admin mục 6).
     */
    int countOpenTicketsCreatedBy(Long employeeId);

    /** Thêm hồ sơ do Admin tạo; id do database sinh được gán lại vào employee.getId(). */
    void insert(Employee employee);

    /** Sửa họ tên, email, chi nhánh. Không đổi status: việc đó dùng updateStatus. */
    void updateProfile(Employee employee);

    /** Đổi trạng thái; trả 0 khi hồ sơ đã ở trạng thái này từ trước (hai Admin cùng bấm Khóa). */
    int updateStatus(@Param("id") Long id, @Param("status") String status);

    /** Thu hồi mọi phiên tạo trước thời điểm này (cột sessions_invalid_before). */
    void updateSessionsInvalidBefore(@Param("id") Long id, @Param("time") OffsetDateTime time);
}