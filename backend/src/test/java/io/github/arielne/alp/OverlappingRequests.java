package io.github.arielne.alp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Cho 2 request chắc chắn chồng lên nhau, dùng cho test "hai người bấm cùng lúc". Chỉ thả 2 luồng cùng lúc thì chưa
 * đủ: request nhanh có thể xong hẳn trước khi request kia bắt đầu, test vẫn xanh mà chưa thử được gì.
 * Cách làm: test giữ trước một khóa của Postgres, chờ tới khi cả 2 request cùng đứng đợi khóa đó rồi mới nhả.
 */
public final class OverlappingRequests {

    private static final int MAX_WAIT_SECONDS = 30;

    private OverlappingRequests() {
    }

    /**
     * lockSql lấy khóa mà cả 2 request sẽ phải đợi. first đã đứng đợi thì second mới bắt đầu, nên khi khóa một dòng,
     * first luôn được chạy trước. Trả kết quả theo thứ tự first, second.
     */
    public static List<MvcResult> run(JdbcTemplate jdbcTemplate, String lockSql, Callable<MvcResult> first,
                                      Callable<MvcResult> second) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try (Connection lockHolder = jdbcTemplate.getDataSource().getConnection();
                Statement statement = lockHolder.createStatement()) {
            lockHolder.setAutoCommit(false);
            statement.execute(lockSql);
            List<Future<MvcResult>> futures = new ArrayList<>();
            futures.add(executor.submit(first));
            waitForBlockedRequests(jdbcTemplate, 1);
            futures.add(executor.submit(second));
            waitForBlockedRequests(jdbcTemplate, 2);
            lockHolder.commit();
            List<MvcResult> results = new ArrayList<>();
            for (Future<MvcResult> future : futures) {
                results.add(future.get(MAX_WAIT_SECONDS, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }

    /** Hai request thêm cùng một thứ, ai xong trước cũng được: đúng 1 lần 201, 1 lần 409 với câu conflictMessage. */
    public static void assertOneCreatedOneConflict(List<MvcResult> results, String conflictMessage)
            throws Exception {
        List<Integer> statuses = new ArrayList<>();
        List<String> conflictMessages = new ArrayList<>();
        for (MvcResult result : results) {
            int status = result.getResponse().getStatus();
            statuses.add(status);
            if (status == 409) {
                conflictMessages.add(JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8),
                        "$.message"));
            }
        }
        assertEquals(List.of(201, 409), statuses.stream().sorted().toList());
        assertEquals(List.of(conflictMessage), conflictMessages);
    }

    /** Chờ tới khi có đủ số kết nối đang đứng đợi khóa. pg_locks là bảng hệ thống liệt kê mọi khóa của Postgres. */
    private static void waitForBlockedRequests(JdbcTemplate jdbcTemplate, int expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(MAX_WAIT_SECONDS);
        while (jdbcTemplate.queryForObject("SELECT count(DISTINCT pid) FROM pg_locks WHERE NOT granted",
                Integer.class) < expected) {
            if (System.currentTimeMillis() > deadline) {
                fail("Hết " + MAX_WAIT_SECONDS + " giây mà chưa đủ " + expected + " request đứng đợi khóa");
            }
            Thread.sleep(50);
        }
    }
}