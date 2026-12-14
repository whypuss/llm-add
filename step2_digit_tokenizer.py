"""
tokenizer.py — 極簡 16-Token 單字元分詞器與反序進位編解碼

關鍵設計：
  人類算加法是從個位數一路進位到高位數。
  因此輸入維持正序 "123+456="，答案則以反序 "975" 訓練（推論顯示時再反轉回 "579"），
  能讓 17K 超迷你 2 層模型輕鬆學會任意連續進位（例如 999+1=1000）。
"""

from typing import List

VOCAB = [
    "0", "1", "2", "3", "4", "5", "6", "7", "8", "9",
    "+", "=", "<BOS>", "<EOS>", "<PAD>", "<SEP>",
]

CHAR_TO_ID = {ch: i for i, ch in enumerate(VOCAB)}
ID_TO_CHAR = {i: ch for i, ch in enumerate(VOCAB)}

BOS_ID = CHAR_TO_ID["<BOS>"]
EOS_ID = CHAR_TO_ID["<EOS>"]
PAD_ID = CHAR_TO_ID["<PAD>"]
EQ_ID = CHAR_TO_ID["="]


def encode_prompt(a: int, b: int) -> List[int]:
    """將 'a+b=' 固定補零對齊為 3 位數，例如 7+85 -> '<BOS>007+085='，讓 17K 小模型直接鎖定位數。"""
    text = f"{a:03d}+{b:03d}="
    return [BOS_ID] + [CHAR_TO_ID[c] for c in text]


def encode_example(a: int, b: int) -> List[int]:
    """將完整訓練樣本編碼為 [<BOS>, 3位a, '+', 3位b, '=', 反序4位答案, <EOS>] (固定 14 tokens)。"""
    ans_rev = f"{a + b:04d}"[::-1]
    return encode_prompt(a, b) + [CHAR_TO_ID[c] for c in ans_rev] + [EOS_ID]


def decode_reversed_answer(token_ids: List[int]) -> str:
    """將模型在 '=' 後生成的反序 4 位數字 Token 還原為正常整數字串（自動去除前導零）。"""
    digits = []
    for tid in token_ids:
        if tid == EOS_ID:
            break
        ch = ID_TO_CHAR.get(tid, "")
        if ch.isdigit():
            digits.append(ch)
    if not digits:
        return ""
    normal = "".join(digits)[::-1]
    return str(int(normal))
