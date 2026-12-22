package io.github.arielne.alp;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * Cổng trong compose.yaml chỉ mở cho chính máy chạy Docker (spec dựng khung mục 3): Redis, Kafka, Kafka UI, Mailpit
 * không có mật khẩu, mở cho cả mạng thì máy khác cùng Wi-Fi vào được.
 */
class ComposePortsTest {

    // Maven chạy test ở thư mục backend/, compose.yaml nằm ở gốc repo.
    private static final Path COMPOSE_FILE = Path.of("..", "compose.yaml");

    @Test
    @DisplayName("Mọi cổng trong compose.yaml đều gắn vào 127.0.0.1")
    void everyPortIsOpenToThisMachineOnly() throws IOException {
        // Chuẩn bị
        Map<String, Map<String, Object>> services = readServices();

        // Chạy
        List<String> ports = new ArrayList<>();
        for (Map.Entry<String, Map<String, Object>> service : services.entrySet()) {
            Object servicePorts = service.getValue().getOrDefault("ports", List.of());
            for (Object port : (List<?>) servicePorts) {
                ports.add(service.getKey() + " " + port);
            }
        }

        // Kiểm tra kết quả
        assertFalse(ports.isEmpty());
        for (String port : ports) {
            assertTrue(port.contains(" 127.0.0.1:"), "Cổng mở ra cả mạng: " + port);
        }
    }

    private Map<String, Map<String, Object>> readServices() throws IOException {
        try (InputStream file = Files.newInputStream(COMPOSE_FILE)) {
            Map<String, Map<String, Map<String, Object>>> compose = new Yaml().load(file);
            return compose.get("services");
        }
    }
}
