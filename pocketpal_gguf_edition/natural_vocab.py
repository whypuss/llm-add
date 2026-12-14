"""
natural_vocab.py — 自然格式（不補零、不正反轉）單字元詞表，對齊 GGUF Tokenizer Metadata

與原版 step2_digit_tokenizer.py 的差異：
  - 輸入與輸出皆為人類自然寫法："7+85=92"、"999+1=1000"（無補零、無反序）
  - 補齊至 32 個標準 Token，可直接寫入 GGUF 的 tokenizer.ggml.tokens
"""

from typing import List

# 32 個標準 Token（0=UNK, 1=BOS, 2=EOS, 3=PAD，接著 0-9, +, =, 空格, 換行等）
TOKENS: List[str] = [
    "<unk>", "<s>", "</s>", "<pad>",
    "0", "1", "2", "3", "4", "5", "6", "7", "8", "9",
    "+", "=", " ", "\n", "-", "*", "/", ".",
    "(", ")", ":", "?", "!", "a", "b", "c", "d", "e",
]
assert len(TOKENS) == 32

STR_TO_ID = {s: i for i, s in enumerate(TOKENS)}
ID_TO_STR = {i: s for i, s in enumerate(TOKENS)}

UNK_ID = 0
BOS_ID = 1
EOS_ID = 2
PAD_ID = 3
EQ_ID = STR_TO_ID["="]


def encode_natural_prompt(a: int, b: int) -> List[int]:
    """自然格式輸入：例如 7+85 -> [<s>, '7', '+', '8', '5', '=']"""
    return [BOS_ID] + [STR_TO_ID[c] for c in f"{a}+{b}="]


def encode_natural_example(a: int, b: int) -> List[int]:
    """自然格式完整樣本：例如 7+85=92 -> [<s>, '7', '+', '8', '5', '=', '9', '2', </s>]"""
    return encode_natural_prompt(a, b) + [STR_TO_ID[c] for c in str(a + b)] + [EOS_ID]


def decode_natural_answer(token_ids: List[int]) -> str:
    """直接按正序還原模型生成的數字字串（PocketPal 顯示即為此結果）。"""
    out = []
    for tid in token_ids:
        if tid == EOS_ID:
            break
        ch = ID_TO_STR.get(tid, "")
        if ch.isdigit():
            out.append(ch)
    return "".join(out)
