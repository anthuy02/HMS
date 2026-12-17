-- Keep V2 accounts and inserts without profile data valid.
ALTER TABLE users
    ADD COLUMN full_name VARCHAR(100),
    ADD COLUMN email VARCHAR(254),
    ADD COLUMN phone VARCHAR(30);
