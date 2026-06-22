#!/usr/bin/env python3
"""Manual EN->VI quality probe for base OPUS vs PhoMT-finetuned OPUS."""

from __future__ import annotations

import argparse
import json
from dataclasses import asdict, dataclass
from pathlib import Path

import torch
from transformers import AutoModelForSeq2SeqLM, AutoTokenizer


MODELS = {
    "opus_base": "Helsinki-NLP/opus-mt-en-vi",
    "phomt_finetune": "datnth1709/finetuned_HelsinkiNLP-opus-mt-en-vi_PhoMT",
}


@dataclass(frozen=True)
class Case:
    category: str
    text: str
    note: str


CASES = [
    Case("greeting", "Hello, how are you today?", "common short conversation"),
    Case("temporal-single", "Tomorrow.", "single-word time adverb regression"),
    Case("asr-noisy", "i want to book a table for two at seven thirty", "lowercase ASR-like command with number/time"),
    Case("app-command", "Please translate this sentence into Vietnamese.", "literal app usage"),
    Case("travel", "The train was delayed because of heavy rain in Da Nang.", "locations plus cause"),
    Case("medical", "Patient 247 is a 28-year-old man living in Binh Thanh District, Ho Chi Minh City.", "PhoMT/news-like named entities"),
    Case("legal-news", "The court ordered all legal entities liquidated and their properties confiscated.", "formal news/legal phrasing"),
    Case("tech", "The app runs speech recognition, machine translation, and text to speech on the phone.", "technical terminology"),
    Case("edge", "Don't turn off the microphone until the recording is finished.", "negation and instruction"),
]


NUMBER_WORDS = {
    "zero": 0,
    "oh": 0,
    "one": 1,
    "two": 2,
    "three": 3,
    "four": 4,
    "five": 5,
    "six": 6,
    "seven": 7,
    "eight": 8,
    "nine": 9,
    "ten": 10,
    "eleven": 11,
    "twelve": 12,
    "thirteen": 13,
    "fourteen": 14,
    "fifteen": 15,
    "sixteen": 16,
    "seventeen": 17,
    "eighteen": 18,
    "nineteen": 19,
    "twenty": 20,
    "thirty": 30,
    "forty": 40,
    "fifty": 50,
}


def truecase_first_alpha(text: str) -> str:
    for idx, char in enumerate(text):
        if char.isalpha():
            return text[:idx] + char.upper() + text[idx + 1 :]
    return text


def app_like_en_preprocess(text: str) -> str:
    """Small Python mirror of EN app normalization for manual probe cases."""

    words = text.split()
    out: list[str] = []
    idx = 0
    while idx < len(words):
        word = words[idx].strip(".,!?;:").lower()
        next_word = words[idx + 1].strip(".,!?;:").lower() if idx + 1 < len(words) else ""
        prev_word = out[-1].lower() if out else ""

        if (
            prev_word in {"at", "around", "about", "by", "before", "after"}
            and word in NUMBER_WORDS
            and next_word in NUMBER_WORDS
            and 1 <= NUMBER_WORDS[word] <= 23
            and 0 <= NUMBER_WORDS[next_word] <= 59
        ):
            out.append(f"{NUMBER_WORDS[word]}:{NUMBER_WORDS[next_word]:02d}")
            idx += 2
            continue

        if word in NUMBER_WORDS and next_word in {"people", "persons", "items", "files", "tickets"}:
            out.append(str(NUMBER_WORDS[word]))
            idx += 1
            continue

        out.append(words[idx])
        idx += 1

    return truecase_first_alpha(" ".join(out))


def case_variants(case: Case) -> list[tuple[str, str]]:
    raw_lower = case.text.lower().rstrip(".")
    return [
        ("original", case.text),
        ("asr_lower", raw_lower),
        ("app_like_preprocess", app_like_en_preprocess(raw_lower)),
    ]


def translate(model_name: str, tokenizer, model, text: str) -> str:
    inputs = tokenizer(text, return_tensors="pt")
    with torch.inference_mode():
        output = model.generate(
            **inputs,
            max_new_tokens=96,
            num_beams=5,
            do_sample=False,
        )
    return tokenizer.decode(output[0], skip_special_tokens=True)


def run_cases() -> list[dict[str, str]]:
    loaded = {}
    for label, model_id in MODELS.items():
        tokenizer = AutoTokenizer.from_pretrained(model_id, local_files_only=True)
        model = AutoModelForSeq2SeqLM.from_pretrained(model_id, local_files_only=True)
        model.eval()
        loaded[label] = (tokenizer, model)

    rows = []
    row_index = 1
    for case in CASES:
        for variant, input_text in case_variants(case):
            base = translate("opus_base", *loaded["opus_base"], input_text)
            fine = translate("phomt_finetune", *loaded["phomt_finetune"], input_text)
            rows.append(
                {
                    "index": row_index,
                    **asdict(case),
                    "variant": variant,
                    "input_text": input_text,
                    "opus_base": base,
                    "phomt_finetune": fine,
                }
            )
            row_index += 1
    return rows


def write_markdown(rows: list[dict[str, str]], path: Path) -> None:
    lines = [
        "# Manual EN->VI MT Quality Probe",
        "",
        "| # | Category | Variant | Input | OPUS base | PhoMT finetune | Note |",
        "|---:|---|---|---|---|---|---|",
    ]
    for row in rows:
        lines.append(
            "| {index} | {category} | {variant} | {input_text} | {opus_base} | {phomt_finetune} | {note} |".format(
                **row
            )
        )
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--jsonl-out", type=Path)
    parser.add_argument("--md-out", type=Path)
    args = parser.parse_args()

    rows = run_cases()

    if args.jsonl_out:
        args.jsonl_out.parent.mkdir(parents=True, exist_ok=True)
        args.jsonl_out.write_text(
            "\n".join(json.dumps(row, ensure_ascii=False) for row in rows) + "\n",
            encoding="utf-8",
        )
    if args.md_out:
        args.md_out.parent.mkdir(parents=True, exist_ok=True)
        write_markdown(rows, args.md_out)

    print("# Manual EN->VI MT quality probe\n")
    print("| # | Category | Variant | Input | OPUS base | PhoMT finetune | Note |")
    print("|---:|---|---|---|---|---|---|")
    for row in rows:
        print(
            "| {index} | {category} | {variant} | {input_text} | {opus_base} | {phomt_finetune} | {note} |".format(
                **row
            )
        )


if __name__ == "__main__":
    main()
