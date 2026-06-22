# Offline Speech Translation App Stakeholder Presentation

Use this as a slide deck. Each `---` separates one slide.

## Slide 1: Title

# Offline Speech Translation For Real Conversations

Focused Android interpreter for English, Vietnamese, and Chinese.

**One-line pitch:** a private, on-device speech translation app that turns nearby speech into translated text and spoken audio without requiring internet during use.

**Presenter note:** Start with the problem, not the technology. The stakeholder should first understand who is blocked and why offline/local execution matters.

---

## Slide 2: Stakeholder View

# What I Want You To Represent

As a stakeholder, I want you to represent this app as:

- A focused interpreter, not a generic dictionary.
- A privacy-first app, because ASR, MT, and TTS run locally.
- A practical Android prototype with measurable latency, quality, and known limits.
- A product aimed at EN/VI/ZH face-to-face conversation, not broad language coverage.
- A system that values reliability under weak/no internet over cloud-scale breadth.

**Presenter note:** Do not oversell it as better than Google Translate overall. Position it as stronger for a specific local/offline scenario.

---

## Slide 3: User Problem

# The Problem

Real conversations break when translation depends on the network.

Users may be in:

- Clinics, schools, factories, or travel settings with unreliable internet.
- Privacy-sensitive conversations where cloud upload is undesirable.
- Fast back-and-forth exchanges where copy/paste translation is too slow.
- Vietnamese, English, and Chinese conversations where spoken input matters more than typed text.

**Presenter note:** The key pain is not "translation exists." The key pain is "translation must work immediately, privately, and with voice."

---

## Slide 4: Product Promise

# Product Promise

Speak in one language. Hear the translated response in another.

Runtime pipeline:

```text
Microphone -> Streaming ASR -> Machine Translation -> TTS -> Speaker
```

Current language focus:

- EN <-> VI direct translation.
- VI <-> ZH through English pivot translation.
- Local ASR and TTS models for EN, VI, and ZH.

**Presenter note:** Explain "pivot" simply: VI->ZH becomes VI->EN->ZH when a direct model is not available.

---

## Slide 5: Why This App Exists

# Why Build This When Translators Already Exist?

The market already has strong general translators.

This project exists because general translators optimize for broad coverage, while this app optimizes for:

- Offline use after model setup.
- Android local inference.
- Voice-first conversation.
- Transparent debug and benchmark evidence.
- A narrow language set where we can inspect failures deeply.

**Presenter note:** This is a focused wedge. The strategy is depth in one use case before breadth.

---

## Slide 6: Current Capability

# What Works Today

The app includes:

- Streaming ASR for English, Vietnamese, and Chinese.
- Local ONNX machine translation.
- Local TTS through Sherpa-ONNX/Piper/VITS paths.
- Two interaction modes: Live Session for continuous interpreting and
  Push-To-Talk for one held capture with playback after release.
- ASR text normalization for numbers, dates, time, currency, and spoken forms.
- Live direction hotswap when the reverse language pair is already resident.
- Echo protection through WebRTC AEC plus conservative speaker playback gating.
- Debug UI and logs to inspect ASR -> MT -> TTS behavior.
- Build guard that fails early if runtime model assets are missing.

**Presenter note:** Since `9ce16de`, this architecture is on `main`, not only on
the separate multi-opus branch. This slide proves it is an engineered system, not a
mockup.

---

## Slide 7: Evidence

# Performance Evidence

MT benchmark on 500 samples per direction:

| Direction | BLEU | chrF | Mean latency | P95 latency |
|---|---:|---:|---:|---:|
| EN->VI | 27.81 | 44.23 | 138.61 ms | 469.45 ms |
| VI->EN | 26.05 | 48.97 | 104.79 ms | 314.28 ms |

TTS desktop benchmark:

| Language | Mean UTMOS | Mean RTF | Mean TTFA |
|---|---:|---:|---:|
| EN | 4.24 | 0.087 | 283 ms |
| VI | 2.22 | 0.085 | 255 ms |

**Presenter note:** BLEU in the high-20s is usable but not premium-cloud quality. The latency is the stronger part of the story.

---

## Slide 8: Quality Reality

# What The Evidence Means

Strengths:

- Fast local MT for short and medium utterances.
- Streaming ASR architecture supports partial and final text.
- Offline execution protects the core workflow from network outages.

Known risks:

- Translation can truncate or hallucinate on long/noisy sentences.
- EN ASR has quality risk in current benchmark notes.
- VI TTS predicted quality is weaker and needs human listening review.
- App size and memory are meaningful constraints because models are bundled.

**Presenter note:** Stakeholders trust you more when you name the risks before they find them.

---

## Slide 9: Demo Story

# Demo Flow To Present

Recommended demo:

1. Turn on airplane mode after models are installed.
2. Select EN->VI or VI->EN.
3. Tap Live Session and speak a short, realistic sentence.
4. Show recognized text, translated text, and spoken output.
5. Swap direction while the live interpreter remains resident.
6. Hold Push-To-Talk for a single sentence, then release to play the translation.
7. Show debug timeline proving local ASR -> MT -> TTS stages.

Demo phrases:

- "What time is the meeting tomorrow?"
- "I need to go to the hospital."
- "Please write down this phone number."
- "The appointment is at three fifteen."

**Presenter note:** Use short practical phrases first. Long sentences should be part of a risk discussion, not the opening demo.

---

## Slide 10: Differentiation

# Differentiation

| Dimension | This app |
|---|---|
| Runtime | Local Android inference |
| Language strategy | Narrow EN/VI/ZH focus |
| Main workflow | Voice conversation |
| Privacy posture | No runtime cloud requirement |
| Engineering visibility | Debug timeline, benchmark reports, asset verification |
| Product tradeoff | Less breadth, more control |

**Presenter note:** The differentiator is control: control over runtime, models, logs, benchmarks, and failure modes.

---

## Slide 11: Competitor Landscape

# Competitor Landscape

| Competitor | Strength | Weakness / Gap For Our Use Case |
|---|---|---|
| Google Translate | Broad language coverage, speech, camera, offline language packs | General-purpose; offline/live behavior varies by feature/device; less controllable/debuggable for a custom Android product |
| Apple Translate | Strong iPhone integration, offline downloaded languages, conversation mode, AirPods live translation | iOS ecosystem only; not an Android solution |
| Microsoft Translator | Broad cloud platform, live multi-person conversations, enterprise customization | Cloud/platform oriented; app conversation mode can be more complex for simple face-to-face use |
| Naver Papago | Strong Asian-language positioning, conversation/image modes | Smaller language set; not designed as a customizable local Android stack |
| iTranslate / SayHi | Consumer-friendly voice translation apps | Freemium/subscription concerns; less evidence/control over local model behavior |

**Presenter note:** We are not trying to out-feature the giants. We are choosing a narrower job and proving it deeply.

---

## Slide 12: Google Translate

# Competitor: Google Translate

Google is the default benchmark for user expectations.

Relevant strengths:

- Speech translation and spoken output.
- Downloadable languages for offline translation.
- Camera/image translation and app integrations.
- Very broad language coverage.

Where we differ:

- We can own the full local Android pipeline.
- We can benchmark and debug each stage.
- We can specialize around EN/VI/ZH instead of broad generic coverage.

**Presenter note:** Say clearly: Google is stronger in breadth and polish. Our opportunity is specialization and local-control evidence.

Source: Google support says downloadable languages allow translation without internet, and Google Translate supports speech translation on devices with microphones.

---

## Slide 13: Apple Translate

# Competitor: Apple Translate

Apple's Translate app is a strong offline conversation reference.

Relevant strengths:

- Text and voice translation.
- Downloaded languages can translate entirely on device.
- Conversation mode works with downloaded languages or On-Device Mode.
- Auto Translate can detect when a speaker starts and stops.
- AirPods Live Translation exists on supported Apple Intelligence devices.

Where we differ:

- This app targets Android.
- We can choose and ship our own model stack.
- We can expose debug and benchmark evidence rather than relying on OS black-box behavior.

**Presenter note:** Apple validates that offline conversation translation is a real product category.

---

## Slide 14: Microsoft Translator

# Competitor: Microsoft Translator

Microsoft is strongest as a translation platform.

Relevant strengths:

- Broad language support.
- Live multi-device, multi-person translated conversations.
- Enterprise customization through Microsoft Translator services.
- Integration across Microsoft products.

Where we differ:

- This app is a local device product, not a cloud service.
- The UX is optimized for nearby two-person interpretation.
- The technical stack is inspectable and testable inside the Android app.

**Presenter note:** Microsoft is the enterprise platform competitor. We are presenting a device-local interpreter.

---

## Slide 15: Papago And Travel Apps

# Competitor: Papago, iTranslate, SayHi

These apps show demand for travel and casual conversation translation.

Relevant strengths:

- Papago has strong Asian-language positioning.
- iTranslate and SayHi are easy consumer-facing voice translators.
- Many apps include phrasebook, camera, or text modes.

Where we differ:

- We are not starting with travel feature breadth.
- We are proving local speech pipeline reliability.
- We can build domain-specific behavior later, such as healthcare, education, or factory phrases.

**Presenter note:** Smaller apps are closer to our product shape, but still usually compete on consumer UX breadth rather than inspectable local inference.

---

## Slide 16: Competitive Positioning

# Positioning Summary

| Product type | Wins on | Loses on |
|---|---|---|
| Google/Apple/Microsoft | Scale, polish, ecosystem, many languages | Custom control, inspectable model pipeline |
| Travel translators | Simple UX, phrasebooks, consumer features | Technical transparency, domain control |
| This app | Offline Android control, EN/VI/ZH focus, debug evidence | Breadth, polish, cloud-level translation quality |

**Presenter note:** This is the cleanest positioning statement: we win where control and offline reliability matter.

---

## Slide 17: Stakeholder Questions To Be Ready For

# Questions Stakeholders Will Ask

Prepare answers for:

- Why not just use Google Translate?
- Does it work without internet?
- How accurate is it?
- How fast is it?
- How large is the app?
- What happens when the speaker pauses?
- Why are there both Live Session and Push-To-Talk buttons?
- What happens if the app hears its own TTS?
- What is the privacy story?
- What is the next milestone before production?

**Presenter note:** These questions are not attacks. They are how stakeholders measure risk.

---

## Slide 18: Honest Risk Register

# Honest Risk Register

| Risk | Why it matters | Mitigation |
|---|---|---|
| ASR mistakes | Bad transcript causes bad translation | Better EN model A/B, more device tests |
| MT truncation/hallucination | Meaning can be lost | Manual quality set, decode tuning, domain phrases |
| TTS quality | Users judge spoken output quickly | Human listening review, voice selection |
| Echo/self-trigger | App may translate its own speech | WebRTC AEC plus speaker playback/tail gating |
| Memory pressure | Android may kill the app | Low-memory ORT options, inactive-session release, bounded resident pairs |
| App size | Bundled models are large | Quantization, optional language packs |

**Presenter note:** Pair every risk with a mitigation so the stakeholder sees engineering control.

---

## Slide 19: Roadmap

# Roadmap

Near term:

- Validate the live hotswap interpreter loop now merged to `main`.
- Verify on physical Android devices.
- Stress-test memory on low-RAM devices during 10-minute sessions and repeated swaps.
- Complete human listening review for VI/ZH TTS.
- Build a small manual quality suite for real spoken phrases.

Mid term:

- Improve EN ASR quality.
- Tune MT for ASR-like lowercase/noisy input.
- Add safer domain phrase handling.
- Package models as installable language packs.

Long term:

- Expand direct VI<->ZH translation if quality/size allows.
- Add domain modes for healthcare, education, or field work.
- Add production telemetry that preserves privacy.

**Presenter note:** Keep roadmap tied to stakeholder value, not just engineering tasks.

---

## Slide 20: The Ask

# Stakeholder Ask

What we need from stakeholders:

- Confirm the primary target scenario: travel, healthcare, education, factory, or general conversation.
- Choose the first production language flow to polish.
- Approve success metrics for accuracy, latency, memory, and offline behavior.
- Provide real test phrases and real device conditions.
- Decide whether the product should prioritize privacy, quality, or breadth first.

**Presenter note:** End by asking for decisions. Stakeholders should leave knowing how to help the project move forward.

---

## Appendix: Suggested Success Metrics

# Suggested Success Metrics

| Area | Target |
|---|---|
| Offline mode | Core ASR -> MT -> TTS works after setup with no internet |
| MT latency | P95 under 1 second for normal short utterances |
| ASR | Non-empty final transcript for target demo phrases |
| TTS | Spoken output starts under 500 ms after translation is ready |
| Memory | No low-memory process death during 10-minute session |
| UX | User can complete two-way conversation and swap direction without reading debug logs |

**Presenter note:** These are starter metrics. Stakeholders can adjust based on the chosen use case.

---

## Appendix: Sources

# Sources

Project sources:

- `README.md`
- `docs/ASR.md`
- `docs/mt_benchmark_report.md`
- `docs/tts_benchmark_report.md`
- `docs/*teaching-checklist.md`

External competitor sources:

- Google Translate Help: offline language downloads: https://support.google.com/translate/answer/6142473
- Google Translate Help: speech translation: https://support.google.com/translate/answer/6142468
- Apple Support: Translate text, voice, and conversations: https://support.apple.com/guide/iphone/translate-text-voice-and-conversations-iphd74cb450f/ios
- Microsoft Translator overview and live conversation platform: https://en.wikipedia.org/wiki/Microsoft_Translator
- Naver Papago overview: https://en.wikipedia.org/wiki/Naver_Papago
- Lifewire offline translator comparison: https://www.lifewire.com/best-offline-translators-5083888
- Wired translation app comparison: https://www.wired.com/story/best-translation-apps
