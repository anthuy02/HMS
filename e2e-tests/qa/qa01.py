#!/usr/bin/env python3
"""
Kiểm bộ QA-01: oracle tiền, RTM và bản đồ test tự động.

    python e2e-tests/qa/qa01.py          # chỉ kiểm, mã thoát 1 nếu có lỗi
    python e2e-tests/qa/qa01.py --write  # kiểm rồi sinh lại AUTOMATED_TESTS.csv
    python e2e-tests/qa/qa01.py --surefire <thư mục>...  # đối chiếu thêm QA02_RESULTS.csv với report Surefire

Không có --surefire thì script chỉ biết hàm test tồn tại trong source, không biết test đã chạy và đạt.

Phép tính tiền ở đây viết từ câu chữ BR v1.2, không gọi và không chép code backend.
Kết quả tính chỉ dùng để đối chiếu với expected nhập tay trong money_oracles.json.
"""

import argparse
import csv
import json
import re
import sys
import xml.etree.ElementTree as ET
from collections import defaultdict
from datetime import date, timedelta
from decimal import ROUND_HALF_UP, Decimal
from pathlib import Path

QA = Path(__file__).resolve().parent
REPO = QA.parents[1]
BR_INDEX = REPO / "backend/hms-domain/docs/BR_INDEX.csv"
TEST_PLAN = REPO / "docs/Test_Plan_HMS.md"
HOLIDAYS = {(1, 1), (4, 30), (5, 1), (9, 2)}  # Phụ lục BR v1.2
USE_CASES = {f"UC-{n:02d}" for n in range(1, 14)}
SUITES = {f"TS{n:02d}" for n in range(1, 8)}


# ---------- Tiền (BR-04, 10, 11, 20, 21, 30, 31, 33, 40-43, 50-53, 121) ----------

def r(value):
    """R trong BR-50: HALF_UP về 1 VNĐ."""
    return int(Decimal(value).quantize(Decimal(1), rounding=ROUND_HALF_UP))


def percent(amount, pct):
    return r(Decimal(amount) * Decimal(pct) / 100)


def seconds(hms):
    h, m, s = map(int, hms.split(":"))
    return h * 3600 + m * 60 + s


def hourly(rate, hours):
    return percent(rate, 30 + 10 * max(0, hours - 3))


def deposit(room_charge):
    return percent(room_charge, 30)


def refund(deposit_paid, notice):
    h = seconds(notice)
    pct = 100 if h >= seconds("24:00:00") else 50 if h >= seconds("12:00:00") else 0
    return percent(deposit_paid, pct)


def early(rate, at):
    t = seconds(at)
    if t >= seconds("14:00:00"):
        pct = 0
    elif t >= seconds("12:00:00"):
        pct = 30
    elif t >= seconds("06:00:00"):
        pct = 50
    else:
        pct = 100
    return percent(rate, pct)


def late(rate, at):
    t = seconds(at)
    if t <= seconds("12:00:00"):
        pct = 0
    elif t <= seconds("15:00:00"):
        pct = 30
    elif t <= seconds("18:00:00"):
        pct = 50
    else:
        pct = 100
    return percent(rate, pct)


def extra_adult(adults, nights):
    return max(0, adults - 2) * 200_000 * nights


def extra_child(children, nights):
    return children * 100_000 * nights


def holiday(nights, rate):
    return percent(nights * rate, 20)


def holiday_stay(check_in, nights, rate):
    first = date.fromisoformat(check_in)
    stay = [first + timedelta(days=i) for i in range(nights)]
    return holiday(sum((d.month, d.day) in HOLIDAYS for d in stay), rate)


def discount(room_charge, nights, vip, voucher, holiday_nights=0):
    if holiday_nights:
        return 0
    vip_amount = percent(room_charge, 10) if vip and nights > 3 else 0
    voucher_amount = 0
    if voucher:
        kind, value, cap = voucher
        voucher_amount = percent(room_charge, value) if kind == "PERCENT" else int(value)
        if kind == "PERCENT" and cap is not None:
            voucher_amount = min(voucher_amount, cap)
    return min(max(vip_amount, voucher_amount), room_charge)


def cancel_rate(cancelled, created):
    if created == 0:
        return "0"
    return str((Decimal(cancelled) * 100 / created).quantize(Decimal("0.1"), rounding=ROUND_HALF_UP))


def invoice(i):
    nightly = i["type"] == "NIGHTLY"
    out = dict.fromkeys(("holiday", "early", "late", "extraAdult", "extraChild", "discount"), 0)
    if nightly:
        rate, nights = i["rate"], i["nights"]
        v = i["voucher"]
        out["roomCharge"] = rate * nights
        out["holiday"] = holiday(i["holidayNights"], rate)
        out["early"] = early(rate, i["checkIn"])
        out["late"] = late(rate, i["checkOut"])
        out["extraAdult"] = extra_adult(i["adults"], nights)
        out["extraChild"] = extra_child(i["children6to11"], nights)
        out["discount"] = discount(out["roomCharge"], nights, i["vip"],
                                   v and (v["type"], v["value"], v["maxDiscount"]), i["holidayNights"])
    else:
        out["roomCharge"] = hourly(i["rate"], i["hours"])
    out["serviceFeeBase"] = (out["roomCharge"] - out["discount"] + out["holiday"] + out["early"]
                             + out["late"] + out["extraAdult"] + out["extraChild"])
    out["serviceFee"] = percent(out["serviceFeeBase"], 5)
    out["services"] = sum(qty * price for qty, price in i["services"])
    out["taxable"] = out["serviceFeeBase"] + out["serviceFee"] + out["services"]
    out["vat"] = percent(out["taxable"], 10)
    out["total"] = out["taxable"] + out["vat"]
    out["depositPaid"] = deposit(out["roomCharge"])
    out["amountDue"] = out["total"] - out["depositPaid"]
    return out


BOUNDARY_FUNCTIONS = {f.__name__: f for f in (
    hourly, deposit, refund, early, late, extra_adult, extra_child, holiday_stay, discount, percent, cancel_rate)}


def check_money(errors):
    data = json.loads((QA / "oracles/money_oracles.json").read_text(encoding="utf-8"))
    for case in data["invoices"]:
        actual = invoice(case["input"])
        for key in sorted(actual.keys() | case["expected"].keys()):
            if actual.get(key) != case["expected"].get(key):
                errors.append(f"Ví dụ {case['id']}.{key}: expected {case['expected'].get(key)}, tính lại {actual.get(key)}")
        due = case["expected"]["amountDue"]
        branch = "THU" if due > 0 else "HOAN" if due < 0 else "KHONG_GOI_GATEWAY"
        if case["nhanh_BR84"] != branch:
            errors.append(f"Ví dụ {case['id']}: nhánh BR-84 phải là {branch}")
    for case in data["boundaries"]:
        actual = BOUNDARY_FUNCTIONS[case["fn"]](*case["args"])
        if actual != case["expected"]:
            errors.append(f"{case['br']} {case['fn']}{case['args']}: expected {case['expected']}, tính lại {actual}")
    return len(data["invoices"]), len(data["boundaries"])


# ---------- RTM ----------

def read_csv(path):
    with path.open(encoding="utf-8-sig", newline="") as f:
        return list(csv.DictReader(f))


def br_key(br):
    return int(br.split("-")[1])


def check_rtm(errors):
    known = {row["br_id"] for row in read_csv(BR_INDEX)}
    rows = read_csv(QA / "RTM.csv")
    seen = set()
    for line, row in enumerate(rows, start=2):
        where = f"RTM.csv dòng {line} ({row['tc_id']})"
        if None in row or None in row.values():
            errors.append(f"{where}: sai số cột")
            continue
        if row["tc_id"] in seen:
            errors.append(f"{where}: trùng tc_id")
        seen.add(row["tc_id"])
        if row["br_id"] not in known:
            errors.append(f"{where}: {row['br_id']} không có trong BR v1.2")
        if not set(row["uc"].split()) <= USE_CASES:
            errors.append(f"{where}: UC không hợp lệ '{row['uc']}'")
        if row["suite"] not in SUITES:
            errors.append(f"{where}: suite không hợp lệ '{row['suite']}'")
        for column in ("precondition", "input", "expected", "loai_test", "trang_thai", "dau_viec"):
            if not row[column].strip():
                errors.append(f"{where}: thiếu {column}")
    for missing in sorted(known - {row["br_id"] for row in rows}, key=br_key):
        errors.append(f"RTM thiếu {missing}")
    for missing in sorted(USE_CASES - {uc for row in rows for uc in row["uc"].split()}):
        errors.append(f"RTM thiếu {missing}")
    for missing in sorted(SUITES - {row["suite"] for row in rows}):
        errors.append(f"RTM thiếu {missing}")
    planned = set(re.findall(r"`(TC_[A-Z]+_\d+)`", TEST_PLAN.read_text(encoding="utf-8")))
    for tc in sorted(planned ^ ({row["tc_test_plan"] for row in rows} - {""})):
        errors.append(f"Ca Test Plan và RTM không khớp: {tc}")
    return rows, known


# ---------- Bản đồ test tự động (mức BR) ----------

JAVA_TEST = re.compile(r"(?=^\s*@(?:Test|ParameterizedTest)\b)", re.M)
JAVA_NAME = re.compile(r"\bvoid\s+(\w+)\s*\(")
TS_TEST = re.compile(r"(?=^\s*test\(['\"`])", re.M)
TS_NAME = re.compile(r"test\(['\"`](.+?)['\"`],")
SOURCES = (
    ("Lớp thuần", "backend/hms-domain/src/test/java", "*Test.java", JAVA_TEST, JAVA_NAME),
    ("Ứng dụng", "backend/src/test/java", "*Test.java", JAVA_TEST, JAVA_NAME),
    ("E2E", "e2e-tests/playwright", "*.spec.ts", TS_TEST, TS_NAME),
)


def scan_tests(known):
    found, unknown = set(), set()
    for level, root, pattern, splitter, name_re in SOURCES:
        for path in sorted((REPO / root).rglob(pattern)):
            rel = path.relative_to(REPO).as_posix()
            # Khối đầu là phần khai báo trước test đầu tiên, không thuộc test nào.
            for block in splitter.split(path.read_text(encoding="utf-8"))[1:]:
                name = name_re.search(block)
                for br in set(re.findall(r"\bBR-\d+\b", block)):
                    (found if br in known else unknown).add((br, level, rel, name.group(1) if name else "?"))
    return sorted(found, key=lambda x: (br_key(x[0]),) + x[1:]), sorted(unknown)


VALID_QA02_MUC = {"API", "API và DB", "Lớp thuần"}
VALID_QA02_KET_QUA = {"Đạt", "Không đạt", "Bị chặn"}
QA02_EXTRA_TC_RE = re.compile(r"^QA02-[CF]\d{2}$")


def check_qa02_results(errors, rtm_rows):
    results_path = QA / "QA02_RESULTS.csv"
    if not results_path.exists():
        errors.append("Thiếu e2e-tests/qa/QA02_RESULTS.csv")
        return 0
    rtm_by_id = {row["tc_id"]: row for row in rtm_rows}
    expected_qa02 = {row["tc_id"] for row in rtm_rows if row["dau_viec"] == "QA-02"}
    rows = read_csv(results_path)
    seen = set()
    file_cache = {}
    for line, row in enumerate(rows, start=2):
        where = f"QA02_RESULTS.csv dòng {line} ({row.get('tc_id', '?')})"
        if None in row or None in row.values():
            errors.append(f"{where}: sai số cột")
            continue
        tc_id = row["tc_id"].strip()
        if tc_id in seen:
            errors.append(f"{where}: trùng tc_id")
        seen.add(tc_id)
        if tc_id not in rtm_by_id and not QA02_EXTRA_TC_RE.match(tc_id):
            errors.append(f"{where}: tc_id không có trong RTM và không đúng dạng QA02-[CF]nn")
        muc = row["muc"].strip()
        if muc not in VALID_QA02_MUC:
            errors.append(f"{where}: muc không hợp lệ '{muc}'")
        ket_qua = row["ket_qua"].strip()
        if ket_qua not in VALID_QA02_KET_QUA:
            errors.append(f"{where}: ket_qua không hợp lệ '{ket_qua}'")
        if ket_qua == "Không đạt" and not row["defect"].strip():
            errors.append(f"{where}: dòng Không đạt phải có mã defect")
        if ket_qua == "Đạt" and not row.get("bang_chung", "").strip():
            errors.append(f"{where}: dòng Đạt thiếu cột bang_chung")

        # QA02-F05: kiểm file tồn tại và từng hàm trong cột test xuất hiện dạng void <tên>(
        rel_file = row["file"].strip()
        abs_file = REPO / rel_file
        if not rel_file or not abs_file.is_file():
            errors.append(f"{where}: file test không tồn tại '{rel_file}'")
        else:
            if rel_file not in file_cache:
                file_cache[rel_file] = abs_file.read_text(encoding="utf-8")
            content = file_cache[rel_file]
            test_names = [t.strip() for t in row["test"].split(";") if t.strip()]
            if not test_names:
                errors.append(f"{where}: cột test rỗng")
            for tname in test_names:
                if not re.search(rf"\bvoid\s+{re.escape(tname)}\s*\(", content):
                    errors.append(f"{where}: không tìm thấy 'void {tname}(' trong {rel_file}")

        # QA02-F05: dòng Concurrency và QA02-C* phải có so_vong >= 100
        is_concurrency = tc_id.startswith("QA02-C") or (
            tc_id in rtm_by_id and "Concurrency" in rtm_by_id[tc_id]["loai_test"]
        )
        if is_concurrency:
            try:
                rounds = int(row["so_vong"].strip())
            except ValueError:
                rounds = 0
            if rounds < 100:
                errors.append(f"{where}: ca Concurrency phải có so_vong >= 100 (thực tế '{row['so_vong']}')")

        if tc_id in rtm_by_id:
            rtm_status = rtm_by_id[tc_id]["trang_thai"].strip()
            if ket_qua != rtm_status:
                errors.append(f"{where}: ket_qua '{ket_qua}' không khớp trang_thai '{rtm_status}' trong RTM.csv")
    missing = sorted(expected_qa02 - seen)
    if missing:
        errors.append(f"QA02_RESULTS.csv thiếu {len(missing)} ca QA-02 của RTM: {', '.join(missing[:10])}")
    return len(rows)


ROUNDS_LOG = re.compile(r"\[QA-02\] .+ completed rounds=(\d+)")  # QaRounds.logCompleted, in sau vòng cuối


def read_surefire(errors, folders):
    """Gom kết quả theo (lớp, hàm): danh sách (trạng thái, số vòng test tự in ra)."""
    runs = defaultdict(list)
    for folder in folders:
        reports = sorted(Path(folder).rglob("TEST-*.xml"))
        if not reports:
            errors.append(f"Không có report Surefire trong '{folder}'")
        for report in reports:
            for case in ET.parse(report).getroot().iter("testcase"):
                # Lớp @Nested có dạng Outer$Inner; test tham số có dạng ten(kiểu)[1].
                cls = case.get("classname").split("$")[0]
                method = re.match(r"\w*", case.get("name")).group()
                status = next((tag for tag in ("failure", "error", "skipped") if case.find(tag) is not None), "passed")
                # Số vòng đã chạy hết mọi assert, không phải số vòng được cấu hình.
                rounds = [int(n) for n in ROUNDS_LOG.findall(case.findtext("system-out") or "")]
                runs[cls, method].append((status, max(rounds, default=0)))
    return runs


def check_qa02_runs(errors, folders):
    """Mọi test của dòng Đạt phải có trong report, không fail/error/skip, và chạy đủ so_vong nếu là ca nhiều vòng."""
    runs = read_surefire(errors, folders)
    checked = 0
    for row in read_csv(QA / "QA02_RESULTS.csv"):
        if row["ket_qua"].strip() != "Đạt":
            continue
        checked += 1
        cls = row["file"].strip().split("src/test/java/")[-1].removesuffix(".java").replace("/", ".")
        rounds = row["so_vong"].strip()
        required = int(rounds) if rounds.isdigit() else 1
        for method in filter(None, map(str.strip, row["test"].split(";"))):
            where = f"{row['tc_id']}: {cls.rsplit('.', 1)[-1]}#{method}"
            found = runs.get((cls, method), [])
            bad = sorted({status for status, _ in found} - {"passed"})
            if not found:
                errors.append(f"{where} không có trong report Surefire")
            elif bad:
                errors.append(f"{where} có kết quả {', '.join(bad)} trong report Surefire")
            elif required > 1 and max(n for _, n in found) < required:
                errors.append(f"{where} hoàn tất {max(n for _, n in found)} vòng, CSV ghi {required}")
    return checked


def main():
    parser = argparse.ArgumentParser(description="Kiểm bộ QA-01/QA-02")
    parser.add_argument("--write", action="store_true", help="sinh lại AUTOMATED_TESTS.csv")
    parser.add_argument("--surefire", nargs="+", metavar="DIR", help="thư mục chứa TEST-*.xml của lần chạy cần đối chiếu")
    args = parser.parse_args()

    errors = []
    invoices, boundaries = check_money(errors)
    rows, known = check_rtm(errors)
    qa02_count = check_qa02_results(errors, rows)
    checked_runs = check_qa02_runs(errors, args.surefire) if args.surefire else None
    tests, unknown = scan_tests(known)

    covered = {t[0] for t in tests}
    print(f"Oracle tiền : {invoices} hóa đơn A–E, {boundaries} giá trị biên")
    print(f"RTM         : {len(rows)} ca, {len({row['br_id'] for row in rows})}/{len(known)} BR")
    print(f"QA-02 KQ    : {qa02_count} dòng trong QA02_RESULTS.csv")
    print("QA-02 chạy  : " + ("chưa đối chiếu, cần --surefire (mới kiểm tên hàm có trong source)" if checked_runs is None
                              else f"đã đối chiếu {checked_runs} dòng Đạt với report Surefire"))
    print(f"Chờ xác nhận: {sum(bool(row['cho_xac_nhan'].strip()) for row in rows)} ca")
    print(f"Test tự động: {len(covered)}/{len(known)} BR được nhắc trong thân test")
    print("BR chưa có test tự động nào nhắc tới: "
          + (", ".join(sorted(known - covered, key=br_key)) or "không có"))
    for br, _, path, name in unknown:
        print(f"Cảnh báo: {path} ({name}) nhắc {br}, không có trong BR v1.2")

    if args.write:
        with (QA / "AUTOMATED_TESTS.csv").open("w", encoding="utf-8", newline="") as f:
            writer = csv.writer(f, lineterminator="\n")
            writer.writerow(("br_id", "muc", "file", "test"))
            writer.writerows(tests)

    for error in errors:
        print("LỖI:", error, file=sys.stderr)
    print("KẾT QUẢ:", f"{len(errors)} lỗi" if errors else "ĐẠT")
    return 1 if errors else 0


if __name__ == "__main__":
    for stream in (sys.stdout, sys.stderr):
        stream.reconfigure(encoding="utf-8")
    sys.exit(main())
