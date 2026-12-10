package io.github.arielne.alp.ticket;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * Test nhanh cho bước tạo phiếu mẫu lúc khởi động (spec phiếu mục 14.1): tạo lỗi thì chỉ ghi log, backend vẫn khởi
 * động. DemoTicketSeeder là mock; chạy thật trên database ở DemoTicketSeedIT.
 */
@ExtendWith(OutputCaptureExtension.class)
class DemoTicketSeedRunnerTest {

    private DemoTicketSeeder demoTicketSeeder;
    private DemoTicketSeedRunner runner;

    @BeforeEach
    void setUp() {
        demoTicketSeeder = mock(DemoTicketSeeder.class);
        runner = new DemoTicketSeedRunner(demoTicketSeeder);
    }

    @Test
    @DisplayName("Tạo phiếu mẫu lỗi (ví dụ chưa cấu hình Storage) thì chỉ ghi log lỗi, không ném lỗi làm dừng backend")
    void seedingErrorIsLoggedWithoutStoppingStartup(CapturedOutput output) {
        // Chuẩn bị
        when(demoTicketSeeder.seedIfEmpty()).thenThrow(new IllegalStateException("Chưa cấu hình Storage"));

        // Chạy và kiểm tra kết quả
        assertDoesNotThrow(() -> runner.run(new DefaultApplicationArguments()));
        verify(demoTicketSeeder).seedIfEmpty();
        assertTrue(output.getOut().contains("Không tạo được phiếu mẫu, không phiếu nào được lưu: Chưa cấu hình Storage"));
    }

    @Test
    @DisplayName("Database đã có phiếu thì ghi log bỏ qua, không tạo gì")
    void existingTicketsAreLoggedAsSkipped(CapturedOutput output) {
        // Chuẩn bị
        when(demoTicketSeeder.seedIfEmpty()).thenReturn(false);

        // Chạy
        runner.run(new DefaultApplicationArguments());

        // Kiểm tra kết quả
        assertTrue(output.getOut().contains("Database đã có phiếu nên không tạo phiếu mẫu"));
    }
}