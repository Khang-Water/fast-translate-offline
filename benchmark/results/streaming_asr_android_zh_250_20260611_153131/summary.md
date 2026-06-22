# Streaming ASR Android Benchmark (250 ZH)

Runtime: Android instrumentation test `StreamingAsrFullBenchmarkTest`.
Dataset: 250 ZH real samples normalized to WAV for Android.
Method: feed each WAV into `StreamingAsrSession` in 100 ms chunks; record partial/final events, transcript, latency, RTF, RAM, WER, and CER.

Artifacts:
- `streaming_asr_full_results.csv`
- `manifest.csv`
- `transcripts/` per-sample streaming event logs

## Summary

| Split | Rows | Blank transcripts | Avg WER | Median WER | Avg CER | Median CER | Avg wall RTF | Avg inference RTF | Avg wall ms | Avg first event ms | Avg final events | Avg RAM MB |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| ALL | 250 | 0 (0.0%) | 0.1962 | 0.1710 | 0.1962 | 0.1710 | 0.1005 | 0.0917 | 1114.1 | 256.5 | 1.9400 | 209.3 |
| ZH | 250 | 0 (0.0%) | 0.1962 | 0.1710 | 0.1962 | 0.1710 | 0.1005 | 0.0917 | 1114.1 | 256.5 | 1.9400 | 209.3 |

## Domain Breakdown

| Language | Domain | Rows | Blank transcripts | Avg WER | Median WER | Avg CER | Median CER | Avg inference RTF |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| ZH | multilingual_clean_validation | 250 | 0 (0.0%) | 0.1962 | 0.1710 | 0.1962 | 0.1710 | 0.0917 |

## Key Findings

- Execution rows: 250; recorded row errors: 0.
- ZH blank transcripts: 0/250.

## Worst WER Samples

| Language | Audio | Domain | WER | CER | Partial events | Final events | Transcript preview | Reference preview |
|---|---|---|---:|---:|---:|---:|---|---|
| ZH | `zh_095_google__fleurs__cmn_hans_cn__validation__95.wav` | multilingual_clean_validation | 0.8235 | 0.8235 | 22 | 2 | 东非岛屿位于北东非岛屿位于北 东非岛屿位于非洲东海岸 外的印度洋上 | 东 非 岛 屿 位 于 非 洲 东 海 岸 外 的 印 度 洋 上 |
| ZH | `zh_184_google__fleurs__cmn_hans_cn__validation__184.wav` | multilingual_clean_validation | 0.6974 | 0.6974 | 28 | 3 | 一百零八堪珍馈凤那在印度教中 神神灵的五十六种不同食物 或糖果水果坚果菜品等供剐给巴巴虾羊 | 108 碟 珍 馐 奉 纳 chhappan bhog 在 印 度 教 中 chhappan bhog 指 供 奉 神 灵 的 56 种 不 同 食 物 其 中 |
| ZH | `zh_147_google__fleurs__cmn_hans_cn__validation__147.wav` | multilingual_clean_validation | 0.6944 | 0.6944 | 14 | 2 | 先睡鄂的主要机器地 二十楼梗浩普顿北部的河口 | 咸 水 鳄 的 主 要 栖 息 地 并 非 海 洋 而 是 罗 克 汉 普 顿 rockhampton 北 部 的 河 口 |
| ZH | `zh_075_google__fleurs__cmn_hans_cn__validation__75.wav` | multilingual_clean_validation | 0.6842 | 0.6842 | 38 | 3 | 一百零八堤珍献凤娜在印度教 中 擦跑不好个只够风神灵的五十六种 其中包括糖果 水果 坚果 菜品等供奉给 | 108 碟 珍 馐 奉 纳 chhappan bhog 在 印 度 教 中 chhappan bhog 指 供 奉 神 灵 的 56 种 不 同 食 物 其 中 |
| ZH | `zh_033_google__fleurs__cmn_hans_cn__validation__33.wav` | multilingual_clean_validation | 0.5833 | 0.5833 | 12 | 1 | 咸水恶的主要歇息地并非 海洋 而是 罗汉 | 咸 水 鳄 的 主 要 栖 息 地 并 非 海 洋 而 是 罗 克 汉 普 顿 rockhampton 北 部 的 河 口 |
| ZH | `zh_130_google__fleurs__cmn_hans_cn__validation__130.wav` | multilingual_clean_validation | 0.5745 | 0.5745 | 20 | 2 | 日本 广播 协会 还 报道 说 位于 新 界线 的 博奇 流域 核电站运营行正常 | 日 本 广 播 协 会 nhk 还 报 道 说 位 于 新 泻 县 的 柏 崎 刈 羽 kashiwazaki kariwa 核 电 站 运 行 正 常 |
| ZH | `zh_231_google__fleurs__cmn_hans_cn__validation__231.wav` | multilingual_clean_validation | 0.5463 | 0.5463 | 43 | 4 | 波兰男子视照摑雪选手 即克雷德尔 和向导 安纳 奥卡金斯卡 在 超 获得第十三名 韩国选手朴中硕 在 男子 超级大会转比赛中获得第二十四名 | 波 兰 男 子 视 障 滑 雪 选 手 马 切 吉 克 雷 泽 尔 maciej krezel 和 向 导 安 娜 奥 加 津 斯 卡 anna ogarzyn |
| ZH | `zh_209_google__fleurs__cmn_hans_cn__validation__209.wav` | multilingual_clean_validation | 0.5185 | 0.5185 | 42 | 3 | 波兰 男子 是 丈 摔雪 选手 马切 克潘雷泽尔 和 向导 奥家金斯卡 在 超级大会 版 比赛 中 获得 第十三名 韩国 选 中甫在男子坐姿超级大会转比赛中获得 | 波 兰 男 子 视 障 滑 雪 选 手 马 切 吉 克 雷 泽 尔 maciej krezel 和 向 导 安 娜 奥 加 津 斯 卡 anna ogarzyn |
| ZH | `zh_014_google__fleurs__cmn_hans_cn__validation__14.wav` | multilingual_clean_validation | 0.4894 | 0.4894 | 22 | 3 | 前纵医院议长纽特 经理齐 和女国会议员 米歇尔巴赫 第四第五和第六 | 前 众 议 院 议 长 纽 特 金 里 奇 德 克 萨 斯 州 州 长 里 克 佩 里 和 女 国 会 议 员 米 歇 尔 巴 赫 曼 最 终 分 别 名 列  |
| ZH | `zh_161_google__fleurs__cmn_hans_cn__validation__161.wav` | multilingual_clean_validation | 0.4500 | 0.4500 | 9 | 1 | 摩尔多 瓦 的 主要 中药 是 东正教 | 摩 尔 多 瓦 moldova 的 主 要 宗 教 是 东 正 教 |
