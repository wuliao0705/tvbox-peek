#作者：无聊
"""Standard-library TVBox transport. String URL -> Response; legacy dict -> text."""
import contextlib
import contextvars
import hashlib
import json
import os
import ssl
import tempfile
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from collections.abc import MutableMapping

DEFAULT_UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
MAX_BODY = 16 * 1024 * 1024
_GATEWAY = {"url": ""}
_CURRENT = contextvars.ContextVar("yingzhou_host", default=None)


class ProxyNotSupported(NotImplementedError):
    pass


class Headers(MutableMapping):
    """Case insensitive header map, preserving original spelling."""
    def __init__(self, values=None):
        self._data = {}
        for k, v in (values or {}).items():
            self[k] = v
    def __getitem__(self, k): return self._data[k.lower()][1]
    def __setitem__(self, k, v): self._data[str(k).lower()] = (str(k), str(v))
    def __delitem__(self, k): del self._data[k.lower()]
    def __iter__(self): return (v[0] for v in self._data.values())
    def __len__(self): return len(self._data)


class Cookies(dict):
    def get_dict(self): return dict(self)


class Response:
    def __init__(self, content=b"", status=200, headers=None, url="", reason="", request_headers=None):
        self.content = bytes(content)
        # None means unavailable; {} means known-empty. Never truthiness-fallback.
        self.request_headers = None if request_headers is None else Headers(request_headers)
        self.status_code = int(status)
        self.headers = Headers(headers)
        self.url, self.reason = url, str(reason)
        self.encoding = None
        self.cookies = Cookies()
        from http.cookies import SimpleCookie
        parsed = SimpleCookie()
        try: parsed.load(self.headers.get("Set-Cookie", ""))
        except Exception: pass
        self.cookies.update({k: v.value for k, v in parsed.items()})
        self.closed = False
    @property
    def status(self): return self.status_code
    @property
    def ok(self): return self.status_code < 400
    @property
    def text(self):
        encoding = self.encoding
        if not encoding:
            import re
            match = re.search(r"charset\s*=\s*[\"']?([^;\s\"']+)", self.headers.get("Content-Type", ""), re.I)
            encoding = match.group(1) if match else None
        for enc in ([encoding] if encoding else ["utf-8-sig", "gb18030", "latin-1"]):
            try: return self.content.decode(enc)
            except (UnicodeError, LookupError): continue
        return self.content.decode("utf-8", "replace")
    def json(self, **kwargs): return json.loads(self.text, **kwargs)
    def raise_for_status(self):
        if self.status_code >= 400:
            raise urllib.error.HTTPError(self.url, self.status_code, self.reason, self.headers, None)
    def iter_content(self, chunk_size=8192):
        if chunk_size <= 0: raise ValueError("chunk_size must be positive")
        for pos in range(0, len(self.content), chunk_size): yield self.content[pos:pos + chunk_size]
    def close(self): self.closed = True
    def __enter__(self): return self
    def __exit__(self, *args): self.close()
    def __bool__(self): return self.ok


def configure_gateway(port=None, base_url=None):
    if base_url is None:
        if isinstance(port, bool) or not isinstance(port, int) or not 1 <= port <= 65535:
            raise ValueError("proxyPort must be 1..65535")
        base_url = "http://127.0.0.1:%d/proxy" % port
    u = urllib.parse.urlsplit(base_url)
    if u.scheme != "http" or u.hostname not in ("127.0.0.1", "localhost", "::1") or not u.port or u.username or u.password or u.fragment:
        raise ValueError("proxyBaseUrl must be a loopback HTTP URL with explicit port")
    _GATEWAY["url"] = base_url
    return base_url


class HostContext:
    def __init__(self, cache_dir=None, log_fn=None, verify_tls=True, source_key="", namespace=""):
        self.cache_dir = cache_dir or os.path.join(tempfile.gettempdir(), "yingzhou_cache")
        self.log_fn, self.verify_tls = log_fn, verify_tls
        self.source_key, self.namespace = source_key, namespace
        self.cache_lock = threading.RLock()
        os.makedirs(self.cache_dir, exist_ok=True)
    def log(self, *args):
        msg = " ".join(str(a) for a in args)
        if self.log_fn:
            try: self.log_fn(msg); return
            except Exception: pass
        print("[yingzhou]", msg)
    def proxy_url(self, url=None, **params):
        base = _GATEWAY["url"]
        if not base or not self.source_key:
            raise ProxyNotSupported("localProxy 网关未配置或缺 sourceKey")
        parts = urllib.parse.urlsplit(base)
        query = dict(urllib.parse.parse_qsl(parts.query, keep_blank_values=True))
        query.update(params)
        if url is not None: query["url"] = url
        query.update({"do": "py", "sourceKey": self.source_key})
        return urllib.parse.urlunsplit(parts._replace(query=urllib.parse.urlencode(query))) + "&"


_HOST = HostContext()
def set_host(ctx):
    global _HOST
    _HOST = ctx

def host(): return _CURRENT.get() or _HOST

@contextlib.contextmanager
def use_host(ctx):
    token = _CURRENT.set(ctx)
    try: yield
    finally: _CURRENT.reset(token)


def origin(url):
    p = urllib.parse.urlsplit(url)
    scheme = p.scheme.lower()
    return scheme, (p.hostname or "").lower(), p.port or (443 if scheme == "https" else 80)


SENSITIVE_HEADERS = frozenset(("authorization", "cookie", "proxy-authorization", "host"))


class _RequestMetadata(urllib.request.BaseHandler):
    # Run after the stdlib HTTP handler has populated wire headers, including Host.
    handler_order = 1000
    def __init__(self): self.headers = None
    def http_request(self, req):
        self.headers = Headers(dict(req.header_items()))
        return req
    https_request = http_request


class _Redirect(urllib.request.HTTPRedirectHandler):
    max_redirections = 5
    def __init__(self, allow): self.allow = allow
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        if not self.allow: return None
        if urllib.parse.urlsplit(newurl).scheme not in ("http", "https"):
            raise ValueError("redirect protocol not allowed")
        nxt = super().redirect_request(req, fp, code, msg, headers, newurl)
        if nxt and origin(req.full_url) != origin(newurl):
            for k in list(nxt.headers) + list(nxt.unredirected_hdrs):
                if k.lower() in SENSITIVE_HEADERS:
                    nxt.remove_header(k)
        return nxt


def request(url, method="GET", params=None, data=None, headers=None, cookies=None,
            timeout=5, verify=True, allow_redirects=True, json_data=None, max_bytes=MAX_BODY, **kwargs):
    """Bounded buffered request; timeout seconds (tuple -> max), no implicit retry."""
    if kwargs:
        unsupported = set(kwargs) - {"stream", "proxies"}
        if unsupported or kwargs.get("proxies"):
            raise NotImplementedError("unsupported request options: %s" % sorted(kwargs))
    if not isinstance(url, str) or urllib.parse.urlsplit(url).scheme not in ("http", "https"):
        raise ValueError("HTTP(S) URL required")
    if params:
        query = urllib.parse.urlencode(params, doseq=True) if not isinstance(params, str) else params.lstrip("?")
        parts = urllib.parse.urlsplit(url)
        url = urllib.parse.urlunsplit(parts._replace(query=parts.query + ("&" if parts.query else "") + query))
    hdr = Headers(headers)
    hdr.setdefault("User-Agent", DEFAULT_UA)
    if cookies:
        hdr["Cookie"] = "; ".join("%s=%s" % x for x in cookies.items()) if isinstance(cookies, dict) else str(cookies)
    if json_data is not None:
        data = json.dumps(json_data, ensure_ascii=False).encode("utf-8")
        hdr.setdefault("Content-Type", "application/json")
    elif isinstance(data, dict) or isinstance(data, (list, tuple)):
        data = urllib.parse.urlencode(data, doseq=True).encode("utf-8")
        hdr.setdefault("Content-Type", "application/x-www-form-urlencoded")
    elif isinstance(data, str): data = data.encode("utf-8")
    if isinstance(timeout, (list, tuple)): timeout = max(float(v) for v in timeout)
    timeout = float(timeout)
    if timeout <= 0 or timeout > 120: raise ValueError("timeout must be >0 and <=120 seconds")
    max_bytes = int(max_bytes)
    if not 0 < max_bytes <= MAX_BODY: raise ValueError("max_bytes out of bounds")
    ctx = ssl.create_default_context(cafile=verify if isinstance(verify, str) else None)
    if verify is False: ctx.check_hostname = False; ctx.verify_mode = ssl.CERT_NONE
    metadata = _RequestMetadata()
    opener = urllib.request.build_opener(_Redirect(allow_redirects), urllib.request.HTTPSHandler(context=ctx), metadata)
    req = urllib.request.Request(url, data=data, headers=dict(hdr), method=str(method).upper())
    try: resp = opener.open(req, timeout=timeout)
    except urllib.error.HTTPError as e: resp = e  # requests-compatible status response
    with resp:
        raw = resp.read(max_bytes + 1)
        if len(raw) > max_bytes: raise ValueError("response exceeds %d bytes" % max_bytes)
        decoded_headers = dict(resp.headers)
        encoding = resp.headers.get("Content-Encoding", "").lower()
        if encoding in ("gzip", "deflate") and raw:
            import zlib
            inflater = zlib.decompressobj(31 if encoding == "gzip" else zlib.MAX_WBITS)
            raw = inflater.decompress(raw, max_bytes + 1)
            if len(raw) > max_bytes or inflater.unconsumed_tail:
                raise ValueError("decoded response exceeds size limit")
            raw += inflater.flush(max_bytes + 1 - len(raw))
            if len(raw) > max_bytes: raise ValueError("decoded response exceeds size limit")
            decoded_headers = {k: v for k, v in decoded_headers.items() if k.lower() not in ("content-encoding", "content-length")}
            decoded_headers["Content-Length"] = str(len(raw))
        return Response(raw, resp.code, decoded_headers, resp.geturl(), getattr(resp, "reason", ""),
                        request_headers=metadata.headers)


class Spider:
    def __init__(self):
        self.extend, self.homepage, self.session = "", "", None
        self._yz_host = host()
        if not hasattr(self, "host"):
            self.host = self._yz_host
    def _host_context(self):
        ctx = getattr(self, "_yz_host", None)
        if isinstance(ctx, HostContext): return ctx
        alias = getattr(self, "host", None)
        return alias if isinstance(alias, HostContext) else host()
    def fetch(self, url, params=None, cookies=None, headers=None, timeout=None, **kwargs):
        legacy = isinstance(url, dict)
        if legacy:
            cfg = dict(url)
            url = cfg.get("url") or cfg.get("api")
            headers = headers or cfg.get("headers")
            data = cfg.get("data")
            kwargs.setdefault("data", data)
            kwargs.setdefault("method", cfg.get("method") or ("POST" if data is not None else "GET"))
            # Old fetch(dict, cookies, timeout) positional convention.
            if params is not None:
                if cookies is not None and isinstance(cookies, (int, float)): timeout = cookies
                cookies = params
            timeout = float(timeout if timeout is not None else cfg.get("timeout", 5000)) / 1000
            params = cfg.get("params")
        kwargs.setdefault("verify", self._host_context().verify_tls)
        method = kwargs.pop("method", "GET")
        json_data = kwargs.pop("json", None)
        result = request(url, method, params=params, headers=headers, cookies=cookies,
                         timeout=5 if timeout is None else timeout, json_data=json_data, **kwargs)
        if legacy: result.raise_for_status(); return result.text
        return result
    def post(self, url, params=None, headers=None, cookies=None, timeout=5, **kwargs):
        data = kwargs.pop("data", params)
        return self.fetch(url, cookies=cookies, headers=headers, timeout=timeout,
                          method="POST", data=data, **kwargs)
    def _request(self, url, method="GET", data=None, headers=None, cookies="", timeout=5000):
        return self.fetch({"url": url, "method": method, "data": data, "headers": headers}, cookies=cookies, timeout=timeout)
    def getProxyUrl(self, url=None, **kwargs): return self._host_context().proxy_url(url, **kwargs)
    def getProxy(self, url=None, **kwargs): return self.getProxyUrl(url, **kwargs)
    def localProxy(self, param): raise ProxyNotSupported("源未实现 localProxy")
    def _cache_path(self, key):
        ns = hashlib.sha256(self._host_context().namespace.encode()).hexdigest()[:20]
        directory = os.path.join(self._host_context().cache_dir, ns)
        os.makedirs(directory, exist_ok=True)
        return os.path.join(directory, hashlib.sha256(str(key).encode()).hexdigest() + ".cache")
    def getCache(self, key):
        path = self._cache_path(key)
        with self._host_context().cache_lock:
            try:
                with open(path, encoding="utf-8") as f: data = json.load(f)
                if data["expire"] < time.time(): os.unlink(path); return ""
                os.utime(path, None)
                return data.get("value", "")
            except (OSError, ValueError, KeyError, TypeError): return ""
    def setCache(self, key, value, expire=0):
        path = self._cache_path(key)
        value = value if isinstance(value, str) else json.dumps(value, ensure_ascii=False)
        if len(value.encode()) > 1024 * 1024: return False
        payload = {"value": value, "expire": time.time() + min(float(expire or 604800), 604800)}
        with self._host_context().cache_lock:
            tmp = None
            try:
                fd, tmp = tempfile.mkstemp(dir=os.path.dirname(path))
                with os.fdopen(fd, "w", encoding="utf-8") as f: json.dump(payload, f, ensure_ascii=False)
                os.replace(tmp, path)
                entries = []
                for name in os.listdir(os.path.dirname(path)):
                    p = os.path.join(os.path.dirname(path), name)
                    if name.endswith(".cache"): entries.append((os.stat(p).st_mtime_ns, p, os.path.getsize(p)))
                entries.sort()
                size = sum(e[2] for e in entries)
                while len(entries) > 256 or size > 8 * 1024 * 1024:
                    _, p, n = entries.pop(0); os.unlink(p); size -= n
                return True
            except OSError: return False
            finally:
                if tmp and os.path.exists(tmp): os.unlink(tmp)
    def delCache(self, key):
        with self._host_context().cache_lock:
            try: os.unlink(self._cache_path(key)); return True
            except FileNotFoundError: return False
    def getName(self): return getattr(self, "name", self.__class__.__name__)
    def getDependence(self): return []
    def isVideoFormat(self, url): return urllib.parse.urlsplit(url or "").path.lower().endswith((".m3u8", ".mp4", ".mkv", ".flv", ".ts", ".mpd"))
    def manualVideoCheck(self): return False
    def action(self, action): return ""
    def destroy(self):
        session = getattr(self, "session", None)
        if session is not None and callable(getattr(session, "close", None)):
            try: session.close()
            finally: self.session = None
    def init(self, extend=""): self.extend = extend or ""
    def log(self, *args): self._host_context().log(*args)
    def check(self, *args, **kwargs): return True


# Compatibility alias used by sources importing BaseSpider explicitly.
BaseSpider = Spider


def _safe_name(key): return hashlib.sha256(str(key).encode()).hexdigest()
