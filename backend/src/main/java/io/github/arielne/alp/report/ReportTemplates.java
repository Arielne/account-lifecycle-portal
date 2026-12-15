package io.github.arielne.alp.report;

import java.io.IOException;
import java.io.InputStream;
import java.util.EnumMap;
import java.util.Map;
import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperReport;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * 3 mẫu PDF đã biên dịch (spec báo cáo mục 6.2, RT3). Biên dịch 1 lần lúc khởi động rồi giữ trong bộ nhớ: mẫu hỏng
 * hoặc thư viện lệch bản thì app không khởi động được, thay vì lỗi ở lần xuất đầu tiên. Jasper biên dịch bằng
 * jasperreports-jdt (trình biên dịch Eclipse) vì image chạy backend là JRE, không có javac.
 */
@Component
public class ReportTemplates {

    private final Map<ReportType, JasperReport> templates = new EnumMap<>(ReportType.class);

    public ReportTemplates() {
        for (ReportType type : ReportType.values()) {
            templates.put(type, compile(type));
        }
    }

    JasperReport get(ReportType type) {
        return templates.get(type);
    }

    private static JasperReport compile(ReportType type) {
        try (InputStream template = new ClassPathResource(type.getTemplatePath()).getInputStream()) {
            return JasperCompileManager.compileReport(template);
        } catch (IOException | JRException exception) {
            throw new IllegalStateException("Không biên dịch được mẫu PDF " + type.getTemplatePath(), exception);
        }
    }
}
