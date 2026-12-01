-- V2: indexes for paged transaction lists
--
-- Every list is read as: WHERE profile_id = ? AND date BETWEEN ? AND ? ORDER BY date DESC, id DESC LIMIT ?
-- (profile_id, date, id) lets PostgreSQL read rows already in that order (index scanned backwards)
-- and stop after one page. The old (profile_id, date) index is a prefix of it, so it is replaced.
--
-- No index for amount or name sorting or for keyword search: the rows of one user are few,
-- and an extra index would only slow down every insert.

DROP INDEX idx_incomes_profile_date;
CREATE INDEX idx_incomes_profile_date_id ON tbl_incomes (profile_id, date, id);

DROP INDEX idx_expenses_profile_date;
CREATE INDEX idx_expenses_profile_date_id ON tbl_expenses (profile_id, date, id);