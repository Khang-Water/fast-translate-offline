# Streaming ASR Android 300x2 Benchmark

Runtime: Android instrumentation test `StreamingAsrFullBenchmarkTest`.
Dataset: 300 EN + 300 VI real Hugging Face samples normalized to WAV for Android.
Method: feed each WAV into `StreamingAsrSession` in 100 ms chunks; record partial/final events, transcript, latency, RTF, RAM, WER, and CER.

Artifacts:
- `streaming_asr_full_results.csv`
- `manifest_source_with_paths.csv`
- `transcripts_600/` per-sample streaming event logs filtered to this CSV run

## Summary

| Split | Rows | Blank transcripts | Avg WER | Median WER | Avg CER | Median CER | Avg wall RTF | Avg inference RTF | Avg wall ms | Avg first event ms | Avg final events | Avg RAM MB |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| ALL | 600 | 54 (9.0%) | 0.3483 | 0.2500 | 0.3094 | 0.2114 | 0.1942 | 0.1777 | 1790.0 | 343.4 | 2.0467 | 258.8 |
| EN | 300 | 54 (18.0%) | 0.4830 | 0.4032 | 0.4275 | 0.3162 | 0.2306 | 0.2125 | 1707.1 | 319.4 | 1.4467 | 193.0 |
| VI | 300 | 0 (0.0%) | 0.2137 | 0.1806 | 0.1913 | 0.1597 | 0.1578 | 0.1429 | 1872.9 | 363.1 | 2.6467 | 324.6 |

## Domain Breakdown

| Language | Domain | Rows | Blank transcripts | Avg WER | Median WER | Avg CER | Median CER | Avg inference RTF |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| EN | diverse_web_clean | 50 | 3 (6.0%) | 0.5382 | 0.5000 | 0.4493 | 0.4023 | 0.1909 |
| EN | diverse_web_dirty_hard_train | 50 | 0 (0.0%) | 0.5021 | 0.4637 | 0.4088 | 0.3791 | 0.1592 |
| EN | diverse_web_dirty_hard_validation | 50 | 17 (34.0%) | 0.7414 | 0.8356 | 0.6641 | 0.7912 | 0.2232 |
| EN | multilingual_clean_validation | 50 | 34 (68.0%) | 0.7888 | 1.0000 | 0.7621 | 1.0000 | 0.2191 |
| EN | read_speech_clean | 50 | 0 (0.0%) | 0.1433 | 0.1250 | 0.1275 | 0.1280 | 0.2510 |
| EN | read_speech_other_harder | 50 | 0 (0.0%) | 0.1841 | 0.1550 | 0.1530 | 0.1381 | 0.2315 |
| VI | multilingual_clean_validation | 300 | 0 (0.0%) | 0.2137 | 0.1806 | 0.1913 | 0.1597 | 0.1429 |

## Key Findings

- Execution rows: 600; recorded row errors: 0.
- EN blank transcripts: 54/300.
- VI blank transcripts: 0/300.

## Worst WER Samples

| Language | Audio | Domain | WER | CER | Partial events | Final events | Transcript preview | Reference preview |
|---|---|---|---:|---:|---:|---:|---|---|
| EN | `en_058_MLCommons__peoples_speech__dirty__train__16.wav` | diverse_web_dirty_hard_train | 1.1379 | 0.8926 | 33 | 3 | COMFORTABLE WITH WHAT I BELIEVE SNA COMING BACK TO WHAT YOU SAY JUST A FEW MOMEN | more comfortable coming back to the few moments ago you said you had a problem w |
| EN | `en_015_MLCommons__peoples_speech__clean__test__22.wav` | diverse_web_clean | 1.0000 | 1.0000 | 0 | 0 |  | that was pretty much it |
| EN | `en_020_MLCommons__peoples_speech__clean__test__27.wav` | diverse_web_clean | 1.0000 | 1.0000 | 0 | 0 |  | there was a lot of work |
| EN | `en_023_MLCommons__peoples_speech__clean__test__3.wav` | diverse_web_clean | 1.0000 | 0.8421 | 1 | 1 | PAST | this is a passive house |
| EN | `en_046_MLCommons__peoples_speech__clean__test__6.wav` | diverse_web_clean | 1.0000 | 1.0000 | 0 | 0 |  | never mind the wood |
| EN | `en_100_MLCommons__peoples_speech__dirty__validation__0.wav` | diverse_web_dirty_hard_validation | 1.0000 | 0.9000 | 2 | 1 | SELF DE | you wanna introduce yourself shanghai with abby at telecom |
| EN | `en_106_MLCommons__peoples_speech__dirty__validation__14.wav` | diverse_web_dirty_hard_validation | 1.0000 | 0.9375 | 2 | 1 | ANYHOW | and then we have we also operate a small openstack cloud attached to the burling |
| EN | `en_108_MLCommons__peoples_speech__dirty__validation__16.wav` | diverse_web_dirty_hard_validation | 1.0000 | 1.0000 | 0 | 0 |  | yeah that's great |
| EN | `en_109_MLCommons__peoples_speech__dirty__validation__17.wav` | diverse_web_dirty_hard_validation | 1.0000 | 1.0000 | 0 | 0 |  | we're getting all these notes down yes |
| EN | `en_111_MLCommons__peoples_speech__dirty__validation__19.wav` | diverse_web_dirty_hard_validation | 1.0000 | 1.0000 | 0 | 0 |  | all right |
