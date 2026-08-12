#!/usr/bin/env python3
"""Quality gate for bundled VI->EN int8 ONNX against pinned OPUS-MT fp32."""

from __future__ import annotations

import argparse
from difflib import SequenceMatcher
import json
from pathlib import Path
import re

import numpy as np
import onnxruntime as ort
import torch
from transformers import MarianMTModel, MarianTokenizer


ROOT = Path(__file__).resolve().parent.parent
DEFAULT_MODEL_DIR = ROOT / "app/src/main/assets/models/mt/vi_en"
HF_MODEL_ID = "Helsinki-NLP/opus-mt-vi-en"
HF_REVISION = "c8d2853e77f5fae31124d993e0b35176b1c8914e"
MIN_EXACT_RATE = 0.85
MIN_MEAN_SIMILARITY = 0.97
MAX_NEW_TOKENS = 128

CASES = (
    "bạn có khỏe không",
    "Bạn có khỏe không?",
    "bạn có khoẻ không",
    "xin chào",
    "chào buổi sáng",
    "cảm ơn bạn rất nhiều",
    "tạm biệt",
    "tôi khỏe, cảm ơn bạn",
    "tôi không hiểu",
    "bạn có thể nói chậm hơn không",
    "vui lòng lặp lại",
    "bạn có nói tiếng Anh không",
    "nhà vệ sinh ở đâu",
    "bệnh viện ở đâu",
    "tôi cần giúp đỡ",
    "hãy gọi bác sĩ",
    "đây là trường hợp khẩn cấp",
    "tôi bị đau ngực",
    "tôi bị dị ứng với đậu phộng",
    "tôi muốn đặt một phòng",
    "tôi muốn đặt một phòng cho hai người",
    "phòng này giá bao nhiêu",
    "tôi muốn thanh toán bằng thẻ",
    "tôi cần ba chai nước",
    "chúng ta gặp nhau lúc ba giờ chiều",
    "hôm nay là thứ hai",
    "ngày mai tôi sẽ đến Hà Nội",
    "tên tôi là Khang",
    "tôi đến từ Việt Nam",
    "đây là hộ chiếu của tôi",
    "chuyến bay của tôi bị hoãn",
    "ga tàu ở đâu",
    "tôi không ăn thịt",
    "món này có cay không",
    "làm ơn đừng chạm vào thiết bị",
    "khu vực này nguy hiểm",
    "giữ khoảng cách an toàn",
    "tắt nguồn điện ngay",
    "có cháy ở tầng hai",
    "gọi số một một bốn",
    "Tôi cần 2 vé đi Đà Nẵng.",
    "Wi-Fi ở đây có miễn phí không?",
)

# Every tuple is one required concept; alternatives inside a tuple are equivalent.
CRITICAL_TERMS = {
    "bạn có khỏe không": (("how are you",),),
    "Bạn có khỏe không?": (("how are you",),),
    "tôi khỏe, cảm ơn bạn": (("fine",), ("thank you",)),
    "tôi không hiểu": (("don't understand", "do not understand"),),
    "bạn có thể nói chậm hơn không": (("slower", "more slowly"),),
    "bạn có nói tiếng Anh không": (("speak english",),),
    "nhà vệ sinh ở đâu": (("bathroom", "toilet"),),
    "bệnh viện ở đâu": (("hospital",),),
    "tôi cần giúp đỡ": (("need help",),),
    "hãy gọi bác sĩ": (("doctor",),),
    "đây là trường hợp khẩn cấp": (("emergency",),),
    "tôi bị đau ngực": (("chest",),),
    "tôi bị dị ứng với đậu phộng": (("allergic",), ("peanut",)),
    "tôi muốn đặt một phòng": (("room", "reservation"),),
    "phòng này giá bao nhiêu": (("how much",), ("room",)),
    "tôi muốn thanh toán bằng thẻ": (("card",),),
    "tôi cần ba chai nước": (("three",), ("water",), ("bottle",)),
    "chúng ta gặp nhau lúc ba giờ chiều": (("three", "3"), ("afternoon",)),
    "hôm nay là thứ hai": (("monday",),),
    "ngày mai tôi sẽ đến Hà Nội": (("hanoi",), ("tomorrow",)),
    "tôi đến từ Việt Nam": (("vietnam",),),
    "đây là hộ chiếu của tôi": (("passport",),),
    "chuyến bay của tôi bị hoãn": (("flight",), ("delay",)),
    "ga tàu ở đâu": (("train station",),),
    "tôi không ăn thịt": (("don't eat meat", "do not eat meat"),),
    "món này có cay không": (("spicy",),),
    "làm ơn đừng chạm vào thiết bị": (("don't touch", "do not touch"), ("device",)),
    "khu vực này nguy hiểm": (("dangerous",),),
    "giữ khoảng cách an toàn": (("safe",), ("distance",)),
    "tắt nguồn điện ngay": (("power",), ("shut down", "switch off", "turn off")),
    "có cháy ở tầng hai": (("fire",), ("second floor", "floor 2")),
    "Tôi cần 2 vé đi Đà Nẵng.": (("two tickets",), ("da nang",)),
    "Wi-Fi ở đây có miễn phí không?": (("wi-fi",), ("free",)),
}


def normalize(text: str) -> str:
    text = text.lower().replace(" ' ", "'")
    text = re.sub(r"\s+([.,!?;:])", r"\1", text)
    return re.sub(r"\s+", " ", text).strip()


def load_asset_config(model_dir: Path) -> tuple[dict[int, str], dict[str, int]]:
    vocab = json.loads((model_dir / "vocab.json").read_text(encoding="utf-8"))
    config = json.loads((model_dir / "config.json").read_text(encoding="utf-8"))
    return {int(value): key for key, value in vocab.items()}, config


def translate_onnx(
    text: str,
    tokenizer: MarianTokenizer,
    encoder: ort.InferenceSession,
    decoder: ort.InferenceSession,
    inverse_vocab: dict[int, str],
    config: dict[str, int],
) -> str:
    token_ids = tokenizer(text, add_special_tokens=True)["input_ids"]
    input_ids = np.asarray([token_ids], dtype=np.int64)
    attention_mask = np.ones_like(input_ids)
    hidden = encoder.run(
        None,
        {"input_ids": input_ids, "attention_mask": attention_mask},
    )[0]
    generated = [int(config["decoder_start_token_id"])]
    output: list[int] = []
    for _ in range(MAX_NEW_TOKENS):
        logits = decoder.run(
            None,
            {
                "input_ids": np.asarray([generated], dtype=np.int64),
                "encoder_hidden_states": hidden,
                "encoder_attention_mask": attention_mask,
            },
        )[0]
        next_token = int(np.argmax(logits[0, -1]))
        if next_token == int(config["eos_token_id"]):
            break
        output.append(next_token)
        generated.append(next_token)
    else:
        raise RuntimeError(f"decoder exceeded {MAX_NEW_TOKENS} tokens for {text!r}")

    return "".join(inverse_vocab.get(token, "") for token in output).replace("▁", " ").strip()


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--model-dir", type=Path, default=DEFAULT_MODEL_DIR)
    args = parser.parse_args()
    model_dir = args.model_dir.resolve()

    tokenizer = MarianTokenizer.from_pretrained(HF_MODEL_ID, revision=HF_REVISION)
    reference_model = MarianMTModel.from_pretrained(HF_MODEL_ID, revision=HF_REVISION).eval()
    encoded = tokenizer(list(CASES), return_tensors="pt", padding=True)
    with torch.inference_mode():
        generated = reference_model.generate(
            **encoded,
            max_new_tokens=MAX_NEW_TOKENS,
            num_beams=1,
            do_sample=False,
        )
    references = tokenizer.batch_decode(generated, skip_special_tokens=True)

    inverse_vocab, config = load_asset_config(model_dir)
    encoder = ort.InferenceSession(
        str(model_dir / "encoder_model.onnx"),
        providers=["CPUExecutionProvider"],
    )
    decoder = ort.InferenceSession(
        str(model_dir / "decoder_model.onnx"),
        providers=["CPUExecutionProvider"],
    )
    candidates = [
        translate_onnx(text, tokenizer, encoder, decoder, inverse_vocab, config)
        for text in CASES
    ]

    normalized_pairs = [
        (normalize(reference), normalize(candidate))
        for reference, candidate in zip(references, candidates)
    ]
    exact = sum(reference == candidate for reference, candidate in normalized_pairs)
    similarities = [
        SequenceMatcher(None, reference, candidate).ratio()
        for reference, candidate in normalized_pairs
    ]
    exact_rate = exact / len(CASES)
    mean_similarity = sum(similarities) / len(similarities)

    semantic_failures = []
    for text, concepts in CRITICAL_TERMS.items():
        output = normalize(candidates[CASES.index(text)])
        missing = [
            alternatives
            for alternatives in concepts
            if not any(term in output for term in alternatives)
        ]
        if missing:
            semantic_failures.append((text, candidates[CASES.index(text)], missing))

    print(
        f"VI->EN quality: exact={exact}/{len(CASES)} ({exact_rate:.1%}) "
        f"mean_similarity={mean_similarity:.4f} semantic_failures={len(semantic_failures)}"
    )
    for text, reference, candidate in zip(CASES, references, candidates):
        if normalize(reference) != normalize(candidate):
            print(f"DIFF {text!r}: fp32={reference!r} int8={candidate!r}")
    for text, output, missing in semantic_failures:
        print(f"SEMANTIC FAIL {text!r}: output={output!r} missing={missing}")

    # ponytail: lexical checks cover current conversation/safety domain; add BLEU/chrF
    # against a versioned labeled corpus when that product benchmark exists.
    assert exact_rate >= MIN_EXACT_RATE, f"exact parity {exact_rate:.1%} < {MIN_EXACT_RATE:.1%}"
    assert mean_similarity >= MIN_MEAN_SIMILARITY, (
        f"mean similarity {mean_similarity:.4f} < {MIN_MEAN_SIMILARITY:.4f}"
    )
    assert not semantic_failures, semantic_failures


if __name__ == "__main__":
    main()
