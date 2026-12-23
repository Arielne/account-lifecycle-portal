package io.github.arielne.alp.employee;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.arielne.alp.common.BusinessException;
import jakarta.ws.rs.ProcessingException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * Test nhanh cho KeycloakUserClient (spec admin mục 6): KeyCloak từ chối hoặc không trả lời thì đổi thành lỗi gì.
 * KeyCloak là máy chủ HTTP giả (HttpServer có sẵn trong JDK) trả đúng mã cần thử; thư viện keycloak-admin-client chạy
 * thật.
 */
class KeycloakUserClientTest {

    private static final String USER_ID = "0a1b2c3d-0000-4000-8000-0000000000f1";
    private static final NameParts NAME = new NameParts("Nguyễn Văn", "An");

    private final CountDownLatch testFinished = new CountDownLatch(1);
    private ExecutorService serverThreads;
    private HttpServer server;
    private KeycloakUserClient client;

    @BeforeEach
    void setUp() throws IOException {
        serverThreads = Executors.newCachedThreadPool();
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(serverThreads);
        server.createContext("/realms/alp/protocol/openid-connect/token", exchange ->
                reply(exchange, 200, "{\"access_token\": \"token\", \"token_type\": \"Bearer\", \"expires_in\": 300}"));
        server.start();
        String serverUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        client = new KeycloakUserClient(serverUrl, "alp-admin", "secret");
    }

    @AfterEach
    void tearDown() {
        testFinished.countDown();
        client.close();
        server.stop(0);
        serverThreads.shutdownNow();
    }

    @Test
    @DisplayName("KeyCloak không nhận họ tên hoặc email (400) khi thêm, sửa: báo câu dễ hiểu, không phải lỗi hệ thống")
    void refusedDataBecomesReadableError() {
        // Chuẩn bị: đúng dạng KeyCloak trả khi họ tên có dấu ngoặc
        String refused = "{\"errors\": [{\"field\": \"firstName\","
                + " \"errorMessage\": \"error-person-name-invalid-character\", \"params\": [\"firstName\"]}]}";
        server.createContext("/admin/realms/alp/users", exchange -> {
            if (exchange.getRequestMethod().equals("GET")) {
                reply(exchange, 200, "{\"id\": \"" + USER_ID + "\", \"email\": \"an.nv@nhdemo.local\"}");
            } else {
                reply(exchange, 400, refused);
            }
        });

        // Chạy
        BusinessException onCreate = assertThrows(BusinessException.class,
                () -> client.createUser("an.nv@nhdemo.local", NAME));
        BusinessException onUpdate = assertThrows(BusinessException.class,
                () -> client.updateUser(USER_ID, "an.nv@nhdemo.local", NAME));

        // Kiểm tra kết quả
        String message = "KeyCloak không nhận họ tên hoặc email này. Vui lòng bỏ các ký tự đặc biệt rồi thử lại.";
        assertEquals(HttpStatus.BAD_REQUEST, onCreate.getStatus());
        assertEquals(message, onCreate.getMessage());
        assertEquals(HttpStatus.BAD_REQUEST, onUpdate.getStatus());
        assertEquals(message, onUpdate.getMessage());
    }

    @Test
    @DisplayName("KeyCloak tạo được user: trả id lấy từ header Location; email đã có tài khoản thì 409")
    void createdUserReturnsId() {
        // Chuẩn bị: lần đầu tạo được, lần sau báo trùng
        CountDownLatch created = new CountDownLatch(1);
        server.createContext("/admin/realms/alp/users", exchange -> {
            if (created.getCount() == 0) {
                reply(exchange, 409, "{\"errorMessage\": \"User exists with same email\"}");
                return;
            }
            created.countDown();
            exchange.getResponseHeaders().add("Location", "http://127.0.0.1/admin/realms/alp/users/" + USER_ID);
            reply(exchange, 201, "");
        });

        // Chạy, kiểm tra kết quả
        assertEquals(USER_ID, client.createUser("an.nv@nhdemo.local", NAME));
        BusinessException duplicate = assertThrows(BusinessException.class,
                () -> client.createUser("an.nv@nhdemo.local", NAME));
        assertEquals(HttpStatus.CONFLICT, duplicate.getStatus());
    }

    @Test
    @DisplayName("KeyCloak nhận kết nối rồi im lặng: báo lỗi sau vài giây, không chờ mãi")
    void silentKeycloakIsReportedQuickly() {
        // Chuẩn bị: máy chủ không trả lời cho tới khi test xong
        server.createContext("/realms/alp", exchange -> {
            waitUntilTestFinishes();
            exchange.close();
        });

        // Chạy, kiểm tra kết quả
        assertTimeoutPreemptively(Duration.ofSeconds(6),
                () -> assertThrows(ProcessingException.class, () -> client.checkAvailable()));
    }

    @Test
    @DisplayName("KeyCloak trả lời được thì qua bước kiểm; đang khởi động (503) hoặc đã tắt thì báo lỗi")
    void availabilityCheckReadsRealm() {
        // Chuẩn bị
        CountDownLatch starting = new CountDownLatch(1);
        server.createContext("/realms/alp", exchange ->
                reply(exchange, starting.getCount() == 0 ? 200 : 503, "{\"realm\": \"alp\"}"));

        // Chạy, kiểm tra kết quả
        assertThrows(ProcessingException.class, () -> client.checkAvailable());
        starting.countDown();
        client.checkAvailable();
        server.stop(0);
        assertThrows(ProcessingException.class, () -> client.checkAvailable());
    }

    private void waitUntilTestFinishes() {
        try {
            testFinished.await();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private static void reply(HttpExchange exchange, int status, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }
}
