#!/usr/bin/env python3
"""
infer.py — 載入訓練好的 MicroAdd-17K 權重執行加法推論測試
"""

import argparse
import mlx.core as mx
from step1_model_config import ModelConfig, TrainConfig
from step2_digit_tokenizer import EOS_ID, decode_reversed_answer, encode_prompt
from step4_transformer_model import MicroAddTransformer


def predict_add(model: MicroAddTransformer, a: int, b: int) -> str:
    tokens = encode_prompt(a, b)
    gen = []
    for _ in range(6):
        logits = model(mx.array([tokens], dtype=mx.int32))
        next_id = int(mx.argmax(logits[0, -1, :]).item())
        gen.append(next_id)
        tokens.append(next_id)
        if next_id == EOS_ID:
            break
    return decode_reversed_answer(gen)


def main() -> None:
    parser = argparse.ArgumentParser(description="MicroAdd-17K 超迷你加法模型推論")
    parser.add_argument("--weights", default=TrainConfig().save_path, help="權重檔路徑 (.safetensors)")
    parser.add_argument(
        "--expr",
        nargs="+",
        default=["123+456", "999+1", "999+999", "508+492", "88+99", "0+7", "347+653"],
        help="要測試的加法算式（例如 123+456 999+1）",
    )
    args = parser.parse_args()

    model = MicroAddTransformer(ModelConfig())
    model.load_weights(args.weights)
    mx.eval(model.parameters())

    print(f"已載入權重：{args.weights} ({model.count_parameters():,} 參數)")
    print("-" * 52)
    for expr in args.expr:
        a_str, b_str = expr.replace(" ", "").split("+")
        a, b = int(a_str), int(b_str)
        pred = predict_add(model, a, b)
        truth = str(a + b)
        status = "PASS" if pred == truth else "FAIL"
        print(f"  {a:>3d} + {b:<3d} = {pred:<5s}  (正解: {truth:<5s})  [{status}]")


if __name__ == "__main__":
    main()
