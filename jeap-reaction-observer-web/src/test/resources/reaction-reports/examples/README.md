# Example reaction reports

One report per case of the contract of `PUT /ingestion-api/reaction-reports/{reportId}`, used by the tests of the service
(`ReactionReportIngestionIT`, `ReactionReportContractIT`). Reporters copy them to check what they send against the
same cases. Each file is named after its case.

The reports carry no report id: it is in the path, a new UUID version 7 for each report, e.g.
`019ab3c4-5d6e-7f80-9a1b-2c3d4e5f6071`. The tests send each example under an id of its own.

| File | Expected answer and result |
|---|---|
| `full-reaction-with-definition.json` | `204`; the reaction is created and its count stored, the definition before the count |
| `trigger-only-with-definition.json` | `204`; the trigger-only reaction is created and its count stored |
| `action-only-with-definition.json` | `204`; the action-only reaction is created and its count stored |
| `count-of-known-reaction-without-definition.json` | `204`; the count of the reaction of `full-reaction-with-definition.json` is stored |
| `count-of-unknown-reaction-without-definition.json` | `204`; the count is skipped (`unknown_reaction`) |
| `unknown-observation-type-model-version-3.json` | `204`; stored with a generic interface |
| `invalid-entry-next-to-valid-entry.json` | `204`; the valid entry is stored, the invalid one skipped |
| `invalid-definition-of-known-reaction.json` | `204`; the known definition is unchanged, the count stored |
| `valid-definition-with-invalid-count.json` | `204`; the definition is stored, the count skipped |
| `envelope-without-timeframe.json` | `400`; nothing is stored |
| `envelope-with-unknown-schema-version.json` | `400`; nothing is stored |
| `interval-across-midnight.json` | `204`; the counts are assigned to the day of the start of the interval |

Sending a report again under the same report id does not count it twice; sending another report under the id of a
stored one is answered `409`.
