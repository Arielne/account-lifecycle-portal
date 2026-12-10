package io.github.arielne.alp.ticket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.arielne.alp.common.UploadedFileType;
import java.io.UncheckedIOException;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Test nhanh cho giấy tờ mẫu của phiếu mẫu (spec phiếu mục 14.1): 5 file trong resources/demo/giay-to là PDF, PNG
 * thật, qua được bước kiểm loại bằng byte đầu như file người dùng tải lên (QT-10).
 */
class DemoAttachmentFileTest {

    @Test
    @DisplayName("QT-10: 5 giấy tờ mẫu là PDF, PNG thật, qua bước kiểm byte đầu như file tải lên; mỗi file dưới 100 KB")
    void sampleFilesPassRealFileTypeCheck() {
        // Chuẩn bị
        List<String> sampleNames = List.of("cccd-2-mat.png", "don-mo-tai-khoan.pdf", "don-phong-toa.pdf",
                "don-go-phong-toa.pdf", "don-dong-tai-khoan.pdf");

        for (String sampleName : sampleNames) {
            // Chạy
            DemoAttachmentFile file = DemoAttachmentFile.of(sampleName);
            UploadedFileType type = UploadedFileType.check(file.getOriginalFilename(), file.getBytes());

            // Kiểm tra kết quả: loại đọc từ byte đầu khớp loại theo đuôi file
            assertEquals(type.getContentType(), file.getContentType(), sampleName);
            assertTrue(file.getSize() > 0 && file.getSize() < 100 * 1024, sampleName);
            assertEquals("files", file.getName());
        }
    }

    @Test
    @DisplayName("Cùng một file mẫu hiện bằng tên khác khi gửi lại phiếu; nội dung vẫn là file mẫu đó")
    void sampleFileCanUseAnotherDisplayName() {
        // Chuẩn bị
        DemoAttachmentFile original = DemoAttachmentFile.of("cccd-2-mat.png");

        // Chạy
        DemoAttachmentFile retaken = DemoAttachmentFile.of("cccd-2-mat.png", "cccd-2-mat-chup-lai.png");

        // Kiểm tra kết quả
        assertEquals("cccd-2-mat-chup-lai.png", retaken.getOriginalFilename());
        assertEquals("image/png", retaken.getContentType());
        assertEquals(original.getSize(), retaken.getSize());
    }

    @Test
    @DisplayName("Không có file mẫu thì báo lỗi nêu tên file, không trả file rỗng")
    void missingSampleFileFailsWithItsName() {
        // Chuẩn bị
        String missingName = "khong-co.pdf";

        // Chạy
        UncheckedIOException error = assertThrows(UncheckedIOException.class,
                () -> DemoAttachmentFile.of(missingName));

        // Kiểm tra kết quả
        assertEquals("Không đọc được giấy tờ mẫu khong-co.pdf", error.getMessage());
    }
}