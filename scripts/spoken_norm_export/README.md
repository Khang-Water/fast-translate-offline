# spoken-norm → on-device ONNX export

Generates the on-device Vietnamese inverse-text-normalizer assets used by
`SpokenNormVi.kt`, from the neural model
[`nguyenvulebinh/spoken-norm-taggen`](https://huggingface.co/nguyenvulebinh/spoken-norm-taggen).

Output assets land in `app/src/main/assets/models/norm/vi-spoken/`:

| file | ~size | purpose |
|------|-------|---------|
| `encoder.onnx` | 67 MB (int8) | envibert encoder + O/B/I tagging head |
| `decoder.onnx` | 102 MB (int8) | 2-layer decoder w/ copy-attention (fused), no KV cache |
| `spm_vocab.tsv` | 1.4 MB | SentencePiece pieces + scores + fairseq ids (Kotlin tokenizer) |
| `config.json` | <1 KB | bos/eos ids, max decode len, no_repeat_ngram |

The big files are **git-ignored** (see root `.gitignore`); regenerate with the
steps below. `config.json` is committed as a marker.

## Why a custom export

`spoken-norm-taggen` is a custom `EncoderDecoderSpokenNorm` (HF transformers 4.16):
an envibert encoder with a 3-way **token-tagging head** that segments input into
"spoken phrases", and a small RoBERTa-causal decoder with **copy-attention** that
normalizes each phrase independently. `optimum` can't export this, and `infer.py`
in the upstream repo is incomplete (it never derives the phrase spans from the
tagging head). So we export two plain graphs and reimplement the orchestration
(tag → group spans → per-span greedy decode → splice) in `ref_infer.py` (Python
spec) and `SpokenNormVi.kt` (Kotlin runtime).

The copy-attention is an additive context vector fed to `lm_head`
(`logits = lm_head(hidden + copy_context)`) — fully dense, so it stays inside
`decoder.onnx`; Kotlin only runs sessions + argmax. The bias/OOV-vocab path is
dropped in v1.

## Reproduce

Requires `uv`. From this directory:

```bash
# 1. clone the model code (taggen branch) + download tokenizer files
git clone --depth 1 --branch taggen https://github.com/nguyenvulebinh/spoken-norm.git spoken-norm-src
cd spoken-norm-src
mkdir -p cache
for f in envibert_tokenizer.py dict.txt sentencepiece.bpe.model; do
  curl -sSL -o cache/$f "https://huggingface.co/nguyenvulebinh/envibert/resolve/main/$f"
done
mkdir -p ckpt-taggen
curl -sSL -o ckpt-taggen/config.json        "https://huggingface.co/nguyenvulebinh/spoken-norm-taggen/resolve/main/config.json"
curl -sSL -o ckpt-taggen/pytorch_model.bin  "https://huggingface.co/nguyenvulebinh/spoken-norm-taggen/resolve/main/pytorch_model.bin"

# 2. pinned env (matches the model's transformers 4.16 / torch 1.10)
uv venv --python 3.9 .venv-sn && source .venv-sn/bin/activate
uv pip install "torch==1.10.0" "transformers==4.16.2" "sentencepiece>=0.1.96" \
  "huggingface_hub<0.5" "tokenizers<0.11" "numpy<1.24" "protobuf<3.21" \
  "setuptools<66" wheel onnx onnxruntime \
  --index-strategy unsafe-best-match --extra-index-url https://download.pytorch.org/whl/cpu

# 3. copy the export scripts in and run the pipeline (paths assume spoken-norm-src/)
cp ../*.py .
python ref_infer.py            # Gate 0a: reproduces "8h9 ngày 18/5/2022" etc.
python export_onnx.py          # Gate A: ONNX fp32 == PyTorch (logits/argmax)
python onnx_e2e.py             # end-to-end fp32 parity across varying lengths
python quantize_and_package.py # int8 + stage assets   (uses a NEWER onnxruntime;
                               #   run this one with a venv that has onnxruntime>=1.26,
                               #   e.g. the repo's .venv-mt — the 1.x quantizer crashes
                               #   on the decoder graph)
python eval_int8.py            # Gate B: int8 vs fp32 quality (≈94% exact, diffs benign)
python export_tokenizer_assets.py  # spm_vocab.tsv + tok_fixtures.tsv
```

Then copy `tok_fixtures.tsv` to `app/src/test/resources/spoken_norm/` and run the
Kotlin parity test:

```bash
./gradlew :app:testDebugUnitTest --tests "*SpmBpeTokenizerTest"   # Gate C
```

## Notes / future work
- **int8 vs fp16:** all-int8 is 171 MB with a couple of benign decode diffs
  (e.g. `28/4` → `28 tháng tư`). If quality matters more than size, export the
  decoder fp16 (~203 MB) — it preserves the autoregressive path.
- **bias/OOV vocab** (e.g. forcing `scotland`, `covid`) is dropped in v1.
- **KV cache** is not used (decoder re-feeds the prefix each step, like the MT
  engine); add it if on-device latency needs it.
