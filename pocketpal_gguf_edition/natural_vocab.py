"""
natural_vocab.py — 自然格式詞表（含 256 個 <0x00>..<0xFF> Byte Fallback，防止 llama.cpp 報 key not found）

為什麼之前 PocketPal 會報 `unordered_map::at: key not found`？
  1. llama.cpp 的 "llama" (SentencePiece) 分詞器預設會在開頭補 "▁" 空白字元。
  2. PocketPal 預設會套用對話模板（加上 User/Assistant 等字元）。
  3. 遇到詞表裡沒有的字元時，llama.cpp 會去查 <0x00>..<0xFF> 位元組退避表；
     若詞表缺少這 256 個 BYTE token，就會直接拋出 unordered_map::at: key not found！
"""

from typing import List

BASE_TOKENS: List[str] = [
    "<unk>", "<s>", "</s>", "<pad>",
    "0", "1", "2", "3", "4", "5", "6", "7", "8", "9",
    "+", "=", " ", "\n", "-", "*", "/", ".",
    "(", ")", ":", "?", "!", "a", "b", "c", "d", "e",
]

# 補齊標準 SentencePiece 256 個位元組退避 Token (<0x00> .. <0xFF>)
BYTE_TOKENS: List[str] = [f"<0x{b:02X}>" for b in range(256)]

TOKENS: List[str] = BASE_TOKENS + BYTE_TOKENS  # 32 + 256 = 288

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
