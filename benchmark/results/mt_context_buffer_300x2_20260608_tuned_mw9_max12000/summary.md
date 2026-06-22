# MT context buffer benchmark

Date: 2026-06-08 12:34:28
Source artifact: `benchmark\results\streaming_asr_android_300x2_padding_20260606_114952`

## Scope

- Compares raw ASR final MT signals against the rule-based MT context buffer.
- Uses all available Android streaming transcript logs: 300 EN + 300 VI samples when present.
- Buffer config: minWords=9, maxContextMs=12000.
- This benchmark measures sentence/context quality before MT, not MT model translation quality.

## Top-level result

| Mode | Segments | Avg seg/sample | Avg words | Weak ending | Short segment | Grouped | Avg added wait ms | P95 added wait ms |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Raw ASR final | 1249 | 2.2545 | 9.7134 | 130 (10.4%) | 295 (23.6%) | - | - | - |
| Buffered MT context | 955 | 1.7238 | 12.7037 | 78 (8.2%) | 95 (9.9%) | 255 (26.7%) | 4526.9961 | 7800 |

## Improvement summary

- Weak-ending rate changed from 10.4% to 8.2% (21.5% relative reduction).
- Short-segment rate changed from 23.6% to 9.9% (57.9% relative reduction).
- Buffered output grouped 255 MT inputs from multiple ASR final segments.
- Average added context wait for grouped outputs: 4526.9961 ms; p95: 7800 ms.

## Per-language result

### EN

| Mode | Segments | Avg seg/sample | Avg words | Median words | P95 words | Weak ending | Short segment | Grouped | Reasons |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Raw | 454 | 1.7874 | 10.2137 | 10.0000 | 20 | 84 (18.5%) | 100 (22.0%) | - | - |
| Buffered | 381 | 1.5000 | 12.1706 | 12 | 23 | 60 (15.7%) | 55 (14.4%) | 66 (17.3%) | {"ReadyContext": 220, "UserStop": 152, "MaxDuration": 9} |

### VI

| Mode | Segments | Avg seg/sample | Avg words | Median words | P95 words | Weak ending | Short segment | Grouped | Reasons |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Raw | 795 | 2.6500 | 9.4277 | 9 | 19 | 46 (5.8%) | 195 (24.5%) | - | - |
| Buffered | 574 | 1.9133 | 13.0575 | 13.0000 | 22 | 18 (3.1%) | 40 (7.0%) | 189 (32.9%) | {"ReadyContext": 451, "UserStop": 110, "MaxDuration": 13} |

## Output files

- `benchmark\results\mt_context_buffer_300x2_20260608_tuned_mw9_max12000\raw_mt_segments.csv`
- `benchmark\results\mt_context_buffer_300x2_20260608_tuned_mw9_max12000\buffered_mt_segments.csv`
- `benchmark\results\mt_context_buffer_300x2_20260608_tuned_mw9_max12000\metrics.json`

## Interpretation

- A useful buffer should reduce weak endings and very short MT inputs while keeping added wait bounded.
- Grouped outputs are the clearest evidence that context previously split across ASR final segments is now sent to MT together.
- If weak-ending or short-segment rates remain high, tune minWords, weak-ending dictionaries, or maxContextMs and rerun this same benchmark.
