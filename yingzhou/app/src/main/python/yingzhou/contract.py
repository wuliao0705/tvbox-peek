"""JSON 返回契约与参数校验。

所有对 Kotlin 的返回值都是 JSON 文本，统一信封：
  成功: {"ok": true,  "data": <任意>}
  失败: {"ok": false, "error": {"code": "...", "message": "...", "detail": "..."}}
code 取值：bad_request / unsupported / network / spider_error / internal
"""

import json
import traceback

CODES = ("bad_request", "unsupported", "network", "spider_error", "internal")


class BridgeError(Exception):
    def __init__(self, code, message, detail=""):
        super().__init__(message)
        self.code = code if code in CODES else "internal"
        self.message = message
        self.detail = detail or ""


def ok(data=None):
    return json.dumps({"ok": True, "data": data}, ensure_ascii=False)


def fail(code, message, detail=""):
    return json.dumps(
        {"ok": False, "error": {"code": code, "message": message, "detail": detail}},
        ensure_ascii=False,
    )


def fail_from_exc(exc, default_code="spider_error"):
    if isinstance(exc, BridgeError):
        return fail(exc.code, exc.message, exc.detail)
    if isinstance(exc, NotImplementedError):
        return fail("unsupported", str(exc) or "该能力未实现", traceback.format_exc(limit=3))
    if isinstance(exc, (OSError, IOError)):
        return fail("network", str(exc), traceback.format_exc(limit=3))
    return fail(default_code, "%s: %s" % (type(exc).__name__, exc),
                traceback.format_exc(limit=5))


def load_args(raw):
    """Kotlin 传来的 args 必须是 JSON 对象字符串；空串视为 {}。"""
    if raw is None or raw == "":
        return {}
    if isinstance(raw, dict):
        return raw
    try:
        parsed = json.loads(raw)
    except ValueError as e:
        raise BridgeError("bad_request", "参数不是合法 JSON", str(e))
    if not isinstance(parsed, dict):
        raise BridgeError("bad_request", "参数必须是 JSON 对象")
    return parsed


def require_str(args, key, default=None):
    value = args.get(key, default)
    if value is None:
        raise BridgeError("bad_request", "缺少参数 %s" % key)
    if not isinstance(value, str):
        raise BridgeError("bad_request", "参数 %s 必须是字符串" % key)
    return value


def require_bool(args, key, default=False):
    value = args.get(key, default)
    if not isinstance(value, bool):
        raise BridgeError("bad_request", "参数 %s 必须是布尔值" % key)
    return value
