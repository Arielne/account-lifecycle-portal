package io.github.arielne.alp.notification;

import lombok.Getter;
import lombok.Setter;

/** Số tài khoản đã tạo của một lô theo một loại tài khoản, cho mail tổng kết (spec import I12). */
@Getter
@Setter
public class BatchMailTypeCount {

    private String name;
    private long count;
}
