# Streaming ASR Full Android Benchmark

Runtime: Android emulator `Small_Phone(AVD) - 17`, app instrumentation test `StreamingAsrFullBenchmarkTest`.
Dataset: 100 real Hugging Face FLEURS validation WAV samples already present under `benchmark/data/hf_streaming_full` and re-manifested with reference text; 50 EN (`en_us`) + 50 VI (`vi_vn`).
Method: feed each WAV into `StreamingAsrSession` in 100 ms chunks, record partial/final events, transcript, wall latency, session inference latency, RTF, RAM, WER, CER, and per-sample transcript logs.

Artifacts:
- `streaming_asr_full_results.csv`
- `manifest_source_with_paths.csv`
- `transcripts/` per-sample streaming event logs

## Summary

| Split | Rows | Blank transcripts | Avg WER | Median WER | Avg CER | Median CER | Avg wall RTF | Avg inference RTF | Avg wall ms | Avg first event ms | Avg final events | Avg RAM MB |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| ALL | 100 | 34 (34.0%) | 0.5079 | 0.3333 | 0.4802 | 0.2980 | 0.0670 | 0.0557 | 679.5 | 194.9 | 1.7200 | 266.4 |
| EN | 50 | 34 (68.0%) | 0.7888 | 1.0000 | 0.7621 | 1.0000 | 0.0738 | 0.0594 | 647.7 | 317.0 | 0.6600 | 198.5 |
| VI | 50 | 0 (0.0%) | 0.2269 | 0.2041 | 0.1984 | 0.1670 | 0.0603 | 0.0520 | 711.3 | 155.9 | 2.7800 | 334.3 |

## Key Findings

- Execution completed for 100 rows with 0 recorded row errors.
- Blank transcript count: 34/100. EN blank transcripts: 34/50; VI blank transcripts: 0/50.
- VI streaming quality is materially better than EN on this benchmark. EN produced many zero-event/blank runs, so EN streaming is not production-ready on this dataset/config without follow-up.
- Latency is fast relative to audio duration: average inference RTF is below realtime for both languages.

## Worst WER Samples

| Language | Audio | WER | CER | Partial events | Final events | Transcript preview | Reference preview |
|---|---|---:|---:|---:|---:|---|---|
| EN | `google__fleurs__en_us__validation__1.wav` | 1.0000 | 1.0000 | 0 | 0 |  | now widely available throughout the archipelago javanese cuisine features an arr |
| EN | `google__fleurs__en_us__validation__10.wav` | 1.0000 | 1.0000 | 0 | 0 |  | as soon as you get out of the current swimming back is no more difficult than no |
| EN | `google__fleurs__en_us__validation__11.wav` | 1.0000 | 1.0000 | 0 | 0 |  | local authorities are warning residents in the vicinity of the plant to stay ind |
| EN | `google__fleurs__en_us__validation__12.wav` | 1.0000 | 1.0000 | 0 | 0 |  | however most signs are indicated only in catalan because it is established by la |
| EN | `google__fleurs__en_us__validation__17.wav` | 1.0000 | 1.0000 | 0 | 0 |  | eventually wooden wheels were replaced by iron wheels in 1767 the first full-iro |
| EN | `google__fleurs__en_us__validation__18.wav` | 1.0000 | 1.0000 | 0 | 0 |  | they are still trying to determine just how large the crash was and how the eart |
| EN | `google__fleurs__en_us__validation__19.wav` | 1.0000 | 1.0000 | 0 | 0 |  | naturalists and philosophers focused on classical texts and in particular on the |
| EN | `google__fleurs__en_us__validation__20.wav` | 1.0000 | 1.0000 | 0 | 0 |  | a satellite phone is not generally a replacement for a mobile phone as you have  |
| EN | `google__fleurs__en_us__validation__21.wav` | 1.0000 | 1.0000 | 0 | 0 |  | some reports put the official death toll at eight and official reports confirm t |
| EN | `google__fleurs__en_us__validation__22.wav` | 1.0000 | 1.0000 | 0 | 0 |  | thousands of years ago a man called aristarchus said that the solar system moved |
