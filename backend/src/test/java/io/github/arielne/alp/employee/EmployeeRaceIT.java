package io.github.arielne.alp.employee;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import io.github.arielne.alp.OverlappingRequests;
import io.github.arielne.alp.PostgresTestcontainersConfiguration;
import io.github.arielne.alp.RedisTestcontainersConfiguration;
import io.github.arielne.alp.common.BusinessException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Test chậm cho các thao tác chạy đúng cùng lúc ở màn Nhân viên (spec admin mục 6). Kết quả phụ thuộc cách Postgres
 * khóa dòng nên phải chạy trên Postgres thật của Testcontainers, hai luồng, không có transaction của test.
 * KeycloakUserClient là mock giữ role trong một Map. Mỗi lần ghi lên KeyCloak mất nửa giây, để hai thao tác chắc chắn
 * chồng lên nhau.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, RedisTestcontainersConfiguration.class})
class EmployeeRaceIT {

    private static final AtomicInteger SEQUENCE = new AtomicInteger();
    private static final long KEYCLOAK_WRITE_MILLIS = 500;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EmployeeManagementService employeeManagementService;

    @Autowired
    private EmployeeService employeeService;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private KeycloakUserClient keycloakUserClient;

    private final Map<String, List<String>> rolesByKeycloakId = new ConcurrentHashMap<>();
    private final CountDownLatch keycloakWriteStarted = new CountDownLatch(1);
    private final ExecutorService threads = Executors.newFixedThreadPool(2);
    private long branchId;

    @BeforeEach
    void setUp() {
        branchId = jdbcTemplate.queryForObject("INSERT INTO app.branch (code, name, address, phone)"
                + " VALUES (?, 'Chi nhánh test', 'Địa chỉ test', '0900000000') RETURNING id", Long.class,
                "RACE" + SEQUENCE.incrementAndGet());
        when(keycloakUserClient.findAppRoles(anyString()))
                .thenAnswer(call -> List.copyOf(rolesByKeycloakId.get(call.<String>getArgument(0))));
        doAnswer(call -> {
            slowKeycloakWrite();
            rolesByKeycloakId.get(call.<String>getArgument(0)).addAll(call.getArgument(1));
            return null;
        }).when(keycloakUserClient).addRoles(anyString(), anyList());
        doAnswer(call -> {
            slowKeycloakWrite();
            rolesByKeycloakId.get(call.<String>getArgument(0)).removeAll(call.<List<String>>getArgument(1));
            return null;
        }).when(keycloakUserClient).removeRoles(anyString(), anyList());
        doAnswer(call -> {
            slowKeycloakWrite();
            return null;
        }).when(keycloakUserClient).setEnabled(anyString(), eq(false));
    }

    @AfterEach
    void tearDown() {
        threads.shutdownNow();
    }

    @Test
    @DisplayName("Hai Admin khóa nhau cùng lúc: một người xong, người kia nhận 409, hệ thống còn 1 Admin hoạt động")
    void onlyOneAdminLocksTheOther() throws Exception {
        // Chuẩn bị
        Person first = createEmployee("ADMIN");
        Person second = createEmployee("ADMIN");

        // Chạy
        List<HttpStatus> results = runTogether(
                () -> employeeManagementService.lock(second.id(), first.keycloakId()),
                () -> employeeManagementService.lock(first.id(), second.keycloakId()));

        // Kiểm tra kết quả
        assertEquals(1, results.stream().filter(status -> status == HttpStatus.OK).count());
        assertEquals(1, results.stream().filter(status -> status == HttpStatus.CONFLICT).count());
        assertEquals(1, jdbcTemplate.queryForObject("SELECT count(*) FROM app.employee WHERE id IN (?, ?)"
                + " AND status = 'ACTIVE'", Integer.class, first.id(), second.id()));
    }

    @Test
    @DisplayName("Hai Admin bỏ role Admin của nhau cùng lúc: một người xong, người kia nhận 409, còn 1 người giữ Admin")
    void onlyOneAdminDemotesTheOther() throws Exception {
        // Chuẩn bị
        Person first = createEmployee("ADMIN");
        Person second = createEmployee("ADMIN");

        // Chạy
        List<HttpStatus> results = runTogether(
                () -> employeeManagementService.assignRoles(second.id(), List.of("MAKER"), first.keycloakId()),
                () -> employeeManagementService.assignRoles(first.id(), List.of("MAKER"), second.keycloakId()));

        // Kiểm tra kết quả
        assertEquals(1, results.stream().filter(status -> status == HttpStatus.OK).count());
        assertEquals(1, results.stream().filter(status -> status == HttpStatus.CONFLICT).count());
        long admins = List.of(first, second).stream()
                .filter(person -> rolesByKeycloakId.get(person.keycloakId()).contains("ADMIN")).count();
        assertEquals(1, admins);
    }

    @Test
    @DisplayName("Người đang tạo phiếu dở thì Admin bỏ role Giao dịch viên: Admin chờ phiếu lưu xong rồi nhận 409")
    void removingMakerWaitsForTicketBeingCreated() throws Exception {
        // Chuẩn bị
        Person admin = createEmployee("ADMIN");
        Person maker = createEmployee("MAKER");
        CountDownLatch ticketStarted = new CountDownLatch(1);

        // Chạy: phiếu bắt đầu trước, lưu sau nửa giây; Admin bấm Lưu trong lúc đó
        Future<Boolean> ticket = threads.submit(() -> transactionTemplate.execute(transaction -> {
            boolean revoked = employeeService.isSessionRevokedForNewTicket(maker.keycloakId(), Instant.now());
            ticketStarted.countDown();
            pause();
            insertTicket(maker.id());
            return revoked;
        }));
        ticketStarted.await(5, TimeUnit.SECONDS);
        BusinessException conflict = conflictOf(() -> employeeManagementService.assignRoles(maker.id(),
                List.of("CHECKER"), admin.keycloakId()));

        // Kiểm tra kết quả
        assertFalse(ticket.get(5, TimeUnit.SECONDS));
        assertEquals(HttpStatus.CONFLICT, conflict.getStatus());
        assertTrue(conflict.getMessage().contains("còn 1 phiếu đang Chờ duyệt"), conflict.getMessage());
        assertEquals(List.of("MAKER"), rolesByKeycloakId.get(maker.keycloakId()));
    }

    @Test
    @DisplayName("Admin đang bỏ role Giao dịch viên thì người đó tạo phiếu: phiếu chờ, rồi thấy phiên đã bị thu hồi")
    void newTicketWaitsForRoleRemoval() throws Exception {
        // Chuẩn bị: người đó đăng nhập từ trước
        Person admin = createEmployee("ADMIN");
        Person maker = createEmployee("MAKER");
        Instant loginStartedAt = Instant.now();

        // Chạy: Admin bắt đầu trước, tới bước gọi KeyCloak thì người đó gửi phiếu
        Future<?> roleChange = threads.submit(() -> employeeManagementService.assignRoles(maker.id(),
                List.of("CHECKER"), admin.keycloakId()));
        keycloakWriteStarted.await(5, TimeUnit.SECONDS);
        Boolean revoked = transactionTemplate.execute(transaction ->
                employeeService.isSessionRevokedForNewTicket(maker.keycloakId(), loginStartedAt));

        // Kiểm tra kết quả
        roleChange.get(5, TimeUnit.SECONDS);
        assertTrue(revoked);
    }

    @Test
    @DisplayName("Hai Admin thêm nhân viên trùng email cùng lúc, KeyCloak chỉ nhận một: có 1 nhân viên, người kia nhận"
            + " 409, KeyCloak chỉ có user của nhân viên đó")
    void sameEmailIsRejectedByKeycloak() throws Exception {
        // Chuẩn bị: như KeyCloak thật, mỗi email chỉ tạo được 1 user
        fakeKeycloakUserCreation(true);
        String email = newEmail();

        // Chạy
        List<MvcResult> results = createEmployeesTogether(email);

        // Kiểm tra kết quả
        OverlappingRequests.assertOneCreatedOneConflict(results, "Email " + email + " đã có tài khoản trên KeyCloak");
        assertOnlyOneEmployee(email);
    }

    @Test
    @DisplayName("Hai Admin thêm nhân viên trùng email cùng lúc, cả hai đều tạo được user trên KeyCloak: database chỉ"
            + " nhận một, người kia nhận 409 và user thừa trên KeyCloak bị xóa")
    void sameEmailIsRejectedByDatabase() throws Exception {
        // Chuẩn bị
        fakeKeycloakUserCreation(false);
        String email = newEmail();

        // Chạy
        List<MvcResult> results = createEmployeesTogether(email);

        // Kiểm tra kết quả
        OverlappingRequests.assertOneCreatedOneConflict(results, "Email đã có hồ sơ nhân viên");
        assertOnlyOneEmployee(email);
    }

    /** Chạy 2 việc cùng lúc ở 2 luồng; trả OK khi xong, hoặc mã lỗi của BusinessException. */
    private List<HttpStatus> runTogether(Runnable first, Runnable second) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<HttpStatus>> futures = new ArrayList<>();
        for (Runnable action : List.of(first, second)) {
            Callable<HttpStatus> task = () -> {
                start.await();
                try {
                    action.run();
                    return HttpStatus.OK;
                } catch (BusinessException exception) {
                    return exception.getStatus();
                }
            };
            futures.add(threads.submit(task));
        }
        start.countDown();
        List<HttpStatus> results = new ArrayList<>();
        for (Future<HttpStatus> future : futures) {
            results.add(future.get(10, TimeUnit.SECONDS));
        }
        return results;
    }

    /**
     * KeyCloak giả cho việc thêm nhân viên, user được giữ trong rolesByKeycloakId. Hai request đợi nhau ở bước tạo
     * user, nên cả hai đều đã qua bước kiểm tra trùng email của Service.
     */
    private void fakeKeycloakUserCreation(boolean rejectsSameEmail) {
        CyclicBarrier bothPassedEmailCheck = new CyclicBarrier(2);
        Set<String> emails = ConcurrentHashMap.newKeySet();
        when(keycloakUserClient.createUser(anyString(), any())).thenAnswer(call -> {
            bothPassedEmailCheck.await(10, TimeUnit.SECONDS);
            String email = call.getArgument(0);
            if (!emails.add(email) && rejectsSameEmail) {
                throw new BusinessException(HttpStatus.CONFLICT, "Email " + email + " đã có tài khoản trên KeyCloak");
            }
            String keycloakId = UUID.randomUUID().toString();
            rolesByKeycloakId.put(keycloakId, new ArrayList<>());
            return keycloakId;
        });
        doAnswer(call -> rolesByKeycloakId.remove(call.<String>getArgument(0)))
                .when(keycloakUserClient).deleteUser(anyString());
    }

    /** Hai Admin khác nhau cùng gửi form Thêm nhân viên với một email. */
    private List<MvcResult> createEmployeesTogether(String email) throws Exception {
        List<Future<MvcResult>> futures = new ArrayList<>();
        for (String fullName : List.of("Nguyễn Văn Một", "Trần Thị Hai")) {
            String adminKeycloakId = UUID.randomUUID().toString();
            String json = """
                    {"fullName": "%s", "email": "%s", "roles": ["ADMIN"]}
                    """.formatted(fullName, email);
            futures.add(threads.submit(() -> mockMvc.perform(post("/api/employees").with(csrf())
                    .with(oidcLogin().idToken(token -> token.subject(adminKeycloakId))
                            .authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                    .contentType(MediaType.APPLICATION_JSON).content(json)).andReturn()));
        }
        List<MvcResult> results = new ArrayList<>();
        for (Future<MvcResult> future : futures) {
            results.add(future.get(20, TimeUnit.SECONDS));
        }
        return results;
    }

    /** Đúng 1 hồ sơ nhân viên có email này, và KeyCloak chỉ còn đúng user của hồ sơ đó. */
    private void assertOnlyOneEmployee(String email) {
        List<String> keycloakIds = jdbcTemplate.queryForList("SELECT CAST(keycloak_id AS text) FROM app.employee"
                + " WHERE email = ?", String.class, email);
        assertEquals(1, keycloakIds.size());
        assertEquals(keycloakIds, List.copyOf(rolesByKeycloakId.keySet()));
    }

    private String newEmail() {
        return "race" + SEQUENCE.incrementAndGet() + "@nhdemo.local";
    }

    private BusinessException conflictOf(Runnable action) throws Exception {
        try {
            threads.submit(action).get(10, TimeUnit.SECONDS);
        } catch (ExecutionException exception) {
            return (BusinessException) exception.getCause();
        }
        throw new AssertionError("Thao tác phải bị từ chối");
    }

    private void slowKeycloakWrite() {
        keycloakWriteStarted.countDown();
        pause();
    }

    private void pause() {
        try {
            Thread.sleep(KEYCLOAK_WRITE_MILLIS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private Person createEmployee(String role) {
        String keycloakId = UUID.randomUUID().toString();
        Long id = jdbcTemplate.queryForObject("INSERT INTO app.employee (keycloak_id, email, full_name, branch_id,"
                + " status) VALUES (CAST(? AS uuid), ?, 'Nhân Viên Test', ?, 'ACTIVE') RETURNING id", Long.class,
                keycloakId, newEmail(), branchId);
        rolesByKeycloakId.put(keycloakId, new ArrayList<>(List.of(role)));
        return new Person(id, keycloakId);
    }

    /** Phiếu lô giả chỉ để có dòng trong bảng ticket; process_instance_id là chữ bất kỳ. */
    private void insertTicket(long creatorId) {
        jdbcTemplate.update("INSERT INTO app.ticket (code, type, status, branch_id, created_by, reason, submit_count,"
                + " process_instance_id)"
                + " VALUES (?, 'MO_TK_THEO_LO', 'PENDING_APPROVAL', ?, ?, 'Lý do test', 1, 'test')",
                "PYC-RACE-" + SEQUENCE.incrementAndGet(), branchId, creatorId);
    }

    private record Person(long id, String keycloakId) {
    }
}