package io.github.arielne.alp.employee;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.arielne.alp.common.AuditNote;
import io.github.arielne.alp.common.BusinessException;
import io.github.arielne.alp.common.OutboxEvents;
import io.github.arielne.alp.common.OutboxWriter;
import jakarta.ws.rs.ProcessingException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Test nhanh cho nghiệp vụ màn Nhân viên (spec admin mục 8, test 4–7). Không dựng Spring:
 * EmployeeMapper, KeycloakUserClient, OutboxWriter là mock của Mockito (CI không có KeyCloak, database).
 * Không có transaction thật: test tự bật danh sách việc chờ transaction kết thúc, rồi gọi commit() hoặc rollBack()
 * để chạy các việc đó như Spring làm sau khi commit hoặc rollback.
 * OutputCaptureExtension của Spring Boot bắt những gì in ra console, test nhận qua tham số CapturedOutput
 * để kiểm tra nội dung log.
 */
@ExtendWith(OutputCaptureExtension.class)
class EmployeeManagementServiceTest {

    private static final String ADMIN_KEYCLOAK_ID = "927c941a-3244-4299-8a41-7c78b44d08e6";
    private static final String NEW_KEYCLOAK_ID = "0a1b2c3d-0000-4000-8000-0000000000e1";

    private EmployeeMapper employeeMapper;
    private KeycloakUserClient keycloakUserClient;
    private OutboxWriter outboxWriter;
    private AuditNote auditNote;
    private EmployeeManagementService service;

    @BeforeEach
    void setUp() {
        employeeMapper = mock(EmployeeMapper.class);
        keycloakUserClient = mock(KeycloakUserClient.class);
        outboxWriter = mock(OutboxWriter.class);
        auditNote = new AuditNote();
        service = new EmployeeManagementService(employeeMapper, keycloakUserClient, outboxWriter, auditNote);
        // Mặc định: người thao tác vẫn là Admin, và lần khóa, mở khóa nào cũng đổi được trạng thái.
        when(keycloakUserClient.findAppRoles(ADMIN_KEYCLOAK_ID)).thenReturn(List.of("ADMIN"));
        when(employeeMapper.updateStatus(any(), any())).thenReturn(1);
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void tearDown() {
        // Test dùng transaction thật thì transaction đã tự dọn danh sách việc.
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("Thêm nhân viên trùng email đã có hồ sơ thì báo 409, không tạo user trên KeyCloak")
    void createWithDuplicateEmailThrowsConflict() {
        // Chuẩn bị: email đã thuộc hồ sơ khác
        when(employeeMapper.findByEmail("lan.nt@nhdemo.local")).thenReturn(employee(1L, "x", null));
        EmployeeCreateRequest request = new EmployeeCreateRequest("Nguyễn Thị Lan", "Lan.NT@nhdemo.local", 4L,
                List.of("MAKER"));

        // Chạy
        BusinessException exception = assertThrows(BusinessException.class, () -> service.create(request));

        // Kiểm tra kết quả: email được đổi sang chữ thường trước khi so
        assertEquals(HttpStatus.CONFLICT, exception.getStatus());
        assertEquals("Email đã có hồ sơ nhân viên", exception.getMessage());
        verify(keycloakUserClient, never()).createUser(anyString(), any());
    }

    @Test
    @DisplayName("Tạo trên KeyCloak xong mà lưu hồ sơ lỗi thì xóa user vừa tạo trên KeyCloak")
    void createDeletesKeycloakUserWhenSavingProfileFails() {
        // Chuẩn bị: KeyCloak tạo được user, database từ chối câu INSERT
        when(employeeMapper.findBranchNameById(4L)).thenReturn("Chi nhánh Tân Phú");
        when(keycloakUserClient.createUser(anyString(), any())).thenReturn(NEW_KEYCLOAK_ID);
        doThrow(new DataIntegrityViolationException("lỗi lưu hồ sơ")).when(employeeMapper).insert(any());
        EmployeeCreateRequest request = new EmployeeCreateRequest("Nguyễn Văn An", "an.nv@nhdemo.local", 4L,
                List.of("MAKER"));

        // Chạy: lỗi làm transaction bị hủy
        assertThrows(DataIntegrityViolationException.class, () -> service.create(request));
        rollBack();

        // Kiểm tra kết quả
        verify(keycloakUserClient).deleteUser(NEW_KEYCLOAK_ID);
        verify(keycloakUserClient, never()).sendSetPasswordEmail(anyString());
    }

    @Test
    @DisplayName("Thêm nhân viên chạy hết mà transaction bị hủy ở bước sau (ghi audit, commit) thì vẫn xóa user")
    void createDeletesKeycloakUserWhenTransactionRollsBackLater() {
        // Chuẩn bị
        when(keycloakUserClient.createUser(anyString(), any())).thenReturn(NEW_KEYCLOAK_ID);
        EmployeeCreateRequest request = new EmployeeCreateRequest("Nguyễn Văn An", "an.nv@nhdemo.local", null,
                List.of("ADMIN"));

        // Chạy: method chạy xong, chưa xóa gì; sau đó transaction bị hủy
        service.create(request);
        verify(keycloakUserClient, never()).deleteUser(anyString());
        rollBack();

        // Kiểm tra kết quả
        verify(keycloakUserClient).deleteUser(NEW_KEYCLOAK_ID);
    }

    @Test
    @DisplayName("Mất kết nối database lúc commit (commit, rollback đều lỗi) thì vẫn xóa user vừa tạo trên KeyCloak")
    void createDeletesKeycloakUserWhenConnectionLostAtCommit(CapturedOutput output) {
        // Chuẩn bị: transaction thật của Spring, chỉ bước commit và rollback xuống database là lỗi.
        // Bỏ danh sách việc của setUp để transaction tự tạo danh sách riêng và tự chạy các việc khi kết thúc.
        TransactionSynchronizationManager.clearSynchronization();
        when(keycloakUserClient.createUser(anyString(), any())).thenReturn(NEW_KEYCLOAK_ID);
        EmployeeCreateRequest request = new EmployeeCreateRequest("Nguyễn Văn An", "an.nv@nhdemo.local", null,
                List.of("ADMIN"));
        TransactionTemplate transaction = new TransactionTemplate(new ConnectionLostTransactionManager());

        // Chạy
        assertThrows(DataAccessResourceFailureException.class,
                () -> transaction.executeWithoutResult(status -> service.create(request)));

        // Kiểm tra kết quả: Spring báo "không rõ kết quả" chứ không báo rollback, KeyCloak vẫn được trả về như cũ
        verify(keycloakUserClient).deleteUser(NEW_KEYCLOAK_ID);
        assertTrue(output.getOut().contains("Không rõ database đã lưu hay chưa"));
    }

    @Test
    @DisplayName("Thêm nhân viên hợp lệ: tách Họ, Tên đúng kiểu Việt, gán role, gửi mail đặt mật khẩu")
    void createSplitsNameAndSendsSetPasswordEmail() {
        // Chuẩn bị
        when(keycloakUserClient.createUser(anyString(), any())).thenReturn(NEW_KEYCLOAK_ID);
        EmployeeCreateRequest request = new EmployeeCreateRequest("  Nguyễn  Thị   Lan ", "lan.moi@nhdemo.local", null,
                List.of("ADMIN"));

        // Chạy
        service.create(request);

        // Kiểm tra kết quả: Admin không cần chi nhánh
        verify(keycloakUserClient).createUser("lan.moi@nhdemo.local", new NameParts("Nguyễn Thị", "Lan"));
        verify(keycloakUserClient).addRoles(NEW_KEYCLOAK_ID, List.of("ADMIN"));
        verify(keycloakUserClient).sendSetPasswordEmail(NEW_KEYCLOAK_ID);
        assertEquals("Nguyễn Thị Lan", auditNote.getDescription());
        // Commit được thì giữ user trên KeyCloak.
        commit();
        verify(keycloakUserClient, never()).deleteUser(anyString());
    }

    @Test
    @DisplayName("Gán Giao dịch viên cho người chưa có chi nhánh thì báo 409, không gọi KeyCloak")
    void assignMakerWithoutBranchThrowsConflict() {
        // Chuẩn bị: người tự đăng ký, chưa có chi nhánh
        when(employeeMapper.findById(7L)).thenReturn(employee(7L, NEW_KEYCLOAK_ID, null));

        // Chạy
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.assignRoles(7L, List.of("MAKER"), ADMIN_KEYCLOAK_ID));

        // Kiểm tra kết quả
        assertEquals(HttpStatus.CONFLICT, exception.getStatus());
        verify(keycloakUserClient, never()).addRoles(anyString(), any());
    }

    @Test
    @DisplayName("Admin tự đổi role của mình thì báo 409")
    void assignRolesToSelfThrowsConflict() {
        // Chuẩn bị: hồ sơ của chính Admin đang đăng nhập
        when(employeeMapper.findById(4L)).thenReturn(employee(4L, ADMIN_KEYCLOAK_ID, null));

        // Chạy
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.assignRoles(4L, List.of("ADMIN", "CHECKER"), ADMIN_KEYCLOAK_ID));

        // Kiểm tra kết quả
        assertEquals("Không thể tự đổi role của chính mình", exception.getMessage());
        verify(keycloakUserClient, never()).addRoles(anyString(), any());
    }

    @Test
    @DisplayName("Thêm nhân viên vừa Admin vừa Giao dịch viên thì báo 409, không tạo user trên KeyCloak")
    void createAdminWithMakerThrowsConflict() {
        // Chuẩn bị
        EmployeeCreateRequest request = new EmployeeCreateRequest("Nguyễn Thị Lan", "lan.nt@nhdemo.local", 4L,
                List.of("MAKER", "ADMIN"));

        // Chạy
        BusinessException exception = assertThrows(BusinessException.class, () -> service.create(request));

        // Kiểm tra kết quả
        assertEquals(HttpStatus.CONFLICT, exception.getStatus());
        assertEquals("Admin không giữ thêm role Giao dịch viên hoặc Kiểm soát viên", exception.getMessage());
        verify(keycloakUserClient, never()).createUser(anyString(), any());
    }

    @Test
    @DisplayName("Gán Admin cùng Kiểm soát viên thì báo 409, không đổi role trên KeyCloak")
    void assignAdminWithCheckerThrowsConflict() {
        // Chuẩn bị: người đã có chi nhánh, để lỗi chỉ đến từ việc ghép role
        when(employeeMapper.findById(7L)).thenReturn(employee(7L, NEW_KEYCLOAK_ID, 4L));

        // Chạy
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.assignRoles(7L, List.of("CHECKER", "ADMIN"), ADMIN_KEYCLOAK_ID));

        // Kiểm tra kết quả
        assertEquals("Admin không giữ thêm role Giao dịch viên hoặc Kiểm soát viên", exception.getMessage());
        verify(keycloakUserClient, never()).addRoles(anyString(), any());
        verify(keycloakUserClient, never()).removeRoles(anyString(), any());
    }

    @Test
    @DisplayName("Admin tự khóa mình thì báo 409, không đổi trạng thái")
    void lockSelfThrowsConflict() {
        // Chuẩn bị
        when(employeeMapper.findById(4L)).thenReturn(employee(4L, ADMIN_KEYCLOAK_ID, null));

        // Chạy
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.lock(4L, ADMIN_KEYCLOAK_ID));

        // Kiểm tra kết quả
        assertEquals("Không thể tự khóa chính mình", exception.getMessage());
        verify(employeeMapper, never()).updateStatus(any(), any());
        verify(keycloakUserClient, never()).setEnabled(anyString(), any(Boolean.class));
    }

    @Test
    @DisplayName("Gán role đầu tiên cho người Chờ cấp quyền thì ghi sự kiện kích hoạt vào outbox để gửi mail sau")
    void firstRoleWritesActivationEvent() {
        // Chuẩn bị: người tự đăng ký, đã được gán chi nhánh, chưa có role
        when(employeeMapper.findById(7L)).thenReturn(employee(7L, NEW_KEYCLOAK_ID, 4L));
        when(employeeMapper.findBranchNameById(4L)).thenReturn("Chi nhánh Tân Phú");
        when(keycloakUserClient.findAppRoles(NEW_KEYCLOAK_ID)).thenReturn(List.of());

        // Chạy
        service.assignRoles(7L, List.of("MAKER"), ADMIN_KEYCLOAK_ID);

        // Kiểm tra kết quả: sự kiện chỉ có id nhân viên và tên role, không có email, họ tên
        verify(keycloakUserClient).addRoles(NEW_KEYCLOAK_ID, List.of("MAKER"));
        verify(outboxWriter).write(OutboxEvents.EMPLOYEE, "7", OutboxEvents.EMPLOYEE_ACTIVATED,
                Map.of("employeeId", 7L, "roleLabels", "Giao dịch viên"));
        assertEquals("Thêm Giao dịch viên", auditNote.getDescription());
        // Chỉ thêm role, không bỏ role nào: phiên đang mở không bị thu hồi.
        verify(employeeMapper, never()).updateSessionsInvalidBefore(any(), any());
    }

    @Test
    @DisplayName("Gán role đầu tiên mà transaction bị hủy thì role trên KeyCloak được bỏ lại")
    void firstRoleUndoesKeycloakRoleWhenTransactionRollsBack() {
        // Chuẩn bị: người Chờ cấp quyền, đã có chi nhánh
        when(employeeMapper.findById(7L)).thenReturn(employee(7L, NEW_KEYCLOAK_ID, 4L));
        when(employeeMapper.findBranchNameById(4L)).thenReturn("Chi nhánh Tân Phú");
        when(keycloakUserClient.findAppRoles(NEW_KEYCLOAK_ID)).thenReturn(List.of());

        // Chạy: gán role xong thì transaction bị hủy ở bước sau (ghi audit, commit)
        service.assignRoles(7L, List.of("MAKER"), ADMIN_KEYCLOAK_ID);
        rollBack();

        // Kiểm tra kết quả: sự kiện kích hoạt ghi qua OutboxWriter, tức trong transaction vừa hủy, nên mất theo và
        // không có mail (MailFlowIT kiểm tra trên database thật)
        verify(keycloakUserClient).removeRoles(NEW_KEYCLOAK_ID, List.of("MAKER"));
        verify(outboxWriter, times(1)).write(eq(OutboxEvents.EMPLOYEE), eq("7"), eq(OutboxEvents.EMPLOYEE_ACTIVATED),
                any());
    }

    @Test
    @DisplayName("Bỏ role thì thu hồi phiên đang mở, sau khi KeyCloak đã bỏ role")
    void removingRoleRevokesOpenSessions() {
        // Chuẩn bị: đang giữ cả Giao dịch viên và Kiểm soát viên, Admin bỏ Kiểm soát viên
        when(employeeMapper.findById(7L)).thenReturn(employee(7L, NEW_KEYCLOAK_ID, 4L));
        when(employeeMapper.findBranchNameById(4L)).thenReturn("Chi nhánh Tân Phú");
        when(keycloakUserClient.findAppRoles(NEW_KEYCLOAK_ID)).thenReturn(List.of("MAKER", "CHECKER"));
        OffsetDateTime before = OffsetDateTime.now();

        // Chạy
        service.assignRoles(7L, List.of("MAKER"), ADMIN_KEYCLOAK_ID);

        // Kiểm tra kết quả: thời điểm thu hồi lấy sau khi KeyCloak bỏ role, để phiên đăng nhập xen giữa cũng bị đẩy ra
        InOrder inOrder = inOrder(keycloakUserClient, employeeMapper);
        inOrder.verify(keycloakUserClient).removeRoles(NEW_KEYCLOAK_ID, List.of("CHECKER"));
        ArgumentCaptor<OffsetDateTime> revokedAt = ArgumentCaptor.forClass(OffsetDateTime.class);
        inOrder.verify(employeeMapper).updateSessionsInvalidBefore(eq(7L), revokedAt.capture());
        assertFalse(revokedAt.getValue().isBefore(before));
    }

    @Test
    @DisplayName("QT-03: bỏ role Giao dịch viên của người còn phiếu Chờ duyệt hoặc Bị từ chối thì 409,"
            + " không gọi KeyCloak")
    void removingMakerWithOpenTicketsThrowsConflict() {
        // Chuẩn bị: đang là Giao dịch viên, còn 2 phiếu mở; Admin đổi sang Kiểm soát viên
        when(employeeMapper.findById(7L)).thenReturn(employee(7L, NEW_KEYCLOAK_ID, 4L));
        when(keycloakUserClient.findAppRoles(NEW_KEYCLOAK_ID)).thenReturn(List.of("MAKER"));
        when(employeeMapper.countOpenTicketsCreatedBy(7L)).thenReturn(2);

        // Chạy
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.assignRoles(7L, List.of("CHECKER"), ADMIN_KEYCLOAK_ID));

        // Kiểm tra kết quả: không thêm, không bỏ role nào trên KeyCloak, không thu hồi phiên
        assertEquals(HttpStatus.CONFLICT, exception.getStatus());
        assertEquals("Bắc Đẩu Thu còn 2 phiếu đang Chờ duyệt hoặc Bị từ chối. Hãy xử lý xong các phiếu này trước khi"
                + " bỏ role Giao dịch viên.", exception.getMessage());
        verify(keycloakUserClient, never()).addRoles(anyString(), any());
        verify(keycloakUserClient, never()).removeRoles(anyString(), any());
        verify(employeeMapper, never()).updateSessionsInvalidBefore(any(), any());
    }

    @Test
    @DisplayName("Bỏ role Giao dịch viên khi không còn phiếu mở thì bỏ được; bỏ role khác thì không cần đếm phiếu")
    void removingMakerWithoutOpenTicketsIsAllowed() {
        // Chuẩn bị: giữ cả 2 role, không còn phiếu mở
        when(employeeMapper.findById(7L)).thenReturn(employee(7L, NEW_KEYCLOAK_ID, 4L));
        when(keycloakUserClient.findAppRoles(NEW_KEYCLOAK_ID)).thenReturn(List.of("MAKER", "CHECKER"));
        when(employeeMapper.countOpenTicketsCreatedBy(7L)).thenReturn(0);

        // Chạy: lần 1 bỏ Giao dịch viên, lần 2 bỏ Kiểm soát viên
        service.assignRoles(7L, List.of("CHECKER"), ADMIN_KEYCLOAK_ID);
        service.assignRoles(7L, List.of("MAKER"), ADMIN_KEYCLOAK_ID);

        // Kiểm tra kết quả: cả 2 lần đều bỏ được; chỉ lần bỏ Giao dịch viên mới đếm phiếu
        verify(keycloakUserClient).removeRoles(NEW_KEYCLOAK_ID, List.of("MAKER"));
        verify(keycloakUserClient).removeRoles(NEW_KEYCLOAK_ID, List.of("CHECKER"));
        verify(employeeMapper, times(1)).countOpenTicketsCreatedBy(7L);
    }

    @Test
    @DisplayName("Thêm role cho người đã có role thì không gửi mail kích hoạt; bỏ role cũ được ghi vào mô tả")
    void changingExistingRolesSendsNoMail() {
        // Chuẩn bị: đang là Giao dịch viên, đổi sang Kiểm soát viên
        when(employeeMapper.findById(7L)).thenReturn(employee(7L, NEW_KEYCLOAK_ID, 4L));
        when(employeeMapper.findBranchNameById(4L)).thenReturn("Chi nhánh Tân Phú");
        when(keycloakUserClient.findAppRoles(NEW_KEYCLOAK_ID)).thenReturn(List.of("MAKER"));

        // Chạy
        service.assignRoles(7L, List.of("CHECKER"), ADMIN_KEYCLOAK_ID);

        // Kiểm tra kết quả
        verify(keycloakUserClient).addRoles(NEW_KEYCLOAK_ID, List.of("CHECKER"));
        verify(keycloakUserClient).removeRoles(NEW_KEYCLOAK_ID, List.of("MAKER"));
        verify(outboxWriter, never()).write(anyString(), anyString(), anyString(), any());
        assertEquals("Thêm Kiểm soát viên, Bỏ Giao dịch viên", auditNote.getDescription());
    }

    @Test
    @DisplayName("Thêm role xong mà bỏ role lỗi thì bỏ lại role vừa thêm trên KeyCloak")
    void assignRolesUndoesAddedRolesWhenRemovingFails() {
        // Chuẩn bị: đang là Giao dịch viên, đổi sang Kiểm soát viên; KeyCloak lỗi lúc bỏ Giao dịch viên
        when(employeeMapper.findById(7L)).thenReturn(employee(7L, NEW_KEYCLOAK_ID, 4L));
        when(employeeMapper.findBranchNameById(4L)).thenReturn("Chi nhánh Tân Phú");
        when(keycloakUserClient.findAppRoles(NEW_KEYCLOAK_ID)).thenReturn(List.of("MAKER"));
        doThrow(new IllegalStateException("KeyCloak không trả lời")).when(keycloakUserClient)
                .removeRoles(NEW_KEYCLOAK_ID, List.of("MAKER"));

        // Chạy
        assertThrows(IllegalStateException.class,
                () -> service.assignRoles(7L, List.of("CHECKER"), ADMIN_KEYCLOAK_ID));
        rollBack();

        // Kiểm tra kết quả: còn đúng Giao dịch viên như trước khi gán
        verify(keycloakUserClient).removeRoles(NEW_KEYCLOAK_ID, List.of("CHECKER"));
        verify(keycloakUserClient, never()).addRoles(NEW_KEYCLOAK_ID, List.of("MAKER"));
    }

    @Test
    @DisplayName("Gán role chạy hết mà transaction bị hủy thì trả role trên KeyCloak về như cũ")
    void assignRolesRestoresRolesWhenTransactionRollsBack() {
        // Chuẩn bị: đang là Giao dịch viên, đổi sang Kiểm soát viên
        when(employeeMapper.findById(7L)).thenReturn(employee(7L, NEW_KEYCLOAK_ID, 4L));
        when(employeeMapper.findBranchNameById(4L)).thenReturn("Chi nhánh Tân Phú");
        when(keycloakUserClient.findAppRoles(NEW_KEYCLOAK_ID)).thenReturn(List.of("MAKER"));

        // Chạy
        service.assignRoles(7L, List.of("CHECKER"), ADMIN_KEYCLOAK_ID);
        rollBack();

        // Kiểm tra kết quả
        verify(keycloakUserClient).removeRoles(NEW_KEYCLOAK_ID, List.of("CHECKER"));
        verify(keycloakUserClient).addRoles(NEW_KEYCLOAK_ID, List.of("MAKER"));
    }

    @Test
    @DisplayName("Không trả được role trên KeyCloak thì log ghi đủ user và tên role để sửa tay")
    void undoFailureLogNamesUserAndRoles(CapturedOutput output) {
        // Chuẩn bị: đổi Giao dịch viên sang Kiểm soát viên xong; KeyCloak lỗi ở cả hai việc hoàn tác
        when(employeeMapper.findById(7L)).thenReturn(employee(7L, NEW_KEYCLOAK_ID, 4L));
        when(employeeMapper.findBranchNameById(4L)).thenReturn("Chi nhánh Tân Phú");
        when(keycloakUserClient.findAppRoles(NEW_KEYCLOAK_ID)).thenReturn(List.of("MAKER"));
        service.assignRoles(7L, List.of("CHECKER"), ADMIN_KEYCLOAK_ID);
        doThrow(new IllegalStateException("KeyCloak không trả lời")).when(keycloakUserClient)
                .removeRoles(NEW_KEYCLOAK_ID, List.of("CHECKER"));
        doThrow(new IllegalStateException("KeyCloak không trả lời")).when(keycloakUserClient)
                .addRoles(NEW_KEYCLOAK_ID, List.of("MAKER"));

        // Chạy
        rollBack();

        // Kiểm tra kết quả
        assertTrue(output.getOut().contains("bỏ role [CHECKER] vừa thêm của user " + NEW_KEYCLOAK_ID));
        assertTrue(output.getOut().contains("thêm lại role [MAKER] vừa bỏ của user " + NEW_KEYCLOAK_ID));
    }

    @Test
    @DisplayName("Không trả được email, họ tên trên KeyCloak thì log ghi đủ user, email và họ tên cũ để sửa tay")
    void undoFailureLogNamesOldEmailAndFullName(CapturedOutput output) {
        // Chuẩn bị: sửa email xong; KeyCloak lỗi lúc hoàn tác
        when(employeeMapper.findById(7L)).thenReturn(employee(7L, NEW_KEYCLOAK_ID, 4L));
        when(employeeMapper.findBranchNameById(4L)).thenReturn("Chi nhánh Tân Phú");
        service.update(7L, new EmployeeUpdateRequest("Bắc Đẩu Thu", "thu.moi@nhdemo.local", 4L));
        doThrow(new IllegalStateException("KeyCloak không trả lời")).when(keycloakUserClient)
                .updateUser(NEW_KEYCLOAK_ID, "thu.dangky@nhdemo.local", new NameParts("Bắc Đẩu", "Thu"));

        // Chạy
        rollBack();

        // Kiểm tra kết quả
        assertTrue(output.getOut().contains(
                "trả user " + NEW_KEYCLOAK_ID + " về email thu.dangky@nhdemo.local, họ tên Bắc Đẩu Thu"));
    }

    @Test
    @DisplayName("Khóa nhân viên: hồ sơ LOCKED, tắt tài khoản và đăng xuất mọi phiên trên KeyCloak")
    void lockDisablesAccountAndLogsOutOnKeycloak() {
        // Chuẩn bị
        when(employeeMapper.findById(7L)).thenReturn(employee(7L, NEW_KEYCLOAK_ID, 4L));

        // Chạy
        service.lock(7L, ADMIN_KEYCLOAK_ID);

        // Kiểm tra kết quả
        verify(employeeMapper).updateStatus(7L, "LOCKED");
        verify(keycloakUserClient).setEnabled(NEW_KEYCLOAK_ID, false);
        verify(keycloakUserClient).logout(NEW_KEYCLOAK_ID);
        // Thu hồi luôn phiên đang mở: mở khóa trước khi người đó gọi API thì phiên cũ cũng không dùng lại được.
        verify(employeeMapper).updateSessionsInvalidBefore(eq(7L), any(OffsetDateTime.class));
    }

    @Test
    @DisplayName("Đăng xuất trên KeyCloak lỗi thì vẫn khóa, không hủy thao tác")
    void lockStillSucceedsWhenKeycloakLogoutFails() {
        // Chuẩn bị
        when(employeeMapper.findById(7L)).thenReturn(employee(7L, NEW_KEYCLOAK_ID, 4L));
        doThrow(new IllegalStateException("KeyCloak không trả lời")).when(keycloakUserClient).logout(NEW_KEYCLOAK_ID);

        // Chạy: không ném lỗi, transaction commit
        service.lock(7L, ADMIN_KEYCLOAK_ID);
        commit();

        // Kiểm tra kết quả: tài khoản vẫn tắt
        verify(employeeMapper).updateStatus(7L, "LOCKED");
        verify(keycloakUserClient).setEnabled(NEW_KEYCLOAK_ID, false);
        verify(keycloakUserClient, never()).setEnabled(NEW_KEYCLOAK_ID, true);
        assertEquals("Bắc Đẩu Thu", auditNote.getDescription());
    }

    @Test
    @DisplayName("Khóa xong mà transaction bị hủy thì bật lại tài khoản; mở khóa xong mà bị hủy thì tắt lại")
    void lockAndUnlockAreUndoneOnKeycloakWhenTransactionRollsBack() {
        // Chuẩn bị
        when(employeeMapper.findById(7L)).thenReturn(employee(7L, NEW_KEYCLOAK_ID, 4L));

        // Chạy, kiểm tra kết quả: khóa rồi bị hủy
        service.lock(7L, ADMIN_KEYCLOAK_ID);
        rollBack();
        verify(keycloakUserClient).setEnabled(NEW_KEYCLOAK_ID, true);

        // Chạy, kiểm tra kết quả: mở khóa (transaction mới) rồi bị hủy
        TransactionSynchronizationManager.clearSynchronization();
        TransactionSynchronizationManager.initSynchronization();
        service.unlock(7L);
        rollBack();
        verify(keycloakUserClient, times(2)).setEnabled(NEW_KEYCLOAK_ID, false);
    }

    @Test
    @DisplayName("Admin vừa bị Admin khác khóa trong lúc chờ: không khóa được ai nữa (409), hệ thống còn 1 Admin")
    void lockedAdminCannotLockOthers() {
        // Chuẩn bị: hai Admin khóa nhau cùng lúc, người kia xong trước nên hồ sơ của người đang thao tác đã LOCKED
        Employee lockedAdmin = employee(4L, ADMIN_KEYCLOAK_ID, null);
        lockedAdmin.setStatus("LOCKED");
        when(employeeMapper.findById(7L)).thenReturn(employee(7L, NEW_KEYCLOAK_ID, null));
        when(employeeMapper.findByKeycloakId(ADMIN_KEYCLOAK_ID)).thenReturn(lockedAdmin);

        // Chạy
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.lock(7L, ADMIN_KEYCLOAK_ID));

        // Kiểm tra kết quả: khóa dòng rồi mới đọc hồ sơ
        assertEquals(HttpStatus.CONFLICT, exception.getStatus());
        assertEquals("Bạn vừa bị khóa hoặc bỏ role Admin, nên thao tác này không được thực hiện",
                exception.getMessage());
        InOrder inOrder = inOrder(employeeMapper);
        inOrder.verify(employeeMapper).lockWithAdmin(7L, ADMIN_KEYCLOAK_ID);
        inOrder.verify(employeeMapper).findById(7L);
        inOrder.verify(employeeMapper).findByKeycloakId(ADMIN_KEYCLOAK_ID);
        verify(employeeMapper, never()).updateStatus(any(), any());
        verify(keycloakUserClient, never()).setEnabled(anyString(), any(Boolean.class));
    }

    @Test
    @DisplayName("Admin vừa bị Admin khác bỏ role trong lúc chờ: không bỏ role của người kia được nữa (409)")
    void formerAdminCannotAssignRoles() {
        // Chuẩn bị: hai Admin bỏ role Admin của nhau cùng lúc, người kia xong trước
        when(employeeMapper.findById(7L)).thenReturn(employee(7L, NEW_KEYCLOAK_ID, 4L));
        when(employeeMapper.findByKeycloakId(ADMIN_KEYCLOAK_ID)).thenReturn(employee(4L, ADMIN_KEYCLOAK_ID, 4L));
        when(keycloakUserClient.findAppRoles(ADMIN_KEYCLOAK_ID)).thenReturn(List.of("MAKER"));

        // Chạy
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.assignRoles(7L, List.of("MAKER"), ADMIN_KEYCLOAK_ID));

        // Kiểm tra kết quả
        assertEquals(HttpStatus.CONFLICT, exception.getStatus());
        verify(keycloakUserClient, never()).addRoles(anyString(), any());
        verify(keycloakUserClient, never()).removeRoles(anyString(), any());
    }

    @Test
    @DisplayName("Khóa người đã bị khóa, mở khóa người không bị khóa: 409, không gọi KeyCloak, không thu hồi phiên")
    void lockingTwiceThrowsConflict() {
        // Chuẩn bị: trạng thái đã đúng từ trước nên câu UPDATE không đổi dòng nào
        when(employeeMapper.findById(7L)).thenReturn(employee(7L, NEW_KEYCLOAK_ID, 4L));
        when(employeeMapper.updateStatus(any(), any())).thenReturn(0);

        // Chạy
        BusinessException lockAgain = assertThrows(BusinessException.class, () -> service.lock(7L, ADMIN_KEYCLOAK_ID));
        BusinessException unlockAgain = assertThrows(BusinessException.class, () -> service.unlock(7L));

        // Kiểm tra kết quả: transaction hủy nên AuditAspect không ghi dòng nào
        assertEquals("Bắc Đẩu Thu đã bị khóa từ trước", lockAgain.getMessage());
        assertEquals("Bắc Đẩu Thu đang không bị khóa", unlockAgain.getMessage());
        verify(keycloakUserClient, never()).setEnabled(anyString(), any(Boolean.class));
        verify(employeeMapper, never()).updateSessionsInvalidBefore(any(), any());
    }

    @Test
    @DisplayName("Gán role đầu tiên cho người đang bị khóa: gán được, nhưng không gửi mail tài khoản đã kích hoạt")
    void firstRoleOfLockedEmployeeSendsNoMail() {
        // Chuẩn bị
        Employee locked = employee(7L, NEW_KEYCLOAK_ID, 4L);
        locked.setStatus("LOCKED");
        when(employeeMapper.findById(7L)).thenReturn(locked);
        when(keycloakUserClient.findAppRoles(NEW_KEYCLOAK_ID)).thenReturn(List.of());

        // Chạy
        service.assignRoles(7L, List.of("MAKER"), ADMIN_KEYCLOAK_ID);

        // Kiểm tra kết quả
        verify(keycloakUserClient).addRoles(NEW_KEYCLOAK_ID, List.of("MAKER"));
        verify(outboxWriter, never()).write(anyString(), anyString(), anyString(), any());
    }

    @Test
    @DisplayName("KeyCloak không trả lời kịp khi tắt tài khoản: không rõ đã tắt hay chưa nên bật lại, hồ sơ giữ như cũ")
    void timeoutOnKeycloakIsUndone() {
        // Chuẩn bị
        when(employeeMapper.findById(7L)).thenReturn(employee(7L, NEW_KEYCLOAK_ID, 4L));
        doThrow(new ProcessingException("Read timed out")).when(keycloakUserClient).setEnabled(NEW_KEYCLOAK_ID, false);

        // Chạy
        assertThrows(ProcessingException.class, () -> service.lock(7L, ADMIN_KEYCLOAK_ID));
        rollBack();

        // Kiểm tra kết quả
        verify(keycloakUserClient).setEnabled(NEW_KEYCLOAK_ID, true);
    }

    @Test
    @DisplayName("Sửa email trên KeyCloak xong mà lưu hồ sơ lỗi thì trả email, họ tên trên KeyCloak về như cũ")
    void updateRestoresKeycloakAccountWhenSavingProfileFails() {
        // Chuẩn bị: đổi email; database từ chối câu UPDATE
        when(employeeMapper.findById(7L)).thenReturn(employee(7L, NEW_KEYCLOAK_ID, 4L));
        when(employeeMapper.findBranchNameById(4L)).thenReturn("Chi nhánh Tân Phú");
        doThrow(new DataIntegrityViolationException("lỗi lưu hồ sơ")).when(employeeMapper).updateProfile(any());
        EmployeeUpdateRequest request = new EmployeeUpdateRequest("Bắc Đẩu Thu", "thu.moi@nhdemo.local", 4L);

        // Chạy
        assertThrows(DataIntegrityViolationException.class, () -> service.update(7L, request));
        rollBack();

        // Kiểm tra kết quả
        NameParts name = new NameParts("Bắc Đẩu", "Thu");
        verify(keycloakUserClient).updateUser(NEW_KEYCLOAK_ID, "thu.moi@nhdemo.local", name);
        verify(keycloakUserClient).updateUser(NEW_KEYCLOAK_ID, "thu.dangky@nhdemo.local", name);
    }

    @Test
    @DisplayName("Bỏ chi nhánh của người đang là Kiểm soát viên thì báo 409")
    void removeBranchOfCheckerThrowsConflict() {
        // Chuẩn bị: đang ở Chi nhánh Tân Phú, là Kiểm soát viên
        Employee checker = employee(7L, NEW_KEYCLOAK_ID, 4L);
        checker.setBranchName("Chi nhánh Tân Phú");
        when(employeeMapper.findById(7L)).thenReturn(checker);
        when(keycloakUserClient.findAppRoles(NEW_KEYCLOAK_ID)).thenReturn(List.of("CHECKER"));
        EmployeeUpdateRequest request = new EmployeeUpdateRequest("Bắc Đẩu Thu", "thu.dangky@nhdemo.local", null);

        // Chạy
        BusinessException exception = assertThrows(BusinessException.class, () -> service.update(7L, request));

        // Kiểm tra kết quả
        assertEquals(HttpStatus.CONFLICT, exception.getStatus());
        verify(employeeMapper, never()).updateProfile(any());
    }

    /** Transaction commit: chạy các việc đã đăng ký theo đúng thứ tự Spring làm, afterCommit rồi afterCompletion. */
    private void commit() {
        for (TransactionSynchronization synchronization : TransactionSynchronizationManager.getSynchronizations()) {
            synchronization.afterCommit();
        }
        endTransaction(TransactionSynchronization.STATUS_COMMITTED);
    }

    /** Transaction bị hủy: chạy các việc đã đăng ký, như Spring làm sau khi rollback. */
    private void rollBack() {
        endTransaction(TransactionSynchronization.STATUS_ROLLED_BACK);
    }

    private void endTransaction(int status) {
        for (TransactionSynchronization synchronization : TransactionSynchronizationManager.getSynchronizations()) {
            synchronization.afterCompletion(status);
        }
    }

    private Employee employee(Long id, String keycloakId, Long branchId) {
        Employee employee = new Employee();
        employee.setId(id);
        employee.setKeycloakId(keycloakId);
        employee.setEmail("thu.dangky@nhdemo.local");
        employee.setFullName("Bắc Đẩu Thu");
        employee.setBranchId(branchId);
        employee.setStatus("ACTIVE");
        return employee;
    }

    /**
     * Transaction manager giả, không có database, đi đúng đường như khi mất kết nối đúng lúc commit: commit lỗi,
     * Spring thử rollback thì rollback cũng lỗi. EmployeeKeycloakUndoIT tái hiện đường này trên Postgres thật.
     */
    private static class ConnectionLostTransactionManager extends AbstractPlatformTransactionManager {

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            // Không có database nên không có gì để bắt đầu.
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            throw new DataAccessResourceFailureException("Mất kết nối lúc commit");
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            throw new DataAccessResourceFailureException("Mất kết nối lúc rollback");
        }
    }
}