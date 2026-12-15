package io.github.arielne.alp.report;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.JasperExportManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperPrint;
import net.sf.jasperreports.engine.data.JRBeanCollectionDataSource;
import org.springframework.stereotype.Component;

/**
 * Tạo file PDF của báo cáo bằng JasperReports (spec báo cáo mục 6.2): đổ dòng vào mẫu đã biên dịch rồi xuất PDF.
 * Dòng truyền bằng JRBeanCollectionDataSource: Jasper đọc từng trường của mẫu qua getter cùng tên (accountNumber đọc
 * qua getAccountNumber). Chữ trên PDF dùng font Be Vietnam Pro nhúng trong file (mục 7).
 */
@Component
@RequiredArgsConstructor
public class PdfReportRenderer {

    private final ReportTemplates reportTemplates;

    /** parameters là tham số của mẫu (lúc xuất, người xuất, bộ lọc, dòng tổng); mã mẫu thêm ở đây. */
    byte[] render(ReportType type, Map<String, Object> parameters, List<?> rows) {
        Map<String, Object> values = new HashMap<>(parameters);
        values.put("maMau", type.getTemplateCode());
        try {
            JasperPrint print = JasperFillManager.fillReport(reportTemplates.get(type), values,
                    new JRBeanCollectionDataSource(rows));
            return JasperExportManager.exportReportToPdf(print);
        } catch (JRException exception) {
            throw new IllegalStateException("Không tạo được file PDF của mẫu " + type.getTemplateCode(), exception);
        }
    }
}
