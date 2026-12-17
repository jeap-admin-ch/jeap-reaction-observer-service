-- The reaction reports received over HTTP, one row per report id. The primary key makes a repetition that arrives
-- while the first attempt is still being stored wait for it, instead of storing the counts twice.
CREATE TABLE reaction_report
(
    report_id    UUID                     NOT NULL
        CONSTRAINT reaction_report_pkey PRIMARY KEY,
    component    VARCHAR(1024)            NOT NULL,
    content_hash VARCHAR(64)              NOT NULL,
    received_at  TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX reaction_report_received_at ON reaction_report (received_at);
