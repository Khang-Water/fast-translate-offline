"""
Stage 0c: int8 dynamic-quantize encoder.onnx + decoder.onnx (mirrors
scripts/export-mt-onnx.py _quantize), report sizes (Gate B), and stage assets
into the app at assets/models/norm/vi-spoken/.

Assets shipped: encoder.onnx, decoder.onnx (int8), sentencepiece.bpe.model,
dict.txt, config.json (token ids + sizes for Kotlin).
"""
import json
import os
import shutil

from onnxruntime.quantization import QuantType, quantize_dynamic

HERE = os.path.dirname(os.path.abspath(__file__))
ONNX_OUT = os.path.join(HERE, "onnx-out")
CACHE = os.path.join(HERE, "cache")
APP_ASSETS = "/home/minhk/fast-translation-multi-opus/app/src/main/assets/models/norm/vi-spoken"

BOS, PAD, EOS, UNK = 0, 1, 2, 3


def quantize(path):
    tmp = path + ".q.onnx"
    quantize_dynamic(model_input=path, model_output=tmp, weight_type=QuantType.QInt8, per_channel=True)
    os.replace(tmp, path)


def mb(p):
    return os.path.getsize(p) / 1024 / 1024


def main():
    os.makedirs(APP_ASSETS, exist_ok=True)
    # quantize COPIES in the asset dir; keep onnx-out/ fp32 intact for re-testing.
    enc = os.path.join(APP_ASSETS, "encoder.onnx")
    dec = os.path.join(APP_ASSETS, "decoder.onnx")
    shutil.copy2(os.path.join(ONNX_OUT, "encoder.onnx"), enc)
    shutil.copy2(os.path.join(ONNX_OUT, "decoder.onnx"), dec)

    print("pre-quant sizes:  encoder=%.1fMB decoder=%.1fMB" % (mb(enc), mb(dec)))
    quantize(enc)
    quantize(dec)
    print("post-quant sizes: encoder=%.1fMB decoder=%.1fMB" % (mb(enc), mb(dec)))

    shutil.copy2(os.path.join(CACHE, "sentencepiece.bpe.model"), os.path.join(APP_ASSETS, "sentencepiece.bpe.model"))
    shutil.copy2(os.path.join(CACHE, "dict.txt"), os.path.join(APP_ASSETS, "dict.txt"))

    cfg = {"bos_token_id": BOS, "pad_token_id": PAD, "eos_token_id": EOS, "unk_token_id": UNK,
           "max_decode_len": 64, "no_repeat_ngram_size": 3}
    with open(os.path.join(APP_ASSETS, "config.json"), "w") as f:
        json.dump(cfg, f, indent=2)

    total = sum(mb(os.path.join(APP_ASSETS, f)) for f in os.listdir(APP_ASSETS))
    print("staged -> %s" % APP_ASSETS)
    for f in sorted(os.listdir(APP_ASSETS)):
        print("  %-28s %.1f MB" % (f, mb(os.path.join(APP_ASSETS, f))))
    print("TOTAL asset size: %.1f MB (Gate B)" % total)


if __name__ == "__main__":
    main()
