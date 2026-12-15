package io.github.arielne.alp.importbatch;

import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * Chạy kiểm tra một lô ở thread pool importCheckExecutor (@Async của CN-18). Gọi run thì hàm trả về ngay, việc kiểm
 * tra chạy ở luồng khác; @Async chỉ có tác dụng khi gọi qua bean này từ bean khác (Spring bọc proxy).
 */
@Component
@RequiredArgsConstructor
public class ImportCheckRunner {

    private final ImportBatchChecker importBatchChecker;

    @Async(ImportAsyncConfig.EXECUTOR)
    public void run(Long batchId) {
        importBatchChecker.check(batchId);
    }
}
