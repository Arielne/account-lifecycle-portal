package io.github.arielne.alp.importbatch;

import lombok.Getter;
import lombok.Setter;

/** Số CCCD đang nằm ở dòng hợp lệ của một phiếu lô chưa xử lý xong, kèm mã phiếu đó (QT-13). */
@Getter
@Setter
public class ImportCccdHolder {

    private String cccd;
    private String ticketCode;
}
