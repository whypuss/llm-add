"""
llama_arch_spec.py — PocketPal / llama.cpp 相容 Mini-Llama 規格定義

與原版 step1_model_config.py 的差異：
  - 採標準 Llama 架構（RoPE + SwiGLU + RMSNorm），可直接轉為 GGUF v3
  - 寬度 d_model=64、深度 n_layers=4、SwiGLU d_ff=176（約 220K 參數，FP16 GGUF 僅 ~0.45 MB）
  - 足以在不補零、不反序的自然格式（如 "999+1=1000"）下達到高準確率
"""

from dataclasses import dataclass


@dataclass(frozen=True)
class MiniLlamaSpec:
    vocab_size: int = 288        # 32 基礎符號 + 256 <0x00>..<0xFF> Byte Fallback（防 llama.cpp key not found）
    max_seq_len: int = 32
    n_layers: int = 4
    d_model: int = 64
    n_heads: int = 4
    n_kv_heads: int = 4          # head_dim = 16
    d_ff: int = 176              # SwiGLU 中間維度（gate/up/down 三矩陣）
    rope_theta: float = 10000.0
    rms_norm_eps: float = 1e-5


@dataclass(frozen=True)
class PocketPalTrainSpec:
    max_operand: int = 999       # 0..999 自然變長 3 位數加法
    batch_size: int = 256
    steps: int = 3500
    warmup_steps: int = 250
    lr: float = 3e-3
    weight_decay: float = 1e-3
    eval_every: int = 700
    eval_samples: int = 400
    seed: int = 2026
    gguf_output: str = "release/micro-add-pocketpal-f16.gguf"
