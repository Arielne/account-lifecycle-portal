package io.github.arielne.alp.auth;

import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * Ghép họ tên kiểu Việt từ ID token: family_name (Họ) + dấu cách + given_name (Tên), ví dụ "Nguyễn Thị Lan".
 * Không dùng claim name, vì KeyCloak ghép Tên trước Họ sau ("Lan Nguyễn Thị").
 * KeyCloak cho Họ và Tên tới 255 ký tự mỗi ô, còn cột full_name giữ 100: phần dài hơn bị cắt để người tự đăng ký vẫn
 * có hồ sơ và Admin sửa lại được. Lần đăng nhập sau cắt giống vậy nên không bị coi là đã đổi tên.
 */
public final class VietnameseFullName {

    private static final int MAX_LENGTH = 100;

    private VietnameseFullName() {
    }

    public static String fromToken(OidcUser user) {
        String fullName = joinNames(user);
        // Đếm theo ký tự như Postgres, không theo char của Java: ký tự ngoài bảng mã cơ bản chiếm 2 char.
        if (fullName == null || fullName.codePointCount(0, fullName.length()) <= MAX_LENGTH) {
            return fullName;
        }
        return fullName.substring(0, fullName.offsetByCodePoints(0, MAX_LENGTH)).trim();
    }

    private static String joinNames(OidcUser user) {
        String familyName = user.getFamilyName();
        String givenName = user.getGivenName();
        boolean hasFamilyName = familyName != null && !familyName.isBlank();
        boolean hasGivenName = givenName != null && !givenName.isBlank();
        if (hasFamilyName && hasGivenName) {
            return familyName + " " + givenName;
        }
        if (hasFamilyName) {
            return familyName;
        }
        if (hasGivenName) {
            return givenName;
        }
        // Cột full_name không được rỗng: thiếu cả Họ lẫn Tên thì tạm dùng email.
        return user.getEmail();
    }
}