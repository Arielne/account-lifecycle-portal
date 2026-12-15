package io.github.arielne.alp.importbatch;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Bật @Async và tạo thread pool riêng cho kiểm tra file import (CN-18 bước 4, spec import mục 6.3, IT2): tối đa 2 lô
 * kiểm tra cùng lúc, lô sau chờ trong hàng đợi 50 lô. Hàng đợi đầy thì ThreadPoolTaskExecutor báo
 * TaskRejectedException và lô sang Lỗi kiểm tra (ImportBatchService).
 * Có bean Executor riêng thì Spring Boot không tự tạo executor mặc định nữa, nên application.yml đặt
 * spring.task.execution.mode: force để vẫn có executor mặc định cho phần còn lại của app.
 */
@Configuration
@EnableAsync
public class ImportAsyncConfig {

    public static final String EXECUTOR = "importCheckExecutor";

    @Bean(EXECUTOR)
    public ThreadPoolTaskExecutor importCheckExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("import-check-");
        return executor;
    }
}
