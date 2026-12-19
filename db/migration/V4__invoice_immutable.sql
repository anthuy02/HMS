-- BR-54: hóa đơn ISSUED bất biến; chặn mọi UPDATE và DELETE ở tầng CSDL
-- với SQLSTATE 23001 (restrict_violation).
-- V1__init_schema.sql đã tạo fn_invoice_immutable/trg_invoice_immutable với ERRCODE = 'check_violation' (23514);
-- migration này cập nhật hàm để thống nhất trả ERRCODE = 'restrict_violation' (23001) mà không sửa V1.

CREATE OR REPLACE FUNCTION fn_invoice_immutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'invoice % is ISSUED and immutable (BR-54)', OLD.invoice_id
        USING ERRCODE = 'restrict_violation', CONSTRAINT = 'trg_invoice_immutable';
END $$;

DROP TRIGGER IF EXISTS trg_invoice_immutable ON invoices;

CREATE TRIGGER trg_invoice_immutable
    BEFORE UPDATE OR DELETE ON invoices
    FOR EACH ROW EXECUTE FUNCTION fn_invoice_immutable();
