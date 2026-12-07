#!/usr/bin/env python3
"""
Công cụ quét @Requirement trong mã nguồn, đo độ phủ Business Rules (BR) theo docs/BR_INDEX.csv
và sinh tự động docs/BR_CODE_MAP.md (idempotent).
"""

import argparse
import csv
import os
import re
import sys

EXPECTED_BR_COUNT = 86

REQUIREMENT_PATTERN = re.compile(
    r"@Requirement\s*\(\s*(?:value\s*=\s*)?\{?([^})]+)\}?\s*\)"
)

TYPE_KEYWORDS = {"class", "record", "enum", "interface"}

MODIFIER_PREFIX = (
    r"(?:(?:public|protected|private|static|final|abstract|synchronized|default|native|strictfp)\s+)*"
)


def br_sort_key(br_id: str) -> int:
    return int(br_id.split("-")[1])


def get_canonical_brs(br_index_path: str):
    if not os.path.exists(br_index_path):
        print(f"Lỗi: Không tìm thấy file {br_index_path}", file=sys.stderr)
        sys.exit(1)

    brs = []
    summaries = {}
    seen = set()

    with open(br_index_path, "r", encoding="utf-8-sig", newline="") as f:
        reader = csv.DictReader(f)
        if not reader.fieldnames or "br_id" not in reader.fieldnames:
            print(f"Lỗi: File {br_index_path} thiếu cột br_id", file=sys.stderr)
            sys.exit(1)
        for row_num, row in enumerate(reader, start=2):
            br_id = (row.get("br_id") or "").strip()
            if not re.fullmatch(r"BR-\d+", br_id):
                print(
                    f"Lỗi: br_id không hợp lệ '{br_id}' tại {br_index_path}:{row_num}",
                    file=sys.stderr,
                )
                sys.exit(1)
            if br_id in seen:
                print(
                    f"Lỗi: Phát hiện br_id trùng lặp '{br_id}' trong {br_index_path}",
                    file=sys.stderr,
                )
                sys.exit(1)
            seen.add(br_id)
            brs.append(br_id)
            summaries[br_id] = (row.get("summary") or "").strip()

    if len(brs) != EXPECTED_BR_COUNT:
        print(
            f"Lỗi: {br_index_path} có {len(brs)} dòng BR, kỳ vọng đúng {EXPECTED_BR_COUNT}",
            file=sys.stderr,
        )
        sys.exit(1)

    brs.sort(key=br_sort_key)
    return brs, summaries


def strip_java_comments(source: str) -> str:
    """Loại bỏ comment // và /* ... */ bằng state-machine, bảo toàn string và char literal."""
    out = []
    n = len(source)
    i = 0
    state = "CODE"  # CODE, LINE_COMMENT, BLOCK_COMMENT, STRING, CHAR

    while i < n:
        ch = source[i]
        nxt = source[i + 1] if i + 1 < n else ""

        if state == "CODE":
            if ch == "/" and nxt == "/":
                state = "LINE_COMMENT"
                out.append("  ")
                i += 2
            elif ch == "/" and nxt == "*":
                state = "BLOCK_COMMENT"
                out.append("  ")
                i += 2
            elif ch == '"':
                state = "STRING"
                out.append(ch)
                i += 1
            elif ch == "'":
                state = "CHAR"
                out.append(ch)
                i += 1
            else:
                out.append(ch)
                i += 1
        elif state == "LINE_COMMENT":
            if ch == "\n":
                state = "CODE"
                out.append("\n")
            else:
                out.append(" ")
            i += 1
        elif state == "BLOCK_COMMENT":
            if ch == "*" and nxt == "/":
                state = "CODE"
                out.append("  ")
                i += 2
            elif ch == "\n":
                out.append("\n")
                i += 1
            else:
                out.append(" ")
                i += 1
        elif state == "STRING":
            out.append(ch)
            if ch == "\\" and i + 1 < n:
                out.append(nxt)
                i += 2
            elif ch == '"':
                state = "CODE"
                i += 1
            else:
                i += 1
        elif state == "CHAR":
            out.append(ch)
            if ch == "\\" and i + 1 < n:
                out.append(nxt)
                i += 2
            elif ch == "'":
                state = "CODE"
                i += 1
            else:
                i += 1

    return "".join(out)


def _skip_leading_annotations(text: str) -> str:
    """Bỏ qua khoảng trắng và các annotation phụ khác đứng giữa @Requirement và khai báo."""
    pos = 0
    n = len(text)
    while pos < n:
        while pos < n and text[pos].isspace():
            pos += 1
        if pos < n and text[pos] == "@":
            pos += 1
            while pos < n and (text[pos].isalnum() or text[pos] in "._"):
                pos += 1
            while pos < n and text[pos].isspace():
                pos += 1
            if pos < n and text[pos] == "(":
                depth = 1
                pos += 1
                in_str = False
                while pos < n and depth > 0:
                    c = text[pos]
                    if in_str:
                        if c == "\\" and pos + 1 < n:
                            pos += 2
                            continue
                        if c == '"':
                            in_str = False
                    else:
                        if c == '"':
                            in_str = True
                        elif c == "(":
                            depth += 1
                        elif c == ")":
                            depth -= 1
                    pos += 1
            continue
        break
    return text[pos:]


def _resolve_target_member(after_annotation: str, full_class_name: str, simple_class_name: str):
    """Tìm tên phương thức hoặc constructor (<init>) ngay sau @Requirement."""
    tail = _skip_leading_annotations(after_annotation)

    # 1. Compact constructor của record: public GuestInfo { ... }
    compact_ctor = re.match(
        rf"{MODIFIER_PREFIX}{re.escape(simple_class_name)}\s*\{{",
        tail,
    )
    if compact_ctor:
        return f"{full_class_name}#<init>"

    # 2. Constructor thường: public Inner(...)
    regular_ctor = re.match(
        rf"{MODIFIER_PREFIX}{re.escape(simple_class_name)}\s*\(",
        tail,
    )
    if regular_ctor:
        return f"{full_class_name}#<init>"

    # 3. Phương thức thường / static (hỗ trợ chữ ký trải nhiều dòng, kiểu generic, mảng)
    method_match = re.match(
        rf"{MODIFIER_PREFIX}(?:<[^>]+>\s+)?[A-Za-z_][\w$.<>?,\s\[\]]*?\s+([A-Za-z_]\w*)\s*\(",
        tail,
    )
    if method_match:
        method_name = method_match.group(1)
        return f"{full_class_name}#{method_name}"

    return None


def _iter_code_requirements_with_types(stripped: str):
    """
    Duyệt mã nguồn đã bỏ comment, bỏ qua string/char literal, theo dõi ngăn xếp kiểu bao quanh
    theo độ sâu { } và sinh (match, enclosing_types_tuple) cho mỗi @Requirement(...).
    """
    n = len(stripped)
    i = 0
    state = "CODE"  # CODE, STRING, CHAR
    brace_depth = 0
    type_stack = []  # [(type_name, open_brace_depth), ...]
    pending_type = None
    prev_non_ws = ""

    while i < n:
        ch = stripped[i]

        if state == "CODE":
            if ch == '"':
                state = "STRING"
                prev_non_ws = '"'
                i += 1
            elif ch == "'":
                state = "CHAR"
                prev_non_ws = "'"
                i += 1
            elif ch == "@" and stripped.startswith("@Requirement", i):
                m = REQUIREMENT_PATTERN.match(stripped, i)
                if m:
                    yield m, tuple(name for name, _ in type_stack)
                    prev_non_ws = ")"
                    i = m.end()
                    continue
                prev_non_ws = "@"
                i += 1
            elif ch == "{":
                brace_depth += 1
                if pending_type is not None:
                    type_stack.append((pending_type, brace_depth))
                    pending_type = None
                prev_non_ws = "{"
                i += 1
            elif ch == "}":
                if type_stack and type_stack[-1][1] == brace_depth:
                    type_stack.pop()
                if brace_depth > 0:
                    brace_depth -= 1
                prev_non_ws = "}"
                i += 1
            elif ch == ";":
                pending_type = None
                prev_non_ws = ";"
                i += 1
            elif ch.isalpha() or ch == "_":
                start = i
                while i < n and (stripped[i].isalnum() or stripped[i] in "_$"):
                    i += 1
                ident = stripped[start:i]
                if ident in TYPE_KEYWORDS and prev_non_ws not in (".", "@"):
                    # Tìm tên kiểu ngay sau từ khóa class/record/enum/interface
                    j = i
                    while j < n and stripped[j].isspace():
                        j += 1
                    if j < n and (stripped[j].isalpha() or stripped[j] == "_"):
                        name_start = j
                        while j < n and (stripped[j].isalnum() or stripped[j] in "_$"):
                            j += 1
                        pending_type = stripped[name_start:j]
                        i = j
                        prev_non_ws = stripped[j - 1]
                        continue
                prev_non_ws = stripped[i - 1]
            else:
                if not ch.isspace():
                    prev_non_ws = ch
                i += 1
        elif state == "STRING":
            if ch == "\\" and i + 1 < n:
                i += 2
            elif ch == '"':
                state = "CODE"
                prev_non_ws = '"'
                i += 1
            else:
                i += 1
        elif state == "CHAR":
            if ch == "\\" and i + 1 < n:
                i += 2
            elif ch == "'":
                state = "CODE"
                prev_non_ws = "'"
                i += 1
            else:
                i += 1


def scan_java_source(source: str, filename: str = "Unknown.java"):
    """Quét một chuỗi mã nguồn Java, trả về (mapped_brs, annotation_count, br_locations)."""
    stripped = strip_java_comments(source)

    mapped_brs = {}
    br_locations = {}
    annotation_count = 0

    for m, enclosing_types in _iter_code_requirements_with_types(stripped):
        annotation_count += 1
        line_no = stripped.count("\n", 0, m.start()) + 1
        if not enclosing_types:
            raise ValueError(
                f"Không xác định được kiểu bao quanh cho @Requirement tại {filename}:{line_no}"
            )
        full_class_name = ".".join(enclosing_types)
        simple_class_name = enclosing_types[-1]

        br_ids = re.findall(r'"(BR-\d+)"', m.group(1))
        if not br_ids:
            raise ValueError(
                f"Không trích được mã BR từ @Requirement tại {filename}:{line_no}"
            )
        member = _resolve_target_member(stripped[m.end():], full_class_name, simple_class_name)
        if not member:
            raise ValueError(
                f"Không gán được @Requirement tại {filename}:{line_no} cho phương thức/constructor nào"
            )
        location = f"{filename}:{line_no}"
        for br_id in br_ids:
            mapped_brs.setdefault(br_id, []).append(member)
            br_locations.setdefault(br_id, []).append(location)

    return mapped_brs, annotation_count, br_locations


def scan_codebase_for_requirements(source_dir: str, root_dir: str = None):
    mapped_brs = {}
    br_locations = {}
    total_annotations = 0
    if not os.path.exists(source_dir):
        return mapped_brs, total_annotations, br_locations

    java_files = []
    for root, _, files in os.walk(source_dir):
        for file in files:
            if file.endswith(".java"):
                java_files.append(os.path.join(root, file))
    java_files.sort()

    for file_path in java_files:
        with open(file_path, "r", encoding="utf-8") as f:
            code = f.read()
        display_path = (
            os.path.relpath(file_path, root_dir).replace("\\", "/")
            if root_dir
            else file_path
        )
        file_mapped, count, file_locs = scan_java_source(code, display_path)
        total_annotations += count
        for br_id, members in file_mapped.items():
            mapped_brs.setdefault(br_id, []).extend(members)
        for br_id, locs in file_locs.items():
            br_locations.setdefault(br_id, []).extend(locs)

    return mapped_brs, total_annotations, br_locations


def load_deferred_brs(deferred_csv_path: str):
    if not os.path.exists(deferred_csv_path):
        print(f"Lỗi: Không tìm thấy file {deferred_csv_path}", file=sys.stderr)
        sys.exit(1)

    deferred = {}
    with open(deferred_csv_path, "r", encoding="utf-8-sig", newline="") as f:
        reader = csv.DictReader(f)
        required = {"br_id", "group", "target_phase", "reason"}
        if not reader.fieldnames or not required.issubset(set(reader.fieldnames)):
            print(
                f"Lỗi: File {deferred_csv_path} thiếu cột bắt buộc {sorted(required)}",
                file=sys.stderr,
            )
            sys.exit(1)
        for row_num, row in enumerate(reader, start=2):
            br_id = (row.get("br_id") or "").strip()
            if not re.fullmatch(r"BR-\d+", br_id):
                print(
                    f"Lỗi: br_id không hợp lệ '{br_id}' tại {deferred_csv_path}:{row_num}",
                    file=sys.stderr,
                )
                sys.exit(1)
            if br_id in deferred:
                print(
                    f"Lỗi: br_id trùng lặp '{br_id}' trong {deferred_csv_path}",
                    file=sys.stderr,
                )
                sys.exit(1)
            deferred[br_id] = {
                "group": (row.get("group") or "").strip(),
                "target_phase": (row.get("target_phase") or "").strip(),
                "reason": (row.get("reason") or "").strip(),
            }
    return deferred


def _escape_md_cell(text: str) -> str:
    return text.replace("|", "\\|").replace("\r", " ").replace("\n", " ").strip()


def write_code_map(
    map_path: str,
    canonical_brs,
    summaries,
    mapped_brs,
    uncovered_brs,
    deferred_csv_path: str,
):
    deferred = load_deferred_brs(deferred_csv_path)

    uncovered_set = set(uncovered_brs)
    deferred_set = set(deferred.keys())

    missing_reasons = sorted(uncovered_set - deferred_set, key=br_sort_key)
    extra_reasons = sorted(deferred_set - uncovered_set, key=br_sort_key)

    if missing_reasons:
        print(
            f"Lỗi: Thiếu lý do trong {deferred_csv_path} cho các BR chưa có code: {', '.join(missing_reasons)}",
            file=sys.stderr,
        )
        sys.exit(1)
    if extra_reasons:
        print(
            f"Lỗi: Thừa lý do trong {deferred_csv_path} cho các BR đã có code hoặc không tồn tại: {', '.join(extra_reasons)}",
            file=sys.stderr,
        )
        sys.exit(1)

    covered_brs = [br for br in canonical_brs if br in mapped_brs]
    total = len(canonical_brs)
    covered_pct = (len(covered_brs) / total * 100.0) if total > 0 else 0.0
    uncovered_pct = (len(uncovered_brs) / total * 100.0) if total > 0 else 0.0

    lines = [
        "# BẢN ĐỒ TRUY VẾT BUSINESS RULES – MÃ NGUỒN LỚP THUẦN (`BR_CODE_MAP`)",
        "",
        "> File được sinh tự động bởi `python tools/br_coverage.py --map docs/BR_CODE_MAP.md`. Không sửa tay.",
        "",
        "## Tóm tắt độ phủ",
        "",
        f"- **Tổng số Business Rules chuẩn hóa (`docs/BR_INDEX.csv`):** `{total}`",
        f"- **Đã gắn `@Requirement` ở lớp thuần:** `{len(covered_brs)}/{total}` (`{covered_pct:.1f}%`)",
        f"- **Chưa có mã ở lớp thuần (dời P7 / Bước 6):** `{len(uncovered_brs)}/{total}` (`{uncovered_pct:.1f}%`)",
        "",
        "## Bảng 1 – Business Rules đã có mã ở lớp thuần",
        "",
        "| BR-ID | Tóm tắt (`docs/BR_INDEX.csv`) | Phương thức gắn `@Requirement` |",
        "|---|---|---|",
    ]

    for br in covered_brs:
        summary = _escape_md_cell(summaries.get(br, ""))
        members = ", ".join(f"`{m}`" for m in sorted(set(mapped_brs[br])))
        lines.append(f"| `{br}` | {summary} | {members} |")

    lines.extend([
        "",
        "## Bảng 2 – Business Rules chưa có mã ở lớp thuần",
        "",
        "| BR-ID | Nhóm | Nơi dự kiến | Lý do chưa có ở lớp thuần |",
        "|---|---|---|---|",
    ])

    for br in uncovered_brs:
        info = deferred[br]
        lines.append(
            f"| `{br}` | {_escape_md_cell(info['group'])} | {_escape_md_cell(info['target_phase'])} | {_escape_md_cell(info['reason'])} |"
        )

    lines.append("")

    parent = os.path.dirname(os.path.abspath(map_path))
    if parent:
        os.makedirs(parent, exist_ok=True)
    with open(map_path, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines))


def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    if hasattr(sys.stderr, "reconfigure"):
        sys.stderr.reconfigure(encoding="utf-8")

    parser = argparse.ArgumentParser(
        description="Quét @Requirement và đo độ phủ Business Rules theo docs/BR_INDEX.csv"
    )
    parser.add_argument(
        "--map",
        dest="map_path",
        default=None,
        help="Đường dẫn file Markdown đầu ra để sinh bản đồ BR -> Lớp#method",
    )
    args = parser.parse_args()

    root_dir = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    br_index_file = os.path.join(root_dir, "docs", "BR_INDEX.csv")
    deferred_csv_file = os.path.join(root_dir, "tools", "br_deferred.csv")
    source_dir = os.path.join(root_dir, "src", "main", "java", "com", "hms", "domain")

    canonical_brs, summaries = get_canonical_brs(br_index_file)
    try:
        mapped_brs, total_annotations, br_locations = scan_codebase_for_requirements(
            source_dir, root_dir
        )
    except ValueError as err:
        print(f"Lỗi: {err}", file=sys.stderr)
        sys.exit(1)

    total_canonical = len(canonical_brs)
    canonical_set = set(canonical_brs)
    unknown_brs = sorted([br for br in mapped_brs if br not in canonical_set], key=br_sort_key)

    if unknown_brs:
        print(
            f"Lỗi: Phát hiện {len(unknown_brs)} mã BR không có trong docs/BR_INDEX.csv:",
            file=sys.stderr,
        )
        for br in unknown_brs:
            locs = ", ".join(sorted(set(br_locations.get(br, []))))
            print(f"  - {br}: {locs}", file=sys.stderr)
        sys.exit(1)

    covered_brs = [br for br in canonical_brs if br in mapped_brs]
    uncovered_brs = [br for br in canonical_brs if br not in mapped_brs]

    coverage_percent = (len(covered_brs) / total_canonical * 100.0) if total_canonical > 0 else 0.0

    print("================================================================================")
    print("                     HMS SUT - BÁO CÁO ĐỘ PHỦ BUSINESS RULES                    ")
    print("================================================================================")
    print(f"Tổng số Business Rules chuẩn hóa (BR_INDEX.csv): {total_canonical}")
    print(f"Số lượng BR đã gắn @Requirement trong domain:    {len(covered_brs)}")
    print(f"Số annotation @Requirement đã gán Lớp#method:    {total_annotations}")
    print(f"Tỉ lệ phủ mã nguồn:                              {coverage_percent:.1f}%")
    print("--------------------------------------------------------------------------------")

    if covered_brs:
        print("\nDanh sách BR ĐÃ ĐƯỢC GẮN MÃ:")
        for br in covered_brs:
            members_str = ", ".join(sorted(set(mapped_brs[br])))
            print(f"  + {br:<7}: {members_str}")
    else:
        print("\nHiện chưa có BR nào được gắn @Requirement trong domain.")

    print(f"\nSố lượng BR CHƯA có code: {len(uncovered_brs)}/{total_canonical}")
    if uncovered_brs:
        print(f"Danh sách BR CHƯA có @Requirement: {', '.join(uncovered_brs)}")
    print("================================================================================")

    if args.map_path:
        write_code_map(
            args.map_path,
            canonical_brs,
            summaries,
            mapped_brs,
            uncovered_brs,
            deferred_csv_file,
        )
        print(f"Đã sinh bản đồ truy vết tại: {args.map_path}")


if __name__ == "__main__":
    main()
