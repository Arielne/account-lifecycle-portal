package io.github.arielne.alp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Nginx phải hỏi lại địa chỉ của container backend trong lúc chạy (docker/nginx/default.conf). proxy_pass ghi thẳng
 * backend:8081 thì Nginx chỉ hỏi một lần lúc khởi động: tạo lại backend có địa chỉ khác thì mọi API trả 502.
 */
class NginxBackendAddressTest {

    // Maven chạy test ở thư mục backend/, cấu hình Nginx nằm ở gốc repo.
    private static final Path NGINX_CONFIG = Path.of("..", "docker", "nginx", "default.conf");

    @Test
    @DisplayName("Mọi proxy_pass đi qua upstream backend, upstream đó hỏi lại địa chỉ")
    void everyProxyUsesResolvedUpstream() throws IOException {
        // Chạy
        List<String> lines = Files.readAllLines(NGINX_CONFIG).stream().map(String::trim).toList();
        List<String> proxies = lines.stream().filter(line -> line.startsWith("proxy_pass ")).toList();

        // Kiểm tra kết quả
        assertTrue(lines.contains("server backend:8081 resolve;"));
        assertFalse(proxies.isEmpty());
        for (String proxy : proxies) {
            assertEquals("proxy_pass http://backend;", proxy);
        }
    }
}
