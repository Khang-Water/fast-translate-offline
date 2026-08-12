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
OUTPUT = Path("/kaggle/working/vi_en_construction_model")
SEED = 20260718
CONSTRUCTION_TRAIN_SIZE = 100_000
CONSTRUCTION_EVAL_SIZE = 3_000
ENTITY_REPLAY_SIZE = 30_000
GENERAL_TRAIN_LIMIT = 15_000
GENERAL_EVAL_LIMIT = 1_000

MACHINERY = [
    ("xe nâng", "forklift"),
    ("máy xúc", "excavator"),
    ("máy ủi", "bulldozer"),
    ("cần cẩu", "crane"),
    ("xe ben", "dump truck"),
    ("xe lu", "road roller"),
    ("máy trộn bê tông", "concrete mixer"),
    ("máy khoan", "drill"),
    ("máy phát điện", "generator"),
    ("máy cắt", "cutting machine"),
    ("máy hàn", "welding machine"),
    ("pa lăng", "hoist"),
]

PPE = [
    ("mũ bảo hộ", "hard hat"),
    ("kính bảo hộ", "safety glasses"),
    ("áo phản quang", "high-visibility vest"),
    ("giày bảo hộ", "safety boots"),
    ("dây đai an toàn", "safety harness"),
    ("găng tay bảo hộ", "protective gloves"),
    ("nút tai chống ồn", "earplugs"),
    ("mặt nạ phòng độc", "respirator"),
]

STRUCTURES = [
    ("giàn giáo", "scaffolding"),
    ("lan can bảo vệ", "guardrail"),
    ("thang", "ladder"),
    ("hố đào", "excavation"),
    ("rãnh đào", "trench"),
    ("ván khuôn", "formwork"),
    ("cốt thép", "rebar"),
    ("dầm", "beam"),
    ("cột", "column"),
    ("sàn bê tông", "concrete slab"),
    ("lưới an toàn", "safety net"),
    ("rào chắn", "barrier"),
]

HAZARDS = [
    ("vật rơi", "falling objects"),
    ("tải đang treo", "suspended load"),
    ("điện cao thế", "high voltage"),
    ("bề mặt trơn trượt", "slippery surface"),
    ("khu vực cấm", "restricted area"),
    ("mép sàn hở", "open floor edge"),
    ("khí độc", "toxic gas"),
    ("tiếng ồn lớn", "high noise level"),
]


def row(source: str, target: str, expected: list[str], category: str) -> dict[str, object]:
    return {"source": source, "target": target, "expected": expected, "category": category}


def zone(rng: random.Random) -> str:
    return rng.choice(["A2", "B1", "C3", "D4", f"A{rng.randint(1, 9)}"])


def machinery_example(rng: random.Random) -> dict[str, object]:
    vi, en = rng.choice(MACHINERY)
    number = rng.choice([3, 7, 12, rng.randint(1, 99)])
    meters = rng.choice([2, 3, 5, 10])
    area = zone(rng)
    source, target = rng.choice(
        [
            (f"cẩn thận {vi} phía trước", f"be careful, there is a {en} ahead"),
            (f"có {vi} phía trước, hãy giữ khoảng cách", f"there is a {en} ahead, keep clear"),
            (f"dừng {vi} số {number} ngay lập tức", f"stop {en} {number} immediately"),
            (f"dừng {vi} số {number} tại khu vực {area}", f"stop {en} {number} in zone {area}"),
            (f"{vi} đang di chuyển về phía khu vực {area}", f"the {en} is moving toward zone {area}"),
            (f"giữ khoảng cách {meters} mét với {vi}", f"keep {meters} meters away from the {en}"),
            (f"không đi vào đường di chuyển của {vi}", f"do not enter the {en}'s travel path"),
            (f"chỉ người được phép mới được vận hành {vi}", f"only authorized workers may operate the {en}"),
            (f"kiểm tra {vi} trước khi bắt đầu ca", f"inspect the {en} before the shift starts"),
        ]
    )
    return row(source, target, [en], "machinery")


def ppe_example(rng: random.Random) -> dict[str, object]:
    vi, en = rng.choice(PPE)
    if rng.random() < 0.25:
        other_vi, other_en = rng.choice([item for item in PPE if item != (vi, en)])
        return row(
            f"đeo {vi} và {other_vi}",
            f"wear {en} and {other_en}",
            [en, other_en],
            "ppe",
        )
    source, target = rng.choice(
        [
            (f"hãy đeo {vi}", f"wear your {en}"),
            (f"mọi công nhân phải sử dụng {vi}", f"all workers must use {en}"),
            (f"kiểm tra {vi} trước khi vào công trường", f"check your {en} before entering the site"),
            (f"không được tháo {vi} trong khu vực làm việc", f"do not remove your {en} in the work area"),
            (f"{vi} của bạn chưa được cài đúng", f"your {en} is not fitted correctly"),
        ]
    )
    return row(source, target, [en], "ppe")


def structure_example(rng: random.Random) -> dict[str, object]:
    vi, en = rng.choice(STRUCTURES)
    floor = rng.choice([2, 3, 4, 5, rng.randint(1, 20)])
    source, target = rng.choice(
        [
            (f"kiểm tra {vi} ở tầng {floor}", f"inspect the {en} on floor {floor}"),
            (f"không sử dụng {vi} khi chưa được nghiệm thu", f"do not use the {en} before it is approved"),
            (f"giữ khu vực quanh {vi} thông thoáng", f"keep the area around the {en} clear"),
            (f"{vi} cần được gia cố ngay", f"the {en} must be reinforced immediately"),
            (f"không tự ý tháo {vi}", f"do not remove the {en} without authorization"),
        ]
    )
    return row(source, target, [en], "structure")


def hazard_example(rng: random.Random) -> dict[str, object]:
    vi, en = rng.choice(HAZARDS)
    source, target = rng.choice(
        [
            (f"cảnh báo {vi} ở phía trước", f"warning, {en} ahead"),
            (f"tránh xa khu vực có {vi}", f"keep away from the area with {en}"),
            (f"báo cho giám sát khi phát hiện {vi}", f"notify the supervisor when you detect {en}"),
            (f"không đứng dưới {vi}", f"do not stand under the {en}"),
            (f"dừng công việc vì có {vi}", f"stop work because of {en}"),
        ]
    )
    return row(source, target, [en], "hazard")


def command_example(rng: random.Random) -> dict[str, object]:
    commands = [
        ("dừng máy ngay", "stop the machine immediately", ["stop", "machine"]),
        ("tắt nguồn điện trước khi sửa máy", "switch off the power before repairing the machine", ["power", "machine"]),
        ("khóa và treo thẻ nguồn điện", "lock out and tag out the power source", ["lock", "tag"]),
        ("sơ tán khỏi khu vực ngay", "evacuate the area immediately", ["evacuate"]),
        ("giữ khoảng cách an toàn", "keep a safe distance", ["safe distance"]),
        ("không đứng dưới tải đang treo", "do not stand under a suspended load", ["suspended load"]),
        ("có người đang làm việc trên cao", "workers are working at height", ["working at height"]),
        ("chờ tín hiệu của người hướng dẫn", "wait for the signaler's instruction", ["wait", "signal"]),
        ("lối thoát hiểm phải luôn thông thoáng", "keep the emergency exit clear at all times", ["emergency exit"]),
        ("gọi cấp cứu và báo cho giám sát", "call emergency services and notify the supervisor", ["emergency", "supervisor"]),
    ]
    source, target, expected = rng.choice(commands)
    return row(source, target, expected, "command")


def construction_example(rng: random.Random) -> dict[str, object]:
    choice = rng.random()
    if choice < 0.35:
        return machinery_example(rng)
    if choice < 0.55:
        return ppe_example(rng)
    if choice < 0.75:
        return structure_example(rng)
    if choice < 0.90:
        return hazard_example(rng)
    return command_example(rng)


def entity_replay(rng: random.Random) -> dict[str, object]:
    choice = rng.randrange(5)
    if choice == 0:
        value = rng.choice(["1.200.000", "1200000", "2.500.000", f"{rng.randint(1, 9999999)}"])
        return row(f"giá là {value} đồng", f"the price is {value} VND", [value, "VND"], "entity")
    if choice == 1:
        value = rng.choice(["$500", "$50", "$1200", f"${rng.randint(1, 99999)}"])
        return row(f"tôi cần đổi {value}", f"I need to exchange {value}", [value], "entity")
    if choice == 2:
        room, people = str(rng.choice([402, rng.randint(1, 9999)])), str(rng.choice([3, rng.randint(1, 12)]))
        return row(
            f"tôi đặt phòng số {room} cho {people} người",
            f"I booked room {room} for {people} people",
            [room, people],
            "entity",
        )
    if choice == 3:
        phone = "0" + "".join(str(rng.randrange(10)) for _ in range(9))
        return row(f"số điện thoại là {phone}", f"the phone number is {phone}", [phone], "entity")
    code = rng.choice(["VN", "VJ", "QH"]) + str(rng.randint(10, 9999))
    time = f"{rng.randint(0, 23):02d}:{rng.choice([0, 15, 30, 45]):02d}"
    return row(f"chuyến bay {code} khởi hành lúc {time}", f"flight {code} departs at {time}", [code, time], "entity")


def fixed_eval() -> list[dict[str, object]]:
    return [
        row("cẩn thận xe nâng phía trước", "be careful, there is a forklift ahead", ["forklift"], "fixed"),
        row("có xe nâng phía trước, hãy giữ khoảng cách", "there is a forklift ahead, keep clear", ["forklift"], "fixed"),
        row("dừng xe nâng số 3 tại khu vực A2", "stop forklift 3 in zone A2", ["forklift", "3", "A2"], "fixed"),
        row("kiểm tra giàn giáo ở tầng 4", "inspect the scaffolding on floor 4", ["scaffolding", "4"], "fixed"),
        row("đeo mũ bảo hộ và áo phản quang", "wear a hard hat and a high-visibility vest", ["hard hat", "high-visibility vest"], "fixed"),
        row("không đứng dưới tải đang treo", "do not stand under a suspended load", ["suspended load"], "fixed"),
        row("tắt nguồn điện trước khi sửa máy", "switch off the power before repairing the machine", ["power", "machine"], "fixed"),
        row("giá là 1.200.000 đồng", "the price is 1.200.000 VND", ["1.200.000", "VND"], "entity_fixed"),
        row("tôi cần đổi $500", "I need to exchange $500", ["$500"], "entity_fixed"),
        row("tôi đặt phòng số 402 cho 3 người", "I booked room 402 for 3 people", ["402", "3"], "entity_fixed"),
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
        all(str(value).lower() in prediction.lower() for value in item["expected"])
        for item, prediction in zip(rows, predictions)
    ]


def main() -> None:
    candidates = list(INPUT_ROOT.glob("**/vi_en_entity_hardcase_model"))
    assert candidates, f"missing hardcase model under {INPUT_ROOT}"
    base = candidates[0]
    print("BASE_MODEL", base)
    set_seed(SEED)
    rng = random.Random(SEED)

    general_train, general_eval = load_general()
    construction_train = [construction_example(rng) for _ in range(CONSTRUCTION_TRAIN_SIZE)]
    entity_train = [entity_replay(rng) for _ in range(ENTITY_REPLAY_SIZE)]
    construction_eval = fixed_eval() + [
        construction_example(random.Random(SEED + 10_000 + index))
        for index in range(CONSTRUCTION_EVAL_SIZE)
    ]
    entity_eval = [entity_replay(random.Random(SEED + 20_000 + index)) for index in range(1_000)]
    train_rows = construction_train + entity_train + general_train
    rng.shuffle(train_rows)

    tokenizer = AutoTokenizer.from_pretrained(base, local_files_only=True)
    model = AutoModelForSeq2SeqLM.from_pretrained(base, local_files_only=True)
    model.to("cuda" if torch.cuda.is_available() else "cpu")

    baseline_predictions = predict(model, tokenizer, construction_eval)
    baseline_ok = retention(construction_eval, baseline_predictions)
    for item, prediction, ok in zip(fixed_eval(), baseline_predictions, baseline_ok):
        print("BASELINE_FIXED", int(ok), item["source"], "=>", prediction)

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
    eval_rows = construction_eval[:1500] + entity_eval + general_eval
    eval_data = Dataset.from_list(eval_rows).map(
        tokenize,
        batched=True,
        remove_columns=["source", "target", "expected", "category"],
    )
    arguments = Seq2SeqTrainingArguments(
        output_dir="/kaggle/working/checkpoints",
        num_train_epochs=1.25,
        learning_rate=3e-6,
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

    construction_predictions = predict(trainer.model, tokenizer, construction_eval)
    construction_ok = retention(construction_eval, construction_predictions)
    entity_predictions = predict(trainer.model, tokenizer, entity_eval)
    entity_ok = retention(entity_eval, entity_predictions)
    general_predictions = predict(trainer.model, tokenizer, general_eval)
    bleu = sacrebleu.corpus_bleu(
        general_predictions,
        [[str(item["target"]) for item in general_eval]],
    ).score
    by_category: dict[str, float] = {}
    for category in sorted({str(item["category"]) for item in construction_eval}):
        indexes = [i for i, item in enumerate(construction_eval) if item["category"] == category]
        by_category[category] = float(np.mean([construction_ok[i] for i in indexes]))

    metrics = {
        "base": str(base),
        "train_examples": len(train_rows),
        "train_categories": Counter(str(item["category"]) for item in train_rows),
        "baseline_construction_retention": float(np.mean(baseline_ok)),
        "construction_retention": float(np.mean(construction_ok)),
        "construction_by_category": by_category,
        "entity_retention": float(np.mean(entity_ok)),
        "iwslt_bleu": bleu,
        "train_metrics": train_result.metrics,
    }
    (OUTPUT / "metrics.json").write_text(json.dumps(metrics, ensure_ascii=False, indent=2, default=dict))
    with (OUTPUT / "construction_predictions.tsv").open("w", encoding="utf-8") as stream:
        stream.write("source\ttarget\tprediction\tcategory\tterms_ok\n")
        for item, prediction, ok in zip(construction_eval, construction_predictions, construction_ok):
            stream.write(
                f"{item['source']}\t{item['target']}\t{prediction}\t{item['category']}\t{int(ok)}\n"
            )
    for item, prediction, ok in zip(fixed_eval(), construction_predictions, construction_ok):
        print("FINAL_FIXED", int(ok), item["source"], "=>", prediction)
    print("FINAL_METRICS", json.dumps(metrics, ensure_ascii=False, default=dict))


if __name__ == "__main__":
    main()
