package io.github.arielne.alp.ticket;

import io.github.arielne.alp.catalog.AccountType;
import io.github.arielne.alp.catalog.AccountTypeService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * 15 phiếu mẫu cho profile demo (spec phiếu mục 14.1), để các màn phiếu, Tổng quan, chi tiết tài khoản và khách hàng
 * có dữ liệu khi demo. Chỉ tạo khi bảng ticket chưa có phiếu nào.
 * Không INSERT thẳng bảng phiếu: mọi phiếu đi qua đúng các Service mà API gọi (tạo CN-11, sửa và gửi lại CN-12, hủy
 * CN-13, duyệt CN-16, từ chối CN-17), nên có đủ lịch sử, audit, outbox, quy trình Camunda và giấy tờ trên Storage như
 * phiếu thật. Request còn được kiểm bằng Bean Validation như khi gửi tới API.
 * Service lấy người làm từ người đang đăng nhập (QT-04). Lúc khởi động không có ai đăng nhập, nên trước mỗi bước class
 * này đặt nhân viên demo (Lan, Khoa, Anh) vào SecurityContextHolder, xong thì xóa đi. Service vẫn tự kiểm QT-01, QT-03,
 * QT-04 như khi gọi từ API.
 * Nhân viên, khách hàng, tài khoản dùng ở đây là dữ liệu mẫu giả trong db/seeds/; 4 khách mới cũng là dữ liệu giả
 * (QT-12).
 */
@Component
@Profile("demo")
@RequiredArgsConstructor
public class DemoTicketSeeder {

    // keycloak_id cố định của nhân viên demo (db/seeds/R__2_nhan_vien.sql, realm KeyCloak) và role của họ.
    private static final DemoEmployee LAN = new DemoEmployee("5b30439a-4e15-42ac-bf7d-c4e8dba67784",
            List.of("MAKER"));
    private static final DemoEmployee KHOA = new DemoEmployee("f862d39b-b598-4d60-9a20-ae0c70ac22bc",
            List.of("CHECKER"));
    private static final DemoEmployee ANH = new DemoEmployee("6356f260-3832-45bc-bb17-9ce71e0a4407",
            List.of("MAKER", "CHECKER"));

    // Giấy tờ mẫu trong backend/src/main/resources/demo/giay-to/.
    private static final String CCCD_IMAGE = "cccd-2-mat.png";
    private static final String OPEN_FORM = "don-mo-tai-khoan.pdf";
    private static final String BLOCK_FORM = "don-phong-toa.pdf";
    private static final String UNBLOCK_FORM = "don-go-phong-toa.pdf";
    private static final String CLOSE_FORM = "don-dong-tai-khoan.pdf";

    // Như db/seeds/R__3: dòng in trên mọi thẻ căn cước, ngoại lệ duy nhất về tên tổ chức của QT-12.
    private static final String ID_ISSUE_PLACE = "Cục CS QLHC về TTXH";
    private static final String NEW_ACCOUNT_REASON = "Khách mới mở tài khoản thanh toán cá nhân";

    // 4 khách mới giả, đặt như db/seeds/R__3: CCCD đầu 099 (mã tỉnh không có), email đuôi nhdemo.local (QT-12).
    private static final NewCustomerRequest CUSTOMER_A = newCustomer("Lê Minh Khang", "1992-03-14", "Nam",
            "099092000031", "2023-05-20", "0900000031", "khang.le@nhdemo.local",
            "Số 93 Đường số 5, P. Tân Phú, TP. Hồ Chí Minh");
    private static final NewCustomerRequest CUSTOMER_B = newCustomer("Võ Thị Ngân", "1998-07-02", "Nữ",
            "099198000032", "2022-08-11", "0900000032", "ngan.vo@nhdemo.local",
            "Số 96 Đường số 6, P. Tân Phú, TP. Hồ Chí Minh");
    private static final NewCustomerRequest CUSTOMER_C = newCustomer("Nguyễn Hữu Phát", "1987-11-25", "Nam",
            "099087000033", "2021-12-03", "0900000033", "phat.nguyen@nhdemo.local",
            "Số 99 Đường số 7, P. Tân Phú, TP. Hồ Chí Minh");
    private static final NewCustomerRequest CUSTOMER_D = newCustomer("Trần Thị Yến", "2000-01-30", "Nữ",
            "099300000034", "2023-02-17", "0900000034", "yen.tran@nhdemo.local",
            "Số 102 Đường số 8, P. Tân Phú, TP. Hồ Chí Minh");

    private final TicketService ticketService;
    private final TicketReviewService ticketReviewService;
    private final TicketRevisionService ticketRevisionService;
    private final TicketMapper ticketMapper;
    private final AccountTypeService accountTypeService;
    private final Validator validator;

    /**
     * Tạo 15 phiếu mẫu theo thứ tự ở spec mục 14.1, cả thảy trong 1 transaction: bước nào lỗi thì không còn phiếu, hồ
     * sơ, tài khoản nào, giấy tờ vừa lưu bị xóa khỏi Storage (TicketAttachmentService), lần khởi động sau thử lại.
     * Đã có phiếu (kể cả phiếu tạo tay) thì không làm gì và trả false, để khởi động lại backend không tạo thêm.
     */
    @Transactional
    public boolean seedIfEmpty() {
        if (ticketMapper.existsAnyTicket()) {
            return false;
        }
        try {
            createApprovedTickets();
            createPendingTickets();
            createRejectedTickets();
            createCancelledTickets();
            createOwnTicketOfAnh();
        } finally {
            // Không để người đăng nhập giả ở lại trên luồng này sau khi xong.
            SecurityContextHolder.clearContext();
        }
        return true;
    }

    /** Phiếu 1–4, Khoa duyệt. Phiếu 4 bị từ chối một lần; Lan bỏ đơn cũ, thêm đơn có chữ ký rồi gửi lại. */
    private void createApprovedTickets() {
        approve(createForNewCustomer(CUSTOMER_A, "TTCN", NEW_ACCOUNT_REASON));
        approve(createForAccount(LAN, TicketType.PHONG_TOA, "1020000005",
                "Khách báo mất thẻ, đề nghị phong tỏa tạm thời"));
        approve(createForAccount(LAN, TicketType.GO_PHONG_TOA, "1020000004",
                "Khách quay lại giao dịch, đề nghị kích hoạt lại tài khoản"));
        Long closeTicketId = createForAccount(LAN, TicketType.DONG_TAI_KHOAN, "1020000012",
                "Khách đề nghị đóng tài khoản tiết kiệm không còn dùng");
        reject(closeTicketId, "Đơn đề nghị đóng tài khoản chưa có chữ ký của khách hàng");
        resubmit(closeTicketId, "Khách đề nghị đóng tài khoản tiết kiệm không còn dùng; đã bổ sung đơn có chữ ký",
                CLOSE_FORM, DemoAttachmentFile.of(CLOSE_FORM, "don-dong-tai-khoan-co-chu-ky.pdf"));
        approve(closeTicketId);
    }

    /** Phiếu 5–10, chờ Khoa duyệt. Phiếu 10 bị từ chối một lần rồi được gửi lại ("Gửi lại lần 1", D1). */
    private void createPendingTickets() {
        createForNewCustomer(CUSTOMER_B, "TKL", "Khách mới mở tài khoản nhận lương");
        createForExistingCustomer("099085000001", "TKKH",
                "Khách đã có tài khoản, mở thêm tài khoản tiết kiệm không kỳ hạn");
        createForAccount(LAN, TicketType.PHONG_TOA, "1020000009",
                "Khách nghi bị lộ mật khẩu ngân hàng điện tử, đề nghị phong tỏa");
        createForAccount(LAN, TicketType.GO_PHONG_TOA, "1020000005", "Khách đã tìm lại thẻ, đề nghị gỡ phong tỏa");
        createForAccount(LAN, TicketType.DONG_TAI_KHOAN, "1020000016",
                "Khách đã tốt nghiệp, đề nghị đóng tài khoản sinh viên");
        Long reactivateTicketId = createForAccount(LAN, TicketType.GO_PHONG_TOA, "1020000020",
                "Khách đề nghị kích hoạt lại tài khoản tiết kiệm");
        reject(reactivateTicketId, "Ảnh CCCD bị mờ, không đọc được số CCCD");
        resubmit(reactivateTicketId, "Khách đề nghị kích hoạt lại tài khoản tiết kiệm; đã chụp lại ảnh CCCD",
                CCCD_IMAGE, DemoAttachmentFile.of(CCCD_IMAGE, "cccd-2-mat-chup-lai.png"));
    }

    /** Phiếu 11–12, Khoa từ chối: nằm ở thẻ "Phiếu bị trả lại" của Lan. Phiếu 12 để demo sửa hồ sơ khách (D2). */
    private void createRejectedTickets() {
        Long closeTicketId = createForAccount(LAN, TicketType.DONG_TAI_KHOAN, "1020000013",
                "Khách đề nghị đóng tài khoản thanh toán");
        reject(closeTicketId, "Chữ ký trên đơn khác chữ ký mẫu của khách hàng");
        Long openTicketId = createForNewCustomer(CUSTOMER_C, "TTCN", NEW_ACCOUNT_REASON);
        reject(openTicketId, "Ngày cấp CCCD trên phiếu khác với ảnh CCCD đính kèm");
    }

    /**
     * Phiếu 13–14, Lan hủy. Phiếu 14 để lại hồ sơ khách chưa từng mở được tài khoản: nhập lại số CCCD đó ở màn Tạo
     * phiếu thì được báo hồ sơ cũ sẽ bị thay (D6).
     */
    private void createCancelledTickets() {
        Long blockTicketId = createForAccount(LAN, TicketType.PHONG_TOA, "1020000015",
                "Khách báo mất điện thoại, đề nghị phong tỏa");
        cancel(blockTicketId, "Khách đã tìm lại điện thoại, rút yêu cầu phong tỏa");
        Long openTicketId = createForNewCustomer(CUSTOMER_D, "TTCN", NEW_ACCOUNT_REASON);
        cancel(openTicketId, "Khách đổi ý, chưa mở tài khoản");
    }

    /**
     * Phiếu 15: Anh (giữ cả 2 role, Chi nhánh Quận 1) tạo. Không ai duyệt được: Anh là người tạo (QT-01), Quận 1 không
     * có kiểm soát viên khác, Khoa khác chi nhánh (QT-04). Để demo nút Duyệt bị khóa và dòng "Phiếu thuộc Chi nhánh
     * Quận 1" (D11).
     */
    private void createOwnTicketOfAnh() {
        createForAccount(ANH, TicketType.PHONG_TOA, "1020000023", "Khách báo mất thẻ, đề nghị phong tỏa");
    }

    /** Phiếu Phong tỏa, Gỡ phong tỏa, Đóng tài khoản cho một tài khoản đã có; trả id phiếu. */
    private Long createForAccount(DemoEmployee creator, TicketType type, String accountNumber, String reason) {
        TicketCreateRequest request = new TicketCreateRequest(type, null, null, null, accountNumber, reason, true);
        return create(creator, request);
    }

    /** Lan mở tài khoản cho khách mới; trả id phiếu. */
    private Long createForNewCustomer(NewCustomerRequest customer, String accountTypeCode, String reason) {
        TicketCreateRequest request = new TicketCreateRequest(TicketType.MO_TAI_KHOAN, null, customer,
                accountTypeId(accountTypeCode), null, reason, true);
        return create(LAN, request);
    }

    /**
     * Lan mở thêm tài khoản cho khách đã có. Id hồ sơ lấy bằng đúng bước kiểm CCCD của màn Tạo phiếu (customer-check),
     * như React gửi customerId sau bước đó.
     */
    private Long createForExistingCustomer(String cccd, String accountTypeCode, String reason) {
        CustomerCheckResult check = ticketService.checkCustomer(cccd);
        if (check.state() != CustomerCccdState.EXISTS) {
            throw new IllegalStateException("Hồ sơ khách mẫu để mở thêm tài khoản đang ở trạng thái " + check.state());
        }
        TicketCreateRequest request = new TicketCreateRequest(TicketType.MO_TAI_KHOAN, check.customerId(), null,
                accountTypeId(accountTypeCode), null, reason, true);
        return create(LAN, request);
    }

    /** Kiểm request như ở API, rồi tạo phiếu với người tạo là creator, kèm giấy tờ theo loại phiếu. */
    private Long create(DemoEmployee creator, TicketCreateRequest request) {
        requireValid(request);
        signIn(creator);
        return ticketService.create(request, attachmentsFor(request.type())).id();
    }

    private void approve(Long ticketId) {
        signIn(KHOA);
        ticketReviewService.approve(ticketId);
    }

    private void reject(Long ticketId, String reason) {
        requireValid(new TicketRejectRequest(reason));
        signIn(KHOA);
        ticketReviewService.reject(ticketId, reason);
    }

    /** Lan sửa phiếu Bị từ chối: bỏ giấy tờ tên removedName (bỏ mềm, D3), thêm addedFile, gửi lại với lý do mới. */
    private void resubmit(Long ticketId, String reason, String removedName, MultipartFile addedFile) {
        List<Long> removedAttachmentIds = List.of(activeAttachmentId(ticketId, removedName));
        TicketResubmitRequest request = new TicketResubmitRequest(null, null, reason, removedAttachmentIds, true);
        requireValid(request);
        signIn(LAN);
        ticketRevisionService.resubmit(ticketId, request, List.of(addedFile));
    }

    private void cancel(Long ticketId, String reason) {
        requireValid(new TicketCancelRequest(reason));
        signIn(LAN);
        ticketRevisionService.cancel(ticketId, reason);
    }

    /** Giấy tờ theo cột "Giấy tờ cần có" của loại phiếu (docs/01-chuc-nang.md mục 2.2). */
    private List<MultipartFile> attachmentsFor(TicketType type) {
        List<MultipartFile> files = new ArrayList<>();
        if (type == TicketType.MO_TAI_KHOAN) {
            files.add(DemoAttachmentFile.of(CCCD_IMAGE));
            files.add(DemoAttachmentFile.of(OPEN_FORM));
        } else if (type == TicketType.PHONG_TOA) {
            files.add(DemoAttachmentFile.of(BLOCK_FORM));
        } else if (type == TicketType.GO_PHONG_TOA) {
            files.add(DemoAttachmentFile.of(UNBLOCK_FORM));
            files.add(DemoAttachmentFile.of(CCCD_IMAGE));
        } else {
            files.add(DemoAttachmentFile.of(CLOSE_FORM));
        }
        return files;
    }

    /** Id của giấy tờ đang dùng có tên originalName trong phiếu; không có thì dữ liệu mẫu đã viết sai. */
    private Long activeAttachmentId(Long ticketId, String originalName) {
        for (AttachmentRow attachment : ticketMapper.findActiveAttachments(ticketId)) {
            if (attachment.getOriginalName().equals(originalName)) {
                return attachment.getId();
            }
        }
        throw new IllegalStateException("Phiếu mẫu " + ticketId + " không có giấy tờ " + originalName);
    }

    /** Id loại tài khoản theo mã trong danh mục (db/seeds/R__1_danh_muc.sql), đọc qua module catalog. */
    private Long accountTypeId(String code) {
        for (AccountType accountType : accountTypeService.findAll()) {
            if (accountType.getCode().equals(code)) {
                return accountType.getId();
            }
        }
        throw new IllegalStateException("Danh mục chưa có loại tài khoản " + code);
    }

    /**
     * Đặt nhân viên demo làm người đang đăng nhập của luồng này, như sau khi đăng nhập qua KeyCloak: tên của
     * Authentication là keycloak_id (CurrentEmployeeService đọc tên này), quyền là ROLE_<role> như KeycloakRoleMapper
     * ghi. SecurityContextHolder giữ người đăng nhập riêng cho từng luồng (ThreadLocal).
     */
    private void signIn(DemoEmployee employee) {
        List<SimpleGrantedAuthority> authorities = new ArrayList<>();
        for (String role : employee.roles()) {
            authorities.add(new SimpleGrantedAuthority("ROLE_" + role));
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(employee.keycloakId(), null, authorities));
        SecurityContextHolder.setContext(context);
    }

    /** Dữ liệu mẫu phải qua đúng các quy tắc Bean Validation như request gửi tới API (@Valid ở Controller). */
    private void requireValid(Object request) {
        Set<ConstraintViolation<Object>> violations = validator.validate(request);
        if (violations.isEmpty()) {
            return;
        }
        List<String> problems = new ArrayList<>();
        for (ConstraintViolation<Object> violation : violations) {
            problems.add(violation.getPropertyPath() + ": " + violation.getMessage());
        }
        throw new IllegalStateException("Dữ liệu phiếu mẫu sai: " + String.join("; ", problems));
    }

    /** Hồ sơ khách mới giả; ngày ghi dạng năm-tháng-ngày (1992-03-14). */
    private static NewCustomerRequest newCustomer(String fullName, String dateOfBirth, String gender, String cccd,
                                                  String idIssueDate, String phone, String email, String address) {
        return new NewCustomerRequest(fullName, LocalDate.parse(dateOfBirth), gender, cccd,
                LocalDate.parse(idIssueDate), ID_ISSUE_PLACE, phone, email, address);
    }

    /** Nhân viên demo: keycloak_id và các role trong KeyCloak (docs/02-auth.md). */
    private record DemoEmployee(String keycloakId, List<String> roles) {
    }
}