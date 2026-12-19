"""CI 验签门禁：apksigner 退出码 + 恰好一个固定证书签名者 + APK 版本与 update.json 一致。

旧 workflow 用 `apksigner | tee` 后全文 grep：bash 无 pipefail 时验签失败
可能被管道吞掉，全文匹配也不限定证书字段/签名者数量。
"""
import hashlib
import json
import os
import re
import subprocess
from pathlib import Path

EXPECTED_CERT = (
    "285dccfa9cb0f40f7229c6cfa4f7325fe"
    "981489e65a5f7546e3f42ee280e93f9"
)
# 对应 workflow 的 assembleRelease 渠道（release 构建类型保留 applicationIdSuffix .debug，包名不变）。
EXPECTED_PACKAGE = "dev.yingzhou.app.debug"


def require_fixed_signature(exit_code: int, report: str) -> None:
    if exit_code != 0:
        raise ValueError(f"apksigner verify failed: exit={exit_code}")
    digests = re.findall(
        r"^Signer #[0-9]+ certificate SHA-256 digest: "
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


def main() -> None:
    apks = sorted(Path("app/build/outputs/apk/release").glob("*.apk"))
    if len(apks) != 1:
        raise ValueError(f"Expected exactly one release APK, found {len(apks)}")
    apk = apks[0]
    tools = Path(os.environ["ANDROID_HOME"]) / "build-tools" / "36.0.0"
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
    with Path(os.environ["GITHUB_ENV"]).open("a", encoding="utf-8") as output:
        output.write(f"YINGZHOU_ARTIFACT_NAME=yingzhou-{name}-{code}-release\n")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, KeyError, OSError, subprocess.CalledProcessError) as error:
        print(f"::error::{error}")
        raise SystemExit(1)
