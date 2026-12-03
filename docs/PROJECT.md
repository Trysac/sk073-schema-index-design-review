# Project record

## Objective

Review relational schemas (DDL files) and indexes against the queries you provide: missing keys and constraints, redundant or unusable indexes, type choices. Offline, file-based

## Scope

- In scope: the public API documented in [README.md](../README.md), documented and tested.
- Out of scope: anything that needs dependencies or I/O without an accepted ADR.

## Timeline

| Date | Event |
|---|---|
| 2026 | Repository created from the factory utility template. |

## Effort metrics

Measured values only; a value that has not been measured stays "pending measurement".

| Metric | Value |
|---|---|
| Tokens (input / output) | 540296 / 254072 |
| Hours (human) | pending measurement |
| Cost (USD) | 1.6124 |

## Factory run sk073 (measured from API usage)

| Date (UTC) | Phase | Model | Batch | Input | Output | Cache write | Cache read | Cost (USD) |
|---|---|---|---|---|---|---|---|---|
| 2026-12-03 | generation | claude-sonnet-5-5 | yes | 4712 | 128000 | 0 | 8412 | 0.6451 |
| 2026-12-03 | generation | claude-sonnet-5-5 | yes | 4712 | 99624 | 0 | 8412 | 0.5033 |
| 2026-12-03 | fix-1 | claude-sonnet-5-5 | no | 8 | 1762 | 17480 | 78005 | 0.0691 |
| 2026-12-03 | fix-2 | claude-sonnet-5-5 | no | 10 | 1315 | 10747 | 84074 | 0.0484 |
| 2026-12-03 | audit | claude-sonnet-5-5 | no | 14 | 6927 | 46149 | 198691 | 0.2045 |
| 2026-12-03 | fix-3 | claude-sonnet-5-5 | no | 10 | 5244 | 27385 | 114032 | 0.1323 |
| 2026-12-03 | docs | claude-haiku-5-5 | no | 39204 | 11200 | 0 | 0 | 0.0095 |

Total: $1.6124. Prices: Anthropic list prices. Providers serve the current version of each model id, so the date tells which version answered; versions, launch stages and price sources per line are in the factory's model register (docs/MODELS.md).
