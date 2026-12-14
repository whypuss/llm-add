"""
mini_llama_model.py — 100% 對齊 llama.cpp / PocketPal 的標準 Mini-Llama 架構 (純 Apple MLX)

與原版 step4_transformer_model.py 的三大架構差異：
  1. 移除絕對位置嵌入 wpe，改採標準 Llama RoPE (nn.RoPE, traditional=False)
  2. MLP 由 2 矩陣 GELU 改為 3 矩陣 SwiGLU (gate_proj / up_proj / down_proj)
  3. 獨立 lm_head（不綁定權重，完全符合 llama.cpp 預設 Llama 權重表）
"""

import math
import mlx.core as mx
import mlx.nn as nn
from llama_arch_spec import MiniLlamaSpec


class LlamaAttention(nn.Module):
    def __init__(self, spec: MiniLlamaSpec):
        super().__init__()
        self.n_heads = spec.n_heads
        self.n_kv_heads = spec.n_kv_heads
        self.head_dim = spec.d_model // spec.n_heads
        self.q_proj = nn.Linear(spec.d_model, spec.n_heads * self.head_dim, bias=False)
        self.k_proj = nn.Linear(spec.d_model, spec.n_kv_heads * self.head_dim, bias=False)
        self.v_proj = nn.Linear(spec.d_model, spec.n_kv_heads * self.head_dim, bias=False)
        self.o_proj = nn.Linear(spec.n_heads * self.head_dim, spec.d_model, bias=False)
        self.rope = nn.RoPE(self.head_dim, traditional=False, base=spec.rope_theta)

    def __call__(self, x: mx.array, mask: mx.array) -> mx.array:
        b, t, d = x.shape
        q = mx.transpose(mx.reshape(self.q_proj(x), (b, t, self.n_heads, self.head_dim)), (0, 2, 1, 3))
        k = mx.transpose(mx.reshape(self.k_proj(x), (b, t, self.n_kv_heads, self.head_dim)), (0, 2, 1, 3))
        v = mx.transpose(mx.reshape(self.v_proj(x), (b, t, self.n_kv_heads, self.head_dim)), (0, 2, 1, 3))

        q = self.rope(q)
        k = self.rope(k)

        scores = (q @ mx.transpose(k, (0, 1, 3, 2))) / math.sqrt(self.head_dim)
        scores = scores + mask
        attn = mx.softmax(scores, axis=-1)
        out = mx.reshape(mx.transpose(attn @ v, (0, 2, 1, 3)), (b, t, d))
        return self.o_proj(out)


class LlamaSwiGLUMLP(nn.Module):
    def __init__(self, spec: MiniLlamaSpec):
        super().__init__()
        self.gate_proj = nn.Linear(spec.d_model, spec.d_ff, bias=False)
        self.up_proj = nn.Linear(spec.d_model, spec.d_ff, bias=False)
        self.down_proj = nn.Linear(spec.d_ff, spec.d_model, bias=False)

    def __call__(self, x: mx.array) -> mx.array:
        return self.down_proj(nn.silu(self.gate_proj(x)) * self.up_proj(x))


class LlamaDecoderLayer(nn.Module):
    def __init__(self, spec: MiniLlamaSpec):
        super().__init__()
        self.input_layernorm = nn.RMSNorm(spec.d_model, eps=spec.rms_norm_eps)
        self.self_attn = LlamaAttention(spec)
        self.post_attention_layernorm = nn.RMSNorm(spec.d_model, eps=spec.rms_norm_eps)
        self.mlp = LlamaSwiGLUMLP(spec)

    def __call__(self, x: mx.array, mask: mx.array) -> mx.array:
        x = x + self.self_attn(self.input_layernorm(x), mask)
        x = x + self.mlp(self.post_attention_layernorm(x))
        return x


class MiniLlamaForAddition(nn.Module):
    def __init__(self, spec: MiniLlamaSpec):
        super().__init__()
        self.spec = spec
        self.embed_tokens = nn.Embedding(spec.vocab_size, spec.d_model)
        self.layers = [LlamaDecoderLayer(spec) for _ in range(spec.n_layers)]
        self.norm = nn.RMSNorm(spec.d_model, eps=spec.rms_norm_eps)
        self.lm_head = nn.Linear(spec.d_model, spec.vocab_size, bias=False)

    def __call__(self, idx: mx.array) -> mx.array:
        _, t = idx.shape
        x = self.embed_tokens(idx)
        mask = mx.triu(mx.full((t, t), -1e9, dtype=mx.float32), k=1)[None, None, :, :]
        for layer in self.layers:
            x = layer(x, mask)
        return self.lm_head(self.norm(x))

    def count_parameters(self) -> int:
        from mlx.utils import tree_flatten

        return sum(p.size for _, p in tree_flatten(self.parameters()))
