package io.github.arielne.alp.employee;

import io.github.arielne.alp.catalog.CatalogCacheConfig;
import io.github.arielne.alp.common.AuditNote;
import io.github.arielne.alp.common.Audited;
import io.github.arielne.alp.common.BusinessException;
import io.github.arielne.alp.common.OutboxEvents;
import io.github.arielne.alp.common.OutboxWriter;
import jakarta.ws.rs.ProcessingException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Nghiệp vụ màn Nhân viên (CN-22, spec admin mục 6): danh sách kèm role, thêm, sửa hồ sơ, gán chi nhánh,
 * gán role, khóa, mở khóa. Hồ sơ nằm ở bảng employee; tài khoản và role nằm ở KeyCloak (qua KeycloakUserClient).
 * Không có transaction chung giữa KeyCloak và database: mỗi thao tác ghi database trong transaction,
 * KeyCloak lỗi thì ném lỗi để transaction hủy. Đổi gì trên KeyCloak cũng kèm việc làm ngược lại (changeKeycloak):
 * transaction hủy ở bước sau (lưu hồ sơ, gọi KeyCloak lần nữa, ghi audit, commit) thì KeyCloak được trả về như cũ.
 * Mỗi thao tác ghi audit log (CN-26) qua @Audited và AuditNote.
 */
@Service
@RequiredArgsConstructor
public class EmployeeManagementService {

    private static final Logger log = LoggerFactory.getLogger(EmployeeManagementService.class);
    private static final String ACTIVE = "ACTIVE";
    private static final String LOCKED = "LOCKED";

    private final EmployeeMapper employeeMapper;
    private final KeycloakUserClient keycloakUserClient;
    private final OutboxWriter outboxWriter;
    private final AuditNote auditNote;

    /**
     * KeyCloak không trả lời thì báo lỗi ngay (503). Controller gọi trước mọi thao tác ghi, khi chưa có transaction:
     * transaction giữ một kết nối database, để nó chờ KeyCloak thì người dùng khác hết kết nối.
     */
    public void checkKeycloakAvailable() {
        keycloakUserClient.checkAvailable();
    }

    /** Mọi nhân viên kèm role: 3 lần gọi KeyCloak (mỗi role một lần) rồi ghép theo keycloak_id. Không lưu bản sao role. */
    public List<EmployeeListItem> findAll() {
        keycloakUserClient.checkAvailable();
        Map<String, Set<String>> userIdsByRole = new HashMap<>();
        for (String role : AppRoles.ALL) {
            userIdsByRole.put(role, keycloakUserClient.findUserIdsWithRole(role));
        }
        List<EmployeeListItem> items = new ArrayList<>();
        for (Employee employee : employeeMapper.findAll()) {
            items.add(toListItem(employee, rolesOf(employee.getKeycloakId(), userIdsByRole)));
        }
        return items;
    }

    /**
     * Tạo user trên KeyCloak, lưu hồ sơ, gán role, rồi KeyCloak gửi mail để người đó tự đặt mật khẩu.
     * Số nhân viên của chi nhánh đổi, nên xóa cache danh sách chi nhánh sau khi commit (spec admin mục 12.2).
     */
    @Transactional
    @Audited(action = "CREATE", objectType = "EMPLOYEE")
    @CacheEvict(cacheNames = CatalogCacheConfig.BRANCHES, key = CatalogCacheConfig.LIST_KEY)
    public void create(EmployeeCreateRequest request) {
        String email = normalizeEmail(request.email());
        NameParts name = NameParts.fromFullName(request.fullName());
        List<String> roles = normalizeRoles(request.roles());
        checkAdminNotCombined(roles);
        checkEmailNotUsed(email, null);
        // Gọi để kiểm tra chi nhánh đã chọn có thật (không có thì 404); tên chi nhánh không dùng ở đây.
        branchNameOf(request.branchId());
        checkBranchForRoles(request.branchId(), roles);

        String keycloakId = keycloakUserClient.createUser(email, name);
        // Transaction tự hủy dòng employee; user vừa tạo trên KeyCloak thì xóa (kèm role đã gán) để hai bên không lệch.
        undoOnRollback("xóa user " + keycloakId + " vừa tạo", () -> keycloakUserClient.deleteUser(keycloakId));
        insertProfile(keycloakId, email, name.fullName(), request.branchId());
        keycloakUserClient.addRoles(keycloakId, roles);
        // Mail đặt mật khẩu gửi ngay, không đợi commit như mail kích hoạt: gửi lỗi thì hủy cả việc thêm, vì chưa có
        // chức năng gửi lại mail. Hiếm khi commit lỗi sau bước này; khi đó user bị xóa nên link trong mail hết dùng được.
        keycloakUserClient.sendSetPasswordEmail(keycloakId);
        auditNote.setObjectId(email);
        auditNote.setDescription(name.fullName());
    }

    /**
     * Sửa họ tên, email (trên KeyCloak trước, thành công mới lưu database) và chi nhánh. Đổi chi nhánh làm đổi số nhân
     * viên của chi nhánh, nên xóa cache danh sách chi nhánh sau khi commit.
     */
    @Transactional
    @Audited(action = "UPDATE", objectType = "EMPLOYEE")
    @CacheEvict(cacheNames = CatalogCacheConfig.BRANCHES, key = CatalogCacheConfig.LIST_KEY)
    public void update(Long id, EmployeeUpdateRequest request) {
        Employee employee = findExisting(id);
        String email = normalizeEmail(request.email());
        NameParts name = NameParts.fromFullName(request.fullName());
        checkEmailNotUsed(email, id);
        String newBranchName = branchNameOf(request.branchId());
        if (employee.getBranchId() != null && request.branchId() == null) {
            checkBranchForRoles(null, keycloakUserClient.findAppRoles(employee.getKeycloakId()));
        }
        recordProfileChanges(employee, email, name.fullName(), newBranchName);

        boolean accountChanged = !email.equals(employee.getEmail()) || !name.fullName().equals(employee.getFullName());
        if (accountChanged) {
            String keycloakId = employee.getKeycloakId();
            String oldEmail = employee.getEmail();
            NameParts oldName = NameParts.fromFullName(employee.getFullName());
            changeKeycloak(() -> keycloakUserClient.updateUser(keycloakId, email, name),
                    "trả user " + keycloakId + " về email " + oldEmail + ", họ tên " + employee.getFullName(),
                    () -> keycloakUserClient.updateUser(keycloakId, oldEmail, oldName));
        }
        employee.setEmail(email);
        employee.setFullName(name.fullName());
        employee.setBranchId(request.branchId());
        employeeMapper.updateProfile(employee);
    }

    /**
     * Danh sách role mới thay cho danh sách cũ: so với role hiện có trên KeyCloak rồi thêm hoặc bỏ từng role.
     * Người Chờ cấp quyền được gán role đầu tiên thì gửi mail kích hoạt (CN-05).
     * Có bỏ role thì thu hồi phiên đang mở của người đó: role trong phiên là role lúc đăng nhập.
     */
    @Transactional
    @Audited(action = "ASSIGN_ROLE", objectType = "EMPLOYEE")
    public void assignRoles(Long id, List<String> requestedRoles, String currentKeycloakId) {
        Employee employee = lockWithAdmin(id, currentKeycloakId);
        checkNotSelf(employee, currentKeycloakId, "Không thể tự đổi role của chính mình");
        checkStillAdmin(currentKeycloakId);
        List<String> newRoles = normalizeRoles(requestedRoles);
        checkAdminNotCombined(newRoles);
        checkBranchForRoles(employee.getBranchId(), newRoles);

        List<String> currentRoles = keycloakUserClient.findAppRoles(employee.getKeycloakId());
        List<String> rolesToAdd = rolesNotIn(newRoles, currentRoles);
        List<String> rolesToRemove = rolesNotIn(currentRoles, newRoles);
        checkNoOpenTicketsWhenRemovingMaker(employee, rolesToRemove);
        String keycloakId = employee.getKeycloakId();
        changeKeycloak(() -> keycloakUserClient.addRoles(keycloakId, rolesToAdd),
                "bỏ role " + rolesToAdd + " vừa thêm của user " + keycloakId,
                () -> keycloakUserClient.removeRoles(keycloakId, rolesToAdd));
        changeKeycloak(() -> keycloakUserClient.removeRoles(keycloakId, rolesToRemove),
                "thêm lại role " + rolesToRemove + " vừa bỏ của user " + keycloakId,
                () -> keycloakUserClient.addRoles(keycloakId, rolesToRemove));
        if (!rolesToRemove.isEmpty()) {
            // Lấy thời điểm sau khi KeyCloak đã bỏ role: phiên nào bắt đầu trước đó (kể cả đăng nhập xen giữa)
            // đều bị đẩy ra; đăng nhập lại thì token không còn role đã bỏ.
            employeeMapper.updateSessionsInvalidBefore(id, OffsetDateTime.now());
        }

        auditNote.setObjectId(employee.getEmail());
        auditNote.addChangeIfDifferent("Role", AppRoles.labels(currentRoles), AppRoles.labels(newRoles));
        auditNote.setDescription(describeRoleChange(rolesToAdd, rolesToRemove));
        // Người đang bị khóa chưa đăng nhập được, nên không gửi mail "đã được kích hoạt".
        if (currentRoles.isEmpty() && ACTIVE.equals(employee.getStatus())) {
            writeActivationEvent(employee, newRoles);
        }
    }

    /**
     * Không bỏ role Giao dịch viên của người còn phiếu Chờ duyệt hoặc Bị từ chối (409, kiểm trước khi gọi KeyCloak).
     * Người hết role không hủy được phiếu của mình, và người khác chỉ hủy thay được khi người tạo bị khóa, nên bỏ role
     * lúc này làm phiếu kẹt mãi và tài khoản bị coi là "có phiếu mở" (QT-03).
     */
    private void checkNoOpenTicketsWhenRemovingMaker(Employee employee, List<String> rolesToRemove) {
        if (!rolesToRemove.contains("MAKER")) {
            return;
        }
        int openTicketCount = employeeMapper.countOpenTicketsCreatedBy(employee.getId());
        if (openTicketCount > 0) {
            throw new BusinessException(HttpStatus.CONFLICT, employee.getFullName() + " còn " + openTicketCount
                    + " phiếu đang Chờ duyệt hoặc Bị từ chối. Hãy xử lý xong các phiếu này trước khi bỏ role"
                    + " Giao dịch viên.");
        }
    }

    /**
     * Mail "Tài khoản đã được kích hoạt" đi theo Outbox như mail kết quả phiếu (spec admin B2, spec phiếu mục 9.1):
     * ghi sự kiện trong transaction này, notification nhận từ Kafka rồi mới gửi. Transaction hủy thì sự kiện mất theo
     * (role trên KeyCloak cũng được trả lại), nên không có mail báo sai; Mailpit tắt thì mail được gửi lại sau.
     * Payload không có email, họ tên: notification tự đọc từ hồ sơ khi gửi.
     */
    private void writeActivationEvent(Employee employee, List<String> roles) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("employeeId", employee.getId());
        payload.put("roleLabels", AppRoles.labels(roles));
        outboxWriter.write(OutboxEvents.EMPLOYEE, String.valueOf(employee.getId()), OutboxEvents.EMPLOYEE_ACTIVATED,
                payload);
    }

    /**
     * Khóa: hồ sơ LOCKED, tắt tài khoản và đăng xuất mọi phiên trên KeyCloak. Phiếu họ đã tạo giữ nguyên.
     * Thu hồi luôn phiên đang mở của app: mở khóa trước khi người đó gọi API thì phiên cũ cũng không dùng lại được.
     * Đăng xuất trên KeyCloak lỗi thì chỉ ghi log, không hủy việc khóa: tài khoản đã tắt nên KeyCloak không cho
     * đăng nhập lại, kể cả bằng phiên SSO còn lại, và phiên của app đã bị thu hồi.
     * Đã bị khóa từ trước (Admin khác vừa khóa, bảng trên màn hình còn cũ) thì 409, không ghi thêm dòng audit.
     */
    @Transactional
    @Audited(action = "LOCK", objectType = "EMPLOYEE")
    public void lock(Long id, String currentKeycloakId) {
        Employee employee = lockWithAdmin(id, currentKeycloakId);
        checkNotSelf(employee, currentKeycloakId, "Không thể tự khóa chính mình");
        checkStillAdmin(currentKeycloakId);
        if (employeeMapper.updateStatus(id, LOCKED) == 0) {
            throw new BusinessException(HttpStatus.CONFLICT, employee.getFullName() + " đã bị khóa từ trước");
        }
        employeeMapper.updateSessionsInvalidBefore(id, OffsetDateTime.now());
        String keycloakId = employee.getKeycloakId();
        changeKeycloak(() -> keycloakUserClient.setEnabled(keycloakId, false), "bật lại user " + keycloakId,
                () -> keycloakUserClient.setEnabled(keycloakId, true));
        try {
            keycloakUserClient.logout(keycloakId);
        } catch (RuntimeException exception) {
            log.warn("Không đăng xuất được phiên KeyCloak của user {} khi khóa: {}", keycloakId,
                    exception.getMessage());
        }

        auditNote.setObjectId(employee.getEmail());
        auditNote.setDescription(employee.getFullName());
    }

    /** Mở khóa: hồ sơ ACTIVE, bật lại tài khoản trên KeyCloak. Đang không bị khóa thì 409, như lock. */
    @Transactional
    @Audited(action = "UNLOCK", objectType = "EMPLOYEE")
    public void unlock(Long id) {
        Employee employee = findExisting(id);
        if (employeeMapper.updateStatus(id, ACTIVE) == 0) {
            throw new BusinessException(HttpStatus.CONFLICT, employee.getFullName() + " đang không bị khóa");
        }
        String keycloakId = employee.getKeycloakId();
        changeKeycloak(() -> keycloakUserClient.setEnabled(keycloakId, true), "tắt lại user " + keycloakId,
                () -> keycloakUserClient.setEnabled(keycloakId, false));

        auditNote.setObjectId(employee.getEmail());
        auditNote.setDescription(employee.getFullName());
    }

    private Employee findExisting(Long id) {
        Employee employee = employeeMapper.findById(id);
        if (employee == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "Không tìm thấy nhân viên");
        }
        return employee;
    }

    /**
     * Khóa dòng của người bị thao tác và của Admin đang thao tác, rồi mới đọc hồ sơ. Hai Admin khóa nhau, hoặc bỏ role
     * Admin của nhau, đúng cùng lúc thì người sau chờ người trước xong rồi dừng ở checkStillAdmin; không chờ thì cả hai
     * đều xong và hệ thống không còn Admin nào. Người bị bỏ role Giao dịch viên đang tạo phiếu dở thì cũng chờ phiếu
     * lưu xong rồi mới đếm phiếu (EmployeeService.isSessionRevokedForNewTicket).
     */
    private Employee lockWithAdmin(Long id, String currentKeycloakId) {
        employeeMapper.lockWithAdmin(id, currentKeycloakId);
        return findExisting(id);
    }

    /** Admin đang thao tác vừa bị Admin khác khóa hoặc bỏ role trong lúc chờ (lockWithAdmin) thì 409. */
    private void checkStillAdmin(String currentKeycloakId) {
        Employee admin = employeeMapper.findByKeycloakId(currentKeycloakId);
        boolean locked = admin != null && LOCKED.equals(admin.getStatus());
        if (locked || !keycloakUserClient.findAppRoles(currentKeycloakId).contains("ADMIN")) {
            throw new BusinessException(HttpStatus.CONFLICT,
                    "Bạn vừa bị khóa hoặc bỏ role Admin, nên thao tác này không được thực hiện");
        }
    }

    /**
     * Ghi lên KeyCloak kèm việc làm ngược lại khi transaction bị hủy. Hết giờ chờ (ProcessingException) thì không rõ
     * KeyCloak đã ghi hay chưa, nên cũng làm ngược lại; KeyCloak từ chối thì chưa có gì đổi, không cần làm ngược lại.
     */
    private void changeKeycloak(Runnable change, String undoDescription, Runnable undo) {
        try {
            change.run();
        } catch (ProcessingException exception) {
            undoOnRollback(undoDescription, undo);
            throw exception;
        }
        undoOnRollback(undoDescription, undo);
    }

    /**
     * Gọi ngay sau một lần ghi lên KeyCloak, với việc làm ngược lại; description ghi đủ dữ liệu để sửa tay.
     * Commit được thì bỏ qua. Transaction bị hủy hoặc commit lỗi thì Spring chạy undo sau khi transaction kết thúc,
     * vì người dùng đã nhận lỗi nên KeyCloak phải về như cũ. Undo cũng lỗi thì ghi log, lỗi gốc vẫn trả về.
     * Mất kết nối database đúng lúc commit thì Spring rollback cũng lỗi và báo STATUS_UNKNOWN: thường là database
     * chưa lưu, nhưng cũng có thể đã lưu rồi, nên ghi thêm log để đối chiếu.
     */
    private void undoOnRollback(String description, Runnable undo) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_COMMITTED) {
                    return;
                }
                if (status == STATUS_UNKNOWN) {
                    log.error("Transaction kết thúc lỗi. Không rõ database đã lưu hay chưa, cần đối chiếu hồ sơ với KeyCloak: {}",
                            description);
                }
                try {
                    undo.run();
                } catch (RuntimeException exception) {
                    log.error("Thao tác lỗi mà không hoàn tác được trên KeyCloak, cần sửa tay: {}", description,
                            exception);
                }
            }
        });
    }

    private void insertProfile(String keycloakId, String email, String fullName, Long branchId) {
        Employee employee = new Employee();
        employee.setKeycloakId(keycloakId);
        employee.setEmail(email);
        employee.setFullName(fullName);
        employee.setBranchId(branchId);
        employee.setStatus(ACTIVE);
        employeeMapper.insert(employee);
    }

    /** Email đã thuộc hồ sơ khác thì 409. currentId là id đang sửa (null khi thêm mới). */
    private void checkEmailNotUsed(String email, Long currentId) {
        Employee owner = employeeMapper.findByEmail(email);
        if (owner != null && !owner.getId().equals(currentId)) {
            throw new BusinessException(HttpStatus.CONFLICT, "Email đã có hồ sơ nhân viên");
        }
    }

    /** Tên chi nhánh để ghi audit; null khi không chọn chi nhánh. Chọn chi nhánh không có thì 404. */
    private String branchNameOf(Long branchId) {
        if (branchId == null) {
            return null;
        }
        String branchName = employeeMapper.findBranchNameById(branchId);
        if (branchName == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "Không tìm thấy chi nhánh");
        }
        return branchName;
    }

    /** MAKER, CHECKER làm việc theo chi nhánh: chưa có chi nhánh thì không gán được (409). */
    private void checkBranchForRoles(Long branchId, List<String> roles) {
        if (branchId != null) {
            return;
        }
        for (String role : roles) {
            if (AppRoles.needsBranch(role)) {
                throw new BusinessException(HttpStatus.CONFLICT,
                        "Giao dịch viên, Kiểm soát viên phải có chi nhánh. Vui lòng chọn chi nhánh trước.");
            }
        }
    }

    /** Gán Admin cùng Giao dịch viên hoặc Kiểm soát viên thì 409; kiểm trước khi gọi KeyCloak. */
    private void checkAdminNotCombined(List<String> roles) {
        if (AppRoles.combinesAdminWithBranchRole(roles)) {
            throw new BusinessException(HttpStatus.CONFLICT,
                    "Admin không giữ thêm role Giao dịch viên hoặc Kiểm soát viên");
        }
    }

    /** Admin không tự khóa, không tự đổi role của mình, để không ai lỡ tay làm mất quyền quản trị. */
    private void checkNotSelf(Employee employee, String currentKeycloakId, String message) {
        if (employee.getKeycloakId().equals(currentKeycloakId)) {
            throw new BusinessException(HttpStatus.CONFLICT, message);
        }
    }

    private void recordProfileChanges(Employee employee, String email, String fullName, String branchName) {
        auditNote.setObjectId(email);
        auditNote.addChangeIfDifferent("Họ tên", employee.getFullName(), fullName);
        auditNote.addChangeIfDifferent("Email", employee.getEmail(), email);
        auditNote.addChangeIfDifferent("Chi nhánh", employee.getBranchName(), branchName);
        auditNote.describeChanges();
    }

    /** Ví dụ "Thêm Kiểm soát viên, Bỏ Giao dịch viên". */
    private String describeRoleChange(List<String> rolesToAdd, List<String> rolesToRemove) {
        List<String> parts = new ArrayList<>();
        for (String role : rolesToAdd) {
            parts.add("Thêm " + AppRoles.label(role));
        }
        for (String role : rolesToRemove) {
            parts.add("Bỏ " + AppRoles.label(role));
        }
        if (parts.isEmpty()) {
            return "Không đổi role";
        }
        return String.join(", ", parts);
    }

    /** Các role có trong roles mà không có trong otherRoles. */
    private List<String> rolesNotIn(List<String> roles, List<String> otherRoles) {
        List<String> result = new ArrayList<>();
        for (String role : roles) {
            if (!otherRoles.contains(role)) {
                result.add(role);
            }
        }
        return result;
    }

    /** Bỏ role trùng, xếp theo thứ tự MAKER, CHECKER, ADMIN. */
    private List<String> normalizeRoles(List<String> roles) {
        List<String> result = new ArrayList<>();
        for (String role : AppRoles.ALL) {
            if (roles.contains(role)) {
                result.add(role);
            }
        }
        return result;
    }

    private List<String> rolesOf(String keycloakId, Map<String, Set<String>> userIdsByRole) {
        List<String> roles = new ArrayList<>();
        for (String role : AppRoles.ALL) {
            if (userIdsByRole.get(role).contains(keycloakId)) {
                roles.add(role);
            }
        }
        return roles;
    }

    private EmployeeListItem toListItem(Employee employee, List<String> roles) {
        return new EmployeeListItem(employee.getId(), employee.getKeycloakId(), employee.getFullName(),
                employee.getEmail(), employee.getBranchId(), employee.getBranchName(), roles, employee.getStatus(),
                employee.getCreatedAt());
    }

    /** KeyCloak lưu email chữ thường, nên database cũng lưu chữ thường để so trùng cho đúng. */
    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}