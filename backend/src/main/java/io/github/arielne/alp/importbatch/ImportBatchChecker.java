package io.github.arielne.alp.importbatch;

import io.github.arielne.alp.common.FileStorage;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.session.ExecutorType;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Kiểm tra từng dòng của một lô (spec import mục 6.4), chạy ở luồng nền qua ImportCheckRunner: đọc lại file từ
 * Storage, kiểm mọi dòng trong bộ nhớ, ghi dòng theo khối 100 dòng (mỗi khối 1 transaction, cập nhật tiến độ cùng
 * lúc), rồi chuyển lô sang Kiểm tra xong. Lỗi bất kỳ thì lô sang Lỗi kiểm tra; log chỉ ghi mã lô, không ghi nội dung
 * dòng.
 */
@Slf4j
@Service
public class ImportBatchChecker {

    static final String CHECK_FAILED = "Không kiểm tra được file, hãy tải file lên lại";
    static final String BUSY = "Hệ thống đang bận, hãy tải file lên lại sau ít phút";
    private static final int CHUNK_SIZE = 100;

    private final ImportBatchMapper importBatchMapper;
    private final ImportFileReader fileReader;
    private final ImportRowChecker rowChecker;
    private final FileStorage fileStorage;
    private final TransactionTemplate transactionTemplate;
    /**
     * Phiên MyBatis kiểu BATCH (IT3): các câu INSERT của một khối được gom lại gửi trong ít lượt. Tạo ở đây, không
     * khai báo thành bean: bean SqlSessionTemplate thứ hai sẽ làm MyBatis bỏ phiên mặc định của mọi Mapper khác.
     * Trong một transaction chỉ dùng một kiểu phiên, nên mọi câu của khối (cả câu cập nhật tiến độ) đi qua phiên này.
     */
    private final SqlSessionTemplate batchSession;
    private final String bucket;

    public ImportBatchChecker(ImportBatchMapper importBatchMapper, ImportFileReader fileReader,
                              ImportRowChecker rowChecker, FileStorage fileStorage,
                              PlatformTransactionManager transactionManager, SqlSessionFactory sqlSessionFactory,
                              @Value("${storage.s3.import-bucket}") String bucket) {
        this.importBatchMapper = importBatchMapper;
        this.fileReader = fileReader;
        this.rowChecker = rowChecker;
        this.fileStorage = fileStorage;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.batchSession = new SqlSessionTemplate(sqlSessionFactory, ExecutorType.BATCH);
        this.bucket = bucket;
    }

    /** Kiểm một lô đang Đang kiểm tra; lô không còn ở trạng thái đó (đã bị đánh hỏng lúc khởi động) thì bỏ qua. */
    public void check(Long batchId) {
        try {
            ImportBatchRow batch = importBatchMapper.findBatch(batchId);
            if (batch == null || !ImportBatchStatus.CHECKING.name().equals(batch.getStatus())) {
                return;
            }
            byte[] content = fileStorage.read(bucket, batch.getStorageKey());
            List<ImportRowRecord> records = rowChecker.check(batchId, fileReader.readRows(content));
            writeInChunks(batchId, records);
            int validRows = 0;
            for (ImportRowRecord record : records) {
                if (ImportRowResult.VALID.name().equals(record.getResult())) {
                    validRows++;
                }
            }
            importBatchMapper.finishCheck(batchId, records.size(), validRows, records.size() - validRows);
        } catch (RuntimeException exception) {
            // Lỗi của database không chứa giá trị của dòng (logServerErrorDetail: false), nên ghi kèm lỗi được.
            log.error("Kiểm tra lô import {} bị lỗi", batchId, exception);
            importBatchMapper.failBatch(batchId, CHECK_FAILED);
        }
    }

    /**
     * Hàng đợi của thread pool đầy: lô sang Lỗi kiểm tra. Gọi sau khi transaction tải file đã commit, nên phải mở
     * transaction mới (REQUIRES_NEW), không thì câu UPDATE không được lưu.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failBusy(Long batchId) {
        importBatchMapper.failBatch(batchId, BUSY);
    }

    private void writeInChunks(Long batchId, List<ImportRowRecord> records) {
        ImportBatchMapper batchMapper = batchSession.getMapper(ImportBatchMapper.class);
        for (int start = 0; start < records.size(); start += CHUNK_SIZE) {
            List<ImportRowRecord> chunk = records.subList(start, Math.min(start + CHUNK_SIZE, records.size()));
            int checkedRows = start + chunk.size();
            transactionTemplate.executeWithoutResult(status -> {
                for (ImportRowRecord record : chunk) {
                    batchMapper.insertRow(record);
                }
                batchMapper.updateProgress(batchId, checkedRows);
                batchSession.flushStatements();
            });
        }
    }
}
