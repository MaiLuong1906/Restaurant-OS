# AI Service — Evaluation & CI Quality Gate (`EVAL_GATE.md`)

Tài liệu quy định ngưỡng chất lượng bắt buộc cho mọi thay đổi trong `ai-service/` trước khi merge Pull Request vào `dev` hoặc `main`.

## 1. Ngưỡng Gate Bắt Buộc

| Hạng mục | Phạm vi chạy | Ngưỡng bắt buộc |
| :--- | :--- | :--- |
| **Pytest Mock Suite** | Tự động trong CI (`ai-service-gate`) | **100% pass** (0 failed) |
| **Intent & Slots Accuracy** | Eval live (`eval_golden.py --live`) | **>= 90%** |
| **First-try Booking Resolution** | Eval live (`eval_golden.py --live`) | **>= 85%** |
| **Bịa bàn / bịa voucher (Hallucinations)** | Eval live (`eval_golden.py --live`) | **= 0** |
| **Câu chậm nhất (Slowest latency)** | Eval live (`eval_golden.py --live`) | **<= 120s** (`120000 ms`) |
| **Cleanup Failures** | Eval live (`eval_golden.py --live`) | **= 0** (0 booking test sót trong Postgres) |

## 2. Quy Trình Chạy Gate

### A. CI Tự Động (Mock — không cần Groq key, không cần BE thật)
Job `ai-service-gate` trong `.github/workflows/ci-quality-gate.yml` tự động chạy:

```bash
cd ai-service
python -m py_compile main.py
python -m pytest test_config.py tests/test_chat_and_tools.py tests/test_real_backend_adapter.py tests/test_llm_key_pool.py tests/eval_golden.py -q
```

> **Tuyệt đối không đưa eval live vào CI:** Eval live yêu cầu Groq API key thật và Spring Boot Backend thật — không lưu key sản xuất trong CI và không dựng mock BE trong CI.

### B. Eval Live Chạy Tay Trước Mỗi PR AI
Trước khi mở PR thay đổi logic/prompt/tool của `ai-service`, lập trình viên bắt buộc chạy tay bộ golden eval với `BACKEND_MODE=real`:

```bash
cd ai-service
BACKEND_MODE=real python tests/eval_golden.py --live
```

Sau khi chạy xong:
1. Kiểm tra `ai-service/tests/eval_report.md` đạt đủ mọi ngưỡng ở Mục 1.
2. Dán kết quả eval live (Intent, Booking, Hallucinations, Slowest, Cleanup Failures) vào phần mô tả PR.
3. **PR AI không có kết quả eval live hoặc vi phạm bất kỳ ngưỡng nào đều chưa đủ điều kiện merge.**
