# Example reaction reports

One report per case of the contract of `POST /api/ingestion/v1/reaction-reports`, used by the tests of the service
(`ReactionReportIngestionIT`, `ReactionReportContractIT`). Reporters copy them to check what they send against the
same cases. Each file is named after its case:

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
| `envelope-without-report-id.json` | `400`; nothing is stored |
| `envelope-with-unknown-schema-version.json` | `400`; nothing is stored |
| `interval-across-midnight.json` | `204`; the counts are assigned to the day of the start of the interval |

Sending a report again does not count it twice.
