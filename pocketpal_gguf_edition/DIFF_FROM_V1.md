# PocketPal GGUF 實戰版 vs. 原版極致迷你版：五大核心改變對照

本目錄（`pocketpal_gguf_edition/`）是專為 **Android / iOS 手機 App（PocketPal AI / `llama.cpp`）** 打造的獨立版本，**完全不覆蓋**根目錄的原版教學程式碼（`step1..step6`）。

---

## 一眼看懂：為什麼要改、改了什麼？

| 比較項目 | 原版（根目錄 `step1..step6`）<br>*極致迷你教學版* | 新版（本目錄 `pocketpal_gguf_edition/`）<br>*PocketPal / llama.cpp 實戰 GGUF 版* | 改變原因 |
| :--- | :--- | :--- | :--- |
| **1. 位置編碼** | 絕對位置嵌入 `wpe` | **旋轉位置編碼 `RoPE`（`theta=10000`）** | `llama.cpp` 的標準 Llama 架構只吃 RoPE，不吃 `wpe` |
| **2. 前饋網路（MLP）** | 2 矩陣 `GELU`（`w_up` + `w_down`） | **3 矩陣 `SwiGLU`（`gate` + `up` + `down`）** | 對齊 `LlamaForCausalLM` 標準權重名稱，才能封裝成 `.gguf` |
| **3. 輸入輸出格式** | 程式幫忙補零＋反序<br>`007+085=` → `2900`（再翻回 `92`） | **自然變長輸入 ＋ 正序直接輸出**<br>`7+85=` → `92`、`999+1=` → `1000` | PocketPal 聊天視窗不會幫你補零與翻轉字串，模型必須自己原生看懂自然算式 |
| **4. 參數量與深度** | 3 層、`d=48`（**57,168 參數**） | 4 層、`d=64`（**~220K 參數**，GGUF 僅 **~450 KB**） | 自然變長＋正序輸出需要多一點容量才能在不反序的情況下一次算對連續進位 |
| **5. 匯出產物** | MLX 專屬 `.safetensors` | **標準 GGUF v3（`micro-add-pocketpal-f16.gguf`）** | 直接傳進手機，在 PocketPal 選「從本機匯入模型」即可對話 |

---

## 如何在 PocketPal 中使用匯出的 `.gguf`？

1. 將 `release/micro-add-pocketpal-f16.gguf` 傳到手機（僅約 **0.45 MB**）。
2. 打開 **PocketPal AI** → Models → **Add Local Model** → 選取該 `.gguf` 檔載入。
3. **重要設定**（PocketPal 模型設定中）：
   * **Temperature** 設為 `0.0`（關閉隨機採樣，確保算術 100% 確定性）。
   * **Chat Template / System Prompt** 清空（直接送純文字算式）。
4. 直接輸入：`123+456=`（記得結尾打 `=`），模型就會直接回覆 `579`！
