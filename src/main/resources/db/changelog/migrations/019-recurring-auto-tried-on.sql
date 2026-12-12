--liquibase formatted sql
--changeset wealth:019

-- How the AUTO job claims a recurring: the day and number of its tries, the run that
-- last tried it, and the lease a worker holds while recording its owner.
ALTER TABLE recurring ADD COLUMN auto_tried_on DATE;
ALTER TABLE recurring ADD COLUMN auto_attempts INT NOT NULL DEFAULT 0;
ALTER TABLE recurring ADD COLUMN auto_run UUID;
ALTER TABLE recurring ADD COLUMN auto_claimed_until TIMESTAMPTZ;
