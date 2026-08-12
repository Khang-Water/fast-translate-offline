from __future__ import annotations

import json
import random
import subprocess
import sys
from pathlib import Path


def install_dependencies() -> None:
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


install_dependencies()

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

MODEL_ID = "datnth1709/finetuned_HelsinkiNLP-opus-mt-vi-en_PhoMT"
MODEL_REVISION = "dae05c588558859aae8f5311381a7bf53329551f"
OUTPUT = Path("/kaggle/working/vi_en_entity_model")
SEED = 20260717
SYNTHETIC_TRAIN_SIZE = 60_000
SYNTHETIC_EVAL_SIZE = 2_000
GENERAL_TRAIN_LIMIT = 10_000
GENERAL_EVAL_LIMIT = 500


def amount(rng: random.Random) -> str:
    value = rng.choice(
        [
            rng.randint(1, 999),
            rng.randint(1_000, 9_999_999),
            rng.choice([50_000, 75_000, 100_000, 250_000, 500_000, 1_200_000, 2_500_000]),
        ]
    )
    return str(value)


def phone(rng: random.Random) -> str:
    return "0" + "".join(str(rng.randrange(10)) for _ in range(9))


def flight(rng: random.Random) -> str:
    return rng.choice(["VN", "VJ", "QH", "SQ", "TG", "CX"]) + str(rng.randint(10, 9999))


def make_entity_example(rng: random.Random) -> dict[str, object]:
    category = rng.randrange(10)
    if category == 0:
        entity = f"{amount(rng)} VND"
        pairs = [
            (f"giá phòng là {entity} một đêm", f"the room costs {entity} per night"),
            (f"tổng cộng là {entity}", f"the total is {entity}"),
            (f"tôi muốn thanh toán {entity}", f"I want to pay {entity}"),
        ]
        entities = [entity]
    elif category == 1:
        entity = "$" + str(rng.randint(1, 9_999))
        pairs = [
            (f"tôi cần đổi {entity}", f"I need to exchange {entity}"),
            (f"giá vé là {entity}", f"the ticket costs {entity}"),
            (f"ngân sách của tôi là {entity}", f"my budget is {entity}"),
        ]
        entities = [entity]
    elif category == 2:
        room = str(rng.randint(1, 9999))
        people = str(rng.randint(1, 12))
        pairs = [
            (f"tôi đặt phòng số {room} cho {people} người", f"I booked room {room} for {people} people"),
            (f"phòng {room} có {people} khách", f"room {room} has {people} guests"),
            (f"cho tôi phòng {room} dành cho {people} người", f"give me room {room} for {people} people"),
        ]
        entities = [room, people]
    elif category == 3:
        entity = phone(rng)
        pairs = [
            (f"số điện thoại của tôi là {entity}", f"my phone number is {entity}"),
            (f"hãy gọi cho tôi theo số {entity}", f"call me at {entity}"),
            (f"số liên hệ là {entity}", f"the contact number is {entity}"),
        ]
        entities = [entity]
    elif category == 4:
        day, month, year = rng.randint(1, 28), rng.randint(1, 12), rng.randint(2025, 2035)
        entity = f"{day:02d}/{month:02d}/{year}"
        pairs = [
            (f"tôi đặt phòng vào ngày {entity}", f"I booked the room for {entity}"),
            (f"cuộc họp diễn ra ngày {entity}", f"the meeting is on {entity}"),
            (f"vé của tôi có ngày {entity}", f"my ticket is dated {entity}"),
        ]
        entities = [entity]
    elif category == 5:
        entity = f"{rng.randint(0, 23):02d}:{rng.choice([0, 5, 10, 15, 20, 30, 45, 50, 55]):02d}"
        pairs = [
            (f"chuyến bay khởi hành lúc {entity}", f"the flight departs at {entity}"),
            (f"hãy đánh thức tôi lúc {entity}", f"wake me up at {entity}"),
            (f"nhà hàng đóng cửa lúc {entity}", f"the restaurant closes at {entity}"),
        ]
        entities = [entity]
    elif category == 6:
        code = flight(rng)
        time = f"{rng.randint(0, 23):02d}:{rng.choice([0, 15, 30, 45]):02d}"
        pairs = [
            (f"chuyến bay {code} khởi hành lúc {time}", f"flight {code} departs at {time}"),
            (f"tôi cần kiểm tra chuyến {code} lúc {time}", f"I need to check flight {code} at {time}"),
            (f"cổng lên máy bay của {code} mở lúc {time}", f"the boarding gate for {code} opens at {time}"),
        ]
        entities = [code, time]
    elif category == 7:
        entity = f"{rng.randint(1, 100)}%"
        pairs = [
            (f"sản phẩm này giảm giá {entity}", f"this product is discounted by {entity}"),
            (f"tôi đã thanh toán {entity}", f"I paid {entity}"),
            (f"pin còn {entity}", f"the battery has {entity} remaining"),
        ]
        entities = [entity]
    elif category == 8:
        entity = f"{rng.randint(-5, 45)}°C"
        pairs = [
            (f"nhiệt độ là {entity}", f"the temperature is {entity}"),
            (f"phòng đang ở mức {entity}", f"the room is at {entity}"),
            (f"hôm nay trời {entity}", f"it is {entity} today"),
        ]
        entities = [entity]
    else:
        distance = f"{rng.randint(1, 999)} km"
        weight = f"{rng.randint(1, 50)} kg"
        pairs = [
            (f"địa điểm cách đây {distance}", f"the place is {distance} away"),
            (f"hành lý nặng {weight}", f"the luggage weighs {weight}"),
            (f"tôi đi {distance} với hành lý {weight}", f"I travel {distance} with {weight} of luggage"),
        ]
        source, target = rng.choice(pairs)
        entities = [value for value in (distance, weight) if value in source]
        return {"source": source, "target": target, "entities": entities, "kind": "entity"}
    source, target = rng.choice(pairs)
    return {"source": source, "target": target, "entities": entities, "kind": "entity"}


def synthetic_dataset(size: int, seed: int) -> list[dict[str, object]]:
    rng = random.Random(seed)
    return [make_entity_example(rng) for _ in range(size)]


def load_general_data() -> tuple[list[dict[str, object]], list[dict[str, object]]]:
    urls = {
        "train": "https://huggingface.co/datasets/Tohrumi/iwslt15_en-vi_10k/resolve/main/data/train-00000-of-00001.parquet",
        "validation": "https://huggingface.co/datasets/Tohrumi/iwslt15_en-vi_10k/resolve/main/data/eval-00000-of-00001.parquet",
    }
    data = load_dataset("parquet", data_files=urls)

    def convert(split: str, limit: int) -> list[dict[str, object]]:
        return [
            {
                "source": row["translation"]["vi"],
                "target": row["translation"]["en"],
                "entities": [],
                "kind": "general",
            }
            for row in data[split].select(range(min(limit, len(data[split]))))
        ]

    return convert("train", GENERAL_TRAIN_LIMIT), convert("validation", GENERAL_EVAL_LIMIT)


def generate_predictions(model, tokenizer, rows: list[dict[str, object]], batch_size: int = 32) -> list[str]:
    predictions: list[str] = []
    model.eval()
    for start in range(0, len(rows), batch_size):
        batch = rows[start : start + batch_size]
        encoded = tokenizer(
            [str(row["source"]) for row in batch],
            return_tensors="pt",
            padding=True,
            truncation=True,
            max_length=96,
        ).to(model.device)
        with torch.inference_mode():
            output = model.generate(**encoded, max_new_tokens=96, num_beams=1)
        predictions.extend(tokenizer.batch_decode(output, skip_special_tokens=True))
    return predictions


def main() -> None:
    set_seed(SEED)
    rng = random.Random(SEED)
    general_train, general_eval = load_general_data()
    entity_train = synthetic_dataset(SYNTHETIC_TRAIN_SIZE, SEED)
    entity_eval = synthetic_dataset(SYNTHETIC_EVAL_SIZE, SEED + 1)
    train_rows = entity_train + general_train
    eval_rows = entity_eval[:500] + general_eval
    rng.shuffle(train_rows)
    rng.shuffle(eval_rows)

    tokenizer = AutoTokenizer.from_pretrained(MODEL_ID, revision=MODEL_REVISION)
    model = AutoModelForSeq2SeqLM.from_pretrained(MODEL_ID, revision=MODEL_REVISION)
    model.to("cuda" if torch.cuda.is_available() else "cpu")
    baseline_rows = entity_eval[:500]
    baseline_predictions = generate_predictions(model, tokenizer, baseline_rows)
    baseline_exact = float(
        np.mean(
            [
                all(str(entity) in prediction for entity in row["entities"])
                for row, prediction in zip(baseline_rows, baseline_predictions)
            ]
        )
    )
    print("BASELINE_ENTITY_EXACT_MATCH", baseline_exact)

    def tokenize(batch: dict[str, list[object]]) -> dict[str, object]:
        inputs = tokenizer(
            [str(value) for value in batch["source"]],
            max_length=96,
            truncation=True,
        )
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
        remove_columns=["source", "target", "entities", "kind"],
    )
    eval_data = Dataset.from_list(eval_rows).map(
        tokenize,
        batched=True,
        remove_columns=["source", "target", "entities", "kind"],
    )

    arguments = Seq2SeqTrainingArguments(
        output_dir="/kaggle/working/checkpoints",
        num_train_epochs=1.5,
        learning_rate=1e-5,
        warmup_ratio=0.05,
        weight_decay=0.01,
        per_device_train_batch_size=16,
        per_device_eval_batch_size=32,
        gradient_accumulation_steps=2,
        fp16=torch.cuda.is_available(),
        eval_strategy="steps",
        eval_steps=500,
        save_strategy="steps",
        save_steps=500,
        logging_steps=50,
        save_total_limit=2,
        load_best_model_at_end=True,
        metric_for_best_model="eval_loss",
        greater_is_better=False,
        report_to=[],
        dataloader_num_workers=2,
        generation_max_length=96,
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

    entity_predictions = generate_predictions(trainer.model, tokenizer, entity_eval)
    exact_entities = [
        all(str(entity) in prediction for entity in row["entities"])
        for row, prediction in zip(entity_eval, entity_predictions)
    ]
    general_predictions = generate_predictions(trainer.model, tokenizer, general_eval)
    bleu = sacrebleu.corpus_bleu(
        general_predictions,
        [[str(row["target"]) for row in general_eval]],
    ).score
    metrics = {
        "model": MODEL_ID,
        "revision": MODEL_REVISION,
        "train_examples": len(train_rows),
        "entity_exact_match": float(np.mean(exact_entities)),
        "baseline_entity_exact_match_500": baseline_exact,
        "entity_failures": int(len(exact_entities) - sum(exact_entities)),
        "iwslt_bleu": bleu,
        "train_metrics": train_result.metrics,
    }
    (OUTPUT / "metrics.json").write_text(json.dumps(metrics, ensure_ascii=False, indent=2))
    with (OUTPUT / "entity_predictions.tsv").open("w", encoding="utf-8") as stream:
        stream.write("source\ttarget\tprediction\tentities_ok\n")
        for row, prediction, ok in zip(entity_eval, entity_predictions, exact_entities):
            stream.write(
                f"{row['source']}\t{row['target']}\t{prediction}\t{int(ok)}\n"
            )
    print("FINAL_METRICS", json.dumps(metrics, ensure_ascii=False))


if __name__ == "__main__":
    main()
