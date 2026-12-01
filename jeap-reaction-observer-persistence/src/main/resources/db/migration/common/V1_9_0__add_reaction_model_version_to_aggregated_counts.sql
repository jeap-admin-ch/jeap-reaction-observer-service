-- The reaction model version of a daily count: the highest one among the counts of the day that were greater than
-- zero. Empty when the day has no such count, and for days whose model version is not known.
ALTER TABLE observed_reactions_aggregated ADD COLUMN reaction_model_version INT;

-- The single counts of a day are deleted after its aggregation, so the model version of the existing days is known
-- only where there is evidence for it: a component without a trace of a model version above 1 is taken to have counted its existing days with
-- model version 1. A trace is a reaction of the component
--   - that was last identified by a model version above 1, or
--   - that has a single count a model version above 1 reported: the single counts carry their model version, and
--     those of the current day are not deleted yet, nor those of the day before until the nightly housekeeping, or
--   - that has a trigger or an action of a type model version 1 does not observe, which is every type but event
--     and command. The library identifies such a reaction only from model version 2 on, and reactions are never
--     deleted, so it is a trace that lasts. The model version of its last identification does not have to tell: a reaction
--     stored before the service recorded the model version (V1_7_0) has a 1 until it is identified again.
-- The trace is missing where model version 2 counted without ever reporting a reaction with such a type, every
-- reaction of the component was identified last by model version 1 and no single count of a model version above 1
-- is left: these days get a 1 as well. That is accepted,
-- as it has no effect before the component reports a reaction with an HTTP request, and ends when the days leave
-- the statistics window.
-- The days of all other components stay empty rather than getting an estimate: the model version of the last
-- identification of a reaction is overwritten by every identification and does not say which model version counted.
-- Only days with a count greater than zero get the model version: the aggregation takes it from the counts greater
-- than zero from now on.
-- This applies to the existing days only. Days aggregated without a model version later on stay empty.
UPDATE observed_reactions_aggregated aggregated
SET reaction_model_version = 1
WHERE aggregated.count > 0
  AND NOT EXISTS (SELECT 1
                  FROM reaction r
                  WHERE r.component = aggregated.component
                    AND r.last_identified_by_model_version > 1)
  AND NOT EXISTS (SELECT 1
                  FROM reaction r
                           JOIN observed_reaction single_count ON single_count.reaction_fk = r.id
                  WHERE r.component = aggregated.component
                    AND single_count.reaction_model_version > 1)
  AND NOT EXISTS (SELECT 1
                  FROM reaction r
                           JOIN interface trigger_interface ON trigger_interface.id = r.interface_id
                  WHERE r.component = aggregated.component
                    AND lower(trigger_interface.type) NOT IN ('event', 'command'))
  AND NOT EXISTS (SELECT 1
                  FROM reaction r
                           JOIN action a ON a.reaction_id = r.id
                           JOIN interface action_interface ON action_interface.id = a.interface_id
                  WHERE r.component = aggregated.component
                    AND lower(action_interface.type) NOT IN ('event', 'command'));
