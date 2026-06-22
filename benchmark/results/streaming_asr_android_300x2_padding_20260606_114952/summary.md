# Streaming ASR Android 300x2 Benchmark

Runtime: Android instrumentation test `StreamingAsrFullBenchmarkTest`.
Dataset: 300 EN + 300 VI real Hugging Face samples normalized to WAV for Android.
Method: feed each WAV into `StreamingAsrSession` in 100 ms chunks; record partial/final events, transcript, latency, RTF, RAM, WER, and CER.

Artifacts:
- `streaming_asr_full_results.csv`
- `manifest_source_with_paths.csv`
- `transcripts/` per-sample streaming event logs

## Summary

| Split | Rows | Blank transcripts | Avg WER | Median WER | Avg CER | Median CER | Avg wall RTF | Avg inference RTF | Avg wall ms | Avg first event ms | Avg final events | Avg RAM MB |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| ALL | 600 | 46 (7.7%) | 0.3341 | 0.2500 | 0.2912 | 0.2019 | 0.1255 | 0.1148 | 1157.5 | 219.3 | 2.0817 | 263.6 |
| EN | 300 | 46 (15.3%) | 0.4549 | 0.4000 | 0.3913 | 0.3101 | 0.1375 | 0.1259 | 990.1 | 192.7 | 1.5133 | 195.0 |
| VI | 300 | 0 (0.0%) | 0.2134 | 0.1806 | 0.1911 | 0.1590 | 0.1135 | 0.1036 | 1324.9 | 241.7 | 2.6500 | 332.1 |

## Domain Breakdown

| Language | Domain | Rows | Blank transcripts | Avg WER | Median WER | Avg CER | Median CER | Avg inference RTF |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| EN | diverse_web_clean | 50 | 1 (2.0%) | 0.5441 | 0.5000 | 0.4197 | 0.3623 | 0.1351 |
| EN | diverse_web_dirty_hard_train | 50 | 0 (0.0%) | 0.4887 | 0.4484 | 0.3939 | 0.3504 | 0.1134 |
| EN | diverse_web_dirty_hard_validation | 50 | 11 (22.0%) | 0.7380 | 0.8333 | 0.6456 | 0.7573 | 0.1341 |
| EN | multilingual_clean_validation | 50 | 34 (68.0%) | 0.7879 | 1.0000 | 0.7616 | 1.0000 | 0.1191 |
| EN | read_speech_clean | 50 | 0 (0.0%) | 0.0709 | 0.0532 | 0.0533 | 0.0451 | 0.1270 |
| EN | read_speech_other_harder | 50 | 0 (0.0%) | 0.0997 | 0.1010 | 0.0740 | 0.0608 | 0.1269 |
| VI | multilingual_clean_validation | 300 | 0 (0.0%) | 0.2134 | 0.1806 | 0.1911 | 0.1590 | 0.1036 |

## Key Findings

- Execution rows: 600; recorded row errors: 0.
- EN blank transcripts: 46/300.
- VI blank transcripts: 0/300.

## Worst WER Samples

| Language | Audio | Domain | WER | CER | Partial events | Final events | Transcript preview | Reference preview |
|---|---|---|---:|---:|---:|---:|---|---|
| EN | `en_058_MLCommons__peoples_speech__dirty__train__16.wav` | diverse_web_dirty_hard_train | 1.2414 | 0.9587 | 34 | 3 | COMFORTABLE WITH WHAT I BELIEVE SNA COMING BACK TO WHAT YOU SAY JUST A FEW MOMEN | more comfortable coming back to the few moments ago you said you had a problem w |
| EN | `en_015_MLCommons__peoples_speech__clean__test__22.wav` | diverse_web_clean | 1.0000 | 0.8947 | 1 | 1 | IN ONE OF THE | that was pretty much it |
| EN | `en_020_MLCommons__peoples_speech__clean__test__27.wav` | diverse_web_clean | 1.0000 | 0.8889 | 1 | 1 | I WORK AM | there was a lot of work |
| EN | `en_023_MLCommons__peoples_speech__clean__test__3.wav` | diverse_web_clean | 1.0000 | 0.7368 | 2 | 1 | PAST HOUSE THE | this is a passive house |
| EN | `en_041_MLCommons__peoples_speech__clean__test__46.wav` | diverse_web_clean | 1.0000 | 0.8800 | 3 | 1 | ASKED THE CRUSHEN DON'T | now i'm gonna ask the question |
| EN | `en_046_MLCommons__peoples_speech__clean__test__6.wav` | diverse_web_clean | 1.0000 | 1.0000 | 0 | 0 |  | never mind the wood |
| EN | `en_100_MLCommons__peoples_speech__dirty__validation__0.wav` | diverse_web_dirty_hard_validation | 1.0000 | 0.9000 | 2 | 1 | SELF DE | you wanna introduce yourself shanghai with abby at telecom |
| EN | `en_106_MLCommons__peoples_speech__dirty__validation__14.wav` | diverse_web_dirty_hard_validation | 1.0000 | 0.9375 | 2 | 1 | ANYHOW | and then we have we also operate a small openstack cloud attached to the burling |
| EN | `en_108_MLCommons__peoples_speech__dirty__validation__16.wav` | diverse_web_dirty_hard_validation | 1.0000 | 0.8000 | 1 | 1 | YES | yeah that's great |
| EN | `en_109_MLCommons__peoples_speech__dirty__validation__17.wav` | diverse_web_dirty_hard_validation | 1.0000 | 0.9688 | 1 | 1 | I | we're getting all these notes down yes |
