#作者：无聊
"""映舟 Python 桥接入口。

Kotlin 侧唯一调用点：dispatch(method, args_json) -> JSON 字符串。

方法表
  ping                     {} -> {"python": "3.13.x", "spider_api": 1}
  source.importCopy        {"src","destDir","name"?}
  source.list              {"dir"}
  source.info              {"path","extend"?}
  source.evict             {"path"?}
  homeContent              {"path","extend"?,"filter":bool}
  homeVideoContent         {"path","extend"?}
  categoryContent          {"path","tid","pg","filter":bool,"extend"?,"filters"?}
  detailContent            {"path","ids":[..]|"id"}
  searchContent            {"path","key","quick":bool,"pg"?}
  playerContent            {"path","flag","id","vipFlags"?}

所有调用都在 Kotlin 的后台线程池执行；loader 按源锁串行业务与销毁，初始化按源单飞。
"""

import json
import platform
import traceback

from yingzhou import loader
from yingzhou.contract import (BridgeError, fail, fail_from_exc, load_args, ok,
                               require_bool, require_str)

SPIDER_API = 1


# ---------- 输出归一化 ----------

def _as_dict(value, what):
    if value is None:
        return {}
    if isinstance(value, str):
        text = value.strip()
        if not text:
            return {}
        try:
            value = json.loads(text)
        except ValueError:
            raise BridgeError("spider_error", "%s 返回的不是 JSON: %s" % (what, text[:120]))
    if not isinstance(value, dict):
        raise BridgeError("spider_error", "%s 应返回 dict，实际是 %s" % (what, type(value).__name__))
    return value


def _as_list(value):
    if value is None:
        return []
    if isinstance(value, str):
        try:
            value = json.loads(value)
        except ValueError:
            return []
    if isinstance(value, dict):
        return [value]
    if isinstance(value, (list, tuple)):
        return [v for v in value if isinstance(v, dict)]
    return []


def _norm_item(item):
    """把 vod 字段统一成字符串，避免 Kotlin 侧到处判空。"""
    out = {}
    for k, v in item.items():
        if v is None:
            out[k] = ""
        elif isinstance(v, (str, int, float, bool)):
            out[k] = v if isinstance(v, str) else json.dumps(v, ensure_ascii=False) \
                if isinstance(v, (dict, list)) else str(v)
        else:
            out[k] = v if k in ("manifest", "list_filters", "content_types", "pics", "images", "chapters", "episodes", "headers", "header") else json.dumps(v, ensure_ascii=False)
    return out


def _norm_video_result(raw, what):
    data = _as_dict(raw, what)
    items = _as_list(data.get("list"))
    data["list"] = [_norm_item(i) for i in items]
    return data


def _norm_home(raw):
    data = _as_dict(raw, "homeContent")
    classes = data.get("class") or data.get("classes") or []
    norm_classes = []
    for c in _as_list(classes):
        normalized = dict(c)
        normalized.update({
            "type_id": str(c.get("type_id", c.get("typeId", ""))),
            "type_name": str(c.get("type_name", c.get("typeName", ""))),
        })
        norm_classes.append(normalized)
    filters = data.get("filters") or {}
    if not isinstance(filters, dict):
        filters = {}
    out = dict(data)
    out.update({
        "class": [c for c in norm_classes if c["type_id"]],
        "filters": filters,
        "list": [_norm_item(i) for i in _as_list(data.get("list"))],
    })
    return out


def _norm_category(raw, pg):
    data = _norm_video_result(raw, "categoryContent")
    out = dict(data)
    out["list"] = data["list"]
    out["page"] = _int(data.get("page"), _int(pg, 1))
    out["limit"] = _int(data.get("limit"), len(out["list"]))
    out["total"] = _int(data.get("total"), 0)
    pagecount = _int(data.get("pagecount"), 0)
    if not pagecount and out["total"] and out["limit"]:
        pagecount = (out["total"] + out["limit"] - 1) // out["limit"]
    out["pagecount"] = pagecount
    return out


def _int(value, default=0):
    try:
        if value is None or value == "":
            return default
        return int(value)
    except (TypeError, ValueError):
        return default


def _norm_detail(raw):
    data = _norm_video_result(raw, "detailContent")
    return data


def _norm_player(raw):
    data = _as_dict(raw, "playerContent")
    out = dict(data)
    header = data.get("header", data.get("headers", {}))
    if isinstance(header, str):
        try: header = json.loads(header) if header.strip() else {}
        except ValueError: raise BridgeError("spider_error", "player header JSON无效")
    out.update({
        "parse": _int(data.get("parse"), 0),
        "url": str(data.get("url", "") or ""),
        "playUrl": str(data.get("playUrl", "") or ""),
        "header": header if isinstance(header, dict) else {},
        "format": str(data.get("format", "") or ""),
        "flag": str(data.get("flag", "") or ""),
    })
    if "jx" in data:
        out["jx"] = data["jx"]
    return out


# ---------- 参数兼容调用 ----------

def _call(handle, name, candidates):
    """Bind before invoking: body TypeError is never mistaken for arity failure."""
    return handle.invoke(name, candidates)


def _configure(args):
    from base.spider import configure_gateway
    try:
        if "proxyBaseUrl" in args: return configure_gateway(base_url=args["proxyBaseUrl"])
        if "proxyPort" in args: return configure_gateway(port=args["proxyPort"])
    except (ValueError, TypeError) as e: raise BridgeError("bad_request", str(e))
    return None


def _load(args):
    _configure(args)
    path = require_str(args, "path")
    extend = args.get("extend", args.get("ext", ""))
    if not isinstance(extend, str):
        raise BridgeError("bad_request", "参数 extend 必须是字符串")
    # 'key' is the SEARCH KEYWORD, never a fallback source key.
    source_key = args.get("sourceKey", args.get("siteKey"))
    if source_key is not None and (not isinstance(source_key, str) or not source_key):
        raise BridgeError("bad_request", "sourceKey 必须是非空字符串")
    return loader.load(path, extend=extend, source_key=source_key)


# ---------- 方法实现 ----------

def m_ping(args):
    return {"python": platform.python_version(), "spider_api": SPIDER_API,
            "runtime_version": 2, "proxy_api": 1, "platform": platform.platform()}


def m_source_validate(args):
    return loader.validate_source(require_str(args, "path"))


def m_source_import_copy(args):
    src = require_str(args, "src")
    dest = require_str(args, "destDir")
    name = args.get("name") or None
    return loader.copy_source(src, dest, name)


def m_source_list(args):
    return {"sources": loader.list_sources(require_str(args, "dir"))}


def m_source_info(args):
    handle = _load(args)
    return handle.info()


def m_source_evict(args):
    loader.evict(args.get("path") or None, args.get("sourceKey"))
    return {"evicted": True}


def m_configure(args):
    url = _configure(args)
    return {"proxyBaseUrl": url, "runtime_version": 2}


def m_action(args):
    handle = _load(args)
    action = args.get("action", args.get("id", ""))
    value = args.get("value", "")
    return _call(handle, "action", [(action, value), (action,), ()])


def m_proxy(args):
    from yingzhou.proxy import dispatch_proxy
    _configure(args)
    handle = _load(args) if args.get("path") else loader.lookup(args.get("sourceKey", args.get("siteKey")))
    return dispatch_proxy(handle, args)


def m_optional(args):
    handle = _load(args)
    return _call(handle, args["_method"], [(args.get("url", ""),), ()])


def m_home_content(args):
    handle = _load(args)
    flt = require_bool(args, "filter", True)
    raw = _call(handle, "homeContent", [(flt,), ()])
    return _norm_home(raw)


def m_home_video_content(args):
    handle = _load(args)
    raw = _call(handle, "homeVideoContent", [()])
    return _norm_video_result(raw, "homeVideoContent")


def _page(args):
    value = args.get("pg", args.get("page", "1"))
    if not isinstance(value, (str, int)) or isinstance(value, bool):
        raise BridgeError("bad_request", "参数 pg 必须是字符串或整数")
    try:
        page = int(value)
        if page < 1: raise ValueError()
    except ValueError: raise BridgeError("bad_request", "参数 pg 必须是正整数")
    return str(page)


def m_category_content(args):
    handle = _load(args)
    tid = require_str(args, "tid")
    pg = _page(args)
    flt = require_bool(args, "filter", False)
    ext = args.get("filters") or args.get("filterExt") or {}
    if isinstance(ext, str):
        try:
            ext = json.loads(ext)
        except ValueError:
            ext = {}
    if not isinstance(ext, dict):
        raise BridgeError("bad_request", "参数 filters 必须是 JSON 对象")
    raw = _call(handle, "categoryContent", [(tid, pg, flt, ext), (tid, pg, flt), (tid, pg)])
    return _norm_category(raw, pg)


def m_detail_content(args):
    handle = _load(args)
    ids = args.get("ids")
    if ids is None:
        ids = args.get("id")
    if isinstance(ids, str):
        ids = [ids]
    if not isinstance(ids, list) or not ids:
        raise BridgeError("bad_request", "detailContent 需要 ids")
    ids = [str(i) for i in ids]
    raw = _call(handle, "detailContent", [(ids,), (ids[0],)])
    return _norm_detail(raw)


def m_search_content(args):
    handle = _load(args)
    key = require_str(args, "key")
    quick = require_bool(args, "quick", False)
    pg = _page(args)
    raw = _call(handle, "searchContent", [(key, quick, pg),
        {"args": (key, quick), "kwargs": {"pg": pg}},
        {"args": (key, quick), "kwargs": {"page": pg}}, (key, quick), (key,)])
    return _norm_video_result(raw, "searchContent")


def m_player_content(args):
    handle = _load(args)
    flag = str(args.get("flag", "") or "")
    vid = str(args.get("id", "") or "")
    if not vid:
        raise BridgeError("bad_request", "playerContent 需要 id")
    vip = args.get("vipFlags")
    candidates = [(flag, vid, vip), (flag, vid), (vid,)]
    raw = _call(handle, "playerContent", candidates)
    return _norm_player(raw)


def m_book(args):
    from yingzhou.book_rules import dispatch as books
    try:
        return books(json.loads(require_str(args, 'definition')), args)
    except BridgeError:
        raise
    except ValueError as exc:
        message = str(exc)
        if '://' in message or len(message) > 160 or not any('\u4e00' <= c <= '\u9fff' for c in message):
            message = '书源返回的格式与规则不匹配，请查看书源或换一个分区'
        raise BridgeError('spider_error', message) from None
    except Exception:
        raise BridgeError('network', '书源请求未完成，请检查网络或切换书源') from None

_METHODS = {
    "reading.book": m_book,
    "ping": m_ping,
    "source.validate": m_source_validate,
    "source.importCopy": m_source_import_copy,
    "source.list": m_source_list,
    "source.info": m_source_info,
    "source.evict": m_source_evict,
    "homeContent": m_home_content,
    "homeVideoContent": m_home_video_content,
    "categoryContent": m_category_content,
    "detailContent": m_detail_content,
    "searchContent": m_search_content,
    "playerContent": m_player_content,
    "runtime.configure": m_configure,
    "action": m_action,
    "proxy": m_proxy,
    "localProxy": m_proxy,
    "source.release": m_source_evict,
    "release": m_source_evict,
    "destroy": m_source_evict,
}
for _alias, _canonical in (("home", "homeContent"), ("homeVideo", "homeVideoContent"),
        ("category", "categoryContent"), ("detail", "detailContent"),
        ("search", "searchContent"), ("player", "playerContent")):
    _METHODS[_alias] = _METHODS[_canonical]
for _optional in ("getName", "getDependence", "isVideoFormat", "manualVideoCheck"):
    _METHODS[_optional] = lambda args, name=_optional: m_optional(dict(args, _method=name))



def dispatch(method, args_json=""):
    """唯一入口。永不抛异常，错误以 {"ok": false} 返回。"""
    try:
        handler = _METHODS.get(method)
        if handler is None:
            return fail("bad_request", "未知方法: %s" % method,
                        "可用方法: %s" % ", ".join(sorted(_METHODS)))
        args = load_args(args_json)
        return ok(handler(args))
    except Exception as e:  # noqa: BLE001 - 桥接边界必须兜住一切
        return fail_from_exc(e)


def method_list():
    return sorted(_METHODS)


if __name__ == "__main__":  # 便于 PC 上手工调试：python -m yingzhou.bridge
    import sys
    print(dispatch(sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else ""))
    _ = traceback
