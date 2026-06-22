# MT context buffer benchmark

Date: 2026-06-08 12:31:17
Source artifact: `benchmark\results\streaming_asr_android_300x2_padding_20260606_114952`

## Scope

- Compares raw ASR final MT signals against the rule-based MT context buffer.
- Uses all available Android streaming transcript logs: 300 EN + 300 VI samples when present.
- Buffer config: minWords=5, maxContextMs=8000.
- This benchmark measures sentence/context quality before MT, not MT model translation quality.

## Top-level result

| Mode | Segments | Avg seg/sample | Avg words | Weak ending | Short segment | Grouped | Avg added wait ms | P95 added wait ms |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Raw ASR final | 1249 | 2.2545 | 9.7134 | 93 (7.4%) | 295 (23.6%) | - | - | - |
| Buffered MT context | 1079 | 1.9477 | 11.2437 | 54 (5.0%) | 114 (10.6%) | 166 (15.4%) | 3982.9880 | 6000 |

## Improvement summary

- Weak-ending rate changed from 7.4% to 5.0% (32.8% relative reduction).
- Short-segment rate changed from 23.6% to 10.6% (55.3% relative reduction).
- Buffered output grouped 166 MT inputs from multiple ASR final segments.
- Average added context wait for grouped outputs: 3982.9880 ms; p95: 6000 ms.

## Per-language result

### EN

| Mode | Segments | Avg seg/sample | Avg words | Median words | P95 words | Weak ending | Short segment | Grouped | Reasons |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Raw | 454 | 1.7874 | 10.2137 | 10.0000 | 20 | 47 (10.4%) | 100 (22.0%) | - | - |
| Buffered | 413 | 1.6260 | 11.2276 | 11 | 21 | 34 (8.2%) | 61 (14.8%) | 41 (9.9%) | {"ReadyContext": 304, "MaxDuration": 24, "UserStop": 85} |

### VI

| Mode | Segments | Avg seg/sample | Avg words | Median words | P95 words | Weak ending | Short segment | Grouped | Reasons |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Raw | 795 | 2.6500 | 9.4277 | 9 | 19 | 46 (5.8%) | 195 (24.5%) | - | - |
| Buffered | 666 | 2.2200 | 11.2538 | 10.0000 | 21 | 20 (3.0%) | 53 (8.0%) | 125 (18.8%) | {"ReadyContext": 553, "UserStop": 66, "MaxDuration": 47} |

## Output files

- `benchmark\results\mt_context_buffer_300x2_20260608_mw5_max8000\raw_mt_segments.csv`
- `benchmark\results\mt_context_buffer_300x2_20260608_mw5_max8000\buffered_mt_segments.csv`
- `benchmark\results\mt_context_buffer_300x2_20260608_mw5_max8000\metrics.json`

## Interpretation

- A useful buffer should reduce weak endings and very short MT inputs while keeping added wait bounded.
- Grouped outputs are the clearest evidence that context previously split across ASR final segments is now sent to MT together.
- If weak-ending or short-segment rates remain high, tune minWords, weak-ending dictionaries, or maxContextMs and rerun this same benchmark.
