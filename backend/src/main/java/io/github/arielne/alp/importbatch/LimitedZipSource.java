package io.github.arielne.alp.importbatch;

import io.github.arielne.alp.common.BusinessException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel;
import org.apache.poi.openxml4j.util.ZipFileZipEntrySource;
import org.springframework.http.HttpStatus;

/**
 * Vỏ ZIP của file .xlsx, mở ngay trong bộ nhớ (spec import mục 6.2). POI cần đọc phần nào thì phần đó mới được giải
 * nén, và số byte giải nén có giới hạn: file ZIP vài MB có thể bung ra hàng GB, đọc hết thì backend hết bộ nhớ.
 * Đếm byte thật sự đọc được, không tin cỡ ghi trong file ZIP vì số đó sửa được.
 */
final class LimitedZipSource extends ZipFileZipEntrySource {

    static final String TOO_MUCH_CONTENT =
            "File có quá nhiều nội dung ngoài danh sách khách. Hãy chép danh sách sang file mẫu mới rồi tải lên lại";
    /** Các sheet: đọc tới đâu bỏ tới đó nên được phép lớn (200.000 dòng trống có kẻ viền khoảng 60 MB). */
    static final long MAX_SHEET_BYTES = 200L * 1024 * 1024;
    /** Phần còn lại (bảng chữ dùng chung, định dạng ô...): POI giữ cả phần trong bộ nhớ. */
    static final long MAX_OTHER_BYTES = 10L * 1024 * 1024;
    private static final String SHEET_FOLDER = "xl/worksheets/";

    LimitedZipSource(byte[] content) throws IOException {
        super(ZipFile.builder().setSeekableByteChannel(new SeekableInMemoryByteChannel(content)).get());
    }

    @Override
    public InputStream getInputStream(ZipArchiveEntry entry) throws IOException {
        long maxBytes = MAX_OTHER_BYTES;
        if (entry.getName().startsWith(SHEET_FOLDER)) {
            maxBytes = MAX_SHEET_BYTES;
        }
        return new LimitedInputStream(super.getInputStream(entry), maxBytes);
    }

    /** Đếm số byte đã đọc; quá giới hạn thì 400. */
    private static final class LimitedInputStream extends FilterInputStream {

        private long remaining;

        private LimitedInputStream(InputStream source, long maxBytes) {
            super(source);
            this.remaining = maxBytes;
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value >= 0) {
                count(1);
            }
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int readBytes = super.read(buffer, offset, length);
            count(readBytes);
            return readBytes;
        }

        private void count(int readBytes) {
            if (readBytes > 0) {
                remaining -= readBytes;
            }
            if (remaining < 0) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, TOO_MUCH_CONTENT);
            }
        }
    }
}
