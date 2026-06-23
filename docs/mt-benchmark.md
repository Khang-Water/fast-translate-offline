# MT Benchmark

Benchmark date: 2026-06-08.

Dataset: PhoMT validation sample, 500 rows per direction.

Runtime: quantized OPUS-MT ONNX models on device-compatible ONNX Runtime.

## Scorecard

| Direction | BLEU | chrF | Mean latency | P50 | P95 | P99 |
|---|---:|---:|---:|---:|---:|---:|
| EN -> VI | 27.81 | 44.23 | 138.61 ms | 76.37 ms | 469.45 ms | 949.36 ms |
| VI -> EN | 26.05 | 48.97 | 104.79 ms | 54.71 ms | 314.28 ms | 724.00 ms |

## Reading

- Quality is fair for small offline models.
- VI -> EN is faster because English output usually needs fewer decoder steps.
- P95 latency is under 500 ms for both directions.
- Long legal/news sentences create the slow tail.

## Known Limits

- Proper names with Vietnamese diacritics can hallucinate.
- Long sentences can truncate early.
- Numbers can change in noisy long input.
- Domain terms may leak English into Vietnamese output.
- Greedy decoding favors speed over quality.

Use this benchmark as a baseline, not a product-quality claim.
