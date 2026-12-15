package io.github.arielne.alp.importbatch;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Lúc backend khởi động, lô còn Đang kiểm tra là lô bị ngắt giữa chừng (luồng nền chết cùng backend cũ): chuyển sang
 * Lỗi kiểm tra để người dùng tải file lên lại (spec import mục 6.5).
 * Chỉ đúng khi chạy 1 backend như compose.yaml: chạy nhiều backend thì máy vừa khởi động sẽ đánh hỏng cả lô mà máy
 * khác đang kiểm. Muốn chạy nhiều backend thì phải ghi máy nào đang kiểm lô nào.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ImportBatchRecovery implements ApplicationRunner {

    static final String INTERRUPTED = "Kiểm tra bị ngắt vì hệ thống khởi động lại, hãy tải file lên lại";

    private final ImportBatchMapper importBatchMapper;

    @Override
    public void run(ApplicationArguments args) {
        int failed = importBatchMapper.failAllChecking(INTERRUPTED);
        if (failed > 0) {
            log.warn("{} lô import đang kiểm tra bị chuyển sang Lỗi kiểm tra vì backend khởi động lại", failed);
        }
    }
}
