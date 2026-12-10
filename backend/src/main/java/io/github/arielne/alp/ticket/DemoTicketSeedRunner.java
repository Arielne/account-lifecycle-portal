package io.github.arielne.alp.ticket;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Tạo phiếu mẫu lúc backend khởi động ở profile demo (spec phiếu mục 14.1).
 * ApplicationRunner: Spring Boot gọi run() một lần, sau khi đã tạo xong mọi bean; lúc đó Flyway đã nạp migration và
 * dữ liệu mẫu trong db/seeds/, Camunda đã sẵn sàng.
 * @Profile("demo"): chỉ có bean này khi chạy profile demo. @ConditionalOnProperty: đặt
 * alp.demo.sample-tickets-enabled=false thì không có bean này; mặc định là có. Test tắt sẵn (DemoSeedIT chạy profile
 * demo mà không có MinIO), DemoTicketSeedIT bật lại.
 * Tạo lỗi (ví dụ chưa cấu hình Storage) thì chỉ ghi log, không ném lỗi: transaction đã hủy hết nên không còn phiếu dở
 * dang, backend vẫn chạy để demo các màn khác, lần khởi động sau thử lại.
 */
@Component
@Profile("demo")
@ConditionalOnProperty(name = "alp.demo.sample-tickets-enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class DemoTicketSeedRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoTicketSeedRunner.class);

    private final DemoTicketSeeder demoTicketSeeder;

    @Override
    public void run(ApplicationArguments arguments) {
        try {
            if (demoTicketSeeder.seedIfEmpty()) {
                log.info("Đã tạo 15 phiếu mẫu cho profile demo");
            } else {
                log.info("Database đã có phiếu nên không tạo phiếu mẫu");
            }
        } catch (RuntimeException exception) {
            log.error("Không tạo được phiếu mẫu, không phiếu nào được lưu: {}", exception.getMessage(), exception);
        }
    }
}