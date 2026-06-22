# MT context buffer benchmark

Date: 2026-06-08 12:34:25
Source artifact: `benchmark\results\streaming_asr_android_300x2_padding_20260606_114952`

## Scope

- Compares raw ASR final MT signals against the rule-based MT context buffer.
- Uses all available Android streaming transcript logs: 300 EN + 300 VI samples when present.
- Buffer config: minWords=7, maxContextMs=10000.
- This benchmark measures sentence/context quality before MT, not MT model translation quality.

## Top-level result

| Mode | Segments | Avg seg/sample | Avg words | Weak ending | Short segment | Grouped | Avg added wait ms | P95 added wait ms |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Raw ASR final | 1249 | 2.2545 | 9.7134 | 130 (10.4%) | 295 (23.6%) | - | - | - |
| Buffered MT context | 1013 | 1.8285 | 11.9763 | 80 (7.9%) | 103 (10.2%) | 217 (21.4%) | 4175.3180 | 6000 |

## Improvement summary

- Weak-ending rate changed from 10.4% to 7.9% (24.1% relative reduction).
- Short-segment rate changed from 23.6% to 10.2% (57.0% relative reduction).
- Buffered output grouped 217 MT inputs from multiple ASR final segments.
- Average added context wait for grouped outputs: 4175.3180 ms; p95: 6000 ms.

## Per-language result

### EN

| Mode | Segments | Avg seg/sample | Avg words | Median words | P95 words | Weak ending | Short segment | Grouped | Reasons |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Raw | 454 | 1.7874 | 10.2137 | 10.0000 | 20 | 84 (18.5%) | 100 (22.0%) | - | - |
| Buffered | 393 | 1.5472 | 11.7990 | 11 | 22 | 60 (15.3%) | 57 (14.5%) | 56 (14.2%) | {"ReadyContext": 252, "UserStop": 126, "MaxDuration": 15} |

### VI

| Mode | Segments | Avg seg/sample | Avg words | Median words | P95 words | Weak ending | Short segment | Grouped | Reasons |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Raw | 795 | 2.6500 | 9.4277 | 9 | 19 | 46 (5.8%) | 195 (24.5%) | - | - |
| Buffered | 620 | 2.0667 | 12.0887 | 11.0000 | 21 | 20 (3.2%) | 46 (7.4%) | 161 (26.0%) | {"ReadyContext": 511, "UserStop": 87, "MaxDuration": 22} |

## Output files

- `benchmark\results\mt_context_buffer_300x2_20260608_tuned_mw7_max10000\raw_mt_segments.csv`
- `benchmark\results\mt_context_buffer_300x2_20260608_tuned_mw7_max10000\buffered_mt_segments.csv`
- `benchmark\results\mt_context_buffer_300x2_20260608_tuned_mw7_max10000\metrics.json`

## Interpretation

- A useful buffer should reduce weak endings and very short MT inputs while keeping added wait bounded.
- Grouped outputs are the clearest evidence that context previously split across ASR final segments is now sent to MT together.
- If weak-ending or short-segment rates remain high, tune minWords, weak-ending dictionaries, or maxContextMs and rerun this same benchmark.
