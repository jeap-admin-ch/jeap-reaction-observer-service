-- The count queries of the MCP tools read the daily aggregates of a set of reactions within a range of days, and the
-- first and last aggregated day. The existing indexes are by component.
CREATE INDEX observed_reactions_aggregated_reaction_date ON observed_reactions_aggregated (reaction_fk, date);
CREATE INDEX observed_reactions_aggregated_date ON observed_reactions_aggregated (date);
