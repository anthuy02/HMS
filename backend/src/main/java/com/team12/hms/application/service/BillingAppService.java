package com.team12.hms.application.service;

import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.EntityNotFoundException;
import com.hms.domain.exception.ErrorCode;
import com.team12.hms.application.port.in.BillingUseCase;
import com.team12.hms.application.port.out.InvoicePort;
import com.team12.hms.domain.billing.Invoice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class BillingAppService implements BillingUseCase {

    private final InvoicePort invoicePort;

    public BillingAppService(InvoicePort invoicePort) {
        this.invoicePort = invoicePort;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Invoice> getAllInvoices() {
        return invoicePort.findAll();
    }

    @Override
    @Transactional(readOnly = true)
    public Invoice getById(UUID id) {
        return invoicePort.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy hóa đơn."));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Object> payInvoice(UUID invoiceId, BigDecimal paymentAmount, String idempotencyKey) {
        getById(invoiceId);
        // BR-54, G03: hóa đơn ISSUED bất biến; thanh toán chốt tại check-out.
        throw new ConflictException(
                ErrorCode.INVALID_OPERATION_STATE,
                "Hóa đơn ISSUED bất biến; thanh toán chốt tại check-out (BR-54)."
        );
    }
}
