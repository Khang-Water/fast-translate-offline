# Streaming ASR Android 300x2 Benchmark

Runtime: Android instrumentation test `StreamingAsrFullBenchmarkTest`.
Dataset: 300 EN + 300 VI real Hugging Face samples normalized to WAV for Android.
Method: feed each WAV into `StreamingAsrSession` in 100 ms chunks; record partial/final events, transcript, latency, RTF, RAM, WER, and CER.

Artifacts:
- `streaming_asr_full_results.csv`
- `manifest.csv`
- `transcripts/` per-sample streaming event logs

## Summary

| Split | Rows | Blank transcripts | Avg WER | Median WER | Avg CER | Median CER | Avg wall RTF | Avg inference RTF | Avg wall ms | Avg first event ms | Avg final events | Avg RAM MB |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| ALL | 250 | 0 (0.0%) | 0.9999 | 1.0000 | 1.6063 | 1.4428 | 0.0771 | 0.0692 | 860.4 | 207.8 | 2.0320 | 199.9 |
| ZH | 250 | 0 (0.0%) | 0.9999 | 1.0000 | 1.6063 | 1.4428 | 0.0771 | 0.0692 | 860.4 | 207.8 | 2.0320 | 199.9 |

## Domain Breakdown

| Language | Domain | Rows | Blank transcripts | Avg WER | Median WER | Avg CER | Median CER | Avg inference RTF |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| ZH | multilingual_clean_validation | 250 | 0 (0.0%) | 0.9999 | 1.0000 | 1.6063 | 1.4428 | 0.0692 |

## Key Findings

- Execution rows: 250; recorded row errors: 0.
- ZH blank transcripts: 0/250.

## Worst WER Samples

| Language | Audio | Domain | WER | CER | Partial events | Final events | Transcript preview | Reference preview |
|---|---|---|---:|---:|---:|---:|---|---|
| ZH | `zh_000_google__fleurs__cmn_hans_cn__validation__0.wav` | multilingual_clean_validation | 1.0000 | 1.2500 | 27 | 3 | 络追精追酒翰往席毫 你莱杠 IFTUREOK痘宁赢屿似梦圾锡潭 UP旺 GUND NA春侠角测变烫末桌囊似控址傅荆销广览 | 报 告 警 告 称 没 有 人 能 保 证 目 前 在 伊 拉 克 采 取 的 任 何 行 动 能 够 阻 止 宗 派 战 争 不 断 增 长 的 暴 力 或  |
| ZH | `zh_001_google__fleurs__cmn_hans_cn__validation__1.wav` | multilingual_clean_validation | 1.0000 | 2.6286 | 18 | 2 | SHE桐 SE艳杯ENCE周 SE WA FROM SHAIA套ATIVE评HA疖 SE FA AN COULD译 ABOUT薇 SE段姑 SE也 SE GIE | 因 为 远 离 大 陆 哺 乳 动 物 无 法 长 途 跋 涉 而 来 使 得 巨 龟 成 为 科 隆 群 岛 主 要 的 食 草 动 物 |
| ZH | `zh_002_google__fleurs__cmn_hans_cn__validation__2.wav` | multilingual_clean_validation | 1.0000 | 1.4231 | 14 | 1 | SE右丘 G KOK鹰爽据佰界欣袋快似鹰昆 MA瓶 SE鹰夸ANT SE快惜MAN瓷 | 亚 马 逊 河 也 是 地 球 上 最 宽 的 河 流 有 些 河 段 的 宽 度 可 达 6 英 里 |
| ZH | `zh_003_google__fleurs__cmn_hans_cn__validation__3.wav` | multilingual_clean_validation | 1.0000 | 1.8000 | 7 | 1 | SE FA LET HAS烧翰往浮 NEW COMW超境肛半轻征 | 迦 南 没 有 大 森 林 所 以 木 材 非 常 昂 贵 |
| ZH | `zh_004_google__fleurs__cmn_hans_cn__validation__4.wav` | multilingual_clean_validation | 1.0000 | 1.0870 | 15 | 2 | SE茄精宽酒饭扶觉 ANT恋按朗决数弟辛护忻波展奖温 | 据 警 方 称 撞 倒 摄 影 师 的 汽 车 司 机 未 必 会 面 临 刑 事 指 控 |
| ZH | `zh_005_google__fleurs__cmn_hans_cn__validation__5.wav` | multilingual_clean_validation | 1.0000 | 1.2667 | 18 | 2 | SE元IRTURE P钢潭爽木据征盒袋脚湿席似 MA钢潭爽据木麦元贝锡瞧韶似闷响 | 游 猎 活 动 也 许 是 非 洲 最 吸 引 人 的 旅 游 活 动 也 是 许 多 游 客 行 程 中 的 亮 点 |
| ZH | `zh_006_google__fleurs__cmn_hans_cn__validation__6.wav` | multilingual_clean_validation | 1.0000 | 1.1786 | 17 | 2 | RIGHT铜芳呼似 NESS厌猴痕劳桐铜麦坑河死似翼诺娟否获淘拜未娘 | 意 大 利 语 的 发 音 相 对 容 易 因 为 大 多 数 单 词 的 发 音 与 拼 写 完 全 相 同 |
| ZH | `zh_007_google__fleurs__cmn_hans_cn__validation__7.wav` | multilingual_clean_validation | 1.0000 | 1.1333 | 19 | 2 | FACT麦源胖晕杠愿涯球灰 HEAR妃瞧互肛临艺欣软期帝申愿安悬似决辛 | 很 多 情 况 下 在 国 外 参 加 间 隔 年 课 程 可 以 实 质 上 提 升 你 回 国 升 学 的 机 会 |
| ZH | `zh_008_google__fleurs__cmn_hans_cn__validation__8.wav` | multilingual_clean_validation | 1.0000 | 1.6129 | 19 | 2 | AGAIN静赠善据绑顶阅朝 ICAL鸣绑托秀鸣赠态崇拜玫良 SE且朝ITION蹲 MAYBEANT SE土护 | 最 后 结 果 是 一 分 险 胜 比 分 为 21 比 20 结 束 了 全 黑 队 连 胜 15 场 的 局 面 |
| ZH | `zh_009_google__fleurs__cmn_hans_cn__validation__9.wav` | multilingual_clean_validation | 1.0000 | 1.8333 | 14 | 2 | AGAIN骂半 IFTURE HAS优闻换境屿迎 ARE拟奶拟组 SAID闻 FA ALLTH裤桂拐 | 最 终 木 轮 被 铁 轮 所 取 代 1767 年 第 一 条 全 铁 轨 道 问 世 |
