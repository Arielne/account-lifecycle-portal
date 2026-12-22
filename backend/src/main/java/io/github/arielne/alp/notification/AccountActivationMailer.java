package io.github.arielne.alp.notification;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Mail "Tài khoản đã được kích hoạt" gửi cho người Chờ cấp quyền vừa được gán role đầu tiên (CN-05, CN-22).
 * EmployeeEventListener gọi class này khi nhận sự kiện EMPLOYEE_ACTIVATED từ Kafka (spec phiếu mục 9.1, spec admin
 * B2); module employee không gọi thẳng notification nữa.
 * Gửi lỗi (Mailpit tắt...) thì ném lỗi ra ngoài để Spring Kafka đọc lại sự kiện và gửi lại sau, mail không bị mất.
 * Địa chỉ của nhân viên bị từ chối thì bỏ qua mail (NotificationMailSender).
 */
@Component
@RequiredArgsConstructor
public class AccountActivationMailer {

    private final NotificationMailSender mailSender;

    public void sendAccountActivated(long employeeId, String email, String fullName, String roleLabels) {
        String body = "Chào " + fullName + ",\n\n"
                + "Tài khoản của bạn trên Admin Portal của Ngân hàng Demo đã được cấp quyền: " + roleLabels + ".\n"
                + "Vui lòng đăng xuất rồi đăng nhập lại để bắt đầu làm việc.\n\n"
                + NotificationMail.SIGNATURE;
        mailSender.send(email, "Tài khoản đã được kích hoạt", body, "kích hoạt của nhân viên " + employeeId);
    }
}