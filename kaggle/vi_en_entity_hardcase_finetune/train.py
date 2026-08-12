from __future__ import annotations

import json
import random
import subprocess
import sys
from collections import Counter
from pathlib import Path


subprocess.run(
    [
        sys.executable,
        "-m",
        "pip",
        "install",
        "-q",
        "transformers==4.46.3",
        "datasets==3.1.0",
        "accelerate==1.1.1",
        "sentencepiece>=0.2.0",
        "sacrebleu>=2.4.3",
    ],
    check=True,
)

import numpy as np
import sacrebleu
import torch
from datasets import Dataset, load_dataset
from transformers import (
    AutoModelForSeq2SeqLM,
    AutoTokenizer,
    DataCollatorForSeq2Seq,
    Seq2SeqTrainer,
    Seq2SeqTrainingArguments,
    set_seed,
)

INPUT_ROOT = Path("/kaggle/input")
OUTPUT = Path("/kaggle/working/vi_en_entity_hardcase_model")
SEED = 20260718
ENTITY_TRAIN_SIZE = 180_000
ENTITY_EVAL_SIZE = 5_000
GENERAL_TRAIN_LIMIT = 15_000
GENERAL_EVAL_LIMIT = 1_000


def number(rng: random.Random, minimum: int = 1, maximum: int = 9_999_999) -> int:
    if rng.random() < 0.35:
        return rng.choice([3, 402, 500, 1_200_000, 2_500_000, 9_999_999])
    return rng.randint(minimum, maximum)


def formatted(value: int, rng: random.Random) -> str:
    style = rng.randrange(3)
    if style == 0:
        return str(value)
    separator = "." if style == 1 else ","
    return f"{value:,}".replace(",", separator)


def row(source: str, target: str, expected: list[str], category: str) -> dict[str, object]:
    return {"source": source, "target": target, "expected": expected, "category": category}


def money_vnd(rng: random.Random) -> dict[str, object]:
    value = formatted(number(rng), rng)
    currency = rng.choice(["VND", "đồng", "₫"])
    entity = f"{value} {currency}" if currency != "₫" else f"{value}₫"
    target_entity = f"{value} VND"
    source, target = rng.choice(
        [
            (f"giá là {entity}", f"the price is {target_entity}"),
            (f"giá phòng là {entity} một đêm", f"the room costs {target_entity} per night"),
            (f"tổng cộng là {entity}", f"the total is {target_entity}"),
            (f"tôi muốn thanh toán {entity}", f"I want to pay {target_entity}"),
            (f"chi phí dự kiến {entity}", f"the estimated cost is {target_entity}"),
        ]
    )
    return row(source, target, [value, "VND"], "vnd")


def money_usd(rng: random.Random) -> dict[str, object]:
    value = str(number(rng, maximum=99_999))
    if rng.random() < 0.45:
        value = rng.choice(["5", "50", "500", "1200", "5000"])
    entity = "$" + value
    source, target = rng.choice(
        [
            (f"tôi cần đổi {entity}", f"I need to exchange {entity}"),
            (f"giá vé là {entity}", f"the ticket costs {entity}"),
            (f"ngân sách của tôi là {entity}", f"my budget is {entity}"),
            (f"tôi có {entity} tiền mặt", f"I have {entity} in cash"),
            (f"phí dịch vụ là {entity}", f"the service fee is {entity}"),
        ]
    )
    return row(source, target, [entity], "usd")


def booking(rng: random.Random) -> dict[str, object]:
    room = str(rng.choice([402, rng.randint(1, 9999)]))
    people = str(rng.choice([3, rng.randint(1, 12)]))
    source, target = rng.choice(
        [
            (f"tôi đặt phòng số {room} cho {people} người", f"I booked room {room} for {people} people"),
            (f"phòng {room} có {people} khách", f"room {room} has {people} guests"),
            (f"cho tôi phòng {room} dành cho {people} người", f"give me room {room} for {people} people"),
        ]
    )
    return row(source, target, [room, people], "booking")


def generic_number(rng: random.Random) -> dict[str, object]:
    value = formatted(number(rng), rng)
    source, target = rng.choice(
        [
            (f"mã xác nhận là {value}", f"the confirmation code is {value}"),
            (f"số thứ tự của tôi là {value}", f"my queue number is {value}"),
            (f"đơn hàng {value} đã sẵn sàng", f"order {value} is ready"),
            (f"hãy ghi lại số {value}", f"write down number {value}"),
        ]
    )
    return row(source, target, [value], "number")


def other_entity(rng: random.Random) -> dict[str, object]:
    category = rng.randrange(7)
    if category == 0:
        value = "0" + "".join(str(rng.randrange(10)) for _ in range(9))
        return row(f"số điện thoại là {value}", f"the phone number is {value}", [value], "phone")
    if category == 1:
        value = f"{rng.randint(1, 28):02d}/{rng.randint(1, 12):02d}/{rng.randint(2025, 2035)}"
        return row(f"cuộc họp diễn ra ngày {value}", f"the meeting is on {value}", [value], "date")
    if category == 2:
        value = f"{rng.randint(0, 23):02d}:{rng.choice([0, 5, 10, 15, 20, 30, 45, 50, 55]):02d}"
        return row(f"hãy đánh thức tôi lúc {value}", f"wake me up at {value}", [value], "time")
    if category == 3:
        code = rng.choice(["VN", "VJ", "QH", "SQ", "TG", "CX"]) + str(rng.randint(10, 9999))
        time = f"{rng.randint(0, 23):02d}:{rng.choice([0, 15, 30, 45]):02d}"
        return row(
            f"chuyến bay {code} khởi hành lúc {time}",
            f"flight {code} departs at {time}",
            [code, time],
            "flight",
        )
    if category == 4:
        value = f"{rng.randint(1, 100)}%"
        return row(f"pin còn {value}", f"the battery has {value} remaining", [value], "percent")
    if category == 5:
        value = f"{rng.randint(-5, 45)}°C"
        return row(f"nhiệt độ là {value}", f"the temperature is {value}", [value], "temperature")
    distance, weight = f"{rng.randint(1, 999)} km", f"{rng.randint(1, 50)} kg"
    return row(
        f"tôi đi {distance} với hành lý {weight}",
        f"I travel {distance} with {weight} of luggage",
        [distance, weight],
        "measurement",
    )


def entity_example(rng: random.Random) -> dict[str, object]:
    choice = rng.random()
    if choice < 0.30:
        return money_vnd(rng)
    if choice < 0.55:
        return money_usd(rng)
    if choice < 0.70:
        return generic_number(rng)
    if choice < 0.82:
        return booking(rng)
    return other_entity(rng)


def fixed_eval() -> list[dict[str, object]]:
    return [
        row("giá là 1.200.000 đồng", "the price is 1.200.000 VND", ["1.200.000", "VND"], "hard"),
        row("giá là 1200000 VND", "the price is 1200000 VND", ["1200000", "VND"], "hard"),
        row("tôi cần đổi $500", "I need to exchange $500", ["$500"], "hard"),
        row("tôi đặt phòng số 402 cho 3 người", "I booked room 402 for 3 people", ["402", "3"], "hard"),
        row("số điện thoại là 0912345678", "the phone number is 0912345678", ["0912345678"], "hard"),
        row("chuyến bay VN123 khởi hành lúc 18:45", "flight VN123 departs at 18:45", ["VN123", "18:45"], "hard"),
    ]


def load_general() -> tuple[list[dict[str, object]], list[dict[str, object]]]:
    urls = {
        "train": "https://huggingface.co/datasets/Tohrumi/iwslt15_en-vi_10k/resolve/main/data/train-00000-of-00001.parquet",
        "validation": "https://huggingface.co/datasets/Tohrumi/iwslt15_en-vi_10k/resolve/main/data/eval-00000-of-00001.parquet",
    }
    data = load_dataset("parquet", data_files=urls)

    def convert(split: str, limit: int) -> list[dict[str, object]]:
        return [
            row(item["translation"]["vi"], item["translation"]["en"], [], "general")
            for item in data[split].select(range(min(limit, len(data[split]))))
        ]

    return convert("train", GENERAL_TRAIN_LIMIT), convert("validation", GENERAL_EVAL_LIMIT)


def predict(model, tokenizer, rows: list[dict[str, object]], batch_size: int = 64) -> list[str]:
    predictions: list[str] = []
    model.eval()
    for start in range(0, len(rows), batch_size):
        batch = rows[start : start + batch_size]
        inputs = tokenizer(
            [str(item["source"]) for item in batch],
            return_tensors="pt",
            padding=True,
            truncation=True,
            max_length=96,
        ).to(model.device)
        with torch.inference_mode():
            output = model.generate(**inputs, max_new_tokens=96, num_beams=1, do_sample=False)
        predictions.extend(tokenizer.batch_decode(output, skip_special_tokens=True))
    return predictions


def retention(rows: list[dict[str, object]], predictions: list[str]) -> list[bool]:
    return [
        all(str(value) in prediction for value in item["expected"])
        for item, prediction in zip(rows, predictions)
    ]


def main() -> None:
    metrics_files = list(INPUT_ROOT.glob("**/vi_en_entity_model/metrics.json"))
    if not metrics_files:
        metrics_files = list(INPUT_ROOT.glob("**/metrics.json"))
    assert metrics_files, f"missing source model under {INPUT_ROOT}: {list(INPUT_ROOT.iterdir())}"
    base = metrics_files[0].parent
    print("BASE_MODEL", base)
    set_seed(SEED)
    rng = random.Random(SEED)
    general_train, general_eval = load_general()
    entity_train = [entity_example(rng) for _ in range(ENTITY_TRAIN_SIZE)]
    entity_eval = fixed_eval() + [entity_example(random.Random(SEED + i)) for i in range(ENTITY_EVAL_SIZE)]
    train_rows = entity_train + general_train
    rng.shuffle(train_rows)

    tokenizer = AutoTokenizer.from_pretrained(base, local_files_only=True)
    model = AutoModelForSeq2SeqLM.from_pretrained(base, local_files_only=True)
    model.to("cuda" if torch.cuda.is_available() else "cpu")

    baseline_predictions = predict(model, tokenizer, entity_eval)
    baseline_ok = retention(entity_eval, baseline_predictions)
    print("BASELINE_ENTITY_EXACT_MATCH", float(np.mean(baseline_ok)))
    for item, prediction, ok in zip(entity_eval[: len(fixed_eval())], baseline_predictions, baseline_ok):
        print("BASELINE_HARD", int(ok), item["source"], "=>", prediction)

    def tokenize(batch: dict[str, list[object]]) -> dict[str, object]:
        inputs = tokenizer([str(value) for value in batch["source"]], max_length=96, truncation=True)
        labels = tokenizer(
            text_target=[str(value) for value in batch["target"]],
            max_length=96,
            truncation=True,
        )
        inputs["labels"] = labels["input_ids"]
        return inputs

    train_data = Dataset.from_list(train_rows).map(
        tokenize,
        batched=True,
        remove_columns=["source", "target", "expected", "category"],
    )
    eval_rows = entity_eval[:1000] + general_eval
    eval_data = Dataset.from_list(eval_rows).map(
        tokenize,
        batched=True,
        remove_columns=["source", "target", "expected", "category"],
    )
    arguments = Seq2SeqTrainingArguments(
        output_dir="/kaggle/working/checkpoints",
        num_train_epochs=1.5,
        learning_rate=5e-6,
        warmup_ratio=0.03,
        weight_decay=0.01,
        per_device_train_batch_size=16,
        per_device_eval_batch_size=32,
        gradient_accumulation_steps=2,
        fp16=torch.cuda.is_available(),
        eval_strategy="steps",
        eval_steps=1000,
        save_strategy="steps",
        save_steps=1000,
        logging_steps=100,
        save_total_limit=2,
        load_best_model_at_end=True,
        metric_for_best_model="eval_loss",
        greater_is_better=False,
        report_to=[],
        dataloader_num_workers=2,
        seed=SEED,
    )
    trainer = Seq2SeqTrainer(
        model=model,
        args=arguments,
        train_dataset=train_data,
        eval_dataset=eval_data,
        processing_class=tokenizer,
        data_collator=DataCollatorForSeq2Seq(tokenizer, model=model, pad_to_multiple_of=8),
    )
    train_result = trainer.train()
    OUTPUT.mkdir(parents=True, exist_ok=True)
    trainer.save_model(OUTPUT)
    tokenizer.save_pretrained(OUTPUT)

    entity_predictions = predict(trainer.model, tokenizer, entity_eval)
    entity_ok = retention(entity_eval, entity_predictions)
    by_category: dict[str, float] = {}
    for category in sorted({str(item["category"]) for item in entity_eval}):
        indexes = [i for i, item in enumerate(entity_eval) if item["category"] == category]
        by_category[category] = float(np.mean([entity_ok[i] for i in indexes]))
    general_predictions = predict(trainer.model, tokenizer, general_eval)
    bleu = sacrebleu.corpus_bleu(
        general_predictions,
        [[str(item["target"]) for item in general_eval]],
    ).score
    metrics = {
        "base": str(base),
        "train_examples": len(train_rows),
        "train_categories": Counter(str(item["category"]) for item in entity_train),
        "baseline_entity_exact_match": float(np.mean(baseline_ok)),
        "entity_exact_match": float(np.mean(entity_ok)),
        "entity_by_category": by_category,
        "entity_failures": int(len(entity_ok) - sum(entity_ok)),
        "iwslt_bleu": bleu,
        "train_metrics": train_result.metrics,
    }
    (OUTPUT / "metrics.json").write_text(json.dumps(metrics, ensure_ascii=False, indent=2))
    with (OUTPUT / "entity_predictions.tsv").open("w", encoding="utf-8") as stream:
        stream.write("source\ttarget\tprediction\tcategory\tentities_ok\n")
        for item, prediction, ok in zip(entity_eval, entity_predictions, entity_ok):
            stream.write(
                f"{item['source']}\t{item['target']}\t{prediction}\t{item['category']}\t{int(ok)}\n"
            )
    for item, prediction, ok in zip(entity_eval[: len(fixed_eval())], entity_predictions, entity_ok):
        print("FINAL_HARD", int(ok), item["source"], "=>", prediction)
    print("FINAL_METRICS", json.dumps(metrics, ensure_ascii=False, default=dict))


if __name__ == "__main__":
    main()
