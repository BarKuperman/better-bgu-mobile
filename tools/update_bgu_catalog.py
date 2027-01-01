#!/usr/bin/env python3
"""
BGU Historical Course Catalog Builder (Append-Only, Campus-Isolated).

Scrapes BGU's public course catalog (`https://bgu4u.bgu.ac.il/pls/scwp/!app.ann`)
for Beer-Sheva (`0`) and Eilat (`4`) separately, extracts official Hebrew
department names, merges append-only with any existing gzipped campus catalogs
(preserving retired course numbers and historical course name aliases), and
outputs compact deterministic `.json.gz` files optimized for Better BGU Mobile.

Usage:
    # Full backfill (2015..2027):
    python tools/update_bgu_catalog.py --start-year 2015 --end-year 2027 --output-dir app/src/main/assets

    # Incremental refresh (latest 2 academic years only):
    python tools/update_bgu_catalog.py --years 2027 2028 --output-dir app/src/main/assets
"""

from __future__ import annotations

import argparse
import gzip
import html
import http.cookiejar
import io
import json
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

BASE_URL = "https://bgu4u.bgu.ac.il/pls/scwp/!app.ann"
STEP1_URL = f"{BASE_URL}?st=a&step=1&lang=he"
USER_AGENT = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
    "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
)

CAMPUSES = {
    "bs": {
        "code": 0,
        "name": "Beer-Sheva",
        "filename": "bgu_catalog_bs.json.gz",
    },
    "eilat": {
        "code": 4,
        "name": "Eilat",
        "filename": "bgu_catalog_eilat.json.gz",
    },
}

ROW_REGEX = re.compile(
    r"<tr[^>]*>\s*<td[^>]*>\s*(\d+\.\d+\.\d+)\s*</td>\s*"
    r"<td[^>]*>\s*([^<]+)\s*</td>\s*<td[^>]*>.*?>(.*?)</a>",
    re.IGNORECASE | re.DOTALL,
)
TAG_REGEX = re.compile(r"<[^>]+>")
DEPT_SELECT_REGEX = re.compile(
    r'<select[^>]*id=["\']?on_course_department_list["\']?[^>]*>(.*?)</select>',
    re.IGNORECASE | re.DOTALL,
)
OPTION_REGEX = re.compile(
    r'<option[^>]*value=["\']?([^"\'>\s]*)["\']?[^>]*>([^<\r\n]+)',
    re.IGNORECASE,
)
NORMALIZE_KEY_REGEX = re.compile(r"""[\s\-–—'"״׳.,:;()/\\]+""")


def clean_whitespace(text: str) -> str:
    return " ".join(html.unescape(text).replace("\u00a0", " ").split()).strip()


def normalize_alias_key(name: str) -> str:
    return NORMALIZE_KEY_REGEX.sub("", name.lower())


def pad_department_code(raw: str) -> str:
    digits = "".join(ch for ch in raw if ch.isdigit())
    if not digits:
        return ""
    return digits.zfill(3) if len(digits) <= 3 else digits


def create_opener() -> urllib.request.OpenerDirector:
    jar = http.cookiejar.CookieJar()
    return urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))


def fetch_html(
    opener: urllib.request.OpenerDirector,
    url: str,
    data: dict[str, str] | None = None,
    retries: int = 2,
) -> str:
    headers = {
        "User-Agent": USER_AGENT,
        "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language": "he-IL,he;q=0.9,en-US;q=0.8",
        "Origin": "https://bgu4u.bgu.ac.il",
        "Referer": BASE_URL,
    }
    encoded_body = None
    if data is not None:
        encoded_body = urllib.parse.urlencode(data).encode("ascii")
        headers["Content-Type"] = "application/x-www-form-urlencoded"

    last_err: Exception | None = None
    for attempt in range(retries + 1):
        req = urllib.request.Request(url, data=encoded_body, headers=headers)
        try:
            with opener.open(req, timeout=30) as resp:
                raw = resp.read()
                return raw.decode("iso-8859-8", errors="replace")
        except (urllib.error.URLError, TimeoutError, OSError) as err:
            last_err = err
            if attempt < retries:
                time.sleep(1.5 * (attempt + 1))
    assert last_err is not None
    raise last_err


def parse_departments(step1_html: str) -> dict[str, str]:
    match = DEPT_SELECT_REGEX.search(step1_html)
    if not match:
        return {}
    depts: dict[str, str] = {}
    for raw_val, raw_label in OPTION_REGEX.findall(match.group(1)):
        code = pad_department_code(raw_val)
        label = clean_whitespace(raw_label)
        if not code or not label:
            continue
        # Strip redundant leading numeric prefix if BGU includes it (e.g. "202 - מדעי המחשב")
        label = re.sub(r"^\d{1,4}\s*[-–]\s*", "", label).strip()
        if label:
            depts[code] = label
    return depts


def parse_course_rows(page_html: str) -> list[tuple[str, str]]:
    seen: dict[str, str] = {}
    for match in ROW_REGEX.finditer(page_html):
        code = match.group(1).strip()
        raw_name = TAG_REGEX.sub("", match.group(3))
        name = clean_whitespace(raw_name)
        if code and name and code not in seen:
            seen[code] = name
    return list(seen.items())


def load_existing_catalog(path: Path) -> dict | None:
    if not path.exists():
        return None
    with gzip.open(path, "rt", encoding="utf-8") as fh:
        return json.load(fh)


def write_deterministic_gzip_json(path: Path, payload: dict) -> int:
    path.parent.mkdir(parents=True, exist_ok=True)
    raw_bytes = json.dumps(
        payload,
        ensure_ascii=False,
        separators=(",", ":"),
    ).encode("utf-8")
    buf = io.BytesIO()
    with gzip.GzipFile(filename="", mode="wb", fileobj=buf, compresslevel=9, mtime=0) as gz:
        gz.write(raw_bytes)
    gz_bytes = buf.getvalue()
    tmp = path.with_suffix(path.suffix + ".tmp")
    tmp.write_bytes(gz_bytes)
    tmp.replace(path)
    return len(gz_bytes)


def merge_campus_catalog(
    campus_code: int,
    existing: dict | None,
    scraped_slices: dict[int, list[tuple[str, str]]],
    fetched_depts: dict[str, str],
) -> tuple[dict, bool]:
    """
    Append-only merge for a single campus.
    Returns (catalog_payload, content_changed_excluding_timestamp).
    """
    # Map code -> {"name": str, "latest_term": int, "aliases": list[str], "terms": set[int]}
    entries: dict[str, dict] = {}
    all_depts: dict[str, str] = {}

    if existing and existing.get("campus") == campus_code:
        for k, v in (existing.get("depts") or {}).items():
            if k and v:
                all_depts[str(k)] = str(v)
        for item in existing.get("courses") or []:
            code = str(item.get("c", "")).strip()
            name = clean_whitespace(str(item.get("n", "")))
            if not code or not name:
                continue
            terms = [int(t) for t in (item.get("t") or []) if int(t) > 0]
            latest_term = max(terms) if terms else 0
            aliases = [
                clean_whitespace(str(a))
                for a in (item.get("a") or [])
                if clean_whitespace(str(a))
            ]
            entries[code] = {
                "name": name,
                "latest_term": latest_term,
                "aliases": aliases,
                "terms": set(terms),
            }

    all_depts.update(fetched_depts)

    # Process scraped slices chronologically (oldest -> newest) so latest title always wins
    for term_code in sorted(scraped_slices.keys()):
        for code, name in scraped_slices[term_code]:
            current = entries.get(code)
            if current is None:
                entries[code] = {
                    "name": name,
                    "latest_term": term_code,
                    "aliases": [],
                    "terms": {term_code},
                }
                continue

            current["terms"].add(term_code)
            if term_code >= current["latest_term"]:
                prev_name = current["name"]
                if normalize_alias_key(prev_name) != normalize_alias_key(name):
                    if prev_name not in current["aliases"]:
                        current["aliases"].append(prev_name)
                current["name"] = name
                current["latest_term"] = term_code
            else:
                if normalize_alias_key(name) != normalize_alias_key(current["name"]):
                    if name not in current["aliases"]:
                        current["aliases"].append(name)

    # Finalize entries: deduplicate aliases, sort terms desc, sort courses by (latestTerm desc, code asc)
    finalized_courses = []
    used_depts: set[str] = set()
    min_year: int | None = None
    max_year: int | None = None

    for code, info in entries.items():
        sorted_terms = sorted(info["terms"], reverse=True)
        if sorted_terms:
            lo_y = sorted_terms[-1] // 10
            hi_y = sorted_terms[0] // 10
            min_year = lo_y if min_year is None else min(min_year, lo_y)
            max_year = hi_y if max_year is None else max(max_year, hi_y)

        dept_code = pad_department_code(code.split(".")[0])
        if dept_code:
            used_depts.add(dept_code)

        # Deduplicate aliases against latest name & each other using normalized key
        seen_keys = {normalize_alias_key(info["name"])}
        clean_aliases = []
        for alias in info["aliases"]:
            key = normalize_alias_key(alias)
            if key and key not in seen_keys:
                seen_keys.add(key)
                clean_aliases.append(alias)

        obj: dict = {
            "c": code,
            "n": info["name"],
            "t": sorted_terms,
        }
        if clean_aliases:
            obj["a"] = clean_aliases
        finalized_courses.append(obj)

    finalized_courses.sort(key=lambda item: (-(item["t"][0] if item["t"] else 0), item["c"]))

    # Restrict depts map strictly to departments present on THIS campus
    campus_depts = {
        dept: all_depts[dept]
        for dept in sorted(used_depts)
        if dept in all_depts
    }

    today_str = datetime.now(timezone.utc).strftime("%Y-%m-%d")
    new_core = {
        "v": 1,
        "campus": campus_code,
        "minYear": min_year or 0,
        "maxYear": max_year or 0,
        "depts": campus_depts,
        "courses": finalized_courses,
    }

    old_core = None
    if existing:
        old_core = {k: v for k, v in existing.items() if k != "generatedAt"}

    changed = old_core != new_core
    generated_at = today_str if changed else str(existing.get("generatedAt", today_str))
    payload = {
        "v": 1,
        "campus": campus_code,
        "generatedAt": generated_at,
        "minYear": new_core["minYear"],
        "maxYear": new_core["maxYear"],
        "depts": new_core["depts"],
        "courses": new_core["courses"],
    }
    return payload, changed


def main() -> int:
    parser = argparse.ArgumentParser(description="Scrape & merge BGU campus-isolated course catalogs.")
    parser.add_argument("--start-year", type=int, help="Inclusive start academic year (e.g. 2015).")
    parser.add_argument("--end-year", type=int, help="Inclusive end academic year (e.g. 2027).")
    parser.add_argument("--years", type=int, nargs="+", help="Explicit academic years to scrape.")
    parser.add_argument(
        "--semesters",
        type=int,
        nargs="+",
        default=[1, 2, 3],
        help="Semesters to scrape (default: 1 2 3).",
    )
    parser.add_argument(
        "--campuses",
        choices=["bs", "eilat"],
        nargs="+",
        default=["bs", "eilat"],
        help="Campuses to update (default: bs eilat).",
    )
    parser.add_argument(
        "--output-dir",
        type=Path,
        default=Path("app/src/main/assets"),
        help="Directory for bgu_catalog_bs.json.gz and bgu_catalog_eilat.json.gz.",
    )
    parser.add_argument(
        "--delay-ms",
        type=int,
        default=300,
        help="Polite delay between requests in milliseconds (default: 300).",
    )
    args = parser.parse_args()

    if args.years:
        years = sorted(set(args.years))
    elif args.start_year is not None and args.end_year is not None:
        if args.start_year > args.end_year:
            parser.error("--start-year must be <= --end-year")
        years = list(range(args.start_year, args.end_year + 1))
    else:
        now = datetime.now(timezone.utc)
        # Academic year Y starts around October of calendar year Y-1
        current_academic = now.year + 1 if now.month >= 9 else now.year
        years = [current_academic - 1, current_academic, current_academic + 1]

    opener = create_opener()
    print(f"Initializing BGU catalog session & fetching departments ({STEP1_URL})...", flush=True)
    step1_html = fetch_html(opener, STEP1_URL)
    fetched_depts = parse_departments(step1_html)
    print(f"Extracted {len(fetched_depts)} official BGU departments.", flush=True)

    any_changed = False
    total_steps = len(args.campuses) * len(years) * len(args.semesters)
    step_idx = 0

    for campus_key in args.campuses:
        cfg = CAMPUSES[campus_key]
        campus_code = cfg["code"]
        out_path = args.output_dir / cfg["filename"]
        existing = load_existing_catalog(out_path)
        scraped_slices: dict[int, list[tuple[str, str]]] = {}

        for year in years:
            for sem in args.semesters:
                step_idx += 1
                body = {
                    "rc_rowid": "",
                    "lang": "he",
                    "st": "a",
                    "step": "2",
                    "oc_course_name": "",
                    "on_course_ins": str(campus_code),
                    "on_course_ins_list": str(campus_code),
                    "on_course_department": "",
                    "on_course_department_list": "",
                    "on_course_degree_level": "",
                    "on_course_degree_level_list": "",
                    "on_course": "",
                    "on_credit_points": "",
                    "on_hours": "",
                    "on_year": str(year),
                    "on_semester": str(sem),
                    "oc_lecturer_last_name": "",
                    "oc_lecturer_first_name": "",
                    "oc_start_time": "",
                    "oc_end_time": "",
                    "on_campus": "",
                }
                try:
                    page_html = fetch_html(opener, BASE_URL, data=body)
                    rows = parse_course_rows(page_html)
                    term_code = year * 10 + sem
                    if rows:
                        scraped_slices[term_code] = rows
                    print(
                        f"[{step_idx}/{total_steps}] {cfg['name']} {year}-{sem}: {len(rows)} courses",
                        flush=True,
                    )
                except Exception as err:
                    print(
                        f"[{step_idx}/{total_steps}] WARN {cfg['name']} {year}-{sem} failed: {err}",
                        file=sys.stderr,
                        flush=True,
                    )

                if args.delay_ms > 0 and step_idx < total_steps:
                    time.sleep(args.delay_ms / 1000.0)

        merged, changed = merge_campus_catalog(
            campus_code=campus_code,
            existing=existing,
            scraped_slices=scraped_slices,
            fetched_depts=fetched_depts,
        )
        gz_size = write_deterministic_gzip_json(out_path, merged)
        alias_count = sum(1 for c in merged["courses"] if "a" in c)
        any_changed = any_changed or changed
        print(
            f"Wrote {out_path} ({gz_size:,} bytes gz) | "
            f"courses={len(merged['courses'])} | with_aliases={alias_count} | "
            f"depts={len(merged['depts'])} | range={merged['minYear']}-{merged['maxYear']} | "
            f"changed={changed}",
            flush=True,
        )

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
