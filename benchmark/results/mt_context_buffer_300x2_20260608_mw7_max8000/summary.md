# MT context buffer benchmark

Date: 2026-06-08 12:31:18
Source artifact: `benchmark\results\streaming_asr_android_300x2_padding_20260606_114952`

## Scope

- Compares raw ASR final MT signals against the rule-based MT context buffer.
- Uses all available Android streaming transcript logs: 300 EN + 300 VI samples when present.
- Buffer config: minWords=7, maxContextMs=8000.
- This benchmark measures sentence/context quality before MT, not MT model translation quality.

## Top-level result

| Mode | Segments | Avg seg/sample | Avg words | Weak ending | Short segment | Grouped | Avg added wait ms | P95 added wait ms |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Raw ASR final | 1249 | 2.2545 | 9.7134 | 93 (7.4%) | 295 (23.6%) | - | - | - |
| Buffered MT context | 1025 | 1.8502 | 11.8361 | 55 (5.4%) | 105 (10.2%) | 211 (20.6%) | 4038.1327 | 6000 |

## Improvement summary

- Weak-ending rate changed from 7.4% to 5.4% (27.9% relative reduction).
- Short-segment rate changed from 23.6% to 10.2% (56.6% relative reduction).
- Buffered output grouped 211 MT inputs from multiple ASR final segments.
- Average added context wait for grouped outputs: 4038.1327 ms; p95: 6000 ms.

## Per-language result

### EN

| Mode | Segments | Avg seg/sample | Avg words | Median words | P95 words | Weak ending | Short segment | Grouped | Reasons |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Raw | 454 | 1.7874 | 10.2137 | 10.0000 | 20 | 47 (10.4%) | 100 (22.0%) | - | - |
| Buffered | 404 | 1.5906 | 11.4777 | 11.0000 | 22 | 34 (8.4%) | 59 (14.6%) | 48 (11.9%) | {"ReadyContext": 266, "MaxDuration": 31, "UserStop": 107} |

### VI

| Mode | Segments | Avg seg/sample | Avg words | Median words | P95 words | Weak ending | Short segment | Grouped | Reasons |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Raw | 795 | 2.6500 | 9.4277 | 9 | 19 | 46 (5.8%) | 195 (24.5%) | - | - |
| Buffered | 621 | 2.0700 | 12.0692 | 11 | 21 | 21 (3.4%) | 46 (7.4%) | 163 (26.2%) | {"ReadyContext": 478, "UserStop": 84, "MaxDuration": 59} |

## Output files

- `benchmark\results\mt_context_buffer_300x2_20260608_mw7_max8000\raw_mt_segments.csv`
- `benchmark\results\mt_context_buffer_300x2_20260608_mw7_max8000\buffered_mt_segments.csv`
- `benchmark\results\mt_context_buffer_300x2_20260608_mw7_max8000\metrics.json`

## Interpretation

- A useful buffer should reduce weak endings and very short MT inputs while keeping added wait bounded.
- Grouped outputs are the clearest evidence that context previously split across ASR final segments is now sent to MT together.
- If weak-ending or short-segment rates remain high, tune minWords, weak-ending dictionaries, or maxContextMs and rerun this same benchmark.
