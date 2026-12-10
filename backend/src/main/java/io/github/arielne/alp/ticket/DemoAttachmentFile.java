package io.github.arielne.alp.ticket;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.multipart.MultipartFile;

/**
 * Một giấy tờ mẫu giả trong backend/src/main/resources/demo/giay-to/, bọc thành MultipartFile để phiếu mẫu đưa vào
 * TicketService như file người dùng tải lên ở màn Tạo phiếu (spec phiếu mục 14.1). Nhờ vậy file mẫu đi đúng đường
 * của phiếu thật: kiểm loại bằng byte đầu, lưu lên Storage với tên UUID.
 * MultipartFile là interface của Spring cho một file trong request multipart. Spring chỉ có sẵn bản cài đặt cho
 * request thật và bản cho test (MockMultipartFile, nằm trong thư viện test), nên ở đây tự cài một bản đọc từ classpath.
 * Mỗi file mẫu là mẫu đơn trống in to "DỮ LIỆU GIẢ" (QT-12).
 */
class DemoAttachmentFile implements MultipartFile {

    private static final String SAMPLE_FOLDER = "demo/giay-to/";

    private final String originalName;
    private final String contentType;
    private final byte[] content;

    private DemoAttachmentFile(String originalName, String contentType, byte[] content) {
        this.originalName = originalName;
        this.contentType = contentType;
        this.content = content;
    }

    /** File mẫu sampleName, hiện ở chi tiết phiếu đúng bằng tên đó. */
    static DemoAttachmentFile of(String sampleName) {
        return of(sampleName, sampleName);
    }

    /**
     * File mẫu sampleName nhưng hiện ở chi tiết phiếu bằng tên originalName, ví dụ ảnh CCCD "chụp lại" khi gửi lại
     * phiếu: nội dung vẫn là cùng một file mẫu giả.
     */
    static DemoAttachmentFile of(String sampleName, String originalName) {
        ClassPathResource resource = new ClassPathResource(SAMPLE_FOLDER + sampleName);
        try {
            return new DemoAttachmentFile(originalName, contentTypeOf(sampleName), resource.getContentAsByteArray());
        } catch (IOException exception) {
            throw new UncheckedIOException("Không đọc được giấy tờ mẫu " + sampleName, exception);
        }
    }

    /** Loại theo đuôi tên file, như trình duyệt gửi lên; TicketAttachmentService vẫn tự kiểm lại bằng byte đầu. */
    private static String contentTypeOf(String sampleName) {
        if (sampleName.endsWith(".pdf")) {
            return "application/pdf";
        }
        return "image/png";
    }

    /** Tên phần (part) chứa file trong request multipart, như phần "files" của POST /api/tickets. */
    @Override
    public String getName() {
        return "files";
    }

    @Override
    public String getOriginalFilename() {
        return originalName;
    }

    @Override
    public String getContentType() {
        return contentType;
    }

    @Override
    public boolean isEmpty() {
        return content.length == 0;
    }

    @Override
    public long getSize() {
        return content.length;
    }

    /** Trả bản sao để nơi gọi có sửa mảng byte cũng không làm đổi file mẫu. */
    @Override
    public byte[] getBytes() {
        return content.clone();
    }

    @Override
    public InputStream getInputStream() {
        return new ByteArrayInputStream(content);
    }

    @Override
    public void transferTo(File destination) throws IOException {
        Files.write(destination.toPath(), content);
    }
}