"""映舟：Legado 声明式子集。不加载脚本、登录态、插件或外部资源。"""
import base64
import hashlib
import http.client
import ipaddress
import json
import re
import socket
import ssl
import time
from collections import deque
from urllib.parse import quote, unquote, urljoin, urlsplit

import requests
from bs4 import BeautifulSoup, Comment, Tag


class _Error(ValueError):
    """Only constant, user-facing messages may leave dispatch."""


_JS = re.compile(r'@js\b|<\s*/?js\b|\b(?:javascript|js)\s*:|\bjava\.|=>|\bfunction\s*\(|\beval\s*\(', re.I)
_VAR = re.compile(r'{{\s*([^{}]+?)\s*}}')
_PRIVATE = re.compile(r'''(?ix)
    (?:^|[^a-z0-9])(?:[a-z0-9_-]{0,64}token|cookie|jwt|authorization|auth|api[_-]?key|secret|
    (?:js|php)?session[_-]?id|session|phpsessid|sid|password|passwd|pwd|username|account|signature|credential)["'\s]*[:=/]
    |\bbearer\s+|\beyJ[\w-]+\.[\w-]+\.[\w-]*
    |(?:^|/)(?:login|signin|logout|oauth2?|register|passport|auth|account)(?:\W|$)''')
_UNSAFE = '仅支持无凭证的公开 HTTP(S) 书源'
_DYNAMIC = '该书源包含动态 JS 或不支持的表达式，仅支持声明式规则'
_MAX = 2 * 1024 * 1024


def _static(x, depth=0):
    if depth > 16:
        raise _Error('书源规则层级过深')
    if isinstance(x, dict):
        for k, v in x.items():
            if v and k.lower() in ('js', 'jslib', 'logincheckjs', 'webjs', 'webview', 'sourcejs', 'imagejs'):
                raise _Error(_DYNAMIC)
            if v and k.lower() in ('loginurl', 'loginui', 'authorization', 'cookie', 'password', 'jwt', 'token'):
                raise _Error(_UNSAFE)
            _static(v, depth + 1)
    elif isinstance(x, list):
        for v in x:
            _static(v, depth + 1)
    elif isinstance(x, str):
        if _JS.search(x) or re.search(r'"(?:webView|webJs|js)"\s*:\s*(?!false|null|"")\S', x, re.I):
            raise _Error(_DYNAMIC)
        for var in _VAR.findall(x):
            if not re.fullmatch(r'(?:[\w.-]+|\$[.\[\]\w*\'"-]*)', var):
                raise _Error(_DYNAMIC)


def _public(ip):
    a = ipaddress.ip_address(ip)
    if (not a.is_global or a.is_multicast or a.is_reserved or a.is_link_local or a.is_loopback
            or (a.version == 6 and (a.ipv4_mapped or a.sixtofour or a.teredo or int(a) >> 125 != 1))):
        raise _Error(_UNSAFE)


def _anonymous(text):
    for _ in range(3):
        if _PRIVATE.search(text) or re.search('[\x00-\x1f\x7f]', text):
            raise _Error(_UNSAFE)
        text = unquote(text.replace('+', ' '))


def _url(base, value):
    value = value.strip()
    if not value or len(value) > 4096 or value.startswith(('#', '///')) or '\\' in value:
        raise _Error(_UNSAFE)
    _anonymous(value)
    p = urlsplit(urljoin(base, value))
    if (p.scheme not in ('http', 'https') or not p.hostname or '@' in p.netloc
            or '%' in p.netloc or p.port not in (None, 443 if p.scheme == 'https' else 80)):
        raise _Error(_UNSAFE)
    host = p.hostname.encode('idna').decode().lower().rstrip('.')
    try:
        literal = ipaddress.ip_address(host)
    except ValueError:
        if (len(host) > 253 or '.' not in host or not re.fullmatch('[a-z0-9.-]+', host)
                or any(not s or s.startswith('-') or s.endswith('-') for s in host.split('.'))
                or re.fullmatch(r'(?:0x[\da-f]+|\d+)', host.split('.')[-1])
                or host.endswith(('.localhost', '.local', '.internal', '.lan', '.home', '.arpa', '.onion'))):
            raise _Error(_UNSAFE)
    else:
        _public(literal)
        if literal.version == 6:
            host = '[' + host + ']'
    target = p._replace(netloc=host, fragment='').geturl()
    _anonymous(target)
    return quote(target, safe=":/?&=+$,;@~!*'()[]%-._")


def _charset(s):
    return {'utf8': 'utf-8-sig', 'gb2312': 'gb18030', 'gbk': 'gb18030',
            'gb18030': 'gb18030', 'big5': 'big5'}.get(str(s).lower().replace('-', ''))


def _decode(data, header, hint):
    m = re.search(r'''charset\s*=\s*["']?([\w-]+)''', header + ' ' + data[:2048].decode('ascii', 'ignore'), re.I)
    enc = (m and _charset(m[1])) or hint
    try:
        return data.decode(enc or 'utf-8-sig')
    except UnicodeDecodeError:
        return data.decode('gb18030' if not enc else 'utf-8-sig', 'replace')


class _Client:
    """One dispatch only. Resolve all records, connect to a checked sockaddr, retain SNI."""
    def __init__(self):
        self.end = time.monotonic() + 30
        self.left = 10 * 1024 * 1024
        self.calls = 20
        self.hosts = {}

    def timeout(self):
        left = self.end - time.monotonic()
        if left <= 0:
            raise _Error('公开阅读请求超时')
        return min(left, 7)

    def address(self, p):
        port = 443 if p.scheme == 'https' else 80
        key = p.hostname, port
        if key not in self.hosts:
            self.timeout()
            if len(self.hosts) >= 24:
                raise _Error('书源涉及过多不同站点')
            records = socket.getaddrinfo(*key, type=socket.SOCK_STREAM)
            if not records:
                raise _Error('书源域名无法解析')
            for *_, addr in records:
                _public(addr[0])
            self.hosts[key] = records[0]
        return self.hosts[key]

    def media(self, base, value):
        url = _url(base, value)
        self.address(urlsplit(url))
        return url

    def _exchange(self, p, address, body, mime):
        family, kind, proto, _, addr = address
        connection = http.client.HTTPConnection(p.hostname, addr[1], timeout=self.timeout())
        try:
            sock = socket.socket(family, kind, proto)
            connection.sock = sock
            sock.settimeout(self.timeout())
            sock.connect(addr)
            if p.scheme == 'https':
                context = ssl.create_default_context(cafile=requests.certs.where())
                connection.sock = context.wrap_socket(sock, server_hostname=p.hostname)
            headers = {'User-Agent': 'Mozilla/5.0 Yingzhou/0.8', 'Accept-Encoding': 'identity',
                       'Connection': 'close'}
            if body is not None:
                headers['Content-Type'] = mime
            connection.request('GET' if body is None else 'POST',
                               (p.path or '/') + ('?' + p.query if p.query else ''), body, headers)
            with connection.getresponse() as r:
                if r.status in (301, 302, 303, 307, 308):
                    return r.status, r.getheader('Location', ''), b''
                if r.status != 200:
                    raise _Error('站点暂不可用或未提供公开阅读')
                cap = min(_MAX, self.left)
                if int(r.getheader('Content-Length', '0')) > cap:
                    raise _Error('公开页面超过读取上限')
                if r.getheader('Content-Encoding', 'identity').lower() != 'identity':
                    raise _Error('不支持此页面压缩方式')
                data = bytearray()
                while True:
                    self.timeout()
                    chunk = r.read1(32768)
                    if not chunk:
                        return 200, r.getheader('Content-Type', ''), data
                    if len(data) + len(chunk) > cap:
                        raise _Error('公开页面超过读取上限')
                    data.extend(chunk)
        finally:
            connection.close()

    def load(self, url, body=None, mime='', charset=None, stop_urls=()):
        for _ in range(5):
            url = _url('', url)
            if url in stop_urls:
                return url, None
            self.calls -= 1
            if self.calls < 0:
                raise _Error('书源请求次数超出限制')
            url = _url('', url)
            p = urlsplit(url)
            code, field, data = self._exchange(p, self.address(p), body, mime)
            if code == 200:
                self.left -= len(data)
                return url, _document(_decode(data, field, charset))
            nxt = _url(url, field)
            if code in (301, 302, 303):
                body = None
            if (body is not None and urlsplit(nxt).netloc != p.netloc) or (
                    p.scheme == 'https' and not nxt.startswith('https:')):
                raise _Error(_UNSAFE)
            url = nxt
        raise _Error('公开页面重定向过多')


def _request(base, template, params):
    url, *tail = re.split(r',\s*(?={\s*")', template, maxsplit=1)
    opts = json.loads(tail[0]) if tail else {}
    _static(opts)
    if set(opts) - {'charset', 'method', 'body', 'headers', 'retry', 'webView', 'type'}:
        raise _Error('书源包含暂不支持的请求配置')
    enc = _charset(opts.get('charset'))
    codec = 'gb18030' if enc == 'gb18030' else 'utf-8'

    def fill(match):
        key = match[1].removeprefix('filters.')
        if key not in params:
            raise _Error(_DYNAMIC)
        return quote(str(params[key]), safe='', encoding=codec)

    url = _url(base, _VAR.sub(fill, url))
    method = opts.get('method', 'GET').upper()
    if method == 'GET':
        return url, None, '', enc
    if method != 'POST':
        raise _Error('仅支持 GET 与 POST 查询')
    raw = opts.get('body', '')
    if not isinstance(raw, str) or len(raw) > 16384:
        raise _Error('书源表单格式不支持')
    body = _VAR.sub(fill, raw)
    _anonymous(body)
    return url, body.encode(codec), 'application/x-www-form-urlencoded', enc


# Pages are data only. HTML parsing does not follow links, load entities or run scripts.
def _html(text):
    doc = BeautifulSoup(text, 'lxml')
    for tag in doc.select('script,style,noscript,iframe,object,template'):
        tag.decompose()
    return doc


def _document(text):
    text = text.strip()
    if text.startswith(('{', '[')):
        try:
            return json.loads(text)
        except ValueError:
            pass
    return _html(text)


def _plain(s):
    if re.search(r'</?[a-zA-Z][^>]*>', s):
        s = _text(_html(s))
    return '\n'.join(x.strip() for x in s.splitlines() if x.strip())


def _text(tag):
    out = []
    for node in tag.descendants:
        if isinstance(node, Tag):
            if node.name in ('p', 'br', 'div', 'li', 'h1', 'h2', 'section'):
                out.append('\n')
        elif not isinstance(node, Comment):
            out.append(str(node))
    return ''.join(out).strip()


def _pick(rows, pos):
    if ':' in pos:
        return rows[slice(*(int(x) if x else None for x in pos.split(':')))]
    i = int(pos)
    return [rows[i]] if -len(rows) <= i < len(rows) else []


def _jsonpath(root, path):
    if not path.startswith('$'):
        path = '$.' + path
    rows = [root]
    rest = path[1:]
    while rest:
        m = re.match(r'''(?:\.([\w*-]+)|\[(?:['"]([^'"]+)['"]|([*:\d-]+))\])''', rest)
        if not m:
            raise _Error('仅支持 JSONPath 字段、数组索引、切片和通配符')
        rest, key = rest[m.end():], m[1] or m[2] or m[3]
        out = []
        for v in rows:
            if isinstance(v, dict):
                if key == '*':
                    out.extend(v.values())
                elif key in v:
                    out.append(v[key])
            elif isinstance(v, list):
                if key == '*':
                    out.extend(v)
                elif m[3]:
                    out.extend(_pick(v, key))
                else:
                    out.extend(i[key] for i in v if isinstance(i, dict) and key in i)
        rows = out
    return [v for row in rows for v in (row if isinstance(row, list) else [row]) if v is not None]


def _select(root, rule):
    pos = re.search(r'\.(?:\[([:\d-]+)\]|(-?\d+))$', rule)
    if pos:
        rule = rule[:pos.start()]
    if rule.startswith('text.'):
        rows = [s.parent for s in root.find_all(string=True) if rule[5:] in s]
    elif rule in ('children', ''):
        rows = root.find_all(recursive=False)
    else:
        if rule.startswith('class.'):
            rule = '.' + '.'.join(rule[6:].split())
        elif rule.startswith('id.'):
            rule = '#' + rule[3:]
        elif rule.startswith('tag.'):
            rule = rule[4:]
        rows = root.select(rule, limit=10001)
        if not rows and root.name != '[document]' and root.css.match(rule):
            rows = [root]
    return _pick(rows, pos[1] or pos[2]) if pos else rows


def _extract(node, rule, elements):
    rule = re.sub('^@?(?:css|json):', '', rule, flags=re.I).strip()
    if '{{' in rule:
        def expand(m):
            if not m[1].startswith('$'):
                raise _Error(_DYNAMIC)
            values = _jsonpath(node, m[1])
            return quote(str(values[0]), safe='') if values else ''
        return [_VAR.sub(expand, rule)]
    if rule.startswith(('https://', 'http://', '/')):
        return [rule]
    if not isinstance(node, Tag):
        return _jsonpath(node, rule)
    parts = rule.strip('@').split('@')
    field = ''
    if not elements and (len(parts) > 1 or parts[0] in (
            'href', 'src', 'text', 'textNodes', 'ownText', 'html', 'outerHtml', 'all',
            'title', 'content', 'value', 'alt', 'data-src', 'data-original')):
        field = parts.pop().strip()
    if len(parts) > 16:
        raise _Error('书源选择器层级过深')
    rows = [node]
    for part in parts:
        rows = [child for row in rows for child in _select(row, part.strip())]
        if len(rows) > 10000:
            raise _Error('书源选择结果过多')
    if elements:
        return rows
    if field in ('', 'text'):
        return [_text(t) for t in rows]
    if field in ('ownText', 'textNodes'):
        return ['\n'.join(t.find_all(string=True, recursive=False)) for t in rows]
    if field in ('html', 'outerHtml', 'all'):
        return [str(t) for t in rows]
    return [t.get(field, '') for t in rows]


def _replace(text, parts):
    if not parts or not parts[0]:
        return text
    pattern = parts[0]
    # Deliberately omit complex backtracking patterns in imported rules.
    if (len(pattern) > 160 or re.search(r'\)[*+?{]|\\[1-9]|\(\?|[{}]', pattern)
            or pattern.count('?') > 3 or pattern.count('|') > 12
            or any(len(re.findall('[*+]', p)) > 1 for p in pattern.split('|'))
            or (len(text) > 8192 and re.search('[*+]', pattern) and not pattern.startswith('^'))):
        raise _Error('不支持复杂的正则替换')
    repl = re.sub(r'\$(\d+)', r'\\g<\1>', parts[1] if len(parts) > 1 else '')
    if len(repl) > 256:
        raise _Error('正则替换内容过长')
    return re.sub(pattern, repl, text, count=4096)


def _values(node, rule, elements=False):
    if not rule:
        return []
    if not isinstance(rule, str) or len(rule) > 2048:
        raise _Error('书源提取规则格式不支持')
    expr, *replace = rule.strip().split('##')
    for branch in expr.split('||'):
        out = []
        for part in branch.split('&&'):
            for v in _extract(node, part.strip(), elements):
                if not elements:
                    if isinstance(v, (dict, list)):
                        continue
                    v = _replace(str(v), replace).strip()
                    if not v:
                        continue
                out.append(v)
        if out:
            return out
    return []


def _one(node, rule):
    return next(iter(_values(node, rule)), '')


def _rules(source, key):
    rules = source.get('rule' + key) or {}
    if isinstance(rules, str):
        rules = json.loads(rules)
        _static(rules)
    return rules


def _menu(source):
    items = source.get('exploreUrl') or []
    if isinstance(items, str):
        if items.lstrip().startswith('['):
            items = json.loads(items)
            _static(items)
        else:
            items = re.split(r'\r?\n|&&', items)
    menu, links, filters, section = [], {}, {}, ''
    for item in items:
        if isinstance(item, str):
            name, _, link = item.partition('::')
            item = {'title': name, 'url': link}
        name = (item.get('title') or item.get('name') or '').strip()
        link = (item.get('url') or '').strip()
        if not name:
            continue
        if not link:
            section = name
            continue
        tid = 'cat:' + str(len(menu))
        menu.append(dict(type_id=tid, type_name=name, section=item.get('section') or section,
                         channel='', block='分类'))
        links[tid] = link
        for group in item.get('filters') or source.get('filters') or []:
            key = group['key']
            if key in ('key', 'page') or not re.fullmatch(r'[\w-]+', key):
                raise _Error('分类筛选键无效')
            vals = [{'n': '全部', 'v': '-1'}]
            for opt in group['value']:
                if str(opt['v']) != '-1':
                    vals.append(dict(n=str(opt['n']), v=str(opt['v'])))
            filters.setdefault(tid, []).append(dict(key=key, name=group.get('name') or key, value=vals))
    return {'class': menu, 'list': [], 'filters': filters}, links


def _vod(client, node, rule, url, ident, kind, category=''):
    def field(key):
        return ' '.join(_plain(_one(node, rule.get(key))).split())[:400]

    genres = _values(node, rule.get('kind'))
    tags = genres + [field(k) for k in ('wordCount', 'status', 'score')]
    cover = _one(node, rule.get('coverUrl'))
    pic = ''
    if cover:
        try:
            pic = client.media(url, cover)
        except (OSError, ValueError, UnicodeError):
            pass  # Never return an unchecked image URL.
    return dict(vod_id=ident, vod_name=field('name'), vod_actor=field('author'), vod_pic=pic,
                type_name=genres[0] if genres else category, vod_content=field('intro'),
                vod_remarks=' · '.join(dict.fromkeys(filter(None, tags)))[:200],
                vod_latest=field('lastChapter') or field('latestChapter'), contentType=kind)


def _listing(client, source, base, args, kind):
    page, category = int(args.get('page', 1)), ''
    if not 1 <= page <= 10000:
        raise _Error('页码无效')
    params = {'page': page}
    rule = _rules(source, 'Search')
    if args['op'] == 'search':
        link = source.get('searchUrl')
        params['key'] = (args.get('keyword') or '').strip()
        if not link or not 1 <= len(params['key']) <= 128:
            raise _Error('缺少搜索规则或有效关键词')
    else:
        home, links = _menu(source)
        tid = args.get('id')
        if tid not in links:
            raise _Error('书源中没有这个分类')
        link = links[tid]
        category = next(c['type_name'] for c in home['class'] if c['type_id'] == tid)
        for group in home['filters'].get(tid, []):
            key = group['key']
            value = (args.get('filters') or {}).get(key, '-1')
            if not any(o['v'] == value for o in group['value']):
                raise _Error('分类筛选值无效')
            params[key] = value
        rule = _rules(source, 'Explore') or rule
    if not rule.get('bookList'):
        raise _Error('缺少书目选择规则')
    paged = 'page' in _VAR.findall(link)
    if not paged and page > 1:
        return dict(list=[], page=page, pagecount=1, limit=1)
    url, doc = client.load(*_request(base, link, params))
    rows = _values(doc, rule['bookList'], True)
    books = {}
    for row in rows[:200]:
        ref = _one(row, rule.get('bookUrl') or 'href')
        if not ref or ref.startswith('#'):
            continue
        ident = _url(url, ref)
        book = _vod(client, row, rule, url, ident, kind, category)
        if book['vod_name']:
            books.setdefault(ident, book)
    if rows and not books:
        raise _Error('书目中未识别到有效书名或书籍链接')
    more = bool(books and paged and page < 10000)
    if rule.get('nextPageUrl'):
        more = more and bool(_one(doc, rule['nextPageUrl']))
    return dict(list=list(books.values()), page=page, pagecount=page + int(more), limit=len(books) or 1)


def _pages(client, start, next_rule, first=None, stop_urls=(), boundary_known=True):
    stops = {_url(start, value) for value in stop_urls if value}
    todo, seen = deque([start]), {start}
    while todo:
        url = todo.popleft()
        if url in stops:
            continue
        if first is None:
            # Stop redirects before requesting the next chapter as well.
            url, doc = client.load(url, stop_urls=stops) if stops else client.load(url)
        else:
            doc, first = first, None
        if url in stops:
            continue
        seen.add(url)
        yield url, doc
        for value in _values(doc, next_rule):
            if value.startswith('#'):
                continue
            ref = _url(url, value)
            if ref in stops:
                continue
            if ref not in seen:
                if not boundary_known:
                    raise _Error('旧章节缺少分页边界，请刷新目录后重试')
                if len(seen) >= 16:
                    raise _Error('分页过多，无法完整读取')
                seen.add(ref)
                todo.append(ref)


def _token(bid, url, title, next_url=None):
    row = [hashlib.sha256(bid.encode()).hexdigest()[:16], url, title]
    if next_url is not None:
        row.append(next_url)
    data = json.dumps(row, ensure_ascii=False)
    return base64.urlsafe_b64encode(data.encode()).decode().rstrip('=')


def _detail(client, source, base, bid, kind):
    info, toc = _rules(source, 'BookInfo'), _rules(source, 'Toc')
    selector = toc.get('chapterList')
    if not selector:
        raise _Error('缺少目录选择规则')
    url, doc = client.load(_url(base, bid))
    node = next(iter(_values(doc, info.get('init'), True)), doc)
    book = _vod(client, node, info, url, bid, kind)
    start = _url(url, _one(node, info.get('tocUrl')) or url)
    chapters = {}
    size = 0
    for page, data in _pages(client, start, toc.get('nextTocUrl'), doc if start == url else None):
        for row in _values(data, selector.lstrip('+-'), True):
            if any(_one(row, toc.get(k)).lower() not in ('', '0', 'false')
                   for k in ('isVolume', 'isVip', 'isPay')):
                continue
            ref = _one(row, toc.get('chapterUrl') or 'href')
            title = ' '.join(_one(row, toc.get('chapterName') or 'text').split())[:180]
            if not title or not ref or ref.startswith(('#', 'javascript:')):
                continue
            absolute = _url(page, ref)
            if absolute not in chapters:
                label = title.replace('$', '＄').replace('#', '＃')
                if len(chapters) >= 10000:
                    raise _Error('目录过大，无法完整读取')
                chapters[absolute] = (label, title)
    if not chapters:
        raise _Error('没有识别到可公开阅读的章节')
    ordered = list(chapters.items())
    if selector.startswith('-'):
        ordered.reverse()
    entries = []
    for index, (link, (label, title)) in enumerate(ordered):
        next_url = ordered[index + 1][0] if index + 1 < len(ordered) else ''
        entry = label + '$' + _token(bid, link, title, next_url)
        size += len(entry)
        if size > _MAX:
            raise _Error('目录过大，无法完整读取')
        entries.append(entry)
    book.update(vod_play_from='正文', vod_play_url='#'.join(entries))
    return {'list': [book]}


def _chapter_token(token):
    if not isinstance(token, str) or not re.fullmatch('[a-zA-Z0-9_-]{1,8192}', token):
        raise _Error('章节标识无效')
    try:
        row = json.loads(base64.urlsafe_b64decode(token + '=' * (-len(token) % 4)))
        if (not isinstance(row, list) or len(row) not in (3, 4)
                or not all(isinstance(value, str) for value in row)
                or not re.fullmatch('[a-f0-9]{16}', row[0])):
            raise ValueError()
    except (ValueError, UnicodeError):
        raise _Error('章节标识无效') from None
    checksum, link, title = row[:3]
    start = _url('', link)
    boundary = _url(start, row[3]) if len(row) == 4 and row[3] else '' if len(row) == 4 else None
    return checksum, start, title, boundary


def _content(client, source, args, kind):
    checksum, link, title, boundary = _chapter_token(args.get('id') or '')
    bid = args.get('bookId')
    if bid and checksum != hashlib.sha256(bid.encode()).hexdigest()[:16]:
        raise _Error('章节不属于当前书籍')
    stops = [boundary] if boundary else []
    boundary_known = boundary is not None
    if args.get('nextChapterToken'):
        next_checksum, next_link, _, _ = _chapter_token(args['nextChapterToken'])
        if next_checksum != checksum:
            raise _Error('分页边界不属于当前书籍')
        if next_link != link:
            stops.append(next_link)
            boundary_known = True
    if link in stops:
        raise _Error('章节分页边界无效，请刷新目录后重试')
    rules = _rules(source, 'Content')
    parts, images, length = [], {}, 0
    for url, data in _pages(client, link, rules.get('nextContentUrl'),
                            stop_urls=stops, boundary_known=boundary_known):
        if not parts and rules.get('title'):
            title = _one(data, rules['title']) or title
        for value in _values(data, rules.get('content')):
            if kind == 'pics':
                refs = _values(_html(value), 'img@data-src||img@src') if '<img' in value else value.splitlines()
                for ref in refs:
                    images[client.media(url, ref)] = None
                    if len(images) > 300:
                        raise _Error('本章图片过多')
            else:
                text = _plain(value)
                length += len(text)
                if length > _MAX:
                    raise _Error('本章正文过长')
                if text:
                    parts.append(text)
    if images:
        uri = 'pics://' + json.dumps(list(images), ensure_ascii=False)
    elif parts:
        text = _replace('\n'.join(parts), (rules.get('replaceRegex') or '').split('##')[1:]).strip()
        if not text:
            raise _Error('本章没有可读正文')
        uri = 'novel://' + json.dumps(dict(title=title, content=text), ensure_ascii=False)
    else:
        raise _Error('本章没有可公开读取的内容')
    return dict(url=uri, contentType=kind, parse=0)


def dispatch(source: dict, args: dict) -> dict:
    """One isolated, stateless invocation; no transport or content shared between calls."""
    try:
        _static(source)
        op = args.get('op')
        media = int(source.get('bookSourceType') or 0)
        if media not in (0, 2):
            raise _Error('目前仅支持声明式文字或漫画书源')
        kind = 'pics' if media == 2 else 'novel'
        if op == 'home':
            return _menu(source)[0]
        base = _url('', source['bookSourceUrl'])
        client = _Client()
        if op in ('category', 'search'):
            return _listing(client, source, base, args, kind)
        if op == 'detail':
            return _detail(client, source, base, args.get('id') or args.get('bookId'), kind)
        if op == 'content':
            return _content(client, source, args, kind)
        raise _Error('不支持该阅读操作')
    except _Error:
        raise
    except TimeoutError:
        raise ValueError('公开阅读请求超时') from None
    except (OSError, http.client.HTTPException):
        raise ValueError('无法连接公开阅读服务，请稍后再试') from None
    except Exception:
        raise ValueError('书源参数、章节标识或公开页面格式异常') from None
