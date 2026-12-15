#作者：无聊
"""Binary proxy normalization. Bytes inside Python; base64 only at JSON boundary."""
import base64
import json
import re
import urllib.parse
from base.spider import Headers, MAX_BODY, request, origin, SENSITIVE_HEADERS
from yingzhou.contract import BridgeError

HLS_MIMES = ("mpegurl", "m3u8", "hls")
_FORWARD = ("Range", "If-Range", "If-None-Match", "If-Modified-Since", "Referer", "User-Agent", "Origin", "Cookie", "Authorization", "Accept")
_HOP = {"connection", "keep-alive", "proxy-authenticate", "proxy-authorization", "te", "trailer", "transfer-encoding", "upgrade"}


def headers(value):
    if isinstance(value, str):
        try: value = json.loads(value)
        except ValueError: raise BridgeError("spider_error", "代理 headers 必须是 JSON 对象")
    if value is None: return {}
    if not hasattr(value, "items"): raise BridgeError("spider_error", "代理 headers 必须是对象")
    out = Headers()
    for k, v in value.items():
        k, v = str(k), str(v)
        if not k or re.search(r"[\r\n:]", k) or re.search(r"[\r\n]", v):
            raise BridgeError("spider_error", "代理 header 含非法换行或名称")
        if k.lower() not in _HOP: out[k] = v
    return dict(out)


def _bytes(value, encoded=False):
    if encoded:
        try: return base64.b64decode(value, validate=True)
        except (ValueError, TypeError) as e: raise BridgeError("spider_error", "代理 base64 正文无效") from e
    if value is None: return b""
    if isinstance(value, str): return value.encode("utf-8")
    if isinstance(value, (bytes, bytearray, memoryview)): return bytes(value)
    raise BridgeError("spider_error", "代理 body 必须是文本或bytes，不能调换body/header位置")


def _is_hls(mime, url, body):
    return any(x in mime.lower() for x in HLS_MIMES) or urllib.parse.urlsplit(url).path.lower().endswith(".m3u8") or body.lstrip().startswith(b"#EXTM3U")


def rewrite_hls(body, base_url, handle, upstream_headers):
    # Generated playlists can already point at this source's localProxy routes.
    # Those URLs are final HTTP endpoints, not upstream media to fetch recursively.
    host_url = handle.host.proxy_url()
    host_parts = urllib.parse.urlsplit(host_url)
    host_query = dict(urllib.parse.parse_qsl(host_parts.query, keep_blank_values=True))

    def proxied(uri):
        uri = uri.strip()
        parsed = urllib.parse.urlsplit(uri)
        if not parsed.scheme and not base_url:
            raise BridgeError("spider_error", "HLS相对URI必须提供url/baseUrl")
        absolute = urllib.parse.urljoin(base_url, uri)
        target = urllib.parse.urlsplit(absolute)
        if target.scheme not in ("http", "https"): return uri
        query = dict(urllib.parse.parse_qsl(target.query, keep_blank_values=True))
        if (origin(absolute) == origin(host_url) and target.path == host_parts.path
                and all(query.get(key) == value for key, value in host_query.items())):
            return absolute
        scoped = dict(upstream_headers)
        if origin(base_url) != origin(absolute):
            scoped = {k: v for k, v in scoped.items() if k.lower() not in SENSITIVE_HEADERS}
        return handle.host.proxy_url(_yz_upstream=absolute,
            _yz_headers=json.dumps(scoped, ensure_ascii=False, separators=(",", ":")))
    text = body.decode("utf-8-sig")
    lines = []
    for line in text.splitlines():
        if line.strip() and not line.lstrip().startswith("#"):
            line = proxied(line)
        elif "URI=" in line:
            line = re.sub(r'URI="([^"]+)"', lambda m: 'URI="' + proxied(m.group(1)) + '"', line)
            line = re.sub(r'URI=(?!")([^,\s]+)', lambda m: "URI=" + proxied(m.group(1)), line)
        lines.append(line)
    return ("\n".join(lines) + "\n").encode("utf-8")


def _effective_headers(response, fallback):
    # Stdlib Response carries the final wire request. requests.Response carries
    # the final PreparedRequest. Empty metadata is authoritative, not fallback.
    actual = getattr(response, "request_headers", None)
    if actual is None:
        actual = getattr(getattr(response, "request", None), "headers", None)
    if actual is not None:
        return {k: v for k, v in headers(actual).items() if k.lower() != "host"}
    # A foreign response without request metadata cannot prove that no hop
    # stripped credentials (including A -> B -> A). Keep only public context.
    return {k: v for k, v in headers(fallback).items() if k.lower() not in SENSITIVE_HEADERS}


def normalize(value, handle, params, incoming, method="GET"):
    status, mime, body, hdr, base_url, upstream_headers = 200, "application/octet-stream", b"", {}, "", None
    if isinstance(value, (list, tuple)):
        if not 3 <= len(value) <= 5: raise BridgeError("spider_error", "localProxy 返回数组长度应3..5")
        status, mime = value[0], str(value[1])
        raw_body, raw_headers = value[2], value[3] if len(value) > 3 else {}
        # An explicit headers mapping followed by bytes/text is an unambiguous
        # TVBox layout; all internal results still use body-at-2.
        if len(value) > 3 and hasattr(raw_body, "items") and isinstance(raw_headers, (str, bytes, bytearray, memoryview)):
            raw_body, raw_headers = raw_headers, raw_body
        body = _bytes(raw_body, len(value) > 4 and value[4] in (1, True, "1", "base64"))
        hdr = headers(raw_headers)
        base_url = str(params.get("url") or "")
    elif hasattr(value, "status_code") and hasattr(value, "content"):
        status, body, hdr = value.status_code, _bytes(value.content), headers(value.headers)
        base_url = str(getattr(value, "url", "") or params.get("url") or "")
        upstream_headers = _effective_headers(value, incoming)
        mime = Headers(hdr).get("Content-Type", mime)
    elif isinstance(value, dict):
        hdr = headers(value.get("headers", value.get("header", {})))
        status = value.get("status", value.get("status_code", value.get("code", 200)))
        mime = str(value.get("mime", value.get("contentType", Headers(hdr).get("Content-Type", mime))))
        base_url = str(value.get("url") or value.get("baseUrl") or params.get("url") or "")
        if "body" in value or "content" in value:
            body = _bytes(value.get("body", value.get("content")), value.get("base64") in (1, True, "1") or value.get("bodyEncoding") == "base64")
        elif value.get("url"):
            upstream_headers = Headers(hdr)
            for k in _FORWARD:
                v = Headers(incoming).get(k)
                if v is not None: upstream_headers[k] = v
            response = request(base_url, method=method, headers=dict(upstream_headers),
                params=value.get("params", value.get("param")),
                data=value.get("data", params.get("body")) if method not in ("GET", "HEAD") else None,
                timeout=value.get("timeout", 15),
                verify=handle.host.verify_tls, max_bytes=MAX_BODY)
            upstream_headers = _effective_headers(response, upstream_headers)
            status, body, hdr, base_url = response.status_code, response.content, headers(response.headers), response.url
            mime = Headers(hdr).get("Content-Type", mime)
        else: body = b""
    else: raise BridgeError("spider_error", "不支持的 localProxy 返回类型")
    try: status = int(status)
    except (TypeError, ValueError): raise BridgeError("spider_error", "无效的代理 status")
    if not 100 <= status <= 599: raise BridgeError("spider_error", "代理 status 应100..599")
    if re.search(r"[\r\n]", mime): raise BridgeError("spider_error", "无效的代理 mime")
    if len(body) > MAX_BODY: raise BridgeError("spider_error", "代理正文超过16MiB")
    out = Headers(hdr)
    if 200 <= status < 300 and status != 206 and body and _is_hls(mime, base_url, body):
        body = rewrite_hls(body, base_url, handle, incoming if upstream_headers is None else upstream_headers)
        mime = "application/vnd.apple.mpegurl"
        for k in ("Content-Encoding", "Content-Range", "ETag", "Content-MD5"):
            out.pop(k, None)
    if method == "HEAD":
        body = b""
    elif status in (204, 304):
        body = b""
        out.pop("Content-Length", None)
    else:
        out["Content-Length"] = str(len(body))
    out["Content-Type"] = mime
    return {"status": status, "mime": mime, "headers": dict(out),
            "body": base64.b64encode(body).decode("ascii"), "base64": True, "bodyEncoding": "base64"}


def dispatch_proxy(handle, args):
    params = args.get("params", args.get("param", {}))
    if isinstance(params, str): params = dict(urllib.parse.parse_qsl(params, keep_blank_values=True))
    if not isinstance(params, dict): raise BridgeError("bad_request", "proxy params 必须是对象或query字符串")
    params = dict(params)
    incoming = headers(args.get("headers", {}))
    # Android's HTTP parser lowercases wire names. Expose canonical TVBox aliases
    # for sources using param.get('Range') as well as the nested header map.
    incoming_map = Headers(incoming)
    for name in _FORWARD:
        if name in incoming_map: incoming[name] = incoming_map[name]
    method = args.get("method", "GET")
    if not isinstance(method, str) or method.upper() not in ("GET", "HEAD", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"):
        raise BridgeError("bad_request", "无效HTTP method")
    method = method.upper()
    # Keep flat Range compatibility, plus unambiguous nested headers/method/body.
    flat = dict(incoming); flat.update(params)
    flat["headers"], flat["method"] = incoming, method
    if "body" in args: flat["body"] = args["body"]
    with handle.lock:
        upstream = params.get("_yz_upstream", params.get("_upstream"))
        if upstream:
            value = {"url": upstream, "headers": headers(params.get("_yz_headers", {}))}
            # The rewritten target's scoped headers are authoritative. Incoming
            # local-player credentials must never reintroduce removed secrets.
            incoming = {k: v for k, v in incoming.items() if k.lower() not in ("authorization", "cookie", "proxy-authorization", "host")}
        else: value = handle.invoke("localProxy", [(flat,)])
        return normalize(value, handle, flat, incoming, method)
