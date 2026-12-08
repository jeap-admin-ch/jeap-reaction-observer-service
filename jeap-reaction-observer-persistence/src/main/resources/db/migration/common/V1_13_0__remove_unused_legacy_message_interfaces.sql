-- Deploy 13.4 to every instance before this release: older versions may still write legacy FQNs.
-- Keep topic_identity_state for 13.4 instances during a rolling deployment.
DELETE FROM interface i
WHERE lower(i.type) IN ('event', 'command')
  AND strpos(i.fqn, ':') = 0
  AND NOT EXISTS (SELECT 1 FROM reaction r WHERE r.interface_id = i.id)
  AND NOT EXISTS (SELECT 1 FROM action a WHERE a.interface_id = i.id);
