#作者：无聊
"""Versioned source instances, per-source single-flight init and serialized calls.

Local Python imports use a private package, never a permanent sys.path insertion.
This is namespace isolation, NOT a security sandbox for imported Python code.
"""
import builtins
import ast
import hashlib
import importlib
import importlib.abc
import importlib.util
import inspect
import json
import os
import sys
import threading
import types
import tokenize
import io
from base import spider as base_spider
from yingzhou.contract import BridgeError

_METHODS = ("init", "homeContent", "homeVideoContent", "categoryContent", "detailContent",
            "searchContent", "playerContent", "getName", "getDependence", "isVideoFormat",
            "manualVideoCheck", "action", "localProxy", "destroy", "release")
_lock = threading.RLock()
_cache = {}


def _digest(value): return hashlib.sha256(value).hexdigest()
def _module_name(path): return "yz_spider_" + _digest(path.encode())[:20]
def _read_source(path):
    with open(path, "rb") as f: raw = f.read()
    try: return raw.decode(tokenize.detect_encoding(io.BytesIO(raw).readline)[0])
    except (UnicodeError, SyntaxError): return raw.decode("gb18030")


def validate_source(path):
    """Check the complete file without importing it or running source/init code.

    Entry-point hints are advisory: factories, aliases and conditional class
    definitions remain importable; the runtime loader decides executable shape.
    """
    if not os.path.isfile(path):
        raise BridgeError("bad_request", "待检查的源文件不存在")
    with open(path, "rb") as stream:
        raw = stream.read(2 * 1024 * 1024 + 1)
    if not raw:
        raise BridgeError("bad_request", "所选源文件为空")
    if len(raw) > 2 * 1024 * 1024:
        raise BridgeError("bad_request", "单个Python源文件超过2MiB")
    try:
        try:
            text = raw.decode(tokenize.detect_encoding(io.BytesIO(raw).readline)[0])
        except (UnicodeError, SyntaxError):
            text = raw.decode("gb18030")
        tree = ast.parse(text, filename=path)
        compile(tree, path, "exec")
    except (SyntaxError, UnicodeError, ValueError) as exc:
        line = getattr(exc, "lineno", None)
        message = getattr(exc, "msg", str(exc))
        raise BridgeError("bad_request", "源文件语法或编码错误：%s" % message,
                          "第 %s 行" % line if line else "全文检查失败") from exc
    classes = [node for node in ast.walk(tree) if isinstance(node, ast.ClassDef)]
    methods = {node.name for node in ast.walk(tree)
               if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef))}
    spider = next((node for node in classes if node.name == "Spider"), None)
    return {"syntax_valid": True, "bytes": len(raw),
            "sha256": _digest(raw), "lines": len(text.splitlines()),
            "spider_line": spider.lineno if spider else None,
            "entry_hint": "class" if spider else "module" if methods.intersection(_METHODS) else "dynamic",
            "methods_hint": sorted(methods.intersection(_METHODS)),
            "executed": False}


class _LocalLoader(importlib.abc.Loader):
    def __init__(self, path, prefix, root): self.path, self.prefix, self.root = path, prefix, root
    def create_module(self, spec): return None
    def exec_module(self, module):
        module.__dict__["__builtins__"] = _source_builtins(self.prefix, self.root)
        exec(compile(_read_source(self.path), self.path, "exec"), module.__dict__)


class _Finder(importlib.abc.MetaPathFinder):
    def find_spec(self, fullname, path=None, target=None):
        prefix = fullname.split(".")[0]
        root_module = sys.modules.get(prefix)
        root = getattr(root_module, "_yz_root", None)
        if not root or not fullname.startswith(prefix + "."): return None
        rel = fullname[len(prefix) + 1:].split(".")
        full = os.path.join(root, *rel)
        package = os.path.isfile(os.path.join(full, "__init__.py"))
        source = os.path.join(full, "__init__.py") if package else full + ".py"
        if not os.path.isfile(source): return None
        return importlib.util.spec_from_file_location(fullname, source,
            loader=_LocalLoader(source, prefix, root),
            submodule_search_locations=[full] if package else None)


_FINDER = _Finder()
sys.meta_path.insert(0, _FINDER)


def _source_builtins(prefix, root):
    original = builtins.__import__
    def local_import(name, globals=None, locals=None, fromlist=(), level=0):
        first = name.split(".")[0]
        if level == 0 and first not in ("base", "yingzhou") and (
                os.path.isfile(os.path.join(root, first + ".py")) or
                os.path.isfile(os.path.join(root, first, "__init__.py"))):
            qualified = prefix + "." + name
            imported = importlib.import_module(qualified)
            if fromlist:
                for part in fromlist:
                    if part != "*" and not hasattr(imported, part) and hasattr(imported, "__path__"):
                        importlib.import_module(qualified + "." + part)
                return imported
            return sys.modules[prefix + "." + first]
        return original(name, globals, locals, fromlist, level)
    out = dict(vars(builtins)); out["__import__"] = local_import
    return out


def _cleanup(prefix):
    for name in list(sys.modules):
        if name == prefix or name.startswith(prefix + "."): sys.modules.pop(name, None)
    importlib.invalidate_caches()


class Handle:
    def __init__(self, module, path, instance, ctx, prefix, identity):
        self.module, self.path, self.instance = module, path, instance
        self.host, self.prefix, self.identity = ctx, prefix, identity
        self.lock, self.closed = threading.RLock(), False
    def function(self, name):
        obj = self.instance if self.instance is not None else self.module
        fn = getattr(obj, name, None)
        if not callable(fn): fn = getattr(self.module, name, None)
        return fn if callable(fn) else None
    def has(self, name): return self.function(name) is not None
    def invoke(self, name, candidates):
        with self.lock, base_spider.use_host(self.host):
            if self.closed: raise BridgeError("spider_error", "源实例已释放，请重新加载")
            fn = self.function(name)
            if fn is None: raise BridgeError("unsupported", "源未实现 %s" % name)
            try: signature = inspect.signature(fn)
            except (ValueError, TypeError): signature = None
            last = ""
            for candidate in candidates:
                args, kwargs = (candidate.get("args", ()), candidate.get("kwargs", {})) if isinstance(candidate, dict) else (candidate, {})
                if signature is not None:
                    try: signature.bind(*args, **kwargs)
                    except TypeError as e: last = str(e); continue
                return fn(*args, **kwargs)  # NEVER catch a function-body TypeError
            raise BridgeError("spider_error", "%s 参数不兼容: %s" % (name, last))
    def call(self, name, *args, **kwargs): return self.invoke(name, [{"args": args, "kwargs": kwargs}])
    def optional(self, name): return self.invoke(name, [()]) if self.has(name) else None
    def info(self):
        with self.lock:
            obj = self.instance if self.instance is not None else self.module
            name = getattr(obj, "name", "")
            if not name and self.has("getName"): name = self.optional("getName")
            out = {"path": self.path, "name": str(name or os.path.basename(self.path)),
                   "sourceKey": self.host.source_key, "generation": self.identity,
                   "style": "class" if self.instance is not None else "module",
                   "methods": [m for m in _METHODS if self.has(m)]}
            for field in ("manifest", "list_filters", "content_types", "content_type"):
                val = getattr(obj, field, getattr(self.module, field, None))
                if val is not None: out[field] = val
            return out
    def close(self):
        with self.lock, base_spider.use_host(self.host):
            if self.closed: return
            try:
                # A concrete destroy takes precedence; inherited base destroy must not mask release.
                obj = self.instance if self.instance is not None else self.module
                destroy = self.function("destroy")
                inherited = self.instance is not None and getattr(type(obj), "destroy", None) is base_spider.Spider.destroy
                fn = self.function("release") if inherited or not destroy else destroy
                if fn: fn()
                if inherited and destroy: destroy()
            finally:
                self.closed = True
                try:
                    session = getattr(self.instance, "session", None)
                    if session is not None and callable(getattr(session, "close", None)): session.close()
                finally:
                    _cleanup(self.prefix)


class _Slot:
    def __init__(self):
        self.lock, self.handle, self.retired = threading.RLock(), None, False


def _fingerprint(path, prefix=None):
    """Hash the source's import closure, never unrelated sibling source files."""
    root, pending, content = os.path.dirname(path), [path], {}

    def enqueue(parts):
        if not parts or parts[0] in ("base", "yingzhou") or any(p in ("", ".", "..") for p in parts):
            return
        for end in range(1, len(parts) + 1):
            folder = os.path.join(root, *parts[:end])
            for candidate in (os.path.join(folder, "__init__.py"), folder + ".py"):
                if os.path.isfile(candidate): pending.append(candidate)

    # Include modules actually imported through dynamic names on the previous
    # generation as well as names discoverable without executing source code.
    if prefix:
        for name, module in list(sys.modules.items()):
            full = getattr(module, "__file__", None) if name.startswith(prefix + ".") else None
            if full and full.endswith(".py") and os.path.isfile(full): pending.append(full)
    size = 0
    while pending:
        full = os.path.realpath(pending.pop())
        if os.path.commonpath((full, root)) != root:
            raise BridgeError("bad_request", "Python本地依赖路径越出源目录")
        if full in content: continue
        with open(full, "rb") as f: raw = f.read(2 * 1024 * 1024 + 1)
        if len(raw) > 2 * 1024 * 1024:
            raise BridgeError("bad_request", "单个Python源文件超过2MiB")
        size += len(raw)
        if len(content) >= 512 or size > 8 * 1024 * 1024:
            raise BridgeError("bad_request", "当前源及其实际Python依赖超过加载上限")
        content[full] = raw
        text = _read_source(full)
        try: tree = ast.parse(text, filename=full)
        except SyntaxError as e:
            raise BridgeError("spider_error", "源文件语法错误: %s" % e.msg, "第 %s 行" % e.lineno) from e
        relative = os.path.relpath(os.path.dirname(full), root)
        package = [] if relative == "." else relative.split(os.sep)
        for node in ast.walk(tree):
            if isinstance(node, ast.Import):
                for alias in node.names: enqueue(alias.name.split("."))
            elif isinstance(node, ast.ImportFrom):
                if node.level:
                    if node.level > len(package) + 1: continue
                    parent = package[:len(package) - node.level + 1]
                else: parent = []
                parent = parent + (node.module.split(".") if node.module else [])
                enqueue(parent)
                for alias in node.names:
                    if alias.name != "*": enqueue(parent + alias.name.split("."))
            elif isinstance(node, ast.Call) and node.args and isinstance(node.args[0], ast.Constant):
                value = node.args[0].value
                fn = node.func
                dynamic = isinstance(fn, ast.Name) and fn.id == "__import__"
                dynamic |= isinstance(fn, ast.Attribute) and fn.attr == "import_module"
                if dynamic and isinstance(value, str) and value and not value.startswith("."):
                    enqueue(value.split("."))
    h = hashlib.sha256()
    for full in sorted(content):
        h.update(os.path.relpath(full, root).encode()); h.update(b"\0"); h.update(content[full])
    return h.hexdigest()


def _find_spider(module):
    explicit = getattr(module, "Spider", None)
    if isinstance(explicit, type) and explicit.__module__ == module.__name__: return explicit
    for obj in vars(module).values():
        if isinstance(obj, type) and obj.__module__ == module.__name__ and (
                issubclass(obj, base_spider.Spider) or hasattr(obj, "homeContent") or hasattr(obj, "searchContent")):
            return obj
    return None


def _build(path, extend, source_key, identity, cache_dir, log_fn, verify_tls):
    prefix = _module_name(path + "\0" + source_key + "\0" + identity)
    root = os.path.dirname(path)
    pkg = types.ModuleType(prefix); pkg.__path__ = [root]; pkg._yz_root = root
    pkg.__package__ = prefix
    sys.modules[prefix] = pkg
    ctx = base_spider.HostContext(cache_dir=cache_dir or base_spider.host().cache_dir,
        log_fn=log_fn, verify_tls=verify_tls, source_key=source_key,
        namespace=path + "\0" + source_key + "\0" + _digest(extend.encode()))
    handle = None
    try:
        name = prefix + ".__source__"
        spec = importlib.util.spec_from_file_location(name, path, loader=_LocalLoader(path, prefix, root))
        module = importlib.util.module_from_spec(spec); sys.modules[name] = module
        with base_spider.use_host(ctx):
            spec.loader.exec_module(module)
            cls = _find_spider(module)
            instance = cls() if cls else None
            obj = instance if instance is not None else module
            for key, value in (("_site_key", source_key), ("sourceKey", source_key), ("_yz_host", ctx)):
                setattr(obj, key, value)
            # Sources commonly use host for their website URL. Keep that field
            # intact; expose the old alias only when the source has none.
            if not hasattr(obj, "host"):
                setattr(obj, "host", ctx)
            if instance is None:
                adapter = base_spider.Spider()
                for method in ("fetch", "post", "getProxyUrl", "getProxy", "getCache", "setCache", "delCache", "log"):
                    module.__dict__.setdefault(method, getattr(adapter, method))
            handle = Handle(module, path, instance, ctx, prefix, identity)
            if handle.has("init"): handle.invoke("init", [(extend,), ()])
        return handle
    except SyntaxError as e:
        _cleanup(prefix)
        raise BridgeError("spider_error", "源文件语法错误: %s" % e.msg, "第 %s 行" % e.lineno) from e
    except Exception:
        if handle:
            try: handle.close()
            except Exception: pass
        _cleanup(prefix)
        raise


def load(path, extend="", cache_dir=None, log_fn=None, verify_tls=True, source_key=None, **kwargs):
    path = os.path.realpath(path)
    if not os.path.isfile(path): raise BridgeError("bad_request", "源文件不存在: %s" % path)
    if not isinstance(extend, str): raise BridgeError("bad_request", "extend 必须是字符串")
    source_key = source_key or path
    if not isinstance(source_key, str): raise BridgeError("bad_request", "sourceKey 必须是字符串")
    slot_key = (path, source_key)
    while True:
        with _lock: slot = _cache.setdefault(slot_key, _Slot())
        with slot.lock:
            if slot.retired: continue
            identity = _digest(json.dumps([_fingerprint(path, slot.handle.prefix if slot.handle else None), extend, cache_dir,
                bool(verify_tls), id(log_fn) if log_fn else None], ensure_ascii=False).encode())
            if slot.handle and slot.handle.identity == identity and not slot.handle.closed: return slot.handle
            old = slot.handle
            slot.handle = None
            if old: old.close()
            try:
                slot.handle = _build(path, extend, source_key, identity, cache_dir, log_fn, verify_tls)
                return slot.handle
            except Exception:
                # Keep the slot lock for subsequent retry; no partially initialized module survives.
                raise


def lookup(source_key):
    if not isinstance(source_key, str) or not source_key:
        raise BridgeError("bad_request", "proxy 必须提供 sourceKey")
    with _lock: slots = [(p, s) for (p, k), s in _cache.items() if k == source_key]
    handles = []
    for _, slot in slots:
        with slot.lock:
            if not slot.retired and slot.handle and not slot.handle.closed: handles.append(slot.handle)
    if len(handles) != 1:
        raise BridgeError("bad_request", "sourceKey 未加载或不唯一")
    return handles[0]


def evict(path=None, source_key=None):
    path = os.path.realpath(path) if path else None
    with _lock:
        selected = [(key, slot) for key, slot in _cache.items()
                    if (path is None or key[0] == path) and (source_key is None or key[1] == source_key)]
    failures = []
    for key, slot in selected:
        with slot.lock:
            slot.retired = True
            if slot.handle:
                try: slot.handle.close()
                except Exception as e: failures.append(type(e).__name__)
                slot.handle = None
            with _lock:
                if _cache.get(key) is slot: _cache.pop(key)
    if failures: raise BridgeError("spider_error", "destroy/release 失败", ",".join(failures))


def info(path, extend="", **kwargs): return load(path, extend=extend, **kwargs).info()

def list_sources(directory):
    out = []
    if not os.path.isdir(directory): return out
    for name in sorted(os.listdir(directory)):
        full = os.path.join(directory, name)
        if name.endswith(".py") and os.path.isfile(full):
            out.append({"name": name, "path": full, "size": os.path.getsize(full), "mtime": int(os.path.getmtime(full))})
    return out


def copy_source(src_path, dest_dir, new_name=None):
    if not os.path.isfile(src_path): raise BridgeError("bad_request", "待导入文件不存在: %s" % src_path)
    name = new_name or os.path.basename(src_path)
    if not isinstance(name, str) or name in (".", "..") or os.path.basename(name) != name or not name.endswith(".py"):
        raise BridgeError("bad_request", "源名必须为无路径的 .py 文件名")
    os.makedirs(dest_dir, exist_ok=True)
    target = os.path.join(dest_dir, name)
    with open(src_path, "rb") as f: data = f.read()
    evict(target)
    fd, temporary = __import__("tempfile").mkstemp(dir=dest_dir)
    try:
        with os.fdopen(fd, "wb") as f: f.write(data)
        os.replace(temporary, target)
    finally:
        if os.path.exists(temporary): os.unlink(temporary)
    return {"path": target, "size": len(data), "name": name}
