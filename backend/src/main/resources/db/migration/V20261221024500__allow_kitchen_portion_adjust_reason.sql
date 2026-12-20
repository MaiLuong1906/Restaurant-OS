-- Bếp chỉnh trực tiếp số phần món: ghi chi tiết cũ -> mới + lý do vào sổ phần.
ALTER TABLE dish_portion_ledger DROP CONSTRAINT IF EXISTS dish_portion_ledger_reason_check;
ALTER TABLE dish_portion_ledger ALTER COLUMN reason TYPE VARCHAR(200);
