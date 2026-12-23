package io.github.arielne.alp.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

/** Test nhanh cho VietnameseFullName: ghép họ tên từ token của KeyCloak, vừa cột full_name 100 ký tự. */
class VietnameseFullNameTest {

    @Test
    @DisplayName("Ghép Họ trước Tên sau; thiếu một ô thì lấy ô còn lại; thiếu cả hai thì tạm dùng email")
    void joinsFamilyNameBeforeGivenName() {
        assertEquals("Nguyễn Thị Lan", fullName("Nguyễn Thị", "Lan"));
        assertEquals("Lan", fullName(" ", "Lan"));
        assertEquals("Nguyễn Thị", fullName("Nguyễn Thị", ""));
        assertEquals("lan.nt@nhdemo.local", fullName("", ""));
    }

    @Test
    @DisplayName("Người tự đăng ký gõ họ tên quá dài: cắt còn 100 ký tự để vẫn tạo được hồ sơ, bỏ dấu cách ở cuối")
    void longNameIsCut() {
        assertEquals("a".repeat(100), fullName("a".repeat(150), "Lan"));
        // Ký tự thứ 100 là dấu cách giữa Họ và Tên
        assertEquals("a".repeat(99), fullName("a".repeat(99), "Lan"));
    }

    @Test
    @DisplayName("Đếm theo ký tự như Postgres: chữ ngoài bảng mã cơ bản chiếm 2 char của Java, không bị cắt đôi")
    void countsCodePoints() {
        String rareLetter = "𠮷";

        assertEquals(rareLetter.repeat(100), fullName(rareLetter.repeat(120), ""));
    }

    private String fullName(String familyName, String givenName) {
        OidcIdToken token = OidcIdToken.withTokenValue("id-token-value").subject("user-id")
                .claim("email", "lan.nt@nhdemo.local").claim("family_name", familyName).claim("given_name", givenName)
                .build();
        return VietnameseFullName.fromToken(new DefaultOidcUser(List.of(), token));
    }
}
