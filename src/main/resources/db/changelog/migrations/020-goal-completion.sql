--liquibase formatted sql
--changeset wealth:020

-- A goal is spent when completed_on is set. The expense is optional, because the
-- spending may already have been recorded as an ordinary movement.
ALTER TABLE goals
    ADD COLUMN completed_on DATE,
    ADD COLUMN spent_transaction_id UUID UNIQUE REFERENCES transactions(id);
ALTER TABLE goals ADD CONSTRAINT goals_spent_when_completed
    CHECK (spent_transaction_id IS NULL OR completed_on IS NOT NULL);

CREATE TABLE goal_photos (
    id         UUID PRIMARY KEY,
    goal_id    UUID NOT NULL REFERENCES goals(id) ON DELETE CASCADE,
    data       BYTEA NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX goal_photos_goal_idx ON goal_photos(goal_id);
