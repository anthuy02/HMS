package com.hms.domain.exception;

/**
 * Ngoại lệ khi không tìm thấy thực thể theo định danh yêu cầu (HTTP 404, OPEN-39).
 */
public class EntityNotFoundException extends DomainException {
    // TODO(OPEN-39): Không tìm thấy đơn, phòng hoặc loại phòng theo id
    public EntityNotFoundException(String message) {
        super(ErrorCode.ENTITY_NOT_FOUND, message);
    }
}
