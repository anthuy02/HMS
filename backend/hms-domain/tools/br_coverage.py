#!/usr/bin/env python3
"""
Công cụ quét @Requirement trong mã nguồn và đo độ phủ Business Rules (BR) theo docs/BR_v1.2.md.
"""

import os
import re
import sys

def get_canonical_brs(br_file_path):
    if not os.path.exists(br_file_path):
        print(f"Lỗi: Không tìm thấy file {br_file_path}", file=sys.stderr)
        sys.exit(1)
    with open(br_file_path, "r", encoding="utf-8") as f:
        content = f.read()
    brs = sorted(set(re.findall(r"\bBR-\d+\b", content)), key=lambda x: int(x.split("-")[1]))
    return brs

def scan_codebase_for_requirements(source_dir):
    mapped_brs = {}
    if not os.path.exists(source_dir):
        return mapped_brs

    pattern = re.compile(r"@Requirement\s*\(\s*(?:value\s*=\s*)?\{?([^})]+)\}?\s*\)")

    for root, _, files in os.walk(source_dir):
        for file in files:
            if file.endswith(".java"):
                file_path = os.path.join(root, file)
                with open(file_path, "r", encoding="utf-8") as f:
                    code = f.read()
                matches = pattern.findall(code)
                for match in matches:
                    br_ids = re.findall(r'"(BR-\d+)"', match)
                    for br_id in br_ids:
                        if br_id not in mapped_brs:
                            mapped_brs[br_id] = []
                        mapped_brs[br_id].append(file)
    return mapped_brs

def main():
    root_dir = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    br_file = os.path.join(root_dir, "docs", "BR_v1.2.md")
    source_dir = os.path.join(root_dir, "src", "main", "java", "com", "hms", "domain")

    canonical_brs = get_canonical_brs(br_file)
    mapped_brs = scan_codebase_for_requirements(source_dir)

    total_canonical = len(canonical_brs)
    covered_brs = [br for br in canonical_brs if br in mapped_brs]
    uncovered_brs = [br for br in canonical_brs if br not in mapped_brs]
    unknown_brs = [br for br in mapped_brs if br not in canonical_brs]

    coverage_percent = (len(covered_brs) / total_canonical * 100.0) if total_canonical > 0 else 0.0

    print("================================================================================")
    print("                     HMS SUT - BÁO CÁO ĐỘ PHỦ BUSINESS RULES                    ")
    print("================================================================================")
    print(f"Tổng số Business Rules chuẩn hóa (BR_v1.2.md): {total_canonical}")
    print(f"Số lượng BR đã gắn @Requirement trong domain: {len(covered_brs)}")
    print(f"Tỉ lệ phủ mã nguồn:                           {coverage_percent:.1f}%")
    print("--------------------------------------------------------------------------------")

    if unknown_brs:
        print(f"CẢNH BÁO: Phát hiện {len(unknown_brs)} BR không có trong BR_v1.2.md: {', '.join(unknown_brs)}")

    if covered_brs:
        print("\nDanh sách BR ĐÃ ĐƯỢC GẮN MÃ:")
        for br in covered_brs:
            files_str = ", ".join(sorted(set(mapped_brs[br])))
            print(f"  + {br:<7}: {files_str}")
    else:
        print("\nHiện chưa có BR nào được gắn @Requirement trong domain (Trạng thái chuẩn P0).")

    print(f"\nSố lượng BR CHƯA có code: {len(uncovered_brs)}/{total_canonical}")
    print("================================================================================")

if __name__ == "__main__":
    main()
