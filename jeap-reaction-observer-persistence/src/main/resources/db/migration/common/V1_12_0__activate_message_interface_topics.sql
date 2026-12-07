-- Deploy release 13.3 to EVERY instance before this migration.
-- Hold identification writes and graph reads until all assignments and the format switch commit.
-- Changes nothing if topic identity is already active, so that stored FQNs are never prefixed twice.
-- Queue new readers and writers behind activation while existing transactions finish.
LOCK TABLE topic_identity_state IN EXCLUSIVE MODE;
SELECT enabled FROM topic_identity_state WHERE id = 1 FOR UPDATE;

INSERT INTO interface (id, type, fqn)
SELECT nextval('interface_sequence'), type, fqn FROM (
    SELECT i.type, replace(replace(coalesce(p.property_value, ''), '%', '%25'), ':', '%3A') || ':' || i.fqn AS fqn
    FROM reaction r JOIN interface i ON i.id = r.interface_id
    LEFT JOIN observation_property p ON p.reaction_trigger_fk = r.id AND p.property_key = 'topic'
    WHERE lower(i.type) IN ('event', 'command')
    UNION
    SELECT i.type, replace(replace(coalesce(p.property_value, ''), '%', '%25'), ':', '%3A') || ':' || i.fqn AS fqn
    FROM action a JOIN interface i ON i.id = a.interface_id
    LEFT JOIN observation_property p ON p.action_fk = a.id AND p.property_key = 'topic'
    WHERE lower(i.type) IN ('event', 'command')
) topics
WHERE NOT (SELECT enabled FROM topic_identity_state WHERE id = 1)
ON CONFLICT (type, fqn) DO NOTHING;

UPDATE reaction r SET interface_id = resolved.id
FROM interface original, interface resolved
WHERE original.id = r.interface_id AND lower(original.type) IN ('event', 'command')
  AND resolved.type = original.type
  AND resolved.fqn = replace(replace(coalesce((
      SELECT p.property_value FROM observation_property p
      WHERE p.reaction_trigger_fk = r.id AND p.property_key = 'topic'
  ), ''), '%', '%25'), ':', '%3A') || ':' || original.fqn
  AND r.interface_id <> resolved.id
  AND NOT (SELECT enabled FROM topic_identity_state WHERE id = 1);

UPDATE action a SET interface_id = resolved.id
FROM interface original, interface resolved
WHERE original.id = a.interface_id AND lower(original.type) IN ('event', 'command')
  AND resolved.type = original.type
  AND resolved.fqn = replace(replace(coalesce((
      SELECT p.property_value FROM observation_property p
      WHERE p.action_fk = a.id AND p.property_key = 'topic'
  ), ''), '%', '%25'), ':', '%3A') || ':' || original.fqn
  AND a.interface_id <> resolved.id
  AND NOT (SELECT enabled FROM topic_identity_state WHERE id = 1);

UPDATE topic_identity_state SET enabled = true WHERE id = 1;
