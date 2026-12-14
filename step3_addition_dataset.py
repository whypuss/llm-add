"""
dataset.py — 3 位數加法資料生成器（嚴格切分訓練/測試集 + Prompt Masking）

規則：
  1. 以確定性雜湊將所有 (a, b) 切分為 90% 訓練集 / 10% 未見測試集，確保零資料洩漏。
  2. 只對 '=' 後面的答案與 <EOS> 計算 Loss（loss_mask = 1），題目本身不計入 Loss。
"""

from typing import List, Tuple
import random
import mlx.core as mx
from step2_digit_tokenizer import EQ_ID, PAD_ID, encode_example


def is_test_pair(a: int, b: int) -> bool:
    """確定性切分：10% 固定留作未見過的測試集。"""
    return ((a * 1315423911) ^ (b * 2654435761)) % 10 == 0


def sample_batch(
    batch_size: int,
    max_operand: int,
    max_seq_len: int,
    rng: random.Random,
    split: str = "train",
) -> Tuple[mx.array, mx.array, mx.array]:
    """
    回傳：
      inputs:    [B, max_seq_len - 1]
      targets:   [B, max_seq_len - 1]
      loss_mask: [B, max_seq_len - 1]（僅在答案與 <EOS> 位置為 1.0，其餘為 0.0）
    """
    want_test = split == "test"
    seqs: List[List[int]] = []
    masks: List[List[float]] = []

    while len(seqs) < batch_size:
        a = rng.randint(0, max_operand)
        b = rng.randint(0, max_operand)
        if is_test_pair(a, b) != want_test:
            continue

        tokens = encode_example(a, b)
        eq_pos = tokens.index(EQ_ID)

        # Pad 至固定長度 max_seq_len
        pad_len = max_seq_len - len(tokens)
        padded = tokens + [PAD_ID] * pad_len

        # targets[i] = padded[i + 1]；只有當目標 token 位於 '=' 之後且非 PAD 時才算 Loss
        m = []
        for i in range(max_seq_len - 1):
            tgt_pos = i + 1
            if tgt_pos > eq_pos and tgt_pos < len(tokens):
                m.append(1.0)
            else:
                m.append(0.0)

        seqs.append(padded)
        masks.append(m)

    arr = mx.array(seqs, dtype=mx.int32)
    return arr[:, :-1], arr[:, 1:], mx.array(masks, dtype=mx.float32)
