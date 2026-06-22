"""Broad int8-vs-fp32 quality eval. Decides whether all-int8 is shippable or the
decoder needs fp16. Reports each diff so we can judge benign vs harmful."""
import os, sys
import ref_infer
from onnx_e2e import OnnxSpokenNorm

APP = "/home/minhk/fast-translation-multi-opus/app/src/main/assets/models/norm/vi-spoken"

EVAL = [
    "tám giờ chín phút ngày mười tám tháng năm hai nghìn không trăm hai mươi hai",
    "hai tám tháng tư", "ngày mùng một tháng giêng", "ba mươi mốt tháng mười hai",
    "ba giờ năm mươi lăm phút", "bảy giờ rưỡi sáng", "mười hai giờ trưa",
    "lúc sáu giờ kém mười lăm", "hai giờ chiều", "chín giờ tối",
    "giảm năm mươi phần trăm", "tăng một trăm phần trăm", "khoảng bảy mươi lăm phần trăm",
    "giá một triệu hai trăm nghìn đồng", "năm trăm đô la", "hai mươi nghìn đồng",
    "gọi số không chín một hai ba bốn năm sáu bảy",
    "số điện thoại không tám không chín tám bảy sáu năm bốn ba hai một",
    "tôi có hai mươi ba người", "mua mười lăm cái bánh",
    "nhiệt độ ba mươi bảy độ", "cân nặng sáu mươi lăm ký",
    "năm hai nghìn không trăm hai mươi sáu", "thế kỷ hai mươi mốt",
    "một phần ba", "hai phần năm", "không phẩy năm",
    "chuyến bay lúc mười tám giờ bốn mươi", "hẹn gặp ngày mai lúc chín giờ",
    "đường số ba mươi tám", "phòng bốn trăm linh hai",
    "covid bùng phát ở scotland", "tỉ lệ một trên một nghìn",
]

def main():
    tok, model = ref_infer.load()
    onnx = OnnxSpokenNorm(os.path.join(APP, "encoder.onnx"), os.path.join(APP, "decoder.onnx"), tok)
    diffs = []
    for t in EVAL:
        pt = ref_infer.normalize(tok, model, t)
        on = onnx.normalize(t)
        if pt != on:
            diffs.append((t, pt, on))
    print(f"\n{len(EVAL)-len(diffs)}/{len(EVAL)} identical; {len(diffs)} diffs:\n")
    for t, pt, on in diffs:
        print(f"IN  : {t}")
        print(f"fp32: {pt!r}")
        print(f"int8: {on!r}\n")

if __name__ == "__main__":
    main()
