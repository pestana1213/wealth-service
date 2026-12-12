--liquibase formatted sql
--changeset wealth:018

-- Why the AUTO job could not record the occurrence at next_on. NULL otherwise.
ALTER TABLE recurring ADD COLUMN pending_reason TEXT;
