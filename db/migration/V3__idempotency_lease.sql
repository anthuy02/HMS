-- =====================================================================
-- HMS – V3: lease cho bản ghi idempotency (BR-90, BR-91)
-- response_status NULL không phân biệt được "đang xử lý" và "dở dang cần
-- tiếp tục". lease_expires_at > now là đang xử lý trên MỘT instance nào đó;
-- NULL hoặc đã qua hạn là dở dang, request cùng key + cùng nội dung được
-- phép tiếp tục (RESUME_INCOMPLETE). Trạng thái nằm trong CSDL nên đúng
-- khi chạy nhiều instance backend.
-- =====================================================================
ALTER TABLE idempotency_records ADD COLUMN lease_expires_at TIMESTAMPTZ;
ALTER TABLE idempotency_records ADD COLUMN lease_token UUID;

COMMENT ON COLUMN idempotency_records.lease_token IS
    'Chủ sở hữu lease hiện tại; chỉ tiến trình giữ token mới được ghi, hoàn tất hoặc nhả lease (fencing)';

COMMENT ON COLUMN idempotency_records.lease_expires_at IS
    'Hạn lease của lần xử lý hiện tại; NULL khi đã hoàn tất hoặc bị đánh dấu dở dang (BR-91)';
