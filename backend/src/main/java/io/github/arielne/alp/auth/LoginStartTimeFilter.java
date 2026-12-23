package io.github.arielne.alp.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Instant;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Ghi giờ bắt đầu bước cuối của đăng nhập (CN-01, CN-22): lúc KeyCloak chuyển trình duyệt về
 * /login/oauth2/code/keycloak, trước khi Spring đổi code lấy token. Giờ này để ở request; đăng nhập thành công thì
 * LoginSuccessHandler chép vào session, và RevokedSessionFilter so nó với mốc thu hồi.
 * Vì sao không dùng giờ tạo session: session có từ lúc chuyển sang trang đăng nhập KeyCloak (người dùng có thể
 * ngồi ở đó vài phút), và đổi mã session sau đăng nhập vẫn giữ giờ tạo cũ, nên người đăng nhập xong sau mốc vẫn bị
 * đẩy ra thêm 1 lần. Vì sao ghi trước khi đổi code: token cấp sau giờ này, nên bắt đầu sau mốc thì token đã có role mới.
 * Không ghi thẳng vào session: đăng nhập lỗi thì session cũ (có thể đã bị thu hồi) không được nhận giờ mới.
 * Không gắn @Component, giống RevokedSessionFilter: SecurityConfig tự tạo và đặt vào chuỗi filter.
 */
public class LoginStartTimeFilter extends OncePerRequestFilter {

    /** Tên thuộc tính lưu giờ bắt đầu đăng nhập, dùng cho cả request (Instant) và session (số mili giây). */
    static final String LOGIN_STARTED_AT = "alp.loginStartedAt";

    /**
     * Giờ bắt đầu đổi code lấy token của lần đăng nhập này (LoginSuccessHandler lưu vào session).
     * Session chưa có giờ đó (đăng nhập trước khi có code này) thì dùng giờ tạo session: sớm hơn giờ đăng nhập,
     * nên chỉ có thể đẩy ra thừa, không để lọt phiên đã bị thu hồi.
     * Không có session (đăng nhập OAuth2 luôn có) thì coi như phiên vừa tạo.
     */
    static Instant loginStartedAt(HttpSession session) {
        if (session == null) {
            return Instant.now();
        }
        if (session.getAttribute(LOGIN_STARTED_AT) instanceof Long startedAtMillis) {
            return Instant.ofEpochMilli(startedAtMillis);
        }
        return Instant.ofEpochMilli(session.getCreationTime());
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/login/oauth2/code/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        request.setAttribute(LOGIN_STARTED_AT, Instant.now());
        filterChain.doFilter(request, response);
    }
}