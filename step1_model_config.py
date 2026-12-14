"""
config.py — MicroAdd-17K 唯一超參數與架構規格表
"""

from dataclasses import dataclass


@dataclass(frozen=True)
class ModelConfig:
    vocab_size: int = 16     # 0-9, +, =, <BOS>, <EOS>, <PAD>, <SEP>
    max_seq_len: int = 16    # 足夠容納 "<BOS>999+999=8991<EOS>" (14 tokens)
    n_layers: int = 3        # 3 層 Transformer（對應 3 位數連續進位電路深度）
    d_model: int = 48        # 隱藏維度
    n_heads: int = 4         # 注意力頭數 (head_dim = 12)
    d_ff: int = 96           # FFN 中間維度 (2 * d_model)


@dataclass(frozen=True)
class TrainConfig:
    max_operand: int = 999   # 支援 0..999 的 3 位數加法
    batch_size: int = 256
    steps: int = 3000
    warmup_steps: int = 200
    lr: float = 2.5e-3
    weight_decay: float = 1e-3
    eval_every: int = 500
    eval_samples: int = 500
    seed: int = 42
    save_path: str = "weights/micro_add_57k.safetensors"
