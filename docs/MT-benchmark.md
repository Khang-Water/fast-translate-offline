# Combined BLEU And Latency Beam 5

## Config

| item | value |
| --- | --- |
| BLEU dataset | `data/parallel_eval.jsonl` |
| BLEU samples | `60` |
| latency samples | `20` |
| latency runs | `5` |
| runtime | `ct2`, `ct2_pipeline` |
| quantization | `int8` |
| beam_size | `5` |
| BLEU threads | `4` |
| latency threads tested | `1,4` |
| latency row used in final table | best row per `model + direction` from beam-5 latency run |
| max_new_tokens | `96` |

## Table

| upstream | direction | bleu | p50_ms | p95_ms | mean_ms | tokens_per_sec | peak_rss_mb | artifact_mb |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| alirezamsh/small100 | en->vi | 0.11 | 403.06 | 526.244 | 397.22 | 35.748 | 720.9 | 325.7 |
| en->vi: datnth1709/finetuned_HelsinkiNLP-opus-mt-en-vi_PhoMT | en->vi | 62.298 | 162.462 | 209.256 | 157.311 | 104.887 | 461.2 | 71.2 |
| facebook/m2m100_418M | en->vi | 42.09 | 775.134 | 967.33 | 786.288 | 22.129 | 889.1 | 470.6 |
| facebook/nllb-200-distilled-600M | en->vi | 59.135 | 1105.13 | 1372.987 | 1130.156 | 15.042 | 1313.6 | 599.4 |
| alirezamsh/small100 | vi->en | 0.352 | 463.496 | 539.425 | 459.072 | 36.596 | 711.9 | 325.7 |
| facebook/m2m100_418M | vi->en | 45.841 | 671.023 | 862.809 | 650.999 | 24.654 | 900.3 | 470.6 |
| facebook/nllb-200-distilled-600M | vi->en | 50.394 | 1012.414 | 1218.262 | 988.57 | 14.718 | 1312.2 | 599.4 |
| vi->en: datnth1709/finetuned_HelsinkiNLP-opus-mt-vi-en_PhoMT | vi->en | 47.344 | 98.006 | 158.311 | 107.491 | 150.245 | 461.7 | 71.2 |
| alirezamsh/small100 | vi->zh | 0.045 | 410.516 | 570.102 | 424.325 | 39.003 | 722.8 | 325.7 |
| facebook/m2m100_418M | vi->zh | 42.369 | 645.469 | 911.56 | 636.528 | 24.351 | 898.9 | 470.6 |
| facebook/nllb-200-distilled-600M | vi->zh | 38.594 | 1055.002 | 1373.056 | 1086.351 | 14.866 | 1314 | 599.4 |
| vi->en: datnth1709/finetuned_HelsinkiNLP-opus-mt-vi-en_PhoMT ; en->zh: rickltt/opus_mt_en_zh_AIchallenger | vi->zh | 42.403 | 218.162 | 299.968 | 221.734 | 129.886 | 558.6 | 148.3 |
| alirezamsh/small100 | zh->vi | 0.002 | 373.311 | 513.493 | 374.94 | 37.873 | 720.5 | 325.7 |
| facebook/m2m100_418M | zh->vi | 32.08 | 639.633 | 927.066 | 655.47 | 26.622 | 905.2 | 470.6 |
| facebook/nllb-200-distilled-600M | zh->vi | 32.138 | 1124.805 | 1401.526 | 1088.838 | 15.889 | 1314.3 | 599.4 |
| zh->en: Helsinki-NLP/opus-mt-zh-en ; en->vi: datnth1709/finetuned_HelsinkiNLP-opus-mt-en-vi_PhoMT | zh->vi | 49.317 | 238.7 | 342.377 | 243.902 | 128.33 | 561 | 148.3 |
