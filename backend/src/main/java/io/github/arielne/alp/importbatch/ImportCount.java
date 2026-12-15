package io.github.arielne.alp.importbatch;

import lombok.Getter;
import lombok.Setter;

/**
 * Một nhóm và số dòng của nhóm đó: số dòng theo kết quả (name là VALID, ERROR...) hoặc số khách theo loại tài khoản
 * (name là tên loại tài khoản, cho Nội dung lô ở trang 2.4).
 */
@Getter
@Setter
public class ImportCount {

    private String name;
    private long count;
}
