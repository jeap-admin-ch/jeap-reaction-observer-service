-- Remove the FQN length limit for topic prefixes; keep the existing unique constraint.
ALTER TABLE interface ALTER COLUMN fqn TYPE VARCHAR;

CREATE TABLE topic_identity_state (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    enabled BOOLEAN NOT NULL
);
INSERT INTO topic_identity_state (id, enabled) VALUES (1, false);
