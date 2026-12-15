package io.github.arielne.alp.importbatch;

/**
 * Kết quả của lần bấm Gửi: hoặc đã tạo phiếu (submitted), hoặc có brokenRows dòng vừa thành lỗi lúc kiểm lại (I2) và
 * chưa tạo phiếu. Trả kết quả thay vì ném exception để transaction vẫn lưu việc đổi các dòng đó sang Lỗi.
 */
public record ImportSubmitResult(ImportSubmitted submitted, int brokenRows) {

    static ImportSubmitResult submitted(ImportSubmitted submitted) {
        return new ImportSubmitResult(submitted, 0);
    }

    static ImportSubmitResult broken(int brokenRows) {
        return new ImportSubmitResult(null, brokenRows);
    }
}
