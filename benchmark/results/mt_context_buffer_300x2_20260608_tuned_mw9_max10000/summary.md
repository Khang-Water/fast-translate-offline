# MT context buffer benchmark

Date: 2026-06-08 12:34:27
Source artifact: `benchmark\results\streaming_asr_android_300x2_padding_20260606_114952`

## Scope

- Compares raw ASR final MT signals against the rule-based MT context buffer.
- Uses all available Android streaming transcript logs: 300 EN + 300 VI samples when present.
- Buffer config: minWords=9, maxContextMs=10000.
- This benchmark measures sentence/context quality before MT, not MT model translation quality.

## Top-level result

| Mode | Segments | Avg seg/sample | Avg words | Weak ending | Short segment | Grouped | Avg added wait ms | P95 added wait ms |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Raw ASR final | 1249 | 2.2545 | 9.7134 | 130 (10.4%) | 295 (23.6%) | - | - | - |
| Buffered MT context | 958 | 1.7292 | 12.6639 | 80 (8.4%) | 96 (10.0%) | 255 (26.6%) | 4490.8392 | 7520 |

## Improvement summary

- Weak-ending rate changed from 10.4% to 8.4% (19.8% relative reduction).
- Short-segment rate changed from 23.6% to 10.0% (57.6% relative reduction).
- Buffered output grouped 255 MT inputs from multiple ASR final segments.
- Average added context wait for grouped outputs: 4490.8392 ms; p95: 7520 ms.

## Per-language result

### EN

| Mode | Segments | Avg seg/sample | Avg words | Median words | P95 words | Weak ending | Short segment | Grouped | Reasons |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Raw | 454 | 1.7874 | 10.2137 | 10.0000 | 20 | 84 (18.5%) | 100 (22.0%) | - | - |
| Buffered | 381 | 1.5000 | 12.1706 | 12 | 23 | 60 (15.7%) | 55 (14.4%) | 66 (17.3%) | {"ReadyContext": 212, "UserStop": 149, "MaxDuration": 20} |

### VI

| Mode | Segments | Avg seg/sample | Avg words | Median words | P95 words | Weak ending | Short segment | Grouped | Reasons |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Raw | 795 | 2.6500 | 9.4277 | 9 | 19 | 46 (5.8%) | 195 (24.5%) | - | - |
| Buffered | 577 | 1.9233 | 12.9896 | 13 | 22 | 20 (3.5%) | 41 (7.1%) | 189 (32.8%) | {"ReadyContext": 429, "UserStop": 109, "MaxDuration": 39} |

## Output files

- `benchmark\results\mt_context_buffer_300x2_20260608_tuned_mw9_max10000\raw_mt_segments.csv`
- `benchmark\results\mt_context_buffer_300x2_20260608_tuned_mw9_max10000\buffered_mt_segments.csv`
- `benchmark\results\mt_context_buffer_300x2_20260608_tuned_mw9_max10000\metrics.json`

## Interpretation

- A useful buffer should reduce weak endings and very short MT inputs while keeping added wait bounded.
- Grouped outputs are the clearest evidence that context previously split across ASR final segments is now sent to MT together.
- If weak-ending or short-segment rates remain high, tune minWords, weak-ending dictionaries, or maxContextMs and rerun this same benchmark.
