# MT context buffer benchmark

Date: 2026-06-08 12:31:20
Source artifact: `benchmark\results\streaming_asr_android_300x2_padding_20260606_114952`

## Scope

- Compares raw ASR final MT signals against the rule-based MT context buffer.
- Uses all available Android streaming transcript logs: 300 EN + 300 VI samples when present.
- Buffer config: minWords=7, maxContextMs=10000.
- This benchmark measures sentence/context quality before MT, not MT model translation quality.

## Top-level result

| Mode | Segments | Avg seg/sample | Avg words | Weak ending | Short segment | Grouped | Avg added wait ms | P95 added wait ms |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Raw ASR final | 1249 | 2.2545 | 9.7134 | 93 (7.4%) | 295 (23.6%) | - | - | - |
| Buffered MT context | 1021 | 1.8430 | 11.8825 | 53 (5.2%) | 104 (10.2%) | 209 (20.5%) | 4162.0048 | 6000 |

## Improvement summary

- Weak-ending rate changed from 7.4% to 5.2% (30.3% relative reduction).
- Short-segment rate changed from 23.6% to 10.2% (56.9% relative reduction).
- Buffered output grouped 209 MT inputs from multiple ASR final segments.
- Average added context wait for grouped outputs: 4162.0048 ms; p95: 6000 ms.

## Per-language result

### EN

| Mode | Segments | Avg seg/sample | Avg words | Median words | P95 words | Weak ending | Short segment | Grouped | Reasons |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Raw | 454 | 1.7874 | 10.2137 | 10.0000 | 20 | 47 (10.4%) | 100 (22.0%) | - | - |
| Buffered | 401 | 1.5787 | 11.5636 | 11 | 22 | 33 (8.2%) | 58 (14.5%) | 48 (12.0%) | {"ReadyContext": 284, "UserStop": 107, "MaxDuration": 10} |

### VI

| Mode | Segments | Avg seg/sample | Avg words | Median words | P95 words | Weak ending | Short segment | Grouped | Reasons |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Raw | 795 | 2.6500 | 9.4277 | 9 | 19 | 46 (5.8%) | 195 (24.5%) | - | - |
| Buffered | 620 | 2.0667 | 12.0887 | 11.0000 | 21 | 20 (3.2%) | 46 (7.4%) | 161 (26.0%) | {"ReadyContext": 511, "UserStop": 87, "MaxDuration": 22} |

## Output files

- `benchmark\results\mt_context_buffer_300x2_20260608_mw7_max10000\raw_mt_segments.csv`
- `benchmark\results\mt_context_buffer_300x2_20260608_mw7_max10000\buffered_mt_segments.csv`
- `benchmark\results\mt_context_buffer_300x2_20260608_mw7_max10000\metrics.json`

## Interpretation

- A useful buffer should reduce weak endings and very short MT inputs while keeping added wait bounded.
- Grouped outputs are the clearest evidence that context previously split across ASR final segments is now sent to MT together.
- If weak-ending or short-segment rates remain high, tune minWords, weak-ending dictionaries, or maxContextMs and rerun this same benchmark.
