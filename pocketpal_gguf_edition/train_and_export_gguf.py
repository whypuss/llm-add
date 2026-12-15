#!/usr/bin/env python3
"""
train_and_export_gguf.py — 訓練自然格式 Mini-Llama 加法模型並直接封裝為 PocketPal 可用的 .gguf 檔

流程：
  1. 在 Apple M1 Metal GPU 訓練 4 層標準 Mini-Llama（RoPE + SwiGLU，自然變長輸入、正序直接輸出）
  2. 在完全未見過的測試集上驗證整題精準率，並實測連續進位邊界案例
  3. 使用官方 gguf 函式庫將權重與 32-Token 詞表封裝為標準 llama.cpp GGUF v3 (F16)
"""

import math
import random
import time
from pathlib import Path
from typing import List, Tuple

import mlx.core as mx
import mlx.nn as nn
import mlx.optimizers as optim
import numpy as np

from llama_arch_spec import MiniLlamaSpec, PocketPalTrainSpec
from mini_llama_model import MiniLlamaForAddition
from natural_vocab import (
    BOS_ID,
    EOS_ID,
    EQ_ID,
    PAD_ID,
    TOKENS,
    UNK_ID,
    decode_natural_answer,
    encode_natural_example,
    encode_natural_prompt,
)


def is_heldout_pair(a: int, b: int) -> bool:
    return ((a * 1315423911) ^ (b * 2654435761)) % 10 == 0


def sample_natural_batch(
    batch_size: int,
    max_operand: int,
    max_seq_len: int,
    rng: random.Random,
    split: str = "train",
) -> Tuple[mx.array, mx.array, mx.array]:
    want_test = split == "test"
    seqs: List[List[int]] = []
    masks: List[List[float]] = []

    while len(seqs) < batch_size:
        # 刻意混入 20% 1–2 位數題目與 80% 3 位數題目，讓模型在自然變長輸入下全位數通吃
        r = rng.random()
        hi = 9 if r < 0.05 else (99 if r < 0.20 else max_operand)
        a = rng.randint(0, hi)
        b = rng.randint(0, hi)
        if is_heldout_pair(a, b) != want_test:
            continue

        tokens = encode_natural_example(a, b)
        eq_pos = tokens.index(EQ_ID)
        padded = tokens + [PAD_ID] * (max_seq_len - len(tokens))

        m = [1.0 if (i + 1 > eq_pos and i + 1 < len(tokens)) else 0.0 for i in range(max_seq_len - 1)]
        seqs.append(padded)
        masks.append(m)

    arr = mx.array(seqs, dtype=mx.int32)
    return arr[:, :-1], arr[:, 1:], mx.array(masks, dtype=mx.float32)


def predict_natural(model: MiniLlamaForAddition, a: int, b: int) -> str:
    tokens = encode_natural_prompt(a, b)
    gen = []
    for _ in range(6):
        logits = model(mx.array([tokens], dtype=mx.int32))
        next_id = int(mx.argmax(logits[0, -1, :]).item())
        gen.append(next_id)
        tokens.append(next_id)
        if next_id == EOS_ID:
            break
    return decode_natural_answer(gen)


def evaluate_heldout(model: MiniLlamaForAddition, max_operand: int, num_samples: int, seed: int = 777) -> float:
    rng = random.Random(seed)
    correct = 0
    tested = 0
    while tested < num_samples:
        a = rng.randint(0, max_operand)
        b = rng.randint(0, max_operand)
        if not is_heldout_pair(a, b):
            continue
        if predict_natural(model, a, b) == str(a + b):
            correct += 1
        tested += 1
    return correct / num_samples


def export_to_gguf(model: MiniLlamaForAddition, spec: MiniLlamaSpec, out_path: Path) -> None:
    """使用官方 gguf 函式庫寫出 100% 相容 llama.cpp / PocketPal 的標準 Llama GGUF v3 (F16)。"""
    try:
        from gguf import GGUFWriter, LlamaFileType, TokenType
    except ImportError as exc:
        raise SystemExit("缺少 gguf 套件，請先安裝：uv pip install gguf") from exc

    out_path.parent.mkdir(parents=True, exist_ok=True)
    writer = GGUFWriter(str(out_path), arch="llama")

    # 1. 模型與架構 Metadata（對齊 llama.cpp 標準鍵名）
    writer.add_name("MicroAdd-PocketPal-MiniLlama")
    writer.add_file_type(LlamaFileType.MOSTLY_F16)
    writer.add_context_length(spec.max_seq_len)
    writer.add_embedding_length(spec.d_model)
    writer.add_block_count(spec.n_layers)
    writer.add_feed_forward_length(spec.d_ff)
    writer.add_head_count(spec.n_heads)
    writer.add_head_count_kv(spec.n_kv_heads)
    writer.add_rope_dimension_count(spec.d_model // spec.n_heads)
    writer.add_rope_freq_base(spec.rope_theta)
    writer.add_layer_norm_rms_eps(spec.rms_norm_eps)

    # 2. 288-Token 詞表 Metadata（32 基礎字元 + 256 BYTE fallback + 關閉自動前綴空白 + 透傳 Chat Template）
    writer.add_tokenizer_model("llama")
    writer.add_token_list(TOKENS)
    writer.add_token_scores([0.0] * len(TOKENS))
    token_types = [
        TokenType.CONTROL if i < 4 else (TokenType.NORMAL if i < 32 else TokenType.BYTE)
        for i in range(len(TOKENS))
    ]
    writer.add_token_types(token_types)
    writer.add_bos_token_id(BOS_ID)
    writer.add_eos_token_id(EOS_ID)
    writer.add_unk_token_id(UNK_ID)
    writer.add_pad_token_id(PAD_ID)
    writer.add_add_bos_token(True)
    writer.add_add_eos_token(False)
    writer.add_add_space_prefix(False)
    writer.add_chat_template(
        "{% set m = messages[-1]['content'] | trim %}{{ m }}{% if m and m[-1] != '=' %}={% endif %}"
    )

    def to_f16(arr: mx.array) -> np.ndarray:
        mx.eval(arr)
        return np.array(arr.astype(mx.float16), dtype=np.float16)

    def to_f32(arr: mx.array) -> np.ndarray:
        mx.eval(arr)
        return np.array(arr.astype(mx.float32), dtype=np.float32)

    def permute_rope_qk(arr: mx.array, n_heads: int) -> np.ndarray:
        """將 MLX/HF split-half RoPE (traditional=False) 的 Q/K 權重重排為 llama.cpp 交錯格式。"""
        mx.eval(arr)
        w = np.array(arr.astype(mx.float16), dtype=np.float16)
        head_dim = w.shape[0] // n_heads
        return w.reshape(n_heads, 2, head_dim // 2, w.shape[1]).transpose(0, 2, 1, 3).reshape(w.shape)

    # 3. 寫入標準 llama.cpp 張量名稱（Q/K 須做 RoPE 交錯重排）
    writer.add_tensor("token_embd.weight", to_f16(model.embed_tokens.weight))
    writer.add_tensor("output_norm.weight", to_f32(model.norm.weight))
    writer.add_tensor("output.weight", to_f16(model.lm_head.weight))

    for i, layer in enumerate(model.layers):
        p = f"blk.{i}"
        writer.add_tensor(f"{p}.attn_norm.weight", to_f32(layer.input_layernorm.weight))
        writer.add_tensor(f"{p}.attn_q.weight", permute_rope_qk(layer.self_attn.q_proj.weight, spec.n_heads))
        writer.add_tensor(f"{p}.attn_k.weight", permute_rope_qk(layer.self_attn.k_proj.weight, spec.n_kv_heads))
        writer.add_tensor(f"{p}.attn_v.weight", to_f16(layer.self_attn.v_proj.weight))
        writer.add_tensor(f"{p}.attn_output.weight", to_f16(layer.self_attn.o_proj.weight))
        writer.add_tensor(f"{p}.ffn_norm.weight", to_f32(layer.post_attention_layernorm.weight))
        writer.add_tensor(f"{p}.ffn_gate.weight", to_f16(layer.mlp.gate_proj.weight))
        writer.add_tensor(f"{p}.ffn_up.weight", to_f16(layer.mlp.up_proj.weight))
        writer.add_tensor(f"{p}.ffn_down.weight", to_f16(layer.mlp.down_proj.weight))

    writer.write_header_to_file()
    writer.write_kv_data_to_file()
    writer.write_tensors_to_file()
    writer.close()


def main() -> None:
    spec = MiniLlamaSpec()
    tcfg = PocketPalTrainSpec()
    mx.random.seed(tcfg.seed)
    rng = random.Random(tcfg.seed)

    model = MiniLlamaForAddition(spec)
    mx.eval(model.parameters())
    total_params = model.count_parameters()

    print("=" * 72)
    print(f"PocketPal GGUF 版 (Mini-Llama RoPE+SwiGLU) 訓練啟動 | 裝置: {mx.default_device()}")
    print(f"總參數量: {total_params:,} 參數 (FP16 GGUF 預估約 {total_params * 2 / 1024:.1f} KB)")
    print("=" * 72)

    def loss_fn(net: MiniLlamaForAddition, x: mx.array, y: mx.array, mask: mx.array) -> mx.array:
        logits = net(x)
        per_tok = nn.losses.cross_entropy(logits, y, reduction="none")
        return mx.sum(per_tok * mask) / mx.maximum(mx.sum(mask), 1.0)

    loss_and_grad = nn.value_and_grad(model, loss_fn)
    optimizer = optim.AdamW(learning_rate=tcfg.lr, weight_decay=tcfg.weight_decay)

    t0 = time.perf_counter()
    for step in range(1, tcfg.steps + 1):
        if step <= tcfg.warmup_steps:
            lr = tcfg.lr * (step / tcfg.warmup_steps)
        else:
            prog = (step - tcfg.warmup_steps) / max(1, tcfg.steps - tcfg.warmup_steps)
            lr = tcfg.lr * (0.1 + 0.9 * 0.5 * (1.0 + math.cos(math.pi * prog)))
        optimizer.learning_rate = lr

        x, y, mask = sample_natural_batch(tcfg.batch_size, tcfg.max_operand, spec.max_seq_len, rng, split="train")
        loss, grads = loss_and_grad(model, x, y, mask)
        optimizer.update(model, grads)
        mx.eval(model.parameters(), optimizer.state, loss)

        if step == 1 or step % tcfg.eval_every == 0 or step == tcfg.steps:
            acc = evaluate_heldout(model, tcfg.max_operand, tcfg.eval_samples)
            elapsed = time.perf_counter() - t0
            print(
                f"Step {step:4d}/{tcfg.steps} | loss={float(loss.item()):.4f} | "
                f"自然格式未見測試集精準率={acc * 100:5.1f}% | lr={lr:.5f} | 耗時={elapsed:5.1f}s"
            )

    print("-" * 72)
    print("PocketPal 自然輸入正序輸出實測：")
    for a, b in [(123, 456), (999, 1), (999, 999), (508, 492), (7, 85), (0, 7), (347, 653)]:
        pred = predict_natural(model, a, b)
        truth = str(a + b)
        print(f"  輸入 '{a}+{b}=' -> 輸出 '{pred}' (正解: '{truth}') [{'PASS' if pred == truth else 'FAIL'}]")

    gguf_path = Path(__file__).resolve().parent / tcfg.gguf_output
    export_to_gguf(model, spec, gguf_path)
    print("=" * 72)
    print(f"[DONE] PocketPal 可用 GGUF 已匯出：{gguf_path} ({gguf_path.stat().st_size / 1024:.1f} KB)")
    print("=" * 72)


if __name__ == "__main__":
    main()
