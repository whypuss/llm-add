# MicroAdd-57K：只會做加法的超迷你語言模型（Apple MLX）

一個只有 **57,168 個參數（FP16 僅 ~111.7 KB、FP32 權重檔 225.6 KB）** 的極簡 3 層 Decoder-Only Transformer，專為「3 位數以內整數加法（含連續進位如 `999+1=1000`）」設計，在 **Apple M1 8GB** 的 Metal GPU 上 **8.2 秒（500 步）** 即可在完全未見過的測試集達到 **100.0% 精準率**。

---

## 一眼看懂的倉庫結構（按閱讀與執行順序編號）

```text
micro-add-llm/
├── README.md                      # 專案總覽與執行指令
├── step1_model_config.py          # 【步驟 1】模型規格與訓練超參數（3 層, 57,168 參數）
├── step2_digit_tokenizer.py       # 【步驟 2】16 字元詞表與 3 位數補零／反序進位編解碼
├── step3_addition_dataset.py      # 【步驟 3】3 位數加法生成器（90% 訓練 / 10% 未見測試）
├── step4_transformer_model.py     # 【步驟 4】3 層 Pre-RMSNorm Transformer 本體（純 MLX）
├── step5_train_on_m1_mlx.py       # 【步驟 5】在 M1 Metal GPU 訓練並輸出權重
├── step6_test_inference.py        # 【步驟 6】載入權重實測任意加法與連續進位
└── weights/
    └── micro_add_57k.safetensors  # 訓練完成的超迷你權重檔 (225.6 KB)
```

---

## 快速執行

```bash
# 1. 在 M1 Metal GPU 訓練模型並驗收未見測試集準確率
python3 step5_train_on_m1_mlx.py

# 2. 用訓練好的權重跑推論測試
python3 step6_test_inference.py --expr "123+456" "999+1" "999+999" "508+492" "0+7"
```

---

## 進階獨立版本：PocketPal / `llama.cpp` 手機 GGUF 實戰版

如果你想直接把模型轉成 **`.gguf` 放進手機 PocketPal AI** 聊天算加法（自然變長輸入、正序直接輸出、標準 Mini-Llama `RoPE + SwiGLU` 架構），請直接看獨立子目錄（完全不覆蓋上方原版教學程式）：

* 差異對照表：[`pocketpal_gguf_edition/DIFF_FROM_V1.md`](pocketpal_gguf_edition/DIFF_FROM_V1.md)
* 已訓練完成的手機可用 GGUF 檔（**406.0 KB**，自然格式未見測試集精準率 **98.8%**）：[`pocketpal_gguf_edition/release/micro-add-pocketpal-f16.gguf`](pocketpal_gguf_edition/release/micro-add-pocketpal-f16.gguf)
