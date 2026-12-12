package io.github.arielne.alp.common;

import org.springframework.boot.autoconfigure.cache.RedisCacheManagerBuilderCustomizer;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.interceptor.LoggingCacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Bật cache cho cả app (spec admin mục 12): method có @Cacheable đọc Redis trước, method có @CacheEvict xóa key.
 * Spring Boot tự tạo RedisCacheManager vì app đã có Redis (spring-boot-starter-data-redis, dùng cho session).
 * Tên, thời gian sống, cách lưu của từng cache đặt ở module dùng cache đó, ví dụ catalog/CatalogCacheConfig.
 */
@Configuration
@EnableCaching
public class CacheConfig implements CachingConfigurer {

    /**
     * transactionAware: @CacheEvict chạy trong transaction thì key chỉ bị xóa sau khi transaction commit; transaction
     * bị hủy thì không xóa. Xóa trước commit thì một request đọc chen vào giữa sẽ đọc dữ liệu cũ từ database rồi ghi
     * lại vào cache.
     */
    @Bean
    RedisCacheManagerBuilderCustomizer evictAfterCommit() {
        return builder -> builder.transactionAware();
    }

    /**
     * Đọc hoặc ghi cache lỗi (Redis lỗi, JSON trong Redis không đọc được) thì ghi log cảnh báo kèm lỗi, rồi chạy
     * method như khi không có cache, tức đọc database; người dùng không thấy lỗi. Mặc định Spring ném lỗi ra ngoài.
     */
    @Override
    public CacheErrorHandler errorHandler() {
        return new LoggingCacheErrorHandler(true);
    }
}