# EN Streaming ASR Diagnosis

Source: `streaming_asr_android_300x2_20260606_101629/streaming_asr_full_results.csv`.

## Hypothesis

The EN streaming model is a LibriSpeech-trained zipformer. The benchmark result should therefore be separated into in-domain read speech and out-of-domain conversational/multilingual speech before changing runtime code.

## EN By Domain

| Domain | Rows | Blank | Blank % | Avg WER | Avg CER | Avg partial events | Avg final events | Avg first event ms |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| diverse_web_clean | 50 | 3 | 6.0% | 0.5382 | 0.4493 | 9.3400 | 1.2800 | 365.8936 |
| diverse_web_dirty_hard_train | 50 | 0 | 0.0% | 0.5021 | 0.4088 | 26.4600 | 2.9400 | 279.6600 |
| diverse_web_dirty_hard_validation | 50 | 17 | 34.0% | 0.7414 | 0.6641 | 6.5800 | 1.0400 | 378.8788 |
| multilingual_clean_validation | 50 | 34 | 68.0% | 0.7888 | 0.7621 | 6.4200 | 0.6600 | 432.5625 |
| read_speech_clean | 50 | 0 | 0.0% | 0.1433 | 0.1275 | 16.2200 | 1.4600 | 277.6400 |
| read_speech_other_harder | 50 | 0 | 0.0% | 0.1841 | 0.1530 | 11.6400 | 1.3000 | 281.9400 |

## EN By Audio Length

| Length | Rows | Blank | Blank % | Avg WER | Avg CER | Avg partial events | Avg final events | Avg first event ms |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| <2s | 25 | 13 | 52.0% | 0.8136 | 0.7860 | 1.0800 | 0.4800 | 219.5833 |
| 2-5s | 94 | 9 | 9.6% | 0.3848 | 0.3338 | 6.0638 | 0.9043 | 279.6706 |
| 5-10s | 92 | 26 | 28.3% | 0.4907 | 0.4422 | 10.5000 | 1.0978 | 307.9697 |
| 10-15s | 75 | 5 | 6.7% | 0.4972 | 0.4173 | 24.2000 | 2.5467 | 314.5000 |
| >=15s | 14 | 1 | 7.1% | 0.4257 | 0.3739 | 32.5000 | 3.2143 | 756.5385 |

## Blank EN Samples

Total blank EN samples: 54/300.
- diverse_web_clean: 3
- diverse_web_dirty_hard_validation: 17
- multilingual_clean_validation: 34

## Diagnosis

- Blank EN is not a universal pipeline failure: LibriSpeech clean/other has 0 blank samples.
- The failure concentrates in out-of-domain EN: FLEURS has 34 blanks and People Speech dirty validation has 17 blanks.
- Short audio contributes to some blanks, but it is not the whole cause because FLEURS has many medium/long blank samples too.
- Runtime speed is not the blocker: EN average inference RTF remains below realtime.
- Next useful experiment is an EN model swap or model-quality A/B benchmark, not endpoint-only tuning.
