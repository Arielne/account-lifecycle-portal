package io.github.arielne.alp.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.arielne.alp.PostgresTestcontainersConfiguration;
import io.github.arielne.alp.RedisTestcontainersConfiguration;
import io.github.arielne.alp.account.AccountService;
import io.github.arielne.alp.employee.EmployeeManagementService;
import io.github.arielne.alp.employee.EmployeeUpdateRequest;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Test chậm cho cache Redis của danh mục (spec admin mục 12.5), chạy trên Postgres và Redis của Testcontainers, gọi
 * thẳng Service. Không dùng @Transactional như các test khác: key chỉ bị xóa khi transaction commit, mà test có
 * @Transactional thì không bao giờ commit. Vì vậy mỗi test tự xóa dữ liệu và key của mình ở @AfterEach.
 */
@SpringBootTest
@Import({PostgresTestcontainersConfiguration.class, RedisTestcontainersConfiguration.class})
class CatalogCacheIT {

    private static final String ACCOUNT_TYPES_KEY = CatalogCacheConfig.ACCOUNT_TYPES + "::all";
    private static final String BRANCHES_KEY = CatalogCacheConfig.BRANCHES + "::all";
    private static final String ACCOUNT_TYPE_CODE = "ZZC";
    private static final String ACCOUNT_TYPE_NAME = "Loại cache thử";
    private static final String BRANCH_A_CODE = "ZZ-CA";
    private static final String BRANCH_B_CODE = "ZZ-CB";
    private static final String CUSTOMER_CCCD = "099000000077";
    private static final String EMPLOYEE_NAME = "Nhân Viên Cache";
    private static final String EMPLOYEE_EMAIL = "nv.cache@nhdemo.local";

    @Autowired
    private AccountTypeService accountTypeService;

    @Autowired
    private BranchService branchService;

    @Autowired
    private AccountService accountService;

    @Autowired
    private EmployeeManagementService employeeManagementService;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Long accountTypeId;
    private Long branchAId;
    private Long branchBId;

    @BeforeEach
    void insertCatalogAndClearCache() {
        // Chuẩn bị chung: 1 loại tài khoản 12 tháng, 2 chi nhánh; Redis chưa có key nào của danh mục
        redis.delete(List.of(ACCOUNT_TYPES_KEY, BRANCHES_KEY));
        accountTypeId = jdbcTemplate.queryForObject(
                "INSERT INTO app.account_type (code, name, dormant_after_months) VALUES (?, ?, 12) RETURNING id",
                Long.class, ACCOUNT_TYPE_CODE, ACCOUNT_TYPE_NAME);
        branchAId = insertBranch(BRANCH_A_CODE, "Chi nhánh Cache A");
        branchBId = insertBranch(BRANCH_B_CODE, "Chi nhánh Cache B");
    }

    @AfterEach
    void deleteTestDataAndCache() {
        // Xóa theo thứ tự khóa ngoại: dòng audit, tài khoản, khách, nhân viên trước; loại tài khoản, chi nhánh sau
        jdbcTemplate.update("DELETE FROM app.audit_log WHERE object_id IN (?, ?, ?)",
                ACCOUNT_TYPE_CODE, BRANCH_A_CODE, EMPLOYEE_EMAIL);
        jdbcTemplate.update("DELETE FROM app.account WHERE account_type_id = ?", accountTypeId);
        jdbcTemplate.update("DELETE FROM app.customer WHERE cccd = ?", CUSTOMER_CCCD);
        jdbcTemplate.update("DELETE FROM app.employee WHERE email = ?", EMPLOYEE_EMAIL);
        jdbcTemplate.update("DELETE FROM app.account_type WHERE id = ?", accountTypeId);
        jdbcTemplate.update("DELETE FROM app.branch WHERE id IN (?, ?)", branchAId, branchBId);
        redis.delete(List.of(ACCOUNT_TYPES_KEY, BRANCHES_KEY));
    }

    @Test
    @DisplayName("Đọc lần đầu thì ghi danh sách dạng JSON vào Redis, sống không quá 10 phút; lần sau đọc từ Redis")
    void readsFromRedisAfterFirstRead() {
        // Chuẩn bị: Redis chưa có key (xóa ở @BeforeEach)

        // Chạy: đọc, sửa thẳng database (không qua Service nên không xóa key), rồi đọc lại
        accountTypeService.findAll();
        Long secondsToLive = redis.getExpire(ACCOUNT_TYPES_KEY);
        String json = redis.opsForValue().get(ACCOUNT_TYPES_KEY);
        jdbcTemplate.update("UPDATE app.account_type SET name = 'Tên sửa bằng SQL' WHERE id = ?", accountTypeId);
        List<AccountType> secondRead = accountTypeService.findAll();

        // Kiểm tra kết quả: lần 2 vẫn ra tên cũ, tức là đọc từ Redis chứ không đọc database
        assertNotNull(secondsToLive);
        assertTrue(secondsToLive > 0 && secondsToLive <= 600);
        assertNotNull(json);
        assertTrue(json.contains("\"code\":\"" + ACCOUNT_TYPE_CODE + "\""));
        assertEquals(ACCOUNT_TYPE_NAME, accountTypeIn(secondRead, ACCOUNT_TYPE_CODE).getName());
    }

    @Test
    @DisplayName("Sửa loại tài khoản qua Service thì key bị xóa; đọc lại ra tên mới")
    void updatingAccountTypeEvictsItsList() {
        // Chuẩn bị: đọc để Redis có key
        accountTypeService.findAll();

        // Chạy
        accountTypeService.update(accountTypeId, new AccountTypeUpdateRequest("Tên mới", null, 12));

        // Kiểm tra kết quả
        assertFalse(cached(ACCOUNT_TYPES_KEY));
        assertEquals("Tên mới", accountTypeIn(accountTypeService.findAll(), ACCOUNT_TYPE_CODE).getName());
        assertTrue(cached(ACCOUNT_TYPES_KEY));
    }

    @Test
    @DisplayName("Sửa chi nhánh thì key Chi nhánh bị xóa, key Loại tài khoản còn nguyên")
    void updatingBranchEvictsOnlyBranchList() {
        // Chuẩn bị: đọc 2 danh sách để Redis có 2 key
        accountTypeService.findAll();
        branchService.findAll();

        // Chạy
        branchService.update(branchAId,
                new BranchRequest(BRANCH_A_CODE, "Chi nhánh đổi tên", "Địa chỉ thử", "02800000000"));

        // Kiểm tra kết quả
        assertFalse(cached(BRANCHES_KEY));
        assertTrue(cached(ACCOUNT_TYPES_KEY));
        assertEquals("Chi nhánh đổi tên", branchIn(branchService.findAll(), BRANCH_A_CODE).getName());
    }

    @Test
    @DisplayName("Sửa trong transaction rồi hủy: lúc chưa commit key còn, hủy xong key vẫn còn")
    void keepsKeyWhenTransactionRollsBack() {
        // Chuẩn bị: đọc để Redis có key
        accountTypeService.findAll();

        // Chạy: sửa trong transaction, xem key khi transaction chưa kết thúc, rồi hủy transaction
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        Boolean keyBeforeTransactionEnds = transaction.execute(status -> {
            accountTypeService.update(accountTypeId, new AccountTypeUpdateRequest("Tên không lưu", null, 12));
            status.setRollbackOnly();
            return cached(ACCOUNT_TYPES_KEY);
        });

        // Kiểm tra kết quả
        assertEquals(Boolean.TRUE, keyBeforeTransactionEnds);
        assertTrue(cached(ACCOUNT_TYPES_KEY));
        assertEquals(ACCOUNT_TYPE_NAME, accountTypeIn(accountTypeService.findAll(), ACCOUNT_TYPE_CODE).getName());
    }

    @Test
    @DisplayName("Tạo tài khoản Chờ mở thì xóa cả 2 key; đọc lại thấy số tài khoản của loại và chi nhánh tăng 1")
    void openingPendingAccountEvictsBothLists() {
        // Chuẩn bị: 1 khách của chi nhánh A; đọc 2 danh sách để Redis có 2 key
        Long customerId = insertCustomer(branchAId);
        accountTypeService.findAll();
        branchService.findAll();

        // Chạy: như lúc tạo phiếu Mở tài khoản, mở tài khoản trong một transaction rồi commit
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(
                status -> accountService.openPendingForCustomer(customerId, accountTypeId, branchAId));

        // Kiểm tra kết quả
        assertFalse(cached(ACCOUNT_TYPES_KEY));
        assertFalse(cached(BRANCHES_KEY));
        assertEquals(1L, accountTypeIn(accountTypeService.findAll(), ACCOUNT_TYPE_CODE).getAccountCount());
        assertEquals(1L, branchIn(branchService.findAll(), BRANCH_A_CODE).getAccountCount());
    }

    @Test
    @DisplayName("Chuyển nhân viên sang chi nhánh khác thì xóa key Chi nhánh; đọc lại thấy số nhân viên đổi")
    void movingEmployeeEvictsBranchList() {
        // Chuẩn bị: 1 nhân viên ở chi nhánh A; đọc danh sách để Redis có key
        Long employeeId = insertEmployee(branchAId);
        branchService.findAll();

        // Chạy: chỉ đổi chi nhánh, giữ họ tên và email nên Service không gọi KeyCloak
        employeeManagementService.update(employeeId,
                new EmployeeUpdateRequest(EMPLOYEE_NAME, EMPLOYEE_EMAIL, branchBId));

        // Kiểm tra kết quả
        assertFalse(cached(BRANCHES_KEY));
        List<Branch> branches = branchService.findAll();
        assertEquals(0L, branchIn(branches, BRANCH_A_CODE).getEmployeeCount());
        assertEquals(1L, branchIn(branches, BRANCH_B_CODE).getEmployeeCount());
    }

    private boolean cached(String key) {
        return Boolean.TRUE.equals(redis.hasKey(key));
    }

    private AccountType accountTypeIn(List<AccountType> accountTypes, String code) {
        for (AccountType accountType : accountTypes) {
            if (code.equals(accountType.getCode())) {
                return accountType;
            }
        }
        throw new AssertionError("Danh sách không có loại tài khoản " + code);
    }

    private Branch branchIn(List<Branch> branches, String code) {
        for (Branch branch : branches) {
            if (code.equals(branch.getCode())) {
                return branch;
            }
        }
        throw new AssertionError("Danh sách không có chi nhánh " + code);
    }

    private Long insertBranch(String code, String name) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO app.branch (code, name, address, phone) VALUES (?, ?, 'Địa chỉ thử', '02800000000')"
                        + " RETURNING id", Long.class, code, name);
    }

    private Long insertCustomer(Long branchId) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO app.customer (cccd, full_name, date_of_birth, id_issue_date, id_issue_place, phone,"
                        + " email, address, branch_id)"
                        + " VALUES (?, 'Khách Cache Thử', DATE '1990-01-01', DATE '2022-01-01', 'Nơi cấp thử',"
                        + " '0900000077', 'khach.cache@nhdemo.local', 'Địa chỉ thử', ?) RETURNING id",
                Long.class, CUSTOMER_CCCD, branchId);
    }

    private Long insertEmployee(Long branchId) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO app.employee (keycloak_id, email, full_name, branch_id, status)"
                        + " VALUES (CAST('0a1b2c3d-0000-4000-8000-0000000000e1' AS uuid), ?, ?, ?, 'ACTIVE')"
                        + " RETURNING id", Long.class, EMPLOYEE_EMAIL, EMPLOYEE_NAME, branchId);
    }
}