package io.github.arielne.alp.auth;

import io.github.arielne.alp.employee.EmployeeService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.oauth2.client.web.OAuth2LoginAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

/**
 * Cấu hình Spring Security cho đăng nhập, đăng xuất và phân quyền chung (CN-01 đến CN-05).
 * Mọi request đi qua chuỗi filter này trước khi tới Controller.
 * Phân quyền riêng của từng API (ví dụ duyệt phiếu cần CHECKER) thêm cùng lúc với API đó.
 */
@Configuration
@RequiredArgsConstructor
public class SecurityConfig {

    private final KeycloakRoleMapper keycloakRoleMapper;
    private final LoginSuccessHandler loginSuccessHandler;
    private final KeycloakLogoutSuccessHandler keycloakLogoutSuccessHandler;
    private final ApiAuthenticationEntryPoint apiAuthenticationEntryPoint;
    private final ApiAccessDeniedHandler apiAccessDeniedHandler;
    private final EmployeeService employeeService;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                // Ai gọi được đường dẫn nào: xem configureAccessRules ở dưới.
                .authorizeHttpRequests(this::configureAccessRules)
                // OAuth2 Login: tự có /oauth2/authorization/keycloak và /login/oauth2/code/keycloak.
                .oauth2Login(oauth2 -> oauth2
                        .userInfoEndpoint(userInfo -> userInfo.userAuthoritiesMapper(keycloakRoleMapper))
                        .successHandler(loginSuccessHandler))
                // Gọi /api khi chưa đăng nhập: trả 401 JSON, không chuyển sang trang đăng nhập.
                // Đã đăng nhập nhưng không đủ quyền: trả 403 JSON.
                .exceptionHandling(exceptions -> exceptions
                        .defaultAuthenticationEntryPointFor(
                                apiAuthenticationEntryPoint, PathPatternRequestMatcher.withDefaults().matcher("/api/**"))
                        .defaultAccessDeniedHandlerFor(
                                apiAccessDeniedHandler, PathPatternRequestMatcher.withDefaults().matcher("/api/**")))
                // Không lưu request bị chặn vì chưa đăng nhập: đăng nhập xong luôn về trang chủ (LoginSuccessHandler)
                // nên request đã lưu không dùng tới, mà mỗi lần lưu lại tạo một session mới trong Redis.
                .requestCache(cache -> cache.requestCache(new NullRequestCache()))
                // CSRF cho SPA: token trong cookie XSRF-TOKEN, React gửi lại qua header X-XSRF-TOKEN.
                .csrf(csrf -> csrf
                        .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        .csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler()))
                // POST /logout: xóa session rồi trả địa chỉ đăng xuất của KeyCloak dạng JSON.
                .logout(logout -> logout.logoutSuccessHandler(keycloakLogoutSuccessHandler))
                // Phiên bị thu hồi (bị khóa, bị bỏ role): đẩy ra trước bước kiểm quyền, để nhận 401 (phiên hết)
                // chứ không phải 403, và để role cũ còn trong session không được dùng ở bước kiểm quyền.
                .addFilterBefore(new RevokedSessionFilter(employeeService, apiAuthenticationEntryPoint),
                        AuthorizationFilter.class)
                // Ghi giờ bắt đầu đổi code lấy token, trước filter đăng nhập OAuth2 của Spring.
                .addFilterBefore(new LoginStartTimeFilter(), OAuth2LoginAuthenticationFilter.class);
        return http.build();
    }

    /**
     * Ai gọi được đường dẫn nào (QT-07). Luật xét từ trên xuống, gặp luật khớp đầu tiên thì dừng, nên luật riêng
     * của từng nhóm API phải đứng trước luật chung /api/**. Tách khỏi securityFilterChain cho hàm đó ngắn lại.
     * Kiểu tham số dài là kiểu Spring Security đưa vào khi gọi authorizeHttpRequests.
     */
    private void configureAccessRules(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry authorize) {
        authorize
                .requestMatchers("/actuator/health", "/error").permitAll()
                .requestMatchers("/api/me").authenticated()
                // Danh mục (CN-20, CN-21): mọi role đọc được để chọn và lọc ở các màn khác; chỉ ADMIN ghi.
                .requestMatchers(HttpMethod.GET, "/api/account-types/**", "/api/branches/**")
                .hasAnyRole("MAKER", "CHECKER", "ADMIN")
                .requestMatchers("/api/account-types/**", "/api/branches/**").hasRole("ADMIN")
                // Nhân viên (CN-22) và Audit log (CN-23): chỉ ADMIN, kể cả đọc.
                .requestMatchers("/api/employees/**", "/api/audit-logs/**").hasRole("ADMIN")
                // Khách hàng, tài khoản (CN-07 đến CN-10): Admin không được xem (docs/01-chuc-nang.md mục 1).
                .requestMatchers("/api/customers/**", "/api/accounts/**").hasAnyRole("MAKER", "CHECKER")
                // Phiếu (CN-11 đến CN-17, spec phiếu mục 6): duyệt, từ chối, màn Chờ duyệt chỉ CHECKER;
                // tạo, sửa, hủy và các API kiểm trước khi tạo chỉ MAKER; xem phiếu cho cả hai. Admin không vào.
                // "Người tạo", "cùng chi nhánh" kiểm trong Service vì phải đọc phiếu.
                .requestMatchers("/api/tickets/pending-review/**", "/api/tickets/*/approve",
                        "/api/tickets/*/reject").hasRole("CHECKER")
                .requestMatchers(HttpMethod.POST, "/api/tickets", "/api/tickets/customer-check",
                        "/api/tickets/*/cancel").hasRole("MAKER")
                .requestMatchers(HttpMethod.PUT, "/api/tickets/*").hasRole("MAKER")
                .requestMatchers(HttpMethod.GET, "/api/tickets/eligibility", "/api/tickets/*/edit-data")
                .hasRole("MAKER")
                .requestMatchers("/api/tickets/**").hasAnyRole("MAKER", "CHECKER")
                // Tổng quan (CN-06, spec Tổng quan mục 5): mỗi khối một API; Admin không gọi API nào của dashboard.
                .requestMatchers("/api/dashboard/pending-review").hasRole("CHECKER")
                .requestMatchers("/api/dashboard/my-tickets").hasRole("MAKER")
                .requestMatchers("/api/dashboard/**").hasAnyRole("MAKER", "CHECKER")
                // Import theo lô (CN-18, spec import mục 5): tải lên, gửi, gửi lại, file mẫu, file lỗi chỉ MAKER;
                // xem lô, dòng, file gốc cho cả hai. "Người tải lên", "lô đã gửi" kiểm trong Service. Admin không vào.
                .requestMatchers(HttpMethod.POST, "/api/imports", "/api/imports/*/submit", "/api/imports/*/resubmit")
                .hasRole("MAKER")
                .requestMatchers(HttpMethod.GET, "/api/imports/template", "/api/imports/*/error-file")
                .hasRole("MAKER")
                .requestMatchers("/api/imports/**").hasAnyRole("MAKER", "CHECKER")
                // Xuất báo cáo (CN-19, spec báo cáo mục 4): Giao dịch viên, Kiểm soát viên; Admin không vào.
                .requestMatchers("/api/reports/**").hasAnyRole("MAKER", "CHECKER")
                .requestMatchers("/api/**").hasAnyRole("MAKER", "CHECKER", "ADMIN")
                .anyRequest().authenticated();
    }
}