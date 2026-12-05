--liquibase formatted sql
--changeset wealth:017

-- The device that recorded a movement, from the request's X-Device-Id header, so
-- the history can say which device it came from. NULL when the request named no
-- device, as every movement recorded before this column did.
ALTER TABLE transactions ADD COLUMN device_id UUID;
