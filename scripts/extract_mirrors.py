#!/usr/bin/env python3
"""Extract public API mirrors and health status from Seena APK releases.

Usage:
  python3 scripts/extract_mirrors.py --output mirrors.json
  python3 scripts/extract_mirrors.py --apk /path/to/Seena-1.10.0.apk --output mirrors.json
"""

from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import pathlib
import re
import shutil
import ssl
import subprocess
import sys
import tempfile
import urllib.error
import urllib.request
import zipfile
from typing import Any

DEFAULT_UPDATE_HOSTS = ["seenatech.online"]
DEFAULT_CONFIG_HOSTS = ["seena.tv", "seena.online", "seena67.online", "seena.day", "seena.su"]
DEFAULT_CATALOG_MIRRORS = ["spider01.com", "spider3.online", "spider4.online", "spider6.site"]
DEFAULT_RF_MIRROR = "spider6.site"
DEFAULT_API_BASE = "https://spider01.com/api"
DEFAULT_CONFIG_PATHS = ["/api/app/config", "/updates/app-config.json"]
DEFAULT_RELEASE_INFO_PATH = "/updates/release-info.json"
DEFAULT_RELEASE_APK_BASE_PATH = "/updates/Seena-"
TEST_PERSON_ID = 34517
UA = "OpenStreamPlayer/1.0 (Android; arm64-v8a) OkHttp/4.12"

IPV4_RE = re.compile(r"^\d{1,3}(?:\.\d{1,3}){3}$")
QUOTED_STR_RE = re.compile(r'"([^"]+)"')
HOST_TOKEN_RE = re.compile(r"^[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\.[a-z0-9-]+)+$")
VERSION_FROM_NAME_RE = re.compile(r"Seena-(\d+(?:\.\d+)+)", re.IGNORECASE)


def make_ssl_context() -> ssl.SSLContext:
    return ssl.create_default_context()


def http_get(url: str, timeout: int = 10) -> tuple[int | None, dict[str, str], str]:
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=timeout, context=make_ssl_context()) as resp:
            body = resp.read().decode("utf-8", errors="replace")
            return resp.status, {k.lower(): v for k, v in resp.headers.items()}, body
    except urllib.error.HTTPError as err:
        body = err.read().decode("utf-8", errors="replace")
        return err.code, {k.lower(): v for k, v in err.headers.items()}, body
    except Exception as exc:
        return None, {}, f"{type(exc).__name__}: {exc}"


def download_file(url: str, dest: pathlib.Path, timeout: int = 120) -> tuple[bool, str]:
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    try:
        with urllib.request.urlopen(req, timeout=timeout, context=make_ssl_context()) as resp:
            if resp.status != 200:
                return False, f"HTTP {resp.status}"
            expected = resp.headers.get("Content-Length")
            total = 0
            with dest.open("wb") as out:
                while True:
                    chunk = resp.read(1024 * 256)
                    if not chunk:
                        break
                    out.write(chunk)
                    total += len(chunk)
            if expected and expected.isdigit() and total != int(expected):
                return False, f"Size mismatch: got {total}, expected {expected}"
        if not zipfile.is_zipfile(dest):
            return False, "Downloaded file is not a valid APK zip archive"
        return True, f"{total} bytes"
    except Exception as exc:
        return False, f"{type(exc).__name__}: {exc}"


def sanitize_host(raw: str) -> str | None:
    val = raw.strip().lower()
    if val.startswith(("http://", "https://")):
        val = val.split("://", 1)[1]
    val = val.split("/", 1)[0].split(":", 1)[0].strip()
    if not val or "invalid" in val or val == "com.seena.app":
        return None
    if not HOST_TOKEN_RE.match(val):
        return None
    return val


def dedupe_keep_order(items: list[str]) -> list[str]:
    seen: set[str] = set()
    out: list[str] = []
    for item in items:
        norm = item.strip().lower()
        if norm and norm not in seen:
            seen.add(norm)
            out.append(norm)
    return out


def fetch_release_info(update_hosts: list[str], config_hosts: list[str], path: str) -> dict[str, Any] | None:
    candidates = dedupe_keep_order(update_hosts + config_hosts)
    for host in candidates:
        status, _, body = http_get(f"https://{host}{path}", timeout=8)
        if status == 200:
            try:
                data = json.loads(body)
                if isinstance(data, dict) and data.get("version") and int(data.get("code", 0)) > 0:
                    return {
                        "version": str(data["version"]).strip(),
                        "code": int(data["code"]),
                        "description": str(data.get("description", "")).strip(),
                        "source_host": host,
                    }
            except (ValueError, TypeError):
                continue
    return None


def download_release_apk(
    version: str,
    dest: pathlib.Path,
    update_hosts: list[str],
    config_hosts: list[str],
    apk_base_path: str,
) -> tuple[bool, str]:
    rel_path = f"{apk_base_path}{version}.apk"
    urls = [f"https://{h}{rel_path}" for h in dedupe_keep_order(update_hosts)]
    urls += [f"https://{h}{rel_path}?direct=1" for h in dedupe_keep_order(config_hosts)]
    last_err = "no candidate URLs"
    for url in urls:
        print(f"Downloading {url} ...", file=sys.stderr)
        ok, info = download_file(url, dest)
        if ok:
            print(f"Downloaded APK ({info}) from {url}", file=sys.stderr)
            return True, url
        last_err = f"{url}: {info}"
        print(f"  failed: {last_err}", file=sys.stderr)
    return False, last_err


def find_java_file(sources_root: pathlib.Path, rel_suffix: str) -> pathlib.Path | None:
    direct = sources_root / rel_suffix
    if direct.is_file():
        return direct
    name = pathlib.Path(rel_suffix).name
    matches = list(sources_root.rglob(name))
    return matches[0] if matches else None


def resolve_string_token(token: str, constants: dict[str, str]) -> str | None:
    token = token.strip()
    if token.startswith('"') and token.endswith('"') and len(token) >= 2:
        return token[1:-1]
    return constants.get(token)


def extract_via_jadx(apk_path: pathlib.Path, jadx_bin: str) -> dict[str, Any] | None:
    with tempfile.TemporaryDirectory(prefix="seena_jadx_") as out_dir:
        out_path = pathlib.Path(out_dir)
        jobs = max(1, min(os.cpu_count() or 2, 4))
        cmd = [jadx_bin, "--no-res", "-j", str(jobs), "-d", str(out_path), str(apk_path)]
        print(f"Running jadx ({jadx_bin}) ...", file=sys.stderr)
        proc = subprocess.run(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE, text=True)
        if proc.returncode not in (0, 1, 3):
            print(f"jadx exited with {proc.returncode}: {proc.stderr[-400:]}", file=sys.stderr)
        sources = out_path / "sources"
        if not sources.is_dir():
            return None

        constants: dict[str, str] = {}
        extracted: dict[str, Any] = {}

        cat_file = find_java_file(sources, "com/seena/app/data/CatalogMirrors.java")
        if cat_file:
            text = cat_file.read_text(encoding="utf-8", errors="replace")
            rf_match = re.search(r'public\s+static\s+final\s+String\s+RF_MIRROR\s*=\s*"([^"]+)"', text)
            if rf_match:
                rf_host = sanitize_host(rf_match.group(1))
                if rf_host:
                    constants["RF_MIRROR"] = rf_host
                    constants["CatalogMirrors.RF_MIRROR"] = rf_host
                    extracted["rf_mirror"] = rf_host
            list_match = re.search(r"List<String>\s+\w+\s*=\s*(?:B\.B|Arrays\.asList|Collections\.singletonList)\(([^)]+)\)", text)
            if list_match:
                hosts: list[str] = []
                for arg in list_match.group(1).split(","):
                    val = resolve_string_token(arg, constants)
                    if val:
                        h = sanitize_host(val)
                        if h:
                            hosts.append(h)
                if hosts:
                    extracted["catalog_mirrors"] = dedupe_keep_order(hosts)

        hosts_file = find_java_file(sources, "com/seena/app/data/SeenaHosts.java")
        if hosts_file:
            text = hosts_file.read_text(encoding="utf-8", errors="replace")
            m = re.search(r"ALL\s*=\s*(?:B\.B|Arrays\.asList|Collections\.singletonList)\(([^)]+)\)", text)
            if m:
                chosts = [
                    h for arg in m.group(1).split(",")
                    if (val := resolve_string_token(arg, constants)) and (h := sanitize_host(val))
                ]
                if chosts:
                    extracted["config_hosts"] = dedupe_keep_order(chosts)

        const_file = find_java_file(sources, "com/seena/app/data/AppConstants.java")
        if const_file:
            text = const_file.read_text(encoding="utf-8", errors="replace")
            for field, key in [
                ("API_BASE", "api_base_url"),
                ("APP_CONFIG_PATH", "app_config_path"),
                ("APP_CONFIG_FALLBACK_PATH", "app_config_fallback_path"),
                ("RELEASE_INFO_PATH", "release_info_path"),
                ("RELEASE_APK_BASE_PATH", "release_apk_base_path"),
            ]:
                fm = re.search(rf'public\s+static\s+final\s+String\s+{field}\s*=\s*"([^"]+)"', text)
                if fm:
                    extracted[key] = fm.group(1).strip()
            um = re.search(
                r"UPDATE_MIRROR_HOSTS\s*=\s*(?:B\.A|B\.B|Arrays\.asList|Collections\.singletonList)\(([^)]+)\)",
                text,
            )
            if um:
                uhosts = [
                    h for arg in um.group(1).split(",")
                    if (val := resolve_string_token(arg, constants)) and (h := sanitize_host(val))
                ]
                if uhosts:
                    extracted["update_hosts"] = dedupe_keep_order(uhosts)

        dns_file = find_java_file(sources, "com/seena/app/data/SeenaDns.java")
        if dns_file:
            text = dns_file.read_text(encoding="utf-8", errors="replace")
            sm = re.search(r"STATIC_IPS\s*=\s*(?:C\.W|mapOf)\(([^;]+)\);", text)
            if sm:
                static_ips: dict[str, list[str]] = {}
                for pair in re.finditer(r"new\s+[\w.$]+\(([^,]+),\s*(?:B\.A|B\.B|Arrays\.asList|Collections\.singletonList)\(([^)]+)\)\)", sm.group(1)):
                    host_val = resolve_string_token(pair.group(1), constants)
                    host = sanitize_host(host_val) if host_val else None
                    ips = [ip for ip in QUOTED_STR_RE.findall(pair.group(2)) if IPV4_RE.match(ip)]
                    if host and ips:
                        static_ips[host] = dedupe_keep_order(ips)
                if static_ips:
                    extracted["static_ips"] = static_ips

        return extracted if extracted else None


def extract_via_dex_strings(apk_path: pathlib.Path) -> dict[str, Any]:
    blobs: list[bytes] = []
    with zipfile.ZipFile(apk_path, "r") as zf:
        for name in sorted(zf.namelist()):
            if re.match(r"^classes\d*\.dex$", name):
                blobs.append(zf.read(name))
    joined = b"\n".join(blobs).decode("latin-1", errors="ignore")

    catalog_raw = re.findall(r"\b(spider\d+\.(?:com|online|site|net|org|tv|day|su|ru|xyz|io))\b", joined, re.IGNORECASE)
    config_raw = re.findall(r"\b(seena\d*\.(?:tv|online|day|su|net|org|com|site|io))\b", joined, re.IGNORECASE)
    update_raw = re.findall(r"\b(seenatech\.[a-z0-9-]+)\b", joined, re.IGNORECASE)

    api_m = re.search(r"https://spider\d+\.[a-z0-9.-]+/api", joined, re.IGNORECASE)
    extracted: dict[str, Any] = {}
    if catalog_raw:
        extracted["catalog_mirrors"] = dedupe_keep_order([h for r in catalog_raw if (h := sanitize_host(r))])
    if config_raw:
        extracted["config_hosts"] = dedupe_keep_order([h for r in config_raw if (h := sanitize_host(r))])
    if update_raw:
        extracted["update_hosts"] = dedupe_keep_order([h for r in update_raw if (h := sanitize_host(r))])
    if api_m:
        extracted["api_base_url"] = api_m.group(0)
    if "/api/app/config" in joined:
        extracted["app_config_path"] = "/api/app/config"
    if "/updates/app-config.json" in joined:
        extracted["app_config_fallback_path"] = "/updates/app-config.json"
    if "/updates/release-info.json" in joined:
        extracted["release_info_path"] = "/updates/release-info.json"
    if "/updates/Seena-" in joined:
        extracted["release_apk_base_path"] = "/updates/Seena-"
    return extracted


def fetch_live_api_base(config_hosts: list[str], config_paths: list[str]) -> str | None:
    for path in config_paths:
        for host in config_hosts:
            status, _, body = http_get(f"https://{host}{path}", timeout=8)
            if status == 200:
                try:
                    data = json.loads(body)
                    api_base = str(data.get("api_base_url") or data.get("apiBase") or "").strip().rstrip("/")
                    if api_base.startswith(("https://", "http://")):
                        return api_base
                except (ValueError, TypeError):
                    continue
    return None


def validate_mirrors(catalog_mirrors: list[str]) -> tuple[dict[str, dict[str, Any]], bool]:
    health: dict[str, dict[str, Any]] = {}
    requires_signing = False

    for host in catalog_mirrors:
        entry: dict[str, Any] = {
            "ok": False,
            "catalogs": False,
            "person": False,
            "credits": False,
            "status_code": None,
        }

        st_cat, _, body_cat = http_get(f"https://{host}/api/catalogs", timeout=8)
        entry["status_code"] = st_cat
        if st_cat in (401, 403):
            requires_signing = True
        elif st_cat == 200:
            try:
                data = json.loads(body_cat)
                cats = data.get("catalogs") if isinstance(data, dict) else None
                entry["catalogs"] = (isinstance(cats, dict) and len(cats) > 0) or (
                    isinstance(cats, list) and len(cats) > 0
                )
            except (ValueError, TypeError):
                pass

        st_p, _, body_p = http_get(f"https://{host}/api/person/{TEST_PERSON_ID}", timeout=8)
        if st_p in (401, 403):
            requires_signing = True
        elif st_p == 200:
            try:
                pdata = json.loads(body_p)
                entry["person"] = isinstance(pdata, dict) and bool(pdata.get("id"))
            except (ValueError, TypeError):
                pass

        st_c, _, body_c = http_get(
            f"https://{host}/api/person/{TEST_PERSON_ID}/credits?limit=5&offset=0&rating_source=imdb",
            timeout=8,
        )
        if st_c in (401, 403):
            requires_signing = True
        elif st_c == 200:
            try:
                cdata = json.loads(body_c)
                items = cdata.get("data") if isinstance(cdata, dict) else None
                entry["credits"] = isinstance(items, list) and len(items) > 0
            except (ValueError, TypeError):
                pass

        entry["ok"] = bool(entry["catalogs"] and entry["person"] and entry["credits"])
        health[host] = entry

    return health, requires_signing


def load_existing(output_path: pathlib.Path) -> dict[str, Any]:
    if not output_path.is_file():
        return {}
    try:
        data = json.loads(output_path.read_text(encoding="utf-8"))
        return data if isinstance(data, dict) else {}
    except (ValueError, OSError):
        return {}


def without_timestamp(payload: dict[str, Any]) -> dict[str, Any]:
    return {k: v for k, v in payload.items() if k != "updated_at"}


def build_payload(
    extracted: dict[str, Any],
    existing: dict[str, Any],
    version: str,
    code: int,
    skip_validation: bool,
) -> dict[str, Any]:
    catalog_mirrors = dedupe_keep_order(
        extracted.get("catalog_mirrors") or existing.get("catalog_mirrors") or DEFAULT_CATALOG_MIRRORS
    )
    rf_mirror = extracted.get("rf_mirror") or existing.get("rf_mirror") or DEFAULT_RF_MIRROR
    if rf_mirror not in catalog_mirrors and catalog_mirrors:
        rf_mirror = catalog_mirrors[-1]

    config_hosts = dedupe_keep_order(
        extracted.get("config_hosts") or existing.get("config_hosts") or DEFAULT_CONFIG_HOSTS
    )
    update_hosts = dedupe_keep_order(
        extracted.get("update_hosts") or existing.get("update_hosts") or DEFAULT_UPDATE_HOSTS
    )

    static_ips_raw = extracted.get("static_ips") or existing.get("static_ips") or {}
    static_ips: dict[str, list[str]] = {}
    for host, ips in sorted(static_ips_raw.items()):
        nh = sanitize_host(host)
        clean_ips = dedupe_keep_order([str(ip) for ip in ips if IPV4_RE.match(str(ip).strip())])
        if nh and clean_ips:
            static_ips[nh] = clean_ips

    config_paths = dedupe_keep_order(
        [
            extracted.get("app_config_path") or DEFAULT_CONFIG_PATHS[0],
            extracted.get("app_config_fallback_path") or DEFAULT_CONFIG_PATHS[1],
        ]
    )
    release_info_path = extracted.get("release_info_path") or existing.get("release_info_path") or DEFAULT_RELEASE_INFO_PATH
    release_apk_base_path = (
        extracted.get("release_apk_base_path")
        or existing.get("release_apk_base_path")
        or DEFAULT_RELEASE_APK_BASE_PATH
    )

    live_api_base = None if skip_validation else fetch_live_api_base(config_hosts, config_paths)
    api_base_url = (
        live_api_base
        or extracted.get("api_base_url")
        or existing.get("api_base_url")
        or DEFAULT_API_BASE
    ).rstrip("/")

    api_host = sanitize_host(api_base_url)
    if api_host and api_host not in catalog_mirrors:
        catalog_mirrors = [api_host] + catalog_mirrors

    if skip_validation:
        health = existing.get("health") or {}
        requires_signing = bool(existing.get("requires_signing", False))
    else:
        health, requires_signing = validate_mirrors(catalog_mirrors)

    return {
        "schema_version": 1,
        "version": version,
        "code": code,
        "updated_at": existing.get("updated_at") or "",
        "api_base_url": api_base_url,
        "catalog_mirrors": catalog_mirrors,
        "rf_mirror": rf_mirror,
        "config_hosts": config_hosts,
        "update_hosts": update_hosts,
        "config_paths": config_paths,
        "release_info_path": release_info_path,
        "release_apk_base_path": release_apk_base_path,
        "static_ips": static_ips,
        "requires_signing": requires_signing,
        "health": health,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Extract Seena public mirrors into mirrors.json")
    parser.add_argument("--apk", type=pathlib.Path, help="Local APK path (skips remote download)")
    parser.add_argument("--output", type=pathlib.Path, default=pathlib.Path("mirrors.json"))
    parser.add_argument("--force", action="store_true", help="Re-extract even if version code unchanged")
    parser.add_argument("--skip-validation", action="store_true", help="Skip live HTTP validation")
    parser.add_argument("--jadx", type=str, default=None, help="Path to jadx binary")
    args = parser.parse_args()

    existing = load_existing(args.output)
    existing_code = int(existing.get("code") or 0)
    existing_version = str(existing.get("version") or "")
    update_hosts = existing.get("update_hosts") or DEFAULT_UPDATE_HOSTS
    config_hosts = existing.get("config_hosts") or DEFAULT_CONFIG_HOSTS
    release_info_path = existing.get("release_info_path") or DEFAULT_RELEASE_INFO_PATH
    release_apk_base_path = existing.get("release_apk_base_path") or DEFAULT_RELEASE_APK_BASE_PATH

    jadx_bin = args.jadx or shutil.which("jadx")
    extracted: dict[str, Any] = {}
    version = existing_version
    code = existing_code

    def parse_apk_file(apk_file: pathlib.Path) -> dict[str, Any]:
        result: dict[str, Any] = {}
        if jadx_bin:
            jadx_res = extract_via_jadx(apk_file, jadx_bin)
            if jadx_res:
                result.update(jadx_res)
        if not result.get("catalog_mirrors") or not result.get("config_hosts"):
            dex_res = extract_via_dex_strings(apk_file)
            for k, v in dex_res.items():
                result.setdefault(k, v)
        return result

    if args.apk is not None:
        if not args.apk.is_file():
            print(f"APK not found: {args.apk}", file=sys.stderr)
            return 2
        extracted = parse_apk_file(args.apk)
        vm = VERSION_FROM_NAME_RE.search(args.apk.name)
        if vm:
            version = vm.group(1)
        if not args.skip_validation:
            release_info = fetch_release_info(
                extracted.get("update_hosts") or update_hosts,
                extracted.get("config_hosts") or config_hosts,
                extracted.get("release_info_path") or release_info_path,
            )
            if release_info and (not version or release_info["version"] == version):
                version = release_info["version"]
                code = release_info["code"]
        if not version:
            version = existing_version or "unknown"
    else:
        release_info = fetch_release_info(update_hosts, config_hosts, release_info_path)
        if release_info is None:
            print("Warning: failed to fetch release-info.json; checking existing mirrors health only.", file=sys.stderr)
        else:
            remote_version = release_info["version"]
            remote_code = release_info["code"]
            print(f"Remote release: {remote_version} (code={remote_code}), local code={existing_code}", file=sys.stderr)
            if remote_code > existing_code or args.force:
                with tempfile.TemporaryDirectory(prefix="seena_apk_") as tmp_dir:
                    apk_tmp = pathlib.Path(tmp_dir) / f"Seena-{remote_version}.apk"
                    ok, info = download_release_apk(
                        remote_version,
                        apk_tmp,
                        update_hosts,
                        config_hosts,
                        release_apk_base_path,
                    )
                    if not ok:
                        print(f"Failed to download APK: {info}", file=sys.stderr)
                        return 1
                    extracted = parse_apk_file(apk_tmp)
                version = remote_version
                code = remote_code
            else:
                print("Version unchanged; skipping APK download and re-validating live mirrors.", file=sys.stderr)

    payload = build_payload(
        extracted=extracted,
        existing=existing,
        version=version,
        code=code,
        skip_validation=args.skip_validation,
    )

    if existing and without_timestamp(payload) == without_timestamp(existing):
        print("No changes detected; mirrors.json unchanged.")
        return 0

    payload["updated_at"] = dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Updated {args.output} (version={payload['version']}, code={payload['code']}, requires_signing={payload['requires_signing']})")

    if payload["requires_signing"]:
        print("::warning::Seena API returned HTTP 401/403 (request signing may now be enforced).")

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
