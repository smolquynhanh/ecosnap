"""
Tự động hóa vòng lặp Active Learning cho EcoSnap (chạy trên Colab hoặc máy có TensorFlow).

Quy trình mỗi lần chạy:
  1. Đăng nhập Admin, đếm số mẫu phản hồi ĐÃ DUYỆT nhưng CHƯA dùng để train.
  2. Nếu < --min-samples (mặc định 50) -> dừng, đợi lần kiểm tra sau (mẫu cũ vẫn được giữ lại và cộng dồn).
  3. Đủ mẫu -> tải gói ZIP, train lại bằng train_mobilenetv3.py (trộn tập gốc + mẫu thực tế).
  4. Cổng chất lượng: độ chính xác val của model mới không được kém model đang chạy quá --max-drop.
  5. Đạt -> đăng model lên Backend (mặc định chưa kích hoạt OTA, dùng --activate để bật ngay) rồi đánh dấu CHÍNH XÁC các mẫu
     đã dùng để train và các mẫu giữ riêng để đánh giá. Không đạt -> không đăng, không đánh dấu (mẫu giữ nguyên cho lần sau).

Biến môi trường: ECOSNAP_API_BASE, ECOSNAP_ADMIN_EMAIL, ECOSNAP_ADMIN_PASSWORD.
Mã thoát: 0 = hoàn tất hoặc chưa đủ mẫu; 1 = lỗi; 2 = model mới không đạt cổng chất lượng.
"""
from __future__ import annotations

import argparse
import csv
import io
import json
import os
import re
import subprocess
import tempfile
import sys
import zipfile
from datetime import date
from pathlib import Path

import requests

# Console Windows mặc định cp1252 -> ép UTF-8 để in tiếng Việt không lỗi
for _stream in (sys.stdout, sys.stderr):
    if hasattr(_stream, "reconfigure"):
        _stream.reconfigure(encoding="utf-8", errors="replace")

HERE = Path(__file__).resolve().parent
EXIT_OK, EXIT_ERROR, EXIT_QUALITY = 0, 1, 2


def log(msg: str) -> None:
    print(f"[AUTO-RETRAIN] {msg}", flush=True)


class Api:
    def __init__(self, base: str, email: str, password: str) -> None:
        self.base = base.rstrip("/")
        if not self.base.endswith("/api/v1"):
            self.base += "/api/v1"
        self.s = requests.Session()
        # Để rộng vì Neon có thể mất thời gian thức dậy sau khi ngủ
        self.timeout = 120
        r = self.s.post(f"{self.base}/auth/login", json={"email": email, "password": password}, timeout=self.timeout)
        if not r.ok:
            raise SystemExit(f"Đăng nhập thất bại ({r.status_code}): {r.text[:200]}")
        data = r.json()
        if (data.get("user") or {}).get("role") != "admin":
            raise SystemExit("Tài khoản đăng nhập không phải Admin.")
        self.s.headers["Authorization"] = f"Bearer {data['token']}"

    def get(self, path: str, **params):
        r = self.s.get(f"{self.base}/{path}", params=params, timeout=self.timeout)
        r.raise_for_status()
        return r

    def count_ready(self) -> int:
        r = self.get("admin/feedbacks", status="approved", only_untrained="true", limit=1).json()
        return int(r["total"])

    def enough_new_images(self, exported: set[int], minimum: int) -> bool:
        """Missing images and previously processed samples cannot trigger another training run."""
        found: set[int] = set()
        page = 1
        while True:
            result = self.get("admin/feedbacks", status="approved", only_untrained="true",
                              page=page, limit=100).json()
            found.update(row["id"] for row in result["data"] if row["id"] in exported)
            if len(found) >= minimum:
                return True
            if not result["data"] or page * result["limit"] >= result["total"]:
                return False
            page += 1

    def download_zip(self, dest: Path, limit: int) -> None:
        """The limit is a page size. Keep the last complete archive until every page succeeds."""
        if not 1 <= limit <= 10000:
            raise ValueError("Kích thước trang phải từ 1 đến 10000")
        cursor = 0
        manifest = io.StringIO(newline="")
        writer = csv.writer(manifest)
        with tempfile.TemporaryDirectory(dir=dest.parent) as tmp:
            target = Path(tmp) / "feedback.zip"
            with zipfile.ZipFile(target, "w") as out:
                while True:
                    with tempfile.TemporaryFile(dir=tmp) as page:
                        with self.s.get(
                            f"{self.base}/admin/dataset/export",
                            params={"only_untrained": "false", "limit": limit, "after_id": cursor},
                            stream=True, timeout=self.timeout,
                        ) as response:
                            response.raise_for_status()
                            for chunk in response.iter_content(1 << 20):
                                page.write(chunk)
                        with zipfile.ZipFile(page) as batch:
                            if "next_cursor.txt" not in batch.namelist():
                                raise RuntimeError("Cần cập nhật backend hỗ trợ phân trang dataset.")
                            rows = csv.reader(io.StringIO(batch.read("manifest.csv").decode("utf-8")))
                            header = next(rows)
                            if cursor == 0:
                                writer.writerow(header)
                            for row in rows:
                                path = row[header.index("zip_entry_path")]
                                out.writestr(path, batch.read(path))
                                writer.writerow(row)
                            following = int(batch.read("next_cursor.txt"))
                    if not following:
                        break
                    if following <= cursor:
                        raise ValueError("Con trỏ dataset không tiến lên")
                    cursor = following
                out.writestr("manifest.csv", manifest.getvalue())
            target.replace(dest)

    def models(self) -> list[dict]:
        return self.get("admin/models").json()

    def publish(self, version: str, tflite: Path, notes: str, activate: bool) -> dict:
        with tflite.open("rb") as fh:
            r = self.s.post(
                f"{self.base}/admin/models",
                data={
                    "version": version,
                    "architecture": "MobileNetV3",
                    "runtime": "MediaPipe",
                    "notes": notes,
                    "activate": str(activate).lower(),
                },
                files={"file": (tflite.name, fh, "application/octet-stream")},
                timeout=600,
            )
        r.raise_for_status()
        return r.json()

    def mark_trained(self, report: dict) -> dict:
        r = self.s.post(
            f"{self.base}/admin/dataset/mark-trained",
            json=report,
            timeout=self.timeout,
        )
        r.raise_for_status()
        return r.json()


def next_version(models: list[dict]) -> str:
    best = (1, 0, 0)
    for m in models:
        mt = re.search(r"v(\d+)\.(\d+)\.(\d+)", m.get("version", ""))
        if mt:
            best = max(best, tuple(int(x) for x in mt.groups()))
    return f"mobilenetv3_v{best[0]}.{best[1] + 1}.0"


def previous_accuracy(models: list[dict]) -> float | None:
    active = next((m for m in models if m.get("is_active")), None)
    if not active:
        return None
    mt = re.search(r"val_accuracy=([0-9.]+)", active.get("notes") or "")
    return float(mt.group(1)) if mt else None


def previous_fingerprint(models: list[dict]) -> str | None:
    active = next((m for m in models if m.get("is_active")), None)
    mt = re.search(r"val_fp=([0-9a-f]+)", (active or {}).get("notes") or "")
    return mt.group(1) if mt else None


def feedback_ids_from_zip(zip_path: Path) -> list[int]:
    with zipfile.ZipFile(zip_path) as zf:
        raw = zf.read("manifest.csv").decode("utf-8")
    return [int(row["feedback_id"]) for row in csv.DictReader(io.StringIO(raw))]


def main() -> int:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--api-base", default=os.getenv("ECOSNAP_API_BASE"), help="VD: https://ecosnap-project.duckdns.org")
    p.add_argument("--email", default=os.getenv("ECOSNAP_ADMIN_EMAIL"))
    p.add_argument("--password", default=os.getenv("ECOSNAP_ADMIN_PASSWORD"))
    p.add_argument("--data-dir", type=Path, help="Thư mục tập gốc có train/ và val/ (bắt buộc khi train)")
    p.add_argument("--min-samples", type=int, default=50, help="Số mẫu đã duyệt tối thiểu để train")
    p.add_argument("--page-size", "--max-export", type=int, default=500, help="Số mẫu mỗi trang ZIP")
    p.add_argument("--max-drop", type=float, default=0.01,
                   help="Cho phép val_accuracy mới thấp hơn model cũ tối đa bấy nhiêu (0.01 = 1 điểm %%)")
    p.add_argument("--variant", choices=["small", "large"], default="large")
    p.add_argument("--feedback-oversample", type=int, default=2)
    p.add_argument("--work-dir", type=Path, default=HERE / "outputs" / "auto")
    p.add_argument("--check-only", action="store_true", help="Chỉ kiểm tra đủ mẫu hay chưa, không train")
    p.add_argument("--activate", action="store_true",
                   help="Kích hoạt OTA ngay sau khi đăng. Mặc định KHÔNG: đăng model rồi duyệt tay trong màn quản trị")
    p.add_argument("--no-activate", action="store_true", help=argparse.SUPPRESS)  # giữ tương thích cũ
    p.add_argument("--force", action="store_true", help="Bỏ qua ngưỡng số mẫu (vẫn qua cổng chất lượng)")
    args = p.parse_args()

    if not (args.api_base and args.email and args.password):
        log("Thiếu ECOSNAP_API_BASE / ECOSNAP_ADMIN_EMAIL / ECOSNAP_ADMIN_PASSWORD.")
        return EXIT_ERROR

    api = Api(args.api_base, args.email, args.password)
    ready = api.count_ready()
    log(f"Mẫu đã duyệt, chưa train: {ready} (ngưỡng {args.min_samples}).")

    if ready < args.min_samples and not args.force:
        log("Chưa đủ mẫu -> đợi lần kiểm tra sau (các mẫu hiện có được giữ và cộng dồn).")
        return EXIT_OK
    if args.check_only:
        log("ĐỦ MẪU để train lại. Hãy chạy lại không kèm --check-only (hoặc mở notebook Colab).")
        return EXIT_OK
    if not args.data_dir or not (args.data_dir / "train").is_dir():
        log("Cần --data-dir trỏ tới tập gốc có train/ và val/.")
        return EXIT_ERROR

    args.work_dir.mkdir(parents=True, exist_ok=True)
    zip_path = args.work_dir / "feedback.zip"
    log("Tải gói dữ liệu feedback…")
    api.download_zip(zip_path, args.page_size)
    ids = feedback_ids_from_zip(zip_path)
    if not ids:
        log("Gói ZIP không có mẫu hợp lệ (có thể thiếu file ảnh trên server).")
        return EXIT_ERROR
    log(f"Gói ZIP có {len(ids)} mẫu.")
    if not args.force and not api.enough_new_images(set(ids), max(1, args.min_samples)):
        log("Số ảnh mới trong ZIP chưa đạt ngưỡng. Kiểm tra các tệp ảnh bị thiếu trên server.")
        return EXIT_OK

    models = api.models()
    version = next_version(models)
    old_acc = previous_accuracy(models)
    out_dir = args.work_dir / "model"
    log(f"Train phiên bản {version}…")
    cmd = [
        sys.executable, str(HERE / "train_mobilenetv3.py"),
        "--data-dir", str(args.data_dir),
        "--feedback-zip", str(zip_path),
        "--feedback-oversample", str(args.feedback_oversample),
        "--variant", args.variant,
        "--model-version", version,
        "--output-dir", str(out_dir),
    ]
    rc = subprocess.run(cmd).returncode
    if rc == 3:
        log("Keras và TFLite không khớp (exit 3): KHÔNG đăng model. Kiểm tra normalization/quantization.")
        return EXIT_ERROR
    if rc != 0:
        log("Train thất bại.")
        return EXIT_ERROR

    metrics = json.loads((out_dir / "metrics.json").read_text(encoding="utf-8"))
    new_acc = float(metrics["val_accuracy"])
    log(f"val_accuracy mới = {new_acc:.4f}; model đang chạy = {old_acc if old_acc is not None else 'không rõ'}.")
    old_fp = previous_fingerprint(models)
    new_fp = metrics.get("val_fingerprint", "")
    if old_acc is not None and old_fp != new_fp:
        log("CẢNH BÁO: tập val khác model cũ (hoặc model cũ chưa lưu val_fp) nên so sánh accuracy chỉ mang tính tham khảo.")
    rw = metrics.get("realworld_val") or {}
    log(f"Real-world val: {rw if rw else 'chưa có'}; precision@0.85 (val) = {metrics.get('reward_threshold_85_precision')}.")
    if old_acc is not None and new_acc < old_acc - args.max_drop:
        log(f"KHÔNG ĐẠT cổng chất lượng (giảm quá {args.max_drop:.3f}). Không đăng model, không đánh dấu mẫu.")
        return EXIT_QUALITY

    notes = f"val_accuracy={new_acc:.4f}; val_fp={new_fp}; rw_acc={rw.get('accuracy')}; rw_n={rw.get('samples')}; feedback_samples={len(ids)}; trained={date.today().isoformat()}"
    report = json.loads((out_dir / "feedback_usage.json").read_text(encoding="utf-8"))
    trained, held = set(report["feedback_ids"]), set(report["holdout_ids"])
    if (report["model_version"] != version or not trained or trained & held
            or trained | held != set(ids)):
        log("Báo cáo train/validation không khớp gói dữ liệu. Dừng phát hành.")
        return EXIT_ERROR
    activate = args.activate and not args.no_activate
    published = api.publish(version, out_dir / "waste_classifier.tflite", notes, activate)
    log(f"Đã đăng {published.get('version')} (kích hoạt OTA: {activate}).")
    res = api.mark_trained(report)
    log(f"Đã đánh dấu {res.get('updated_count')} mẫu là đã train (bỏ qua {res.get('skipped_count', 0)}).")
    return EXIT_OK


if __name__ == "__main__":
    sys.exit(main())
