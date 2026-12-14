#!/usr/bin/env python3
"""
train.py — 在 Apple M1 Metal GPU 上訓練 MicroAdd-17K 並驗證未見測試集準確率
"""

import math
import random
import time
from pathlib import Path

import mlx.core as mx
import mlx.nn as nn
import mlx.optimizers as optim

from step1_model_config import ModelConfig, TrainConfig
from step2_digit_tokenizer import decode_reversed_answer, encode_prompt
from step3_addition_dataset import is_test_pair, sample_batch
from step4_transformer_model import MicroAddTransformer


def evaluate_exact_match(model: MicroAddTransformer, max_operand: int, num_samples: int, seed: int = 999) -> float:
    """在完全未見過的測試集 (a, b) 上以整批貪婪解碼驗證整題完全答對率。"""
    rng = random.Random(seed)
    pairs = []
    while len(pairs) < num_samples:
        a = rng.randint(0, max_operand)
        b = rng.randint(0, max_operand)
        if is_test_pair(a, b):
            pairs.append((a, b))

    # 固定 3 位數補零輸入長度皆相同（9 tokens），可直接整批並行生成 5 步（4 位答案 + <EOS>）
    tokens = mx.array([encode_prompt(a, b) for a, b in pairs], dtype=mx.int32)  # [N, 9]
    gen_cols = []
    for _ in range(5):
        logits = model(tokens)
        next_ids = mx.argmax(logits[:, -1, :], axis=-1).astype(mx.int32)  # [N]
        gen_cols.append(next_ids)
        tokens = mx.concatenate([tokens, next_ids[:, None]], axis=1)
    gen_mat = mx.stack(gen_cols, axis=1).tolist()  # [N, 5]

    correct = sum(
        1 for (a, b), gen in zip(pairs, gen_mat) if decode_reversed_answer(gen) == str(a + b)
    )
    return correct / num_samples


def main() -> None:
    mcfg = ModelConfig()
    tcfg = TrainConfig()
    mx.random.seed(tcfg.seed)
    rng = random.Random(tcfg.seed)

    model = MicroAddTransformer(mcfg)
    mx.eval(model.parameters())
    total_params = model.count_parameters()

    print("=" * 68)
    print(f"MicroAdd-57K 訓練啟動 | 裝置: {mx.default_device()}")
    print(f"總參數量: {total_params:,} 參數 (FP16 權重約 {total_params * 2 / 1024:.1f} KB)")
    print("=" * 68)

    def loss_fn(net: MicroAddTransformer, x: mx.array, y: mx.array, mask: mx.array) -> mx.array:
        logits = net(x)  # [B, T, V]
        per_tok = nn.losses.cross_entropy(logits, y, reduction="none")  # [B, T]
        return mx.sum(per_tok * mask) / mx.maximum(mx.sum(mask), 1.0)

    loss_and_grad = nn.value_and_grad(model, loss_fn)
    optimizer = optim.AdamW(learning_rate=tcfg.lr, weight_decay=tcfg.weight_decay)

    t0 = time.perf_counter()
    for step in range(1, tcfg.steps + 1):
        # Warmup + Cosine 學習率排程
        if step <= tcfg.warmup_steps:
            lr = tcfg.lr * (step / tcfg.warmup_steps)
        else:
            prog = (step - tcfg.warmup_steps) / max(1, tcfg.steps - tcfg.warmup_steps)
            lr = tcfg.lr * (0.1 + 0.9 * 0.5 * (1.0 + math.cos(math.pi * prog)))
        optimizer.learning_rate = lr

        x, y, mask = sample_batch(tcfg.batch_size, tcfg.max_operand, mcfg.max_seq_len, rng, split="train")
        loss, grads = loss_and_grad(model, x, y, mask)
        optimizer.update(model, grads)
        mx.eval(model.parameters(), optimizer.state, loss)

        if step == 1 or step % tcfg.eval_every == 0 or step == tcfg.steps:
            acc = evaluate_exact_match(model, tcfg.max_operand, tcfg.eval_samples)
            elapsed = time.perf_counter() - t0
            print(
                f"Step {step:4d}/{tcfg.steps} | loss={float(loss.item()):.4f} | "
                f"未見測試集精準率={acc * 100:5.1f}% | lr={lr:.5f} | 耗時={elapsed:5.1f}s"
            )

    save_path = Path(tcfg.save_path)
    save_path.parent.mkdir(parents=True, exist_ok=True)
    model.save_weights(str(save_path))
    size_kb = save_path.stat().st_size / 1024.0
    print("=" * 68)
    print(f"[完成] 權重已儲存至：{save_path} ({size_kb:.1f} KB)")
    print("=" * 68)


if __name__ == "__main__":
    main()
