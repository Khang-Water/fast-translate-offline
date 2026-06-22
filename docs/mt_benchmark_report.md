# MT Benchmark Report — 2026-06-08

**Dataset:** PhoMT_validation.csv  **Samples per direction:** 500  **Seed:** 42

---

## What This Report Measures

This benchmark evaluates two quantized ONNX translation models running **on-device** (no internet, no cloud API):

- **EN→VI**: Translates English sentences into Vietnamese
- **VI→EN**: Translates Vietnamese sentences into English

The models are OPUS-MT models exported to ONNX format and quantized for mobile/edge deployment. Results here directly reflect what users experience on an Android device running the app.

---

## How to Read the Scores

### BLEU Score (0–100, higher is better)

BLEU measures how many word sequences in the machine translation **match** the human reference translation.

| BLEU range | Quality interpretation |
| --- | --- |
| < 10 | Almost unusable — barely captures meaning |
| 10–19 | Poor — gist is there but many errors |
| 20–29 | **Fair — understandable, noticeable errors** ← we are here |
| 30–39 | Good — fluent, minor errors |
| 40–50 | Very good — approaching professional quality |
| > 50 | Excellent — near human-level |

> **Our scores (EN→VI: 27.81, VI→EN: 26.05) fall in the "fair" range.** For a small, fully offline model running on a phone CPU, this is a reasonable baseline. Full-size cloud models typically score 35–45+ on the same task.

The BLEU detail line `62.4/37.7/24.9/17.3` shows **1-gram / 2-gram / 3-gram / 4-gram** precision. Unigram precision (62%) is strong — individual words are correct. Higher n-gram precision drops, meaning longer phrases diverge from the reference. This is typical for compact models.

**BP (Brevity Penalty) = 0.877** means our translations are ~12% shorter than references on EN→VI. The model tends to drop words, truncate sentences, or compress meaning — a common weakness of small greedy-decoded models.

### chrF Score (0–100, higher is better)

chrF measures character-level overlap, making it **more sensitive to morphology** than BLEU. It handles agglutinative languages (like Vietnamese) better since it doesn't require exact word boundaries to match.

- VI→EN chrF (48.97) > EN→VI chrF (44.23): Vietnamese→English has better character-level overlap, likely because English morphology is simpler and the model makes fewer spelling/suffix errors in the output.

### Latency Metrics

| Metric | What it means |
| --- | --- |
| **Mean** | Average translation time across all 500 samples |
| **P50 (median)** | Half of sentences translate faster than this |
| **P95** | 95% of sentences translate faster than this — "typical worst case" |
| **P99** | Only 1% of sentences are slower — true worst case (long inputs) |
| **Chars/sec** | Throughput: input characters processed per second |

Latency scales with sentence length because the decoder runs one token at a time (greedy decoding). A short headline takes ~8 ms; a long legal sentence can take 1–3 seconds.

---

## Summary Scorecard

| Direction | BLEU | chrF | Mean lat (ms) | P50 (ms) | P95 (ms) | P99 (ms) | Chars/sec | Load (ms) |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| EN→VI | 27.81 | 44.23 | 138.61 | 76.37 | 469.45 | 949.36 | 543 | 440 |
| VI→EN | 26.05 | 48.97 | 104.79 | 54.71 | 314.28 | 724.00 | 736 | 416 |

**Key observations:**
- VI→EN is **faster** (mean 105 ms vs 139 ms) because English output tokens are generally shorter than Vietnamese tokens, so the decoder finishes in fewer steps.
- VI→EN has **higher chrF** despite lower BLEU — suggests the model produces character-accurate English words even when sentence structure differs from the reference.
- **Load time ~430 ms** per model is a one-time cold-start cost paid at app launch, not per translation.

---

## EN→VI Detail

```
BLEU = 27.81 62.4/37.7/24.9/17.3 (BP = 0.877 ratio = 0.884 hyp_len = 8555 ref_len = 9679)
```

**Interpretation:** The model generated 8,555 tokens vs 9,679 reference tokens — it is producing translations ~12% shorter than expected. The n-gram breakdown shows high unigram accuracy (62%) but the model struggles to reproduce longer multi-word phrases exactly (17% 4-gram match).

### Latency

| Mean (ms) | P50 (ms) | P95 (ms) | P99 (ms) | Min (ms) | Max (ms) | Chars/sec |
| --- | --- | --- | --- | --- | --- | --- |
| 138.61 | 76.37 | 469.45 | 949.36 | 8.50 | 1613.76 | 543 |

**Note:** P50 (76 ms) is much lower than mean (139 ms) — most sentences are short and fast, but a tail of long sentences pulls the mean up. P95 at 469 ms means only 1-in-20 sentences take more than half a second. The max of 1.6 seconds corresponds to the longest inputs in the 500-sample set.

### Sample Translations (EN→VI, first 5)

| Source (EN) | Reference (VI) | Hypothesis (VI) |
| --- | --- | --- |
| Several Studies Show Oceans Face Serious Threats | Vài nghiên cứu cho thấy các đại dương đối diện với những nguy cơ nghiêm trọng | Một số cuộc nghiên cứu cho thấy đại dương phải đối mặt với mối đe dọa nghiêm trọng |
| Denise Breitburg is an ocean scientist at the Smithsonian Environmental Research Center. | Denise Breitburg là một nhà khoa học đại dương tại Trung tâm Nghiên cứu Môi trường Smithsonian. | Denise Breitburg là một nhà khoa học đại dương tại Trung tâm Nghiên cứu Môi trường |
| Le Dinh Luong has participated in various activities that the Vietnamese authorities consider politically unacceptable, including religious and environmental protests. | Ông Lê Đình Lượng đã tham gia nhiều hoạt động bị chính quyền Việt Nam coi là không chấp nhận được về chính trị, trong đó có các cuộc biểu tình về tôn giáo và bảo vệ môi trường. | Ông Le Din Lung tham gia vào nhiều hoạt động mà chính quyền Việt Nam cho rằng không thể chấp nhận được, kể cả những cuộc biểu tình về tôn giáo và môi trường. |
| The April20 ,2017, Supreme Court decision ordered all of the Witnesses' legal entities liquidated and their properties confiscated, including the properties used by the Administrative Center. | Vào ngày 20 tháng 4 năm 2017, Toà án Tối cao đã ra phán quyết đóng cửa tất cả các thực thể pháp lý của Nhân Chứng Giê-hô-va và tịch thu tài sản của họ, bao gồm Trung tâm Hành chính. | Tòa án tối cao ra lệnh thanh toán tất cả các thực thể pháp lý của Nhân Chứng và tịch thu tài sản của họ, bao gồm những tài sản được Trung tâm Adminnetive dùng. |
| "Patient 247," a 28 - year - old man residing in Ward 1, Binh Thanh District, HCMC, works with two people connected to the HCMC's Buddha Bar & Grill, the nation's second - biggest Covid - 19 hotspot. | "Bệnh nhân 247", một người đàn ông 28 tuổi, cư trú tại phường 1, quận Bình Thạnh, TP HCM, làm việc với hai người liên quan tới Buddha Bar & Grill ở TPHCM, một điểm nóng lây nhiễm đại dịch Covid-19 lớn thứ hai. | "Patiet 277," một người đàn ông 28 tuổi sống ở khu vực Ward 1, Binh Thanh, HCMC, làm việc với hai người kết nối với quán bar và Gell của tổ quốc. |

**Sample analysis:**
- **Row 1 (headline):** Meaning preserved well. "Vài" (a few) vs "Một số" (some) — minor synonym difference, acceptable.
- **Row 2 (name + institution):** Translation truncated — "Smithsonian" dropped at end. Brevity penalty in action.
- **Row 3 (person name):** "Lê Đình Lượng" romanized as "Le Din Lung" — name diacritics lost because the tokenizer treats Vietnamese proper nouns as OOV subwords. Core meaning correct.
- **Row 4 (legal text):** "Administrative Center" rendered as "Trung tâm Adminnetive" — English word leaked into Vietnamese output, a hallucination artifact on domain-specific terms not in training data.
- **Row 5 (news):** Severe degradation — "Patient 247" → "Patiet 277" (number hallucinated), "Buddha Bar & Grill" paraphrased incorrectly. Long, noisy input with special formatting confuses the model.

---

## VI→EN Detail

```
BLEU = 26.05 61.3/35.2/22.5/14.7 (BP = 0.896 ratio = 0.901 hyp_len = 6932 ref_len = 7691)
```

**Interpretation:** Brevity penalty (BP = 0.896) is better than EN→VI — translations are only ~10% shorter than references. 4-gram precision (14.7) is lower than EN→VI (17.3), meaning exact phrase matches are harder in this direction, possibly due to more varied English phrasing.

### Latency

| Mean (ms) | P50 (ms) | P95 (ms) | P99 (ms) | Min (ms) | Max (ms) | Chars/sec |
| --- | --- | --- | --- | --- | --- | --- |
| 104.79 | 54.71 | 314.28 | 724.00 | 11.75 | 3329.92 | 736 |

**Note:** Max latency of 3,329 ms (3.3 seconds) is an outlier — one very long Vietnamese sentence hit the greedy decoder hard. P99 at 724 ms is the more representative "near-worst-case" for real usage. Throughput (736 chars/sec) is higher than EN→VI (543 chars/sec) because English output tokens are longer on average, covering more characters per decoder step.

### Sample Translations (VI→EN, first 5)

| Source (VI) | Reference (EN) | Hypothesis (EN) |
| --- | --- | --- |
| Vài nghiên cứu cho thấy các đại dương đối diện với những nguy cơ nghiêm trọng | Several Studies Show Oceans Face Serious Threats | Some studies show that the oceans face serious risks |
| Denise Breitburg là một nhà khoa học đại dương tại Trung tâm Nghiên cứu Môi trường Smithsonian. | Denise Breitburg is an ocean scientist at the Smithsonian Environmental Research Center. | Denise Breitburg is an ocean scientist at the |
| Ông Lê Đình Lượng đã tham gia nhiều hoạt động bị chính quyền Việt Nam coi là không chấp nhận được về chính trị, trong đó có các cuộc biểu tình về tôn giáo và bảo vệ môi trường. | Le Dinh Luong has participated in various activities that the Vietnamese authorities consider politically unacceptable, including religious and environmental protests. | Mr. Le Tinguuuuu has been involved in activities that the Vietnamese consider to be political unacceptable, including religious demonstrations and environmental protection. |
| Vào ngày 20 tháng 4 năm 2017, Toà án Tối cao đã ra phán quyết đóng cửa tất cả các thực thể pháp lý của Nhân Chứng Giê-hô-va và tịch thu tài sản của họ, bao gồm Trung tâm Hành chính. | The April20 ,2017, Supreme Court decision ordered all of the Witnesses' legal entities liquidated and their properties confiscated, including the properties used by the Administrative Center. | On April 20, 2017, the Supreme Court ruled that all legal entities of Jehovah's Witnesses should be shut down and confiscated, including the Center of Executive. |
| "Bệnh nhân 247", một người đàn ông 28 tuổi, cư trú tại phường 1, quận Bình Thạnh, TP HCM, làm việc với hai người liên quan tới Buddha Bar & Grill ở TPHCM, một điểm nóng lây nhiễm đại dịch Covid-19 lớn thứ hai. | "Patient 247," a 28 - year - old man residing in Ward 1, Binh Thanh District, HCMC, works with two people connected to the HCMC's Buddha Bar & Grill, the nation's second - biggest Covid - 19 hotspot. | Patient 247, 28-year-old man, resident of District 1, District Peace District, TPHCM, worked with two people who were involved with the Buddha Bar & Grill at TPHCM, a second-large-size CJK epidemic hot spot. |

**Sample analysis:**
- **Row 1 (headline):** Good — "serious risks" vs "Serious Threats" is a minor synonym divergence. Fully fluent English.
- **Row 2 (name + institution):** Same truncation bug as EN→VI direction — sentence cut before "Smithsonian". Likely hitting a token limit or EOS trigger early.
- **Row 3 (person name):** "Lê Đình Lượng" → "Le Tinguuuuu" — severe OOV hallucination on Vietnamese diacritical names. Repeated characters are a known greedy-decoder artifact when the model is uncertain. Rest of sentence is correct.
- **Row 4 (legal text):** Meaning largely preserved. "Administrative Center" → "Center of Executive" — acceptable paraphrase. Date correctly handled.
- **Row 5 (news):** "Bình Thạnh" → "District Peace District" (back-translated incorrectly), "Covid-19" → "CJK epidemic" (domain confusion). Long complex sentences remain the hardest case.

---

## Known Limitations

1. **Proper nouns / names:** Vietnamese diacritical names (Lê Đình Lượng, Bình Thạnh) are poorly handled — the tokenizer splits them into unknown subwords and the decoder hallucinates.
2. **Sentence truncation:** The model occasionally stops mid-sentence (rows 2 in both directions). Likely caused by EOS token being predicted early for longer inputs — consider increasing `max_len` beyond 128.
3. **Number hallucination:** "247" → "277", "277" in EN→VI row 5. Numerals are represented as individual digit subwords; errors compound in long contexts.
4. **Domain-specific terms:** Legal, medical, and technical terms not in training data cause English words to leak into Vietnamese output ("Adminnetive") or produce nonsense paraphrases.
5. **Greedy decoding:** This benchmark uses greedy (argmax) decoding matching the Android implementation. Beam search would improve BLEU by ~2–4 points at the cost of higher latency.

---

## Config

| Parameter | Value |
| --- | --- |
| EN→VI model dir | models\en_vi |
| VI→EN model dir | models\vi_en |
| Dataset | PhoMT_validation.csv |
| Max samples | 500 |
| Random seed | 42 |
| Decoding | Greedy (max_len=128) |
| BLEU | sacrebleu corpus_bleu, tokenize=13a |
| chrF | sacrebleu corpus_chrf |
