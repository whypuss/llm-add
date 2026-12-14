"""
model.py — MicroAdd-17K：極簡 2 層 Pre-RMSNorm Decoder-Only Transformer (純原生 Apple MLX)

總參數量精算（d_model=32, n_layers=2, n_heads=2, d_ff=64, vocab=16, seq=16）：
  • wte [16, 32] = 512 (與 lm_head 共享權重)
  • wpe [16, 32] = 512
  • 2 × Block (ln1=32 + QKV/O=4096 + ln2=32 + MLP=4096 = 8,256) = 16,512
  • ln_f [32] = 32
  => 合計精準 17,568 參數（FP16 僅 ~34.3 KB）
"""

import math
import mlx.core as mx
import mlx.nn as nn
from step1_model_config import ModelConfig


class CausalSelfAttention(nn.Module):
    def __init__(self, d_model: int, n_heads: int):
        super().__init__()
        assert d_model % n_heads == 0
        self.n_heads = n_heads
        self.head_dim = d_model // n_heads
        self.wq = nn.Linear(d_model, d_model, bias=False)
        self.wk = nn.Linear(d_model, d_model, bias=False)
        self.wv = nn.Linear(d_model, d_model, bias=False)
        self.wo = nn.Linear(d_model, d_model, bias=False)

    def __call__(self, x: mx.array, causal_mask: mx.array) -> mx.array:
        b, t, d = x.shape
        q = mx.transpose(mx.reshape(self.wq(x), (b, t, self.n_heads, self.head_dim)), (0, 2, 1, 3))
        k = mx.transpose(mx.reshape(self.wk(x), (b, t, self.n_heads, self.head_dim)), (0, 2, 1, 3))
        v = mx.transpose(mx.reshape(self.wv(x), (b, t, self.n_heads, self.head_dim)), (0, 2, 1, 3))

        scores = (q @ mx.transpose(k, (0, 1, 3, 2))) / math.sqrt(self.head_dim)
        scores = scores + causal_mask  # [1, 1, T, T]
        attn = mx.softmax(scores, axis=-1)
        out = mx.reshape(mx.transpose(attn @ v, (0, 2, 1, 3)), (b, t, d))
        return self.wo(out)


class TransformerBlock(nn.Module):
    def __init__(self, d_model: int, n_heads: int, d_ff: int):
        super().__init__()
        self.ln1 = nn.RMSNorm(d_model)
        self.attn = CausalSelfAttention(d_model, n_heads)
        self.ln2 = nn.RMSNorm(d_model)
        self.w_up = nn.Linear(d_model, d_ff, bias=False)
        self.w_down = nn.Linear(d_ff, d_model, bias=False)

    def __call__(self, x: mx.array, causal_mask: mx.array) -> mx.array:
        x = x + self.attn(self.ln1(x), causal_mask)
        x = x + self.w_down(nn.gelu(self.w_up(self.ln2(x))))
        return x


class MicroAddTransformer(nn.Module):
    def __init__(self, cfg: ModelConfig):
        super().__init__()
        self.cfg = cfg
        self.wte = nn.Embedding(cfg.vocab_size, cfg.d_model)
        self.wpe = nn.Embedding(cfg.max_seq_len, cfg.d_model)
        self.blocks = [TransformerBlock(cfg.d_model, cfg.n_heads, cfg.d_ff) for _ in range(cfg.n_layers)]
        self.ln_f = nn.RMSNorm(cfg.d_model)

    def __call__(self, idx: mx.array) -> mx.array:
        # idx: [B, T]
        _, t = idx.shape
        pos = mx.arange(t, dtype=mx.int32)[None, :]  # [1, T]
        x = self.wte(idx) + self.wpe(pos)

        # 建立因果遮罩（上三角為 -1e9）
        mask = mx.triu(mx.full((t, t), -1e9, dtype=mx.float32), k=1)[None, None, :, :]
        for blk in self.blocks:
            x = blk(x, mask)

        x = self.ln_f(x)
        # Weight Tying：直接以 wte.weight 作為 LM Head 投影至 16 維詞表
        return x @ mx.transpose(self.wte.weight)

    def count_parameters(self) -> int:
        from mlx.utils import tree_flatten

        return sum(p.size for _, p in tree_flatten(self.parameters()))
