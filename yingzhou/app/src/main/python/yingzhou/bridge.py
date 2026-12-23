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


def _text(value):
    """None 不造假字符串；整数形 float 还原成整数文本。"""
    if value is None:
        return ""
    if isinstance(value, bool):
        return "true" if value else "false"
    if isinstance(value, float) and value.is_integer():
        return str(int(value))
    return str(value).strip()


def _first_text(data, keys):
    for key in keys:
        if key in data and _text(data[key]):
            return _text(data[key])
    return ""


def _maybe_json(value):
    if isinstance(value, str):
        text = value.strip()
        if text[:1] in "[{":
            try:
                return json.loads(text)
            except ValueError:
                return value
    return value


# ----- filters：list 形 / 字符串选项 / name-value 别名 / init 保留 -----

def _norm_option(option):
    if isinstance(option, dict):
        name = _first_text(option, ("n", "name", "label", "title", "text"))
        value = None
        for key in ("v", "value", "id", "val", "code"):
            if key in option and option[key] is not None:
                value = _text(option[key])
                break
        if value is None:
            value = name
        if not name:
            name = value or "全部"
        return {"n": name, "v": value}
    if isinstance(option, (str, int, float)) and not isinstance(option, bool):
        text = _text(option)
        return {"n": text or "全部", "v": text}
    return None


def _norm_options(raw):
    raw = _maybe_json(raw)
    if isinstance(raw, str):
        parts = raw.split("|") if "|" in raw else raw.split(",")
        raw = [part.strip() for part in parts if part.strip()]
    if isinstance(raw, dict):
        if any(k in raw for k in ("n", "v", "name", "value")):
            raw = [raw]
        else:  # {"大陆": "cn", ...} 显示名 -> 提交值
            raw = [{"n": _text(k), "v": _text(v)} for k, v in raw.items()]
    if not isinstance(raw, (list, tuple)):
        return []
    out, seen = [], set()
    for option in raw:
        normalized = _norm_option(option)
        if normalized and normalized["v"] not in seen:
            seen.add(normalized["v"])
            out.append(normalized)
    return out


def _norm_dimension(dim, fallback_key=""):
    if not isinstance(dim, dict):
        return None
    key = _first_text(dim, ("key", "id", "field", "code")) or _text(fallback_key)
    name = _first_text(dim, ("name", "title", "label")) or key
    if not key:
        key = name
    if not key:
        return None
    raw = None
    for field in ("value", "values", "options", "items", "list"):
        if field in dim:
            raw = dim[field]
            break
    out = {"key": key, "name": name, "value": _norm_options(raw)}
    for field in ("init", "default", "selected", "initial"):
        if field in dim and dim[field] is not None:
            out["init"] = _text(dim[field])
            break
    return out


def _is_dimension(value):
    return isinstance(value, dict) and any(
        k in value for k in ("key", "value", "values", "options")) and not any(
        k in value for k in ("filters", "dimensions"))


def _norm_dimensions(raw):
    raw = _maybe_json(raw)
    if isinstance(raw, (list, tuple)):
        return [d for d in (_norm_dimension(item) for item in raw) if d]
    if isinstance(raw, dict):
        if _is_dimension(raw):
            dim = _norm_dimension(raw)
            return [dim] if dim else []
        # {"area": [选项...], "year": {"name":..,"value":[..]}} 维度映射
        out = []
        for key, value in raw.items():
            if isinstance(value, dict) and _is_dimension(value):
                dim = _norm_dimension(value, fallback_key=key)
            else:
                dim = _norm_dimension({"key": key, "value": value})
            if dim:
                out.append(dim)
        return out
    return []


def _norm_filters(raw, class_ids=()):
    """home filters 归一成 {type_id: [维度]}；无分类归属的 list 形维度复制到各分类。"""
    raw = _maybe_json(raw)
    if raw is None or raw == "":
        return {}
    grouped, global_dims = {}, []
    if isinstance(raw, dict):
        if _is_dimension(raw):
            global_dims = _norm_dimensions(raw)
        else:
            for tid, value in raw.items():
                dims = _norm_dimensions(value)
                if dims:
                    grouped[_text(tid)] = dims
    elif isinstance(raw, (list, tuple)):
        for item in raw:
            if not isinstance(item, dict):
                continue
            tid = _first_text(item, ("type_id", "typeId", "tid", "category", "class_id"))
            nested = None
            for field in ("filters", "dimensions"):
                if field in item:
                    nested = item[field]
                    break
            if nested is not None and tid:
                grouped.setdefault(tid, []).extend(_norm_dimensions(nested))
            elif nested is not None:
                global_dims.extend(_norm_dimensions(nested))
            elif tid and _is_dimension(item):
                dim = _norm_dimension(item)
                if dim:
                    grouped.setdefault(tid, []).append(dim)
            elif _is_dimension(item):
                dim = _norm_dimension(item)
                if dim:
                    global_dims.append(dim)
    if global_dims:
        for tid in class_ids or ("",):
            grouped.setdefault(_text(tid), []).extend(global_dims)
    return grouped


def _norm_category_filters(raw, tid=""):
    """category filters 归一成维度 list；dict 形先按当前 tid 取，取不到按维度映射解。"""
    raw = _maybe_json(raw)
    if isinstance(raw, dict) and tid and _text(tid) in raw:
        return _norm_dimensions(raw[_text(tid)])
    if isinstance(raw, dict) and not _is_dimension(raw):
        values = list(raw.values())
        # {tid: [维度]} 且当前 tid 不在其中：单分类时取唯一一份，多分类不乱套。
        if values and all(isinstance(v, (list, tuple)) and v and _is_dimension(v[0]) for v in values):
            return _norm_dimensions(values[0]) if len(values) == 1 else []
    return _norm_dimensions(raw)


# ----- class：id/name 别名、None 不造假、字符串分类、style 保留 -----

def _norm_ratio(value):
    if isinstance(value, (int, float)) and not isinstance(value, bool):
        return float(value)
    text = _text(value)
    if ":" in text:
        left, _, right = text.partition(":")
        try:
            denominator = float(right)
            return float(left) / denominator if denominator else 0.0
        except ValueError:
            return 0.0
    try:
        return float(text)
    except ValueError:
        return 0.0


def _norm_style(raw, item=None):
    style = {}
    if isinstance(raw, dict):
        style = dict(raw)
    elif isinstance(raw, str) and raw.strip():
        style = {"type": raw.strip()}
    if item:
        if not style.get("type"):
            style_type = _first_text(item, ("styleType", "style_type"))
            if style_type:
                style["type"] = style_type
        if "ratio" not in style and item.get("ratio") is not None:
            style["ratio"] = item["ratio"]
    if not style:
        return None
    if "type" in style or "name" in style:
        style["type"] = _first_text(style, ("type", "name"))
    if "ratio" in style:
        style["ratio"] = _norm_ratio(style["ratio"])
    return style


def _norm_class(item):
    if isinstance(item, (str, int, float)) and not isinstance(item, bool):
        text = _text(item)
        if not text:
            return None
        if "=" in text:
            tid, _, name = text.partition("=")
            tid, name = tid.strip(), name.strip()
            if tid and name:
                return {"type_id": tid, "type_name": name}
        return {"type_id": text, "type_name": text}
    if not isinstance(item, dict):
        return None
    tid = _first_text(item, ("type_id", "typeId", "id", "tid", "value", "code"))
    name = _first_text(item, ("type_name", "typeName", "name", "title", "label"))
    if not tid and not name:
        return None
    out = dict(item)
    out["type_id"] = tid or name
    out["type_name"] = name or tid
    style = _norm_style(item.get("style"), item)
    if style:
        out["style"] = style
    return out


def _norm_classes(raw):
    raw = _maybe_json(raw)
    items = []
    if isinstance(raw, dict):
        if _norm_class(raw) and any(k in raw for k in ("type_id", "typeId", "type_name", "typeName")):
            items = [raw]
        else:  # {"1": "电影", "2": {"name": "剧集", "style": {...}}}
            for tid, value in raw.items():
                if isinstance(value, dict):
                    items.append(dict(value, type_id=_text(tid)))
                elif value is not None:
                    items.append({"type_id": _text(tid), "type_name": _text(value)})
    elif isinstance(raw, str):
        separator = "|" if "|" in raw else ","
        items = [part.strip() for part in raw.split(separator) if part.strip()]
    elif isinstance(raw, (list, tuple)):
        items = list(raw)
    out, seen = [], set()
    for item in items:
        normalized = _norm_class(item)
        if normalized and normalized["type_id"] not in seen:
            seen.add(normalized["type_id"])
            out.append(normalized)
    return out


# ----- vod_play_url：list/dict 结构拼标准串 -----

def _http_pick(value):
    value = _maybe_json(value)
    if isinstance(value, (list, tuple)):
        fallback = ""
        for item in value:
            picked = _http_pick(item)
            if picked.startswith(("http://", "https://")):
                return picked
            fallback = fallback or picked
        return fallback
    if isinstance(value, dict):
        return _http_pick(_first_text(value, ("url", "link", "href", "value", "v")))
    return _text(value)


def _episode_text(item, index):
    if isinstance(item, dict):
        name = _first_text(item, ("name", "title", "n", "label", "episode"))
        url = ""
        for field in ("url", "link", "href", "play_url", "value", "v"):
            if field in item and item[field] is not None:
                url = _http_pick(item[field])
                if url:
                    break
    elif isinstance(item, (list, tuple)):
        if len(item) >= 2:
            name, url = _text(item[0]), _http_pick(item[1])
        elif item:
            name, url = "", _http_pick(item[0])
        else:
            return ""
    else:
        text = _text(item)
        if "$" in text:
            name, _, url = text.partition("$")
            name, url = name.strip(), url.strip()
        else:
            name, url = "", text
    if not url:
        return ""
    name = name.replace("$", " ").replace("#", " ").strip() or "第%d集" % (index + 1)
    return "%s$%s" % (name, url)


def _group_episodes(value):
    value = _maybe_json(value)
    if isinstance(value, str):
        return value.strip()
    if isinstance(value, dict):
        for field in ("episodes", "urls", "list", "value", "items"):
            if field in value:
                return _group_episodes(value[field])
        return _episode_text(value, 0)
    if isinstance(value, (list, tuple)):
        return "#".join(text for text in
                        (_episode_text(item, i) for i, item in enumerate(value)) if text)
    return ""


def _is_play_group(item):
    return isinstance(item, (list, tuple)) or (
        isinstance(item, dict) and any(
            k in item for k in ("episodes", "urls", "list", "items")))


def _norm_play(item):
    """返回 (vod_play_from, vod_play_url) 标准串；dict 形线路名回填 play_from。"""
    raw_url = None
    for field in ("vod_play_url", "play_url", "playUrl"):
        if field in item and item[field] not in (None, ""):
            raw_url = item[field]
            break
    raw_from = None
    for field in ("vod_play_from", "play_from", "playFrom"):
        if field in item and item[field] not in (None, ""):
            raw_from = item[field]
            break
    from_text = ""
    if isinstance(raw_from, (list, tuple)):
        names = []
        for entry in raw_from:
            if isinstance(entry, dict):
                names.append(_first_text(entry, ("name", "from", "flag", "title")))
            else:
                names.append(_text(entry))
        from_text = "$$$".join(name for name in names if name)
    elif raw_from is not None:
        from_text = _text(raw_from)
    raw_url = _maybe_json(raw_url)
    if isinstance(raw_url, dict):
        if _is_play_group(raw_url) or any(
                k in raw_url for k in ("url", "link", "name", "title")):
            return from_text, _group_episodes(raw_url)
        groups, names = [], []
        for name, value in raw_url.items():
            text = _group_episodes(value)
            if text:
                names.append(_text(name))
                groups.append(text)
        return from_text or "$$$".join(names), "$$$".join(groups)
    if isinstance(raw_url, (list, tuple)):
        if raw_url and all(_is_play_group(entry) for entry in raw_url):
            groups, names = [], []
            for entry in raw_url:
                text = _group_episodes(entry)
                if not text:
                    continue
                groups.append(text)
                if isinstance(entry, dict):
                    names.append(_first_text(entry, ("name", "from", "flag", "title")))
            if not from_text and names and all(names):
                from_text = "$$$".join(names)
            return from_text, "$$$".join(groups)
        return from_text, _group_episodes(raw_url)
    return from_text, _text(raw_url)


def _norm_item(item):
    """把 vod 字段统一成字符串，避免 Kotlin 侧到处判空。"""
    out = {}
    play_from, play_url = _norm_play(item)
    for k, v in item.items():
        if k in ("vod_play_url", "vod_play_from"):
            continue
        if v is None:
            out[k] = ""
        elif isinstance(v, (str, int, float, bool)):
            out[k] = v if isinstance(v, str) else str(v)
        else:
            out[k] = v if k in ("manifest", "list_filters", "content_types", "pics", "images", "chapters", "episodes", "headers", "header") else json.dumps(v, ensure_ascii=False)
    if play_url or "vod_play_url" in item:
        out["vod_play_url"] = play_url
    if play_from or "vod_play_from" in item:
        out["vod_play_from"] = play_from
    return out


def _norm_video_result(raw, what):
    data = _as_dict(raw, what)
    items = _as_list(data.get("list"))
    data["list"] = [_norm_item(i) for i in items]
    return data


def _norm_home(raw):
    data = _as_dict(raw, "homeContent")
    classes = _norm_classes(data.get("class") or data.get("classes") or [])
    out = dict(data)
    out.update({
        "class": classes,
        "filters": _norm_filters(data.get("filters"), [c["type_id"] for c in classes]),
        "list": [_norm_item(i) for i in _as_list(data.get("list"))],
    })
    return out


def _norm_category(raw, pg, tid=""):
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
    if "filters" in data or "list_filters" in data:
        out["filters"] = _norm_category_filters(
            data.get("filters", data.get("list_filters")), tid)
    for cursor in ("next", "next_page"):
        if data.get(cursor) is not None:
            out[cursor] = _text(data[cursor])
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


def _norm_header(raw):
    """header 的 dict / list（"K: V"、[K,V]、{name,value}）/ 多行字符串统一成 dict。"""
    raw = _maybe_json(raw)
    out = {}
    if isinstance(raw, dict):
        entries = list(raw.items())
    elif isinstance(raw, (list, tuple)):
        entries = []
        for item in raw:
            if isinstance(item, dict):
                name = _first_text(item, ("name", "key", "k"))
                if name:
                    entries.append((name, item.get("value", item.get("val", item.get("v", "")))))
                else:
                    entries.extend(item.items())
            elif isinstance(item, (list, tuple)) and len(item) >= 2:
                entries.append((item[0], item[1]))
            elif isinstance(item, str):
                entries.append(item)
    elif isinstance(raw, str):
        entries = [line for line in raw.splitlines() if line.strip()]
    else:
        entries = []
    for entry in entries:
        if isinstance(entry, str):
            name, sep, value = entry.partition(":")
            if not sep:
                continue
        else:
            name, value = entry
        name, value = _text(name), _text(value)
        if name and value:
            out[name] = value
    return out


def _parse_flag(value):
    """parse/jx 混写：1/"1"/True/"true"/2 都算需解析；0/False/"0"/缺失为直链。"""
    if isinstance(value, bool):
        return 1 if value else 0
    if isinstance(value, (int, float)):
        return int(value)
    if isinstance(value, str) and value.strip().lower() == "true":
        return 1
    return _int(value, 0)


def _norm_player(raw):
    data = _as_dict(raw, "playerContent")
    out = dict(data)
    # parse 缺失时看 jx 同义字段；旧版 _int("true")=0 把需解析误报直链。
    parse = _parse_flag(data.get("parse")) or _parse_flag(data.get("jx"))
    # url 缺失时回退 playUrl/play_url；header 为空时回退 headers 复数形态
    # （旧版 data.get("header", headers) 在 header={} 时把 headers 吞掉）。
    url = _http_pick(data.get("url", "")) or _http_pick(data.get("playUrl", "")) \
        or _http_pick(data.get("play_url", ""))
    header = _norm_header(data.get("header")) or _norm_header(data.get("headers"))
    out.update({
        "parse": parse,
        "url": url,
        "playUrl": _http_pick(data.get("playUrl", "")),
        "header": header,
        "headers": header,
        "format": _text(data.get("format", "")),
        "flag": _text(data.get("flag", "")),
        # subtitle/danmaku 数组形态取首个可用地址，不把 JSON 文本当字幕链。
        "subtitle": _http_pick(data.get("subtitle", "")) or _http_pick(data.get("subt", "")),
        "danmaku": _http_pick(data.get("danmaku", "")) or _http_pick(data.get("danmu", "")),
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
    """数字 pg 归一成正整数字符串；非数字游标（next token 等）原样透传给源。"""
    value = args.get("pg", args.get("page", "1"))
    if not isinstance(value, (str, int)) or isinstance(value, bool):
        raise BridgeError("bad_request", "参数 pg 必须是字符串或整数")
    if isinstance(value, int):
        if value < 1: raise BridgeError("bad_request", "参数 pg 必须是正整数")
        return str(value)
    text = value.strip()
    if not text:
        return "1"
    if text.lstrip("+-").isdigit():
        page = int(text)
        if page < 1: raise BridgeError("bad_request", "参数 pg 必须是正整数")
        return str(page)
    if len(text) > 2048 or any(c.isspace() or ord(c) < 32 for c in text):
        raise BridgeError("bad_request", "参数 pg 游标无效")
    return text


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
    return _norm_category(raw, pg, tid)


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


# ---------- Python 插件（学 ant-video 2.0.6 小程序 Python 支持） ----------
# 契约与 JS 插件一致：顶层 def <capability>(args_json) -> JSON 字符串（或 dict/list）。
# 注入 yz：storage(dict，改动回写宿主 KV)、settings(dict)、log、http_get。
# http_get 只放公网 http/https、拒私网/环回/链路本地、限 2MiB，与 JS 沙箱同口径；
# DNS 重绑定 TOCTOU 与 TVBox py 源同为已知残余风险，不冒充强沙箱。

# 权限对等（优化28 登记缺失）：与 JS 沙箱同口径——未声明 network/storage
# 拒、域名白名单、危险模块禁 import、墙钟截止（settrace 行计数检查）。
# 权限与域名由 Kotlin PluginRuntime 传入；旧调用方不传时按遗留兼容
# network+storage（与 YzPluginManifestRules.effectivePermissions 同口径）。
_PLUGIN_BLOCKED_MODULES = frozenset({
    "os", "sys", "subprocess", "socket", "ctypes", "importlib",
    "pathlib", "shutil", "threading", "multiprocessing", "pty",
    "webbrowser", "urllib", "http", "ftplib", "telnetlib", "smtplib",
})


class _PluginTimeout(Exception):
    pass


def _plugin_http_get(url, headers_json="", permissions=("network",), domains=(),
                     deadline=None):
    import ipaddress
    import socket
    import time
    import urllib.request
    from urllib.parse import urlparse
    if "network" not in permissions:
        raise BridgeError("bad_request", "插件未声明 network 权限")
    parsed = urlparse(str(url))
    if parsed.scheme not in ("http", "https") or not parsed.hostname:
        raise BridgeError("bad_request", "插件只能访问公网 http/https 地址")
    host = parsed.hostname.lower()
    if domains and not any(host == d or host.endswith("." + d) for d in domains):
        raise BridgeError("bad_request",
                          "插件只能访问声明域名：%s" % ",".join(domains))
    if host == "localhost" or host.endswith(".local"):
        raise BridgeError("bad_request", "插件只能访问公网 http/https 地址")
    try:
        infos = socket.getaddrinfo(host, parsed.port or (443 if parsed.scheme == "https" else 80))
    except OSError as e:
        raise BridgeError("network", "插件请求域名解析失败") from e
    for info in infos:
        ip = ipaddress.ip_address(info[4][0])
        if (ip.is_private or ip.is_loopback or ip.is_link_local
                or ip.is_multicast or ip.is_reserved or ip.is_unspecified):
            raise BridgeError("bad_request", "插件只能访问公网 http/https 地址")
    headers = {"User-Agent": "Mozilla/5.0 (Linux; Android) Yingzhou"}
    if headers_json:
        try:
            extra = json.loads(headers_json) if isinstance(headers_json, str) else dict(headers_json)
        except Exception:
            extra = {}
        for k, v in (extra or {}).items():
            if str(k).lower() not in ("host", "cookie", "authorization", "content-length"):
                headers[str(k)] = str(v)[:512]
    req = urllib.request.Request(str(url), headers=headers)
    timeout = 15
    if deadline is not None:
        timeout = max(1, min(15, int(deadline - time.monotonic())))
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        body = resp.read(2 * 1024 * 1024 + 1)
    if len(body) > 2 * 1024 * 1024:
        raise BridgeError("bad_request", "插件响应超过 2 MiB")
    return body.decode("utf-8", "replace")


def m_plugin_call(args):
    import builtins
    import sys
    import time
    import types
    script = require_str(args, "script")
    capability = require_str(args, "capability")
    if not capability.isidentifier() or capability.startswith("_"):
        raise BridgeError("bad_request", "能力名无效")
    permissions = args.get("permissions")
    if permissions is None:
        permissions = ("network", "storage")  # 遗留兼容，与清单规则同口径
    permissions = tuple(str(p) for p in permissions)
    domains = tuple(str(d).lower() for d in (args.get("networkDomains") or ()))
    timeout_ms = args.get("timeoutMs") or 15000
    deadline = time.monotonic() + max(1, int(timeout_ms)) / 1000.0
    storage = dict(args.get("kv") or {}) if "storage" in permissions else {}
    # 插件间数据与事件（与 JS yz.shared/yz.events.publish 对等）：
    # shared 只给声明白名单内的可读快照，变更返回宿主再过属主校验；
    # publish 只收声明主题，事件返回宿主投递给订阅者 on_event。
    shared_keys = tuple(str(k) for k in (args.get("sharedKeys") or ()))
    publishes = tuple(str(t) for t in (args.get("publishes") or ()))
    shared = {}
    if "inter_plugin" in permissions:
        shared = {str(k): str(v) for k, v in dict(args.get("shared") or {}).items()
                  if str(k) in shared_keys}
    published_events = []

    def _publish(topic, payload=None):
        topic = str(topic)
        if "inter_plugin" not in permissions or topic not in publishes:
            raise BridgeError("bad_request",
                              "插件未声明发布主题 %s" % topic)
        if len(published_events) >= 8:
            raise BridgeError("bad_request", "单次调用最多发布 8 个事件")
        if payload is None:
            payload = {}
        if isinstance(payload, str):
            try:
                payload = json.loads(payload or "{}")
            except Exception:
                raise BridgeError("bad_request", "事件载荷须为 JSON 对象")
        if not isinstance(payload, dict):
            raise BridgeError("bad_request", "事件载荷须为 JSON 对象")
        published_events.append({"topic": topic, "payload": payload})

    def _guarded_import(name, globals=None, locals=None, fromlist=(), level=0):
        root = str(name).split(".")[0]
        if root in _PLUGIN_BLOCKED_MODULES:
            raise BridgeError("bad_request",
                              "插件不允许 import %s，请用 yz.http_get 等宿主能力" % root)
        return builtins.__import__(name, globals, locals, fromlist, level)

    safe_builtins = dict(vars(builtins))
    safe_builtins["__import__"] = _guarded_import
    for _danger in ("eval", "exec", "compile", "open", "input", "breakpoint"):
        safe_builtins.pop(_danger, None)

    # 宿主能力 API v2（与 JS yz.host/playback/library/... 对等）：
    # 桥无 Kotlin 回调，只读走调用时刻快照（hostSnapshot，仅已授予
    # 能力的数据），写/跳转/播放收进 hostEffects 由宿主回放执行；
    # 门控认 Kotlin 协商授予表 hostGranted，未授予明示拒绝可降级。
    host_granted = set(str(c) for c in (args.get("hostGranted") or ()))
    try:
        host_info = json.loads(args.get("hostInfo") or "{}")
    except Exception:
        host_info = {}
    try:
        host_snapshot = json.loads(args.get("hostSnapshot") or "{}")
    except Exception:
        host_snapshot = {}
    host_effects = []

    def _host_require(capability):
        if capability not in host_granted:
            raise BridgeError(
                "bad_request",
                "宿主能力 %s 未授予（权限或版本协商），"
                "请用 yz.host.supports 先查再降级" % capability)

    def _host_effect(capability, payload=None, plain_key=""):
        _host_require(capability)
        if len(host_effects) >= 8:
            raise BridgeError("bad_request", "单次调用最多 8 个宿主效果")
        if payload is None:
            payload = {}
        elif isinstance(payload, str):
            try:
                payload = json.loads(payload)
            except Exception:
                payload = {plain_key or "value": payload}
        if not isinstance(payload, dict):
            payload = {plain_key or "value": payload}
        host_effects.append({"capability": capability, "args": payload})
        return json.dumps({"accepted": True}, ensure_ascii=False)

    def _host_snapshot_list(capability, key, limit=0):
        _host_require(capability)
        items = list(host_snapshot.get(key) or ())
        if isinstance(limit, dict):
            limit = limit.get("limit") or 0
        try:
            limit = int(limit or 0)
        except Exception:
            limit = 0
        if limit > 0:
            items = items[:max(1, min(100, limit))]
        return json.dumps({"list": items}, ensure_ascii=False)

    def _host_theme_info():
        _host_require("theme.read")
        return json.dumps(host_snapshot.get("theme") or {},
                          ensure_ascii=False)

    yz = types.SimpleNamespace(
        storage=storage,
        shared=shared,
        publish=_publish,
        settings=dict(args.get("settings") or {}),
        log=lambda *a: None,
        http_get=lambda url, headers_json="": _plugin_http_get(
            url, headers_json, permissions, domains, deadline),
        host=types.SimpleNamespace(
            api_version=host_info.get("apiVersion", 1),
            negotiated_version=host_info.get("negotiatedVersion", 1),
            info=lambda: json.dumps(host_info, ensure_ascii=False),
            supports=lambda name: str(name) in host_granted,
        ),
        playback=types.SimpleNamespace(
            play_url=lambda payload="": _host_effect(
                "playback.playUrl", payload, "url"),
            open_detail=lambda payload="": _host_effect(
                "playback.openDetail", payload),
            open_search=lambda payload="": _host_effect(
                "playback.openSearch", payload, "keyword"),
            continue_play=lambda: _host_effect("playback.continue"),
        ),
        library=types.SimpleNamespace(
            favorites=lambda limit=0: _host_snapshot_list(
                "library.favorites", "favorites", limit),
            history=lambda limit=0: _host_snapshot_list(
                "library.history", "history", limit),
            pool=lambda limit=0: _host_snapshot_list(
                "library.pool", "pool", limit),
            is_favorite=lambda payload="": _host_effect(
                "library.write",
                dict(payload if isinstance(payload, dict) else {},
                     op="isFavorite")),
            set_favorite=lambda payload="": _host_effect(
                "library.write",
                dict(payload if isinstance(payload, dict) else {},
                     op="setFavorite")),
            remove_history=lambda payload="": _host_effect(
                "library.write",
                dict(payload if isinstance(payload, dict) else {},
                     op="removeHistory")),
            open_favorites=lambda: _host_effect(
                "library.open", {"tab": "favorites"}),
            open_history=lambda: _host_effect(
                "library.open", {"tab": "history"}),
        ),
        download=types.SimpleNamespace(
            enqueue=lambda payload="": _host_effect(
                "download.enqueue", payload, "url"),
            status=lambda payload="": _host_effect(
                "download.status", payload, "id"),
        ),
        notify=types.SimpleNamespace(
            send=lambda payload="": _host_effect(
                "notify.send", payload, "body"),
        ),
        theme=types.SimpleNamespace(
            info=_host_theme_info,
            set=lambda payload="": _host_effect("theme.write", payload),
        ),
        reading=types.SimpleNamespace(
            open=lambda: _host_effect("reading.open"),
        ),
    )
    namespace = {"__name__": "yz_plugin", "__builtins__": safe_builtins, "yz": yz}

    # 墙钟截止：settrace 每 2000 行查一次时钟，纯 Python 死循环也能停；
    # 阻塞在 socket 的调用由 http_get 的剩余时间 timeout 兜底。
    line_count = [0]

    def _tracer(frame, event, arg):
        if event == "line":
            line_count[0] += 1
            if line_count[0] % 2000 == 0 and time.monotonic() > deadline:
                raise _PluginTimeout()
        return _tracer

    previous_tracer = sys.gettrace()
    try:
        sys.settrace(_tracer)
        try:
            exec(compile(script, "<yz-plugin>", "exec"), namespace)
        except BridgeError:
            raise
        except _PluginTimeout:
            raise BridgeError("plugin_error", "插件执行超时（15 秒）")
        except Exception as e:
            raise BridgeError("plugin_error", "Python 插件加载失败：%s" % e) from e
        fn = namespace.get(capability)
        if not callable(fn):
            raise BridgeError("plugin_error", "插件未实现函数 %s" % capability)
        try:
            result = fn(str(args.get("argsJson") or "{}"))
        except BridgeError:
            raise
        except _PluginTimeout:
            raise BridgeError("plugin_error", "插件执行超时（15 秒）")
        except Exception as e:
            raise BridgeError("plugin_error", "Python 插件执行失败：%s" % e) from e
    finally:
        sys.settrace(previous_tracer)
    if not isinstance(result, str):
        result = json.dumps(result, ensure_ascii=False)
    kv = {}
    if "storage" in permissions:
        kv = {str(k)[:64]: str(v)[:4096] for k, v in list(storage.items())[:64]}
    shared_out = {}
    if "inter_plugin" in permissions:
        shared_out = {str(k)[:64]: str(v)[:4096]
                      for k, v in list(shared.items())[:16]
                      if str(k) in shared_keys}
    return {"result": result, "kv": kv, "shared": shared_out,
            "events": published_events, "hostEffects": host_effects}

_METHODS = {
    "plugin.call": m_plugin_call,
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
