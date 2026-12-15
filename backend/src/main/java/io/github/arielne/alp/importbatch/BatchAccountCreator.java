package io.github.arielne.alp.importbatch;

import io.github.arielne.alp.ticket.workflow.TicketWorkflow;
import lombok.RequiredArgsConstructor;
import org.camunda.bpm.engine.delegate.BpmnError;
import org.camunda.bpm.engine.delegate.DelegateExecution;
import org.camunda.bpm.engine.delegate.JavaDelegate;
import org.springframework.stereotype.Component;

/**
 * Service task "Tạo cả lô" (createBatchAccounts) của quy trình duyệt phiếu; file bpmn gọi bean này theo tên
 * ${batchAccountCreator} (spec import mục 8.1 bước 2). Chạy ngay trong transaction của API duyệt.
 * Lô có dòng hỏng: ghi ghi chú và số dòng hỏng vào biến quy trình rồi ném BpmnError BATCH_ROWS_INVALID; boundary event
 * batchRowsInvalid đưa quy trình về bước sửa. Class này không có @Transactional: BpmnError đi qua một method
 * @Transactional sẽ làm Spring đánh dấu hủy cả transaction duyệt, trong khi các dòng vừa đánh dấu Đã bỏ phải được lưu.
 */
@Component("batchAccountCreator")
@RequiredArgsConstructor
public class BatchAccountCreator implements JavaDelegate {

    private final ImportBatchService importBatchService;

    @Override
    public void execute(DelegateExecution execution) {
        String ticketCode = (String) execution.getVariable(TicketWorkflow.TICKET_CODE_VARIABLE);
        BatchApprovalResult result = importBatchService.createAccountsForTicket(ticketCode);
        if (result.returned()) {
            execution.getProcessInstance().setVariable(TicketWorkflow.BATCH_RETURN_NOTE_VARIABLE, result.returnNote());
            execution.getProcessInstance().setVariable(TicketWorkflow.BATCH_RETURN_ROWS_VARIABLE,
                    result.returnedRows());
            throw new BpmnError(TicketWorkflow.BATCH_ROWS_INVALID_ERROR, "Lô có dòng hỏng");
        }
    }
}
