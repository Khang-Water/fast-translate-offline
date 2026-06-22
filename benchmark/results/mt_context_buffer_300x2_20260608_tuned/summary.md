# MT context buffer benchmark

Date: 2026-06-08 12:33:47
Source artifact: `benchmark\results\streaming_asr_android_300x2_padding_20260606_114952`

## Scope

- Compares raw ASR final MT signals against the rule-based MT context buffer.
- Uses all available Android streaming transcript logs: 300 EN + 300 VI samples when present.
- Buffer config: minWords=7, maxContextMs=8000.
- This benchmark measures sentence/context quality before MT, not MT model translation quality.

## Top-level result

| Mode | Segments | Avg seg/sample | Avg words | Weak ending | Short segment | Grouped | Avg added wait ms | P95 added wait ms |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Raw ASR final | 1249 | 2.2545 | 9.7134 | 130 (10.4%) | 295 (23.6%) | - | - | - |
| Buffered MT context | 1017 | 1.8357 | 11.9292 | 82 (8.1%) | 104 (10.2%) | 219 (21.5%) | 4055.8493 | 6000 |

## Improvement summary

- Weak-ending rate changed from 10.4% to 8.1% (22.5% relative reduction).
- Short-segment rate changed from 23.6% to 10.2% (56.7% relative reduction).
- Buffered output grouped 219 MT inputs from multiple ASR final segments.
- Average added context wait for grouped outputs: 4055.8493 ms; p95: 6000 ms.

## Per-language result

### EN

| Mode | Segments | Avg seg/sample | Avg words | Median words | P95 words | Weak ending | Short segment | Grouped | Reasons |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Raw | 454 | 1.7874 | 10.2137 | 10.0000 | 20 | 84 (18.5%) | 100 (22.0%) | - | - |
| Buffered | 396 | 1.5591 | 11.7096 | 11.0000 | 22 | 61 (15.4%) | 58 (14.6%) | 56 (14.1%) | {"ReadyContext": 232, "MaxDuration": 39, "UserStop": 125} |

### VI

| Mode | Segments | Avg seg/sample | Avg words | Median words | P95 words | Weak ending | Short segment | Grouped | Reasons |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Raw | 795 | 2.6500 | 9.4277 | 9 | 19 | 46 (5.8%) | 195 (24.5%) | - | - |
| Buffered | 621 | 2.0700 | 12.0692 | 11 | 21 | 21 (3.4%) | 46 (7.4%) | 163 (26.2%) | {"ReadyContext": 478, "UserStop": 84, "MaxDuration": 59} |

## Output files

- `benchmark\results\mt_context_buffer_300x2_20260608_tuned\raw_mt_segments.csv`
- `benchmark\results\mt_context_buffer_300x2_20260608_tuned\buffered_mt_segments.csv`
- `benchmark\results\mt_context_buffer_300x2_20260608_tuned\metrics.json`

## Interpretation

- A useful buffer should reduce weak endings and very short MT inputs while keeping added wait bounded.
- Grouped outputs are the clearest evidence that context previously split across ASR final segments is now sent to MT together.
- If weak-ending or short-segment rates remain high, tune minWords, weak-ending dictionaries, or maxContextMs and rerun this same benchmark.
