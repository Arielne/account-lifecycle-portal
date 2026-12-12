package io.github.arielne.alp.catalog;

import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.autoconfigure.cache.RedisCacheManagerBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.serializer.Jackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;

/**
 * Cache Redis của 2 danh sách danh mục theo Cache-Aside (spec admin mục 12). AccountTypeService, BranchService đọc
 * cache trước; chỗ nào làm đổi danh mục hoặc số đếm thì xóa key (bảng ở spec admin mục 12.2).
 * Key trong Redis có dạng "tên cache::khóa", ví dụ catalog:account-types::all.
 */
@Configuration
public class CatalogCacheConfig {

    public static final String ACCOUNT_TYPES = "catalog:account-types";
    public static final String BRANCHES = "catalog:branches";
    /** Mỗi cache chỉ giữ 1 giá trị là cả danh sách. Viết theo cú pháp SpEL của @Cacheable nên có dấu nháy đơn. */
    public static final String LIST_KEY = "'all'";
    /** Thay đổi không đi qua backend (sửa ở SQL Editor, chạy lại dữ liệu mẫu) chỉ làm danh sách cũ tối đa 10 phút. */
    static final Duration TIME_TO_LIVE = Duration.ofMinutes(10);

    @Bean
    RedisCacheManagerBuilderCustomizer catalogCaches(ObjectMapper objectMapper) {
        return builder -> builder
                .withCacheConfiguration(ACCOUNT_TYPES, listCache(objectMapper, AccountType.class))
                .withCacheConfiguration(BRANCHES, listCache(objectMapper, Branch.class));
    }

    /**
     * Lưu cả danh sách dạng JSON bằng ObjectMapper của Spring Boot (đã đọc, ghi được OffsetDateTime), để xem được
     * bằng redis-cli. JSON không ghi tên class, nên phải báo trước là List của class nào thì Jackson mới đọc ra lại.
     */
    private static RedisCacheConfiguration listCache(ObjectMapper objectMapper, Class<?> itemType) {
        JavaType listType = objectMapper.getTypeFactory().constructCollectionType(List.class, itemType);
        return RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(TIME_TO_LIVE)
                .disableCachingNullValues()
                .serializeValuesWith(SerializationPair.fromSerializer(
                        new Jackson2JsonRedisSerializer<>(objectMapper, listType)));
    }
}