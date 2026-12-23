"""出包验包门禁（CI/魔搭/本地共用，任一不过即失败、不许发布）。

查：apksigner 退出码 + 恰好一个固定证书签名者 + APK 版本与
update.json 一致 + debuggable=false + dex 数/总字节上限 +
baseline profile 进包。

2026-12-23 卡顿审计 P0-1：0.16.37 真机包是 assembleDebug 产物
（debuggable=true、39 dex 共约 125MB、无 baseline profile），旧验包
只查签名/版本，debug 包一路绿灯发到真机，是全场景卡顿头号根源。
后三项即为此加的硬门。

用法：python3 scripts/verify_fixed_apk.py [apk 路径]
不给路径时取 app/build/outputs/apk/release/ 下唯一 APK。
"""
import hashlib
import json
import os
import re
import subprocess
import sys
import zipfile
from pathlib import Path

EXPECTED_CERT = (
    "285dccfa9cb0f40f7229c6cfa4f7325fe"
    "981489e65a5f7546e3f42ee280e93f9"
)
# 对应 workflow 的 assembleRelease 渠道（release 构建类型保留 applicationIdSuffix .debug，包名不变）。
EXPECTED_PACKAGE = "dev.yingzhou.app.debug"

# dex 硬上限：debug 包实测 39 个 dex、未压缩约 125MB。R8 release 应
# 远低于此；上限留足余量只拦 debug 形态。首个 release 包验出实数后
# 按实数收紧（实数会打印在验包输出里），不要反过来放宽迁就 debug 包。
MAX_DEX_COUNT = 24
MAX_DEX_BYTES = 90 * 1024 * 1024
BASELINE_PROFILE_ENTRIES = (
    "assets/dexopt/baseline.prof",
    "assets/dexopt/baseline.profm",
)


def require_fixed_signature(exit_code: int, report: str) -> None:
    if exit_code != 0:
        raise ValueError(f"apksigner verify failed: exit={exit_code}")
    # apksigner 输出两种形态：旧版 "Signer #1 certificate SHA-256 digest:"
    # 与 V2/V3 签名块的 "V2 Signer: certificate SHA-256 digest:"，都认。
    digests = re.findall(
        r"^(?:Signer #[0-9]+|V[0-9]+ Signer):? certificate SHA-256 digest: "
        r"([0-9a-fA-F]{64})[ \t]*$",
        report,
        flags=re.MULTILINE,
    )
    if [value.lower() for value in digests] != [EXPECTED_CERT]:
        raise ValueError("Expected exactly one signer with the fixed certificate")


def require_update_metadata(badging: str, config: dict) -> tuple[int, str]:
    package_line = next(
        (line for line in badging.splitlines() if line.startswith("package: ")),
        "",
    )
    fields = dict(re.findall(r"([A-Za-z0-9_]+)='([^']*)'", package_line))
    if fields.get("name") != EXPECTED_PACKAGE:
        raise ValueError(f"Unexpected applicationId: {fields.get('name')}")
    code = int(fields["versionCode"])
    name = fields["versionName"]
    latest = config["latest"]
    if latest["versionCode"] != code or latest["versionName"] != name:
        raise ValueError("APK versionCode/versionName does not match update.json")
    return code, name


def require_update_integrity(config: dict) -> None:
    """update.json checksum 与 App 内 RemoteConfig.canonical 同规则复算。"""
    if not isinstance(config.get("enabled"), bool):
        raise ValueError("update.json enabled must be a boolean")
    if config.get("schema") != 1:
        raise ValueError("update.json schema must be 1")
    latest = config.get("latest") or {}
    if latest:
        if not isinstance(latest.get("force", False), bool):
            raise ValueError("update.json latest.force must be a boolean")
        if int(config.get("minVersionCode", 0)) > int(latest.get("versionCode", 0)):
            raise ValueError("minVersionCode above latest would force-update forever")
        url = str(latest.get("apkUrl", ""))
        if not url.startswith("https://github.com/") or not url.split("?")[0].lower().endswith(".apk"):
            raise ValueError("latest.apkUrl must be a github.com .apk URL")
        if not re.fullmatch(r"[0-9]+(\.[0-9]+){1,3}([-+][0-9A-Za-z.-]+)?", str(latest.get("versionName", ""))):
            raise ValueError("latest.versionName format invalid")
    if int(config.get("expiresAt", 0)) and int(config["expiresAt"]) <= int(config.get("issuedAt", 0)):
        raise ValueError("update.json expiresAt must be after issuedAt")
    parts = [
        "yz-update-v1",
        str(config["configVersion"]), str(config["issuedAt"]),
        str(config["expiresAt"]),
        "true" if config["enabled"] else "false",
        config.get("killMessage", ""), str(config["minVersionCode"]),
        str(latest.get("versionCode", "")), latest.get("versionName", ""),
        latest.get("apkUrl", ""), latest.get("sha256", ""),
        ("true" if latest.get("force") else "false") if latest else "",
    ]
    disabled = sorted({int(v) for v in (config.get("disabledVersionCodes") or []) if int(v) > 0})
    force_message = config.get("forceMessage", "") or ""
    download_url = config.get("downloadUrl", "") or ""
    if disabled or force_message or download_url:
        parts += ["v2", ",".join(str(v) for v in disabled), force_message, download_url]
    canonical = "|".join(parts)
    expect = hashlib.sha256(canonical.encode("utf-8")).hexdigest()
    if str(config.get("checksum", "")).lower() != expect:
        raise ValueError("update.json checksum mismatch; app would reject this config")


def require_not_debuggable(xmltree: str) -> None:
    """aapt dump xmltree 输出里 android:debuggable 必须缺省或为 false。

    形如 `A: android:debuggable(0x0101000f)=(type 0x12)0x0`（0x0=false，
    0xffffffff/0x1=true）；release 包通常显式写 false 或不写。
    查不到 application 节点说明 dump 不完整，同样失败，不放行。
    """
    if "E: application" not in xmltree:
        raise ValueError("AndroidManifest.xml dump has no application element")
    match = re.search(
        r"android:debuggable\(0x[0-9a-fA-F]+\)=\(type 0x[0-9a-fA-F]+\)"
        r"(0x[0-9a-fA-F]+|true|false)",
        xmltree,
    )
    if match is None:
        return  # 未声明 = 默认 false
    value = match.group(1).lower()
    if value not in ("0x0", "false"):
        raise ValueError(
            f"APK is debuggable (android:debuggable={value}); "
            "this is a debug build and must not be released"
        )


def require_release_shape(entry_sizes: dict) -> tuple:
    """包内条目形态硬门：dex 数/总字节上限 + baseline profile 存在。

    entry_sizes: {条目名: 未压缩字节数}。返回 (dex 数, dex 总字节)
    供打印实数。debug 包（39 dex/约 125MB/无 profile）三项全挂。
    """
    dex = {
        name: size
        for name, size in entry_sizes.items()
        if re.fullmatch(r"classes\d*\.dex", name)
    }
    if not dex:
        raise ValueError("APK contains no classes*.dex")
    dex_bytes = sum(dex.values())
    if len(dex) > MAX_DEX_COUNT:
        raise ValueError(
            f"APK has {len(dex)} dex files (limit {MAX_DEX_COUNT}); "
            "looks like an unshrunk debug build"
        )
    if dex_bytes > MAX_DEX_BYTES:
        raise ValueError(
            f"APK dex total {dex_bytes} bytes exceeds limit "
            f"{MAX_DEX_BYTES}; looks like an unshrunk debug build"
        )
    profile_bytes = sum(
        entry_sizes.get(name, 0) for name in BASELINE_PROFILE_ENTRIES
    )
    if profile_bytes <= 0:
        raise ValueError(
            "APK has no baseline profile "
            f"({'/'.join(BASELINE_PROFILE_ENTRIES)} missing or empty); "
            "release build must compile src/main/baselineProfiles into the APK"
        )
    return len(dex), dex_bytes


def find_build_tools() -> Path:
    """取 ANDROID_HOME 下最新一份同时有 apksigner/aapt 的 build-tools。

    旧版写死 36.0.0，与 workflow 安装的 37.0.0 脱节，靠 runner 预装
    才没爆；魔搭/本地版本不一时直接找不到工具。
    """
    home = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not home:
        raise ValueError("ANDROID_HOME/ANDROID_SDK_ROOT not set; cannot verify APK")
    candidates = sorted(
        (Path(home) / "build-tools").glob("*"),
        key=lambda p: [int(n) if n.isdigit() else 0
                       for n in re.split(r"[.\-]", p.name)],
        reverse=True,
    )
    for candidate in candidates:
        if (candidate / "apksigner").exists() and (candidate / "aapt").exists():
            return candidate
    raise ValueError(f"No build-tools with apksigner+aapt under {home}/build-tools")


def main(argv=None) -> None:
    argv = list(sys.argv[1:] if argv is None else argv)
    if argv:
        apk = Path(argv[0])
        if not apk.is_file():
            raise ValueError(f"APK not found: {apk}")
    else:
        apks = sorted(Path("app/build/outputs/apk/release").glob("*.apk"))
        if len(apks) != 1:
            raise ValueError(f"Expected exactly one release APK, found {len(apks)}")
        apk = apks[0]
    tools = find_build_tools()
    verified = subprocess.run(
        [str(tools / "apksigner"), "verify", "--verbose", "--print-certs", str(apk)],
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        check=False,
    )
    print(verified.stdout, end="")
    require_fixed_signature(verified.returncode, verified.stdout)
    badging = subprocess.run(
        [str(tools / "aapt"), "dump", "badging", str(apk)],
        capture_output=True,
        text=True,
        check=True,
    ).stdout
    config = json.loads(Path("update.json").read_text(encoding="utf-8"))
    require_update_integrity(config)
    code, name = require_update_metadata(badging, config)
    # 正式包形态硬门（P0-1）：debuggable / dex / baseline profile。
    xmltree = subprocess.run(
        [str(tools / "aapt"), "dump", "xmltree", str(apk),
         "AndroidManifest.xml"],
        capture_output=True,
        text=True,
        check=True,
    ).stdout
    require_not_debuggable(xmltree)
    with zipfile.ZipFile(apk) as archive:
        entry_sizes = {info.filename: info.file_size
                       for info in archive.infolist()}
    dex_count, dex_bytes = require_release_shape(entry_sizes)
    print(
        f"verify: {apk} version={name}({code}) debuggable=false "
        f"dex={dex_count} dexBytes={dex_bytes} "
        f"baselineProfile=present signer=fixed"
    )
    # GITHUB_ENV 只在 CI 有；魔搭/本地验包不因缺它失败。
    github_env = os.environ.get("GITHUB_ENV")
    if github_env:
        with Path(github_env).open("a", encoding="utf-8") as output:
            output.write(f"YINGZHOU_ARTIFACT_NAME=yingzhou-{name}-{code}-release\n")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, KeyError, OSError, subprocess.CalledProcessError,
            zipfile.BadZipFile) as error:
        print(f"::error::{error}")
        raise SystemExit(1)
