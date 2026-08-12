"""
Export tokenizer assets for the Kotlin port + a parity fixture.

Outputs (into the app asset dir):
  spm_vocab.tsv  : one row per SentencePiece vocab id:  piece <TAB> score <TAB> fairseq_id
                   (score drives BPE merge order; fairseq_id is the MODEL input id,
                    looked up via dict.txt; specials <s>=0 <pad>=1 </s>=2 <unk>=3)
Outputs (into onnx-src, for the Kotlin unit test):
  tok_fixtures.tsv : text <TAB> space-joined input_ids   (oracle for Gate C)

Encode path the Kotlin side must reproduce:
  sp.EncodeAsPieces(text)  ->  pieces  ->  fairseq_id per piece  ->  [0] + ids + [2]
"""
from __future__ import annotations

import argparse
from pathlib import Path

import model_handling

HERE = Path(__file__).resolve().parent

FIXTURES = [
    "tám giờ chín phút ngày mười tám tháng năm hai nghìn không trăm hai mươi hai",
    "hai tám tháng tư",
    "ba giờ năm mươi lăm phút",
    "giảm năm mươi phần trăm",
    "gọi cho tôi số không chín một hai ba bốn năm sáu bảy",
    "tôi có hai mươi ba người",
    "Xin chào, hôm nay trời đẹp.",            # punctuation + capitals
    "COVID delta beta scotland",               # OOV English
    "giá là một triệu hai trăm nghìn đồng",
    "nhiệt độ ba mươi bảy độ C",
    "email test@example.com nhé",
    "  nhiều    khoảng   trắng  ",             # extra whitespace
    "café Saigon 2026!",
]


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--app-assets", required=True, type=Path)
    parser.add_argument("--fixtures-out", type=Path)
    args = parser.parse_args()
    app_assets = args.app_assets.resolve()
    app_assets.mkdir(parents=True, exist_ok=True)

    tok = model_handling.init_tokenizer()
    sp = tok.sp_model
    n = sp.GetPieceSize()

    out = app_assets / "spm_vocab.tsv"
    with out.open("w", encoding="utf-8") as f:
        for i in range(n):
            piece = sp.IdToPiece(i)
            score = sp.GetScore(i)
            fid = tok._convert_token_to_id(piece)
            f.write(f"{piece}\t{score}\t{fid}\n")
    print(f"wrote {out}  ({n} pieces)")

    fx = (args.fixtures_out or HERE / "tok_fixtures.tsv").resolve()
    fx.parent.mkdir(parents=True, exist_ok=True)
    with fx.open("w", encoding="utf-8") as f:
        for t in FIXTURES:
            ids = tok([t])["input_ids"][0]
            f.write(t + "\t" + " ".join(str(x) for x in ids) + "\n")
    print(f"wrote {fx}  ({len(FIXTURES)} fixtures)")

    # show a couple for sanity
    for t in FIXTURES[:3]:
        print("  ", repr(t), "->", tok([t])["input_ids"][0])


if __name__ == "__main__":
    main()
