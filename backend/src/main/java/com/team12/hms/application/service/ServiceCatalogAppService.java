package com.team12.hms.application.service;

import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.EntityNotFoundException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import com.hms.domain.model.ServiceCatalogItem;
import com.hms.domain.model.ServiceCategory;
import com.team12.hms.application.port.in.ServiceCatalogUseCase;
import com.team12.hms.application.port.out.ServiceCatalogPort;
import jakarta.persistence.EntityExistsException;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;

@Service
public class ServiceCatalogAppService implements ServiceCatalogUseCase {

    private final ServiceCatalogPort serviceCatalogPort;

    public ServiceCatalogAppService(ServiceCatalogPort serviceCatalogPort) {
        this.serviceCatalogPort = serviceCatalogPort;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ServiceCatalogItem> listCatalog() {
        return serviceCatalogPort.findAllOrdered();
    }

    @Override
    @Transactional
    public ServiceCatalogItem createItem(String code, String name, String category, BigDecimal unitPrice, Boolean active) {
        if (unitPrice == null) {
            throw new ValidationException(ErrorCode.INVALID_SERVICE_CHARGE, "Đơn giá dịch vụ không được để trống");
        }
        ServiceCategory parsedCategory = parseCategoryOrNull(category);
        boolean isActive = active != null ? active : true;
        ServiceCatalogItem item = ServiceCatalogItem.create(code, name, parsedCategory, unitPrice, isActive);

        if (serviceCatalogPort.existsByCodeIgnoreCase(item.getCode())) {
            throw new ConflictException(ErrorCode.DUPLICATE_ENTITY, "Mã dịch vụ đã tồn tại: " + item.getCode());
        }

        try {
            return serviceCatalogPort.create(item);
        } catch (DataIntegrityViolationException ex) {
            if (isDuplicateKey(ex)) {
                throw new ConflictException(ErrorCode.DUPLICATE_ENTITY, "Mã dịch vụ đã tồn tại: " + item.getCode());
            }
            throw ex;
        }
    }

    @Override
    @Transactional
    public ServiceCatalogItem updateItem(String code, String name, String category, BigDecimal unitPrice, Boolean active) {
        ServiceCatalogItem existing = serviceCatalogPort.findByCodeForUpdate(code)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy mục danh mục: " + code));

        if (category != null) {
            ServiceCategory requestedCategory = parseCategoryOrNull(category);
            if (requestedCategory == null || requestedCategory != existing.getCategory()) {
                throw new ValidationException(ErrorCode.INVALID_SERVICE_CHARGE,
                        "Không được thay đổi loại dịch vụ (category) của mục danh mục hiện có");
            }
        }

        String targetName = name != null ? name : existing.getName();
        BigDecimal targetUnitPrice = unitPrice != null ? unitPrice : existing.getUnitPrice();
        boolean targetActive = active != null ? active : existing.isActive();
        ServiceCatalogItem updated = ServiceCatalogItem.create(
                existing.getCode(),
                targetName,
                existing.getCategory(),
                targetUnitPrice,
                targetActive
        );
        return serviceCatalogPort.update(updated);
    }

    private static ServiceCategory parseCategoryOrNull(String category) {
        if (category == null) {
            return null;
        }
        if ("MINIBAR".equals(category)) {
            return ServiceCategory.MINIBAR;
        }
        if ("LAUNDRY".equals(category)) {
            return ServiceCategory.LAUNDRY;
        }
        return null;
    }

    private static boolean isDuplicateKey(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof EntityExistsException) {
                return true;
            }
            if (current instanceof ConstraintViolationException cve && "23505".equals(cve.getSQLState())) {
                return true;
            }
            if (current instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
