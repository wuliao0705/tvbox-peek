"""发布校验清单生成/核对（路6 Koreplay 对照吸收，2026-12-23）。

学对方「Releases 给 SHA-256 校验」的机制：每次发布除 APK 本体外，
同时产出 SHA256SUMS（coreutils 兼容格式，用户可 sha256sum -c 核对）
与 release-manifest.json（机器可读：文件名/体积/sha256，供 App 内
更新与模块索引引用）。只学机制，不抄代码。

与现有 update.json 的关系：update.json.latest.sha256 目前可为空
（UpdateArtifactPolicy 允许旧格式空白）；发布时用本脚本算出的
sha256 填入，并把 SHA256SUMS 随 Release 一起发。验包门禁仍是
verify_fixed_apk.py，本脚本不替代它。

用法：
  生成: python3 scripts/release_checksums.py generate <文件...> [--out-dir DIR]
  核对: python3 scripts/release_checksums.py verify <SHA256SUMS 路径> [--base-dir DIR]
生成默认写到当前目录；同名文件（不同目录）拒绝，避免清单歧义。
"""
import argparse
import hashlib
import json
import sys
import time
from pathlib import Path

SUMS_NAME = "SHA256SUMS"
MANIFEST_NAME = "release-manifest.json"
CHUNK = 1024 * 1024


def sha256_of(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as fh:
        while True:
            chunk = fh.read(CHUNK)
            if not chunk:
                break
            digest.update(chunk)
    return digest.hexdigest()


def build_manifest(paths: list[Path], generated_at: int | None = None) -> dict:
    """由文件列表构建清单 dict；同名/不存在/空列表直接抛错。"""
    if not paths:
        raise ValueError("至少要给一个发布文件")
    names = [p.name for p in paths]
    if len(set(names)) != len(names):
        raise ValueError(f"发布文件重名，清单会有歧义: {sorted(names)}")
    artifacts = []
    for path in sorted(paths, key=lambda p: p.name):
        if not path.is_file():
            raise ValueError(f"文件不存在: {path}")
        artifacts.append(
            {
                "name": path.name,
                "sizeBytes": path.stat().st_size,
                "sha256": sha256_of(path),
            }
        )
    return {
        "schema": 1,
        "generatedAt": int(time.time()) if generated_at is None else generated_at,
        "artifacts": artifacts,
    }


def sums_text(manifest: dict) -> str:
    """coreutils 格式：'<sha256>  <文件名>'，sha256sum -c 可直接核对。"""
    return "".join(
        f"{a['sha256']}  {a['name']}\n" for a in manifest["artifacts"]
    )


def generate(paths: list[Path], out_dir: Path) -> dict:
    manifest = build_manifest(paths)
    out_dir.mkdir(parents=True, exist_ok=True)
    (out_dir / SUMS_NAME).write_text(sums_text(manifest), encoding="utf-8")
    (out_dir / MANIFEST_NAME).write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    return manifest


def parse_sums(text: str) -> list[tuple[str, str]]:
    entries = []
    for line in text.splitlines():
        line = line.strip()
        if not line:
            continue
        parts = line.split(None, 1)
        if len(parts) != 2 or len(parts[0]) != 64:
            raise ValueError(f"SHA256SUMS 行格式不对: {line!r}")
        # coreutils 二进制标记 '*' 前缀兼容
        entries.append((parts[0].lower(), parts[1].lstrip("*").strip()))
    if not entries:
        raise ValueError("SHA256SUMS 为空")
    return entries


def verify(sums_path: Path, base_dir: Path) -> list[str]:
    """返回问题列表，空列表=全部对上。"""
    problems = []
    for expected, name in parse_sums(sums_path.read_text(encoding="utf-8")):
        target = base_dir / name
        if not target.is_file():
            problems.append(f"缺文件: {name}")
        elif sha256_of(target) != expected:
            problems.append(f"sha256 不符: {name}")
    return problems


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="cmd", required=True)
    gen = sub.add_parser("generate")
    gen.add_argument("files", nargs="+")
    gen.add_argument("--out-dir", default=".")
    ver = sub.add_parser("verify")
    ver.add_argument("sums")
    ver.add_argument("--base-dir", default=None)
    args = parser.parse_args(argv)

    try:
        if args.cmd == "generate":
            manifest = generate([Path(f) for f in args.files], Path(args.out_dir))
            for a in manifest["artifacts"]:
                print(f"{a['sha256']}  {a['name']}  ({a['sizeBytes']} bytes)")
            print(f"已写 {SUMS_NAME} 与 {MANIFEST_NAME} 到 {args.out_dir}")
            return 0
        sums = Path(args.sums)
        base = Path(args.base_dir) if args.base_dir else sums.parent
        problems = verify(sums, base)
        if problems:
            for p in problems:
                print(p, file=sys.stderr)
            return 1
        print("全部文件 sha256 核对通过")
        return 0
    except ValueError as exc:
        print(str(exc), file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
