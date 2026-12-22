package io.github.arielne.alp.auth;

import io.github.arielne.alp.common.BusinessException;
import io.github.arielne.alp.employee.Employee;
import io.github.arielne.alp.employee.EmployeeService;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Trả người đang đăng nhập kèm hồ sơ nhân viên cho các module nghiệp vụ (theo chiều gọi giữa các module, module nào
 * cũng được gọi auth để lấy người đang đăng nhập). Tên của Authentication là claim sub trong ID token, chính là keycloak_id.
 */
@Service
@RequiredArgsConstructor
public class CurrentEmployeeService {

    private final EmployeeService employeeService;

    /** Không có hồ sơ (bình thường không xảy ra: hồ sơ được tạo ngay khi đăng nhập) thì 403. */
    public CurrentEmployee get() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String keycloakId = authentication.getName();
        Employee employee = employeeService.findByKeycloakId(keycloakId);
        if (employee == null) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "Tài khoản chưa có hồ sơ nhân viên");
        }
        return new CurrentEmployee(employee.getId(), keycloakId, employee.getFullName(), employee.getBranchId(),
                employee.getBranchName());
    }

    /**
     * Như get(), gọi ở đầu transaction tạo phiếu: giữ hồ sơ người tạo tới khi phiếu lưu xong, để Admin không bỏ role
     * Giao dịch viên lọt vào giữa (EmployeeService.isSessionRevokedForNewTicket). Phiên vừa bị thu hồi thì 401 như
     * RevokedSessionFilter.
     */
    public CurrentEmployee getForNewTicket() {
        String keycloakId = SecurityContextHolder.getContext().getAuthentication().getName();
        if (employeeService.isSessionRevokedForNewTicket(keycloakId,
                LoginStartTimeFilter.loginStartedAt(currentSession()))) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, ApiAuthenticationEntryPoint.UNAUTHORIZED_MESSAGE);
        }
        return get();
    }

    /** Session của request đang chạy (Spring giữ request theo luồng); null khi không chạy trong một request. */
    private HttpSession currentSession() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return attributes.getRequest().getSession(false);
        }
        return null;
    }

    /**
     * Người đang đăng nhập có role này không (MAKER, CHECKER, ADMIN). Role lấy từ KeyCloak lúc đăng nhập,
     * KeycloakRoleMapper ghi thành quyền ROLE_<tên>. Dùng để tính cờ hiện nút; quyền gọi API vẫn kiểm ở SecurityConfig.
     */
    public boolean currentUserHasRole(String role) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            if (authority.getAuthority().equals("ROLE_" + role)) {
                return true;
            }
        }
        return false;
    }
}