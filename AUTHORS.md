# Authors

On-device real-time interpreter (ASR → MT → TTS). Module ownership:

| Module | Owner | GitHub | Contact |
|---|---|---|---|
| ASR (Whisper / zipformer, sherpa-onnx) | trannhatvi-ai | [@trannhatvi-ai](https://github.com/trannhatvi-ai) | vitrannhat@gmail.com |
| MT (OPUS-MT / Marian, ONNX Runtime) | abcdefya | [@abcdefya](https://github.com/abcdefya) | anh.dothe47@gmail.com |
| TTS (Piper / VITS, sherpa-onnx) + integration/UI | Khang-Water | [@Khang-Water](https://github.com/Khang-Water) | minhkhangle2k4@gmail.com |

## Notes

The MT engine (`engine/OnnxTranslator.kt`, OPUS-MT EN↔VI quantized ONNX models, and
`scripts/setup-models.sh`) was authored by **abcdefya**. It was integrated into the UI
branch by copying the engine file rather than merging the original branch, so the git
author on the integration commits is the integrator — this file records the real
authorship. See `docs/engineering-challenges.md` for the dual-ONNX-Runtime integration story.
