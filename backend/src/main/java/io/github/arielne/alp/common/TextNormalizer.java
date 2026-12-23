package io.github.arielne.alp.common;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * Chuẩn hóa chữ người dùng gõ trước khi kiểm và lưu (spec phiếu, mục 7.2): bỏ khoảng trắng hai đầu, gộp nhiều
 * khoảng trắng thành một, đưa chữ có dấu về dạng Unicode NFC.
 * Vì sao cần NFC: chữ "ì" có thể là 1 ký tự (NFC) hoặc chữ "i" cộng dấu huyền tách rời (NFD), ví dụ khi dán từ file PDF.
 * Hàm tìm tên không dấu app.unaccent_vi chỉ nhận ra dạng NFC, nên tên lưu ở dạng NFD sẽ không tìm ra.
 * Dùng cho họ tên, nơi cấp, địa chỉ của khách hàng và từ khóa tìm khách.
 */
public final class TextNormalizer {

    /** Ký tự điều khiển (xuống dòng, tab, ký tự rỗng...) và 3 loại khoảng trắng không ngắt. */
    private static final Pattern SPACE_LIKE = Pattern.compile("[\\p{Cntrl}\\u00A0\\u2007\\u202F]");

    private TextNormalizer() {
    }

    /**
     * Đổi khoảng trắng không ngắt (hay có trong chữ chép từ web, Word) và ký tự điều khiển thành khoảng trắng thường.
     * Nhìn thì giống nhau nhưng trim() và \s của Java không nhận ra khoảng trắng không ngắt; ký tự rỗng thì Postgres
     * không lưu được.
     */
    public static String plainSpaces(String text) {
        return SPACE_LIKE.matcher(text).replaceAll(" ");
    }

    /** null giữ nguyên null; chuỗi chỉ có khoảng trắng thành chuỗi rỗng. */
    public static String normalize(String text) {
        if (text == null) {
            return null;
        }
        String nfcText = Normalizer.normalize(plainSpaces(text), Normalizer.Form.NFC);
        return nfcText.trim().replaceAll("\\s+", " ");
    }
}