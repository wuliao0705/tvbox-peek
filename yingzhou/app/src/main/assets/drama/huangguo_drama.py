# -*- coding: utf-8 -*-
# ==================== 黄果短剧 · 映舟内置 ====================
# 🏷️ 源头：网站  https://huangguoai.com/
# 👤 作者：无聊  |  📅 2026-12-09
# 🏷️ 平台：TVBox / 影视仓 / PeekPro  ·  csp_Spider
# 🔍 站型：纯 API（/api/* JSON，CloudFront 边缘）· 无签名 · 多域名泛解析 · 图床 AES 加密
# 🎬 关键：多域名池自动切换；取址 POST /api/videos/{id}/episodes/{ep}/playback（必须 Content-Type: application/json）；图片必须 AES-128-CBC 解密后才能显示
# 📦 内容：短剧 + 漫剧 + 原创 + 吃瓜帖（视频 / 图集 / 正文三源）
# ============================================================
"""制作依据：tvbox-python-source v7 / 08 宿主媒体陷阱。
  · v3.1：续签使用完整 API URL；签名参数仅在代理边界解码一次。
  · 图片：AES-128-CBC，支持二进制与 ASCII hex 密文；解密后校验图片魔数。
    共享 singleflight / 两路网络 / 单路纯 Python AES；排队计入 14s 总预算。
    内存及磁盘缓存有字节、数量、TTL 上限；后台预热共用同一链路。
  · 图集：一源一集，pics 段为 getProxyUrl() 的完整 HTTP URL，保留宿主路由。
    不新起服务、不猜代理端口；无宿主 HTTP 代理能力时明确报告不支持。
  · 分类：各页保持 sort=hot；固定热榜仅一页，避免伪翻页重复。
  · init 无联网探活；标签探测默认关闭。std=true 强制标准库传输。
  · 播放仍走站点 playback，未下载视频全片；宿主真机兼容性待验证。
  · socket/DNS 无宿主取消机制时不能承诺严格墙钟硬中断。
"""

import binascii
import os
import json
import re
import time
import gzip
import random
import hashlib
import tempfile
import threading
import urllib.parse
import urllib.request
import urllib.error
from collections import OrderedDict

try:
    import requests
except Exception:
    requests = None

try:
    from base.spider import Spider as _BaseSpider
except Exception:
    class _BaseSpider(object):
        def __init__(self, *a, **k):
            pass

        def init(self, *a, **k):
            pass

        def destroy(self, *a, **k):
            pass


# ================= 工程常量 =================
SOURCE_AUTHOR = '无聊'
SOURCE_NAME = '黄果短剧'
SOURCE_SITE = 'https://huangguoai.com/'
SOURCE_TYPE = '短剧'
SOURCE_VERSION = '3.2.1'

# 域名池：永久域 → 大陆直连域 → CloudFront → 中转域
HOST_POOL = [
    'https://huangguoai.com',
    'https://c2c09b.iddprxiou.cc',
    'https://dtjkl1.iddprxiou.cc',
    'https://thu.iddprxiou.cc',
    'https://0350.yixwiihcd.cc',
    'https://d2f1636icqru0f.cloudfront.net',
    'https://d2prlw64zv3q3a.cloudfront.net',
    'https://huangguoai.ai',
]

# 泛解析后缀（任意 3 字母子域都解析到同一集群）
WILD_SUFFIX = ['iddprxiou.cc', 'yixwiihcd.cc']

# 二级目录：站点 9 组标签（/api/tags 快照，网络不可用时兜底）
TAG_GROUPS_FALLBACK = {
    '短剧题材': ['乡村', '荒岛', '性转', '校园', '都市', '游戏', '古风', '娱乐圈', '丧尸',
             '大女主', '现代', '超能力', '职场', '医院', '犯罪', '恐怖', '大男主', '脑洞',
             '复仇', '民国', '悬疑', '宫廷', '搞笑', '冒险', '街访'],
    '短剧架空': ['系统', '重生', '末日', '穿越', '修仙', '仙侠', '奇幻', '灵异', '武侠', '玄幻', '科幻', '异界'],
    '短剧男频': ['后宫', '逆袭', '赘婿', '权谋', '萌宅'],
    '短剧女频': ['霸总', '豪门', '甜宠', '虐恋'],
    '短剧伦理': ['乱伦', '绿帽', 'ntr', 'sm', '熟女', '公媳', '年下', '叔嫂'],
    '短剧共用库': ['母子', '男同', '同学', '女同', '网红', '父女', '兄妹', '姐弟', '直播', '同事', '师生'],
}

# 标签存活快照（实测 98/161 有内容）；后台预热会覆盖它
ALIVE_SNAPSHOT = {
    '短剧题材': ['乡村', '荒岛', '性转', '校园', '都市', '游戏', '古风', '娱乐圈', '丧尸',
             '大女主', '现代', '超能力', '职场', '医院', '犯罪', '恐怖', '大男主', '脑洞',
             '复仇', '民国', '悬疑', '宫廷', '搞笑', '冒险', '街访'],
    '短剧架空': ['系统', '重生', '末日', '穿越', '修仙', '仙侠', '奇幻', '灵异', '武侠', '玄幻', '科幻', '异界'],
    '短剧男频': ['后宫', '逆袭', '赘婿', '权谋', '萌宅'],
    '短剧女频': ['霸总', '豪门', '甜宠', '虐恋'],
    '短剧伦理': ['乱伦', '绿帽', 'ntr', 'sm', '熟女', '公媳', '年下', '叔嫂'],
    '短剧共用库': ['母子', '男同', '同学', '女同', '网红', '父女', '兄妹', '姐弟', '直播', '同事', '师生'],
    '成人外貌': ['巨乳', '人妻', '御姐', '白丝', '短发', '清纯', '高颜值', '肉丝', '外国人', '娇小', '甜美', '苗条'],
    '成人玩法': ['萝莉', '露出', '奴隶', '双飞', '3P', '内射', '口交', '制服', '群交', '后入', '蒙眼', '角色扮演'],
    '成人场景': ['宿舍', '办公室', 'KTV', '健身房', '酒吧', '教室', '野外', '摄影棚', '洗手间'],
}

# 全局标签存活缓存（跨实例共享）
_ALIVE_TAGS = {}

# ================= 图片 / 分片全局结构 =================
_TP_HOSTS = ['tp1.gwvoos.com', 'tp2.gwvoos.com', 'tp3.gwvoos.com',
             'tp4.gwvoos.com', 'tp5.gwvoos.com', 'tp6.gwvoos.com', 'tp7.gwvoos.com']
_IMG_HOSTS = ['pic.gwvoos.com', 'image.gwvoos.com', 'new.gwvoos.com', 'new2.gwvoos.com']
# 图床证书对镜像域名轮换异常；仅启用站点前端确认的公共域
_IMG_TLS_BAD = {'image.gwvoos.com', 'new.gwvoos.com'}
_IMG_CACHE = OrderedDict()             # key -> (absolute expiry, plaintext)
_IMG_CACHE_MAX = 200
_IMG_CACHE_BYTES = 32 * 1024 * 1024
_IMG_ITEM_MAX = 4 * 1024 * 1024
_IMG_WIRE_MAX = 2 * _IMG_ITEM_MAX
_IMG_TTL = 86400
_IMG_DISK_MAX = 64 * 1024 * 1024
_IMG_DISK_COUNT = 256
_IMG_STAT = {}
_IMG_FLIGHTS = {}                     # shared across Spider instances / prewarm
_IMG_LOCK = threading.Lock()
_IMG_DISK_LOCK = threading.Lock()
_IMG_SEM = threading.BoundedSemaphore(2)
_IMG_AES_SEM = threading.BoundedSemaphore(1)
try:
    from Crypto.Cipher import AES as _FastAES
except Exception:
    _FastAES = None                   # optional acceleration; stdlib fallback is complete

# 站点图床 AES 协议（crypto-image-protocol.js 公开下发）
IMG_KEY = b'f5d965df75336270'
IMG_IV = b'97b60394abc2fbe1'

# ================= 纯标准库 AES-128-CBC 解密 =================
_SBOX = [
    0x63, 0x7c, 0x77, 0x7b, 0xf2, 0x6b, 0x6f, 0xc5, 0x30, 0x01, 0x67, 0x2b, 0xfe, 0xd7, 0xab, 0x76,
    0xca, 0x82, 0xc9, 0x7d, 0xfa, 0x59, 0x47, 0xf0, 0xad, 0xd4, 0xa2, 0xaf, 0x9c, 0xa4, 0x72, 0xc0,
    0xb7, 0xfd, 0x93, 0x26, 0x36, 0x3f, 0xf7, 0xcc, 0x34, 0xa5, 0xe5, 0xf1, 0x71, 0xd8, 0x31, 0x15,
    0x04, 0xc7, 0x23, 0xc3, 0x18, 0x96, 0x05, 0x9a, 0x07, 0x12, 0x80, 0xe2, 0xeb, 0x27, 0xb2, 0x75,
    0x09, 0x83, 0x2c, 0x1a, 0x1b, 0x6e, 0x5a, 0xa0, 0x52, 0x3b, 0xd6, 0xb3, 0x29, 0xe3, 0x2f, 0x84,
    0x53, 0xd1, 0x00, 0xed, 0x20, 0xfc, 0xb1, 0x5b, 0x6a, 0xcb, 0xbe, 0x39, 0x4a, 0x4c, 0x58, 0xcf,
    0xd0, 0xef, 0xaa, 0xfb, 0x43, 0x4d, 0x33, 0x85, 0x45, 0xf9, 0x02, 0x7f, 0x50, 0x3c, 0x9f, 0xa8,
    0x51, 0xa3, 0x40, 0x8f, 0x92, 0x9d, 0x38, 0xf5, 0xbc, 0xb6, 0xda, 0x21, 0x10, 0xff, 0xf3, 0xd2,
    0xcd, 0x0c, 0x13, 0xec, 0x5f, 0x97, 0x44, 0x17, 0xc4, 0xa7, 0x7e, 0x3d, 0x64, 0x5d, 0x19, 0x73,
    0x60, 0x81, 0x4f, 0xdc, 0x22, 0x2a, 0x90, 0x88, 0x46, 0xee, 0xb8, 0x14, 0xde, 0x5e, 0x0b, 0xdb,
    0xe0, 0x32, 0x3a, 0x0a, 0x49, 0x06, 0x24, 0x5c, 0xc2, 0xd3, 0xac, 0x62, 0x91, 0x95, 0xe4, 0x79,
    0xe7, 0xc8, 0x37, 0x6d, 0x8d, 0xd5, 0x4e, 0xa9, 0x6c, 0x56, 0xf4, 0xea, 0x65, 0x7a, 0xae, 0x08,
    0xba, 0x78, 0x25, 0x2e, 0x1c, 0xa6, 0xb4, 0xc6, 0xe8, 0xdd, 0x74, 0x1f, 0x4b, 0xbd, 0x8b, 0x8a,
    0x70, 0x3e, 0xb5, 0x66, 0x48, 0x03, 0xf6, 0x0e, 0x61, 0x35, 0x57, 0xb9, 0x86, 0xc1, 0x1d, 0x9e,
    0xe1, 0xf8, 0x98, 0x11, 0x69, 0xd9, 0x8e, 0x94, 0x9b, 0x1e, 0x87, 0xe9, 0xce, 0x55, 0x28, 0xdf,
    0x8c, 0xa1, 0x89, 0x0d, 0xbf, 0xe6, 0x42, 0x68, 0x41, 0x99, 0x2d, 0x0f, 0xb0, 0x54, 0xbb, 0x16,
]
_INV = [0] * 256
for _i, _v in enumerate(_SBOX):
    _INV[_v] = _i
_ISHIFT = [0, 13, 10, 7, 4, 1, 14, 11, 8, 5, 2, 15, 12, 9, 6, 3]


def _xtime(a):
    a <<= 1
    return (a ^ 0x1b) & 0xff if a & 0x100 else a


def _gmul(a, b):
    p = 0
    for _ in range(8):
        if b & 1:
            p ^= a
        b >>= 1
        a = _xtime(a)
    return p


_M9 = [_gmul(x, 9) for x in range(256)]
_M11 = [_gmul(x, 11) for x in range(256)]
_M13 = [_gmul(x, 13) for x in range(256)]
_M14 = [_gmul(x, 14) for x in range(256)]


def _aes_expand(key):
    w = [list(key[i * 4:i * 4 + 4]) for i in range(4)]
    rcon = 1
    for i in range(4, 44):
        t = list(w[i - 1])
        if i % 4 == 0:
            t = t[1:] + t[:1]
            t = [_SBOX[b] for b in t]
            t[0] ^= rcon
            rcon = _xtime(rcon)
        w.append([w[i - 4][j] ^ t[j] for j in range(4)])
    return [sum(w[r * 4:r * 4 + 4], []) for r in range(11)]


def _aes_cbc_dec(data, key=IMG_KEY, iv=IMG_IV, deadline=None):
    """CryptoJS NoPadding：尾块补零解密后裁回密文原长，不擅自 strip。"""
    if not data or len(key) != 16 or len(iv) != 16:
        return b''
    if deadline is not None and time.monotonic() >= deadline:
        raise TimeoutError('image deadline')
    original_len = len(data)
    data = data + b'\x00' * ((-original_len) % 16)
    rk = _aes_expand(key)
    n = len(data)
    out = bytearray(n)
    prev = bytes(iv)
    I, SH = _INV, _ISHIFT
    M9, M11, M13, M14 = _M9, _M11, _M13, _M14
    for off in range(0, n, 16):
        if deadline is not None and off % 1024 == 0 and time.monotonic() >= deadline:
            raise TimeoutError('AES deadline')
        blk = data[off:off + 16]
        k = rk[10]
        s = [blk[i] ^ k[i] for i in range(16)]
        for rnd in range(9, 0, -1):
            t = [I[s[SH[i]]] for i in range(16)]
            k = rk[rnd]
            t = [t[i] ^ k[i] for i in range(16)]
            ns = [0] * 16
            for c in range(0, 16, 4):
                a0, a1, a2, a3 = t[c], t[c + 1], t[c + 2], t[c + 3]
                ns[c] = M14[a0] ^ M11[a1] ^ M13[a2] ^ M9[a3]
                ns[c + 1] = M9[a0] ^ M14[a1] ^ M11[a2] ^ M13[a3]
                ns[c + 2] = M13[a0] ^ M9[a1] ^ M14[a2] ^ M11[a3]
                ns[c + 3] = M11[a0] ^ M13[a1] ^ M9[a2] ^ M14[a3]
            s = ns
        k = rk[0]
        s = [I[s[SH[i]]] ^ k[i] for i in range(16)]
        for i in range(16):
            out[off + i] = s[i] ^ prev[i]
        prev = blk
    return bytes(out[:original_len])


def _img_unpad(b):
    """站点声明 NoPadding；保留合法尾字节（解码器可容忍协议尾块）。"""
    return b


def _img_is_plain(b):
    return (b[:3] == b'\xff\xd8\xff' or b[:8] == b'\x89PNG\r\n\x1a\n' or
            b[:3] == b'GIF' or b[:4] == b'RIFF')


def _img_mime(b):
    if b[:4] == b'RIFF':
        return 'image/webp'
    if b[:8] == b'\x89PNG\r\n\x1a\n':
        return 'image/png'
    if b[:3] == b'GIF':
        return 'image/gif'
    return 'image/jpeg'


class _Logger(object):
    def __init__(self, tag):
        self.tag = tag

    def _out(self, lv, msg):
        print('[%s][%s] %s' % (self.tag, lv, msg))

    def info(self, m):
        self._out('INFO', m)

    def warning(self, m):
        self._out('WARN', m)

    def error(self, m):
        self._out('ERROR', m)


class Spider(_BaseSpider):
    UA = ('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
          '(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36')
    HOST = 'https://huangguoai.com'

    def __init__(self):
        self.host = self.HOST
        self.timeout = 8
        self.max_retries = 1
        self.cache_ttl = 90
        self._cache = OrderedDict()
        self._std = False
        self._no_rotate = False
        self._tag_probe = False
        self._tag_warming = False
        self._warm_running = False
        self._warm_queue = OrderedDict()
        self._stopped = False
        self.img_budget = 8.0
        self.last_diagnostic = ''
        self.session = requests.Session() if requests else None
        self.log = _Logger('黄果短剧')
        self._cats = None
        self._tgroups = None
        self._pool = list(HOST_POOL)
        self._dead = set()
        self._lock = threading.Lock()

    # ---------- 壳要求 ----------
    def getDependence(self):
        return ''

    def getName(self):
        return SOURCE_NAME

    def init(self, extend=''):
        try:
            cfg = dict(extend) if isinstance(extend, dict) else (json.loads(extend) if extend else {})
            if not isinstance(cfg, dict):
                cfg = {}
        except Exception:
            cfg = {}
        h = str(cfg.get('host') or self.HOST).rstrip('/')
        if urllib.parse.urlsplit(h).scheme in ('http', 'https'):
            self.host = h
            if h not in self._pool:
                self._pool.insert(0, h)
        self._std = bool(cfg.get('std', False))
        self._no_rotate = bool(cfg.get('no_rotate', False) or cfg.get('host'))
        self._tag_probe = bool(cfg.get('probe_tags', False))
        try:
            self.timeout = min(8.0, max(0.2, float(cfg.get('timeout') or 8)))
            self.max_retries = min(1, max(0, int(cfg.get('retries', 1))))
        except (ValueError, TypeError):
            pass
        self._stopped = False
        # 不在 init 扇出探活；第一次实际 API 请求承担有限回退。
        return ''

    def destroy(self):
        self._stopped = True
        self._cache.clear()
        with self._lock:
            self._warm_queue.clear()
        if self.session:
            self.session.close()

    # ================= 多域名切换 =================
    def _wild_hosts(self, n=4):
        out = []
        chars = 'abcdefghijklmnopqrstuvwxyz'
        for _ in range(n):
            pre = ''.join(random.choice(chars) for _ in range(3))
            out.append('https://%s.%s' % (pre, random.choice(WILD_SUFFIX)))
        return out

    def _probe(self, host, timeout=None):
        """探测域名是否可用：分类接口返回 JSON 即算活"""
        url = host.rstrip('/') + '/api/site/categories/video'
        try:
            req = urllib.request.Request(url, headers={
                'User-Agent': self.UA, 'Accept': 'application/json, */*'})
            with urllib.request.urlopen(req, timeout=timeout or 8) as r:
                raw = r.read(2048)
            txt = raw.decode('utf-8', 'ignore').strip()
            return txt.startswith('{') and '"status"' in txt
        except Exception:
            return False

    def _bootstrap_host(self):
        cands = [h for h in self._pool if h not in self._dead]
        cands += [h for h in self._wild_hosts(3) if h not in self._dead]
        for h in cands:
            if self._probe(h):
                self.host = h
                self.log.info('host ok -> %s' % h)
                return h
        return self.host

    def _rotate(self, deadline=None):
        """不扇出探活；下一次真实请求验证候选域，轮换本身不联网。"""
        if self._no_rotate or (deadline is not None and time.monotonic() >= deadline):
            return self.host
        with self._lock:
            self._dead.add(self.host)
            cands = [h for h in self._pool if h not in self._dead]
            if not cands:
                self._dead.clear()
                cands = [h for h in self._pool if h != self.host]
            if cands:
                self.host = cands[0]
            return self.host

    def _refresh_pool(self):
        """从 address-poster 拉官方地址池，域名换代自动跟上"""
        SKIP = ('pages.dev', 'github.io', 'netlify.app', 'vercel.app', 'hgai50.com')
        d = self._req('/api/site/address-poster', ttl=3600) or {}
        cfg = d.get('config') or {}
        added = []
        for a in (cfg.get('addresses') or []):
            u = str(a.get('url') or '').rstrip('/')
            if not u.startswith('http') or any(k in u for k in SKIP):
                continue
            if u not in self._pool and u not in self._dead:
                self._pool.append(u)
                added.append(u)
        for a in (cfg.get('addresses') or []):
            pt = str(a.get('prefix_tail') or '')
            if pt and pt not in WILD_SUFFIX and not any(k in pt for k in SKIP):
                WILD_SUFFIX.append(pt)
            u = str(a.get('url') or '')
            m = re.match(r'https?://[a-z0-9\-]+\.([a-z0-9\-]+\.[a-z]{2,})/?$', u)
            if m:
                suf = m.group(1)
                if (suf not in WILD_SUFFIX and not any(k in suf for k in SKIP)
                        and suf not in ('huangguoai.com', 'huangguoai.ai')):
                    WILD_SUFFIX.append(suf)
        if added:
            self.log.info('pool +%d: %s' % (len(added), ','.join(added)))

    # ---------- 请求 ----------
    def _headers(self, referer=None):
        return {'User-Agent': self.UA, 'Referer': referer or (self.host + '/'),
                'Accept': 'application/json, text/plain, */*',
                'Accept-Encoding': 'gzip', 'Accept-Language': 'zh-CN,zh;q=0.9'}

    def _http_raw(self, url, data=None, method=None, timeout=None, referer=None,
                  max_bytes=8 * 1024 * 1024, deadline=None):
        url = urllib.parse.urljoin(self.host + '/', str(url))
        timeout = min(8.0, float(self.timeout if timeout is None else timeout))
        deadline = min(deadline, time.monotonic() + timeout) if deadline else time.monotonic() + timeout
        left = deadline - time.monotonic()
        if left <= 0:
            raise TimeoutError('request deadline')
        hdr = self._headers(referer)
        hdr['Accept-Encoding'] = 'identity'
        body = None
        if data is not None or method == 'POST':
            body = json.dumps(data or {}, ensure_ascii=False).encode('utf-8')
            hdr['Content-Type'] = 'application/json'
        chunks, size = [], 0
        if requests and not self._std:
            resp = self.session.request(method or ('POST' if body is not None else 'GET'),
                                        url, headers=hdr, data=body, timeout=left, stream=True)
            try:
                if resp.status_code >= 400:
                    raise urllib.error.HTTPError(url, resp.status_code, 'HTTP', None, None)
                for chunk in resp.iter_content(65536):
                    if time.monotonic() >= deadline:
                        raise TimeoutError('response deadline')
                    size += len(chunk)
                    if size > max_bytes:
                        raise ValueError('response too large')
                    chunks.append(chunk)
            finally:
                resp.close()
        else:
            req = urllib.request.Request(url, data=body, headers=hdr, method=method)
            with urllib.request.urlopen(req, timeout=left) as resp:
                while True:
                    if time.monotonic() >= deadline:
                        raise TimeoutError('response deadline')
                    chunk = resp.read1(min(65536, max_bytes + 1 - size))
                    if not chunk:
                        break
                    chunks.append(chunk)
                    size += len(chunk)
                    if size > max_bytes:
                        raise ValueError('response too large')
                if (resp.headers.get('Content-Encoding') or '').lower() == 'gzip':
                    raw = b''.join(chunks)
                    import io
                    with gzip.GzipFile(fileobj=io.BytesIO(raw)) as gz:
                        raw = gz.read(max_bytes + 1)
                    if len(raw) > max_bytes:
                        raise ValueError('response too large')
                    return raw
        if time.monotonic() >= deadline:
            raise TimeoutError('request deadline')
        return b''.join(chunks)

    def _fetch(self, url, data=None, method=None, timeout=None):
        """相对 URL 也可用；std=true 强制 urllib，无隐式双请求。"""
        return self._http_raw(url, data=data, method=method, timeout=timeout).decode('utf-8', 'replace')

    def _req(self, path, data=None, method=None, ttl=None, retries=None, timeout=None):
        """JSON 请求：请求体隔离缓存，TTL/LRU/锁；轮换和重试共享一次预算。"""
        verb = method or ('POST' if data is not None else 'GET')
        body_key = json.dumps(data, sort_keys=True, ensure_ascii=False, separators=(',', ':'))
        key = (path, verb, body_key)
        ttl = self.cache_ttl if ttl is None else max(0, ttl)
        now = time.monotonic()
        with self._lock:
            hit = self._cache.get(key)
            if hit and now < hit[0]:
                self._cache.move_to_end(key)
                return hit[1]
            if hit:
                self._cache.pop(key, None)
        deadline = now + min(20.0, max(0.2, self.timeout if timeout is None else timeout))
        # POST 默认不重发；调用方显式传 retries（如播放取址，幂等）才轮换重试。
        tries = (1 if retries is None else min(3, max(0, retries) + 1)) if verb == 'POST' \
            else min(2, (self.max_retries if retries is None else retries) + 1)
        for i in range(tries):
            left = deadline - time.monotonic()
            if left <= 0:
                break
            url = urllib.parse.urljoin(self.host + '/', path)
            try:
                txt = self._fetch(url, data=data, method=verb, timeout=left).strip()
                obj, _ = json.JSONDecoder().raw_decode(txt)
                if not isinstance(obj, dict):
                    raise ValueError('invalid API object')
                if obj.get('status') != 1:
                    return None
                out = obj.get('data')
                if ttl and out is not None:
                    with self._lock:
                        stamp = time.monotonic()
                        for old in [k for k, v in self._cache.items() if v[0] <= stamp]:
                            self._cache.pop(old, None)
                        self._cache[key] = (stamp + min(ttl, 3600), out)
                        self._cache.move_to_end(key)
                        while len(self._cache) > 256:
                            self._cache.popitem(last=False)
                return out
            except urllib.error.HTTPError as e:
                if e.code not in (429, 500, 502, 503, 504):
                    return None
            except (ValueError, json.JSONDecodeError):
                return None
            except Exception:
                pass
            if i + 1 < tries:
                self._rotate(deadline)
        self.log.warning('API request failed (bounded): %s' % path.split('?')[0][:80])
        return None

    # ---------- 工具 ----------
    @staticmethod
    def _stream_url(value):
        """API 兼容 str / {url|src|file}；不把字典 repr 当播放地址。"""
        if isinstance(value, dict):
            value = value.get('url') or value.get('src') or value.get('file') or ''
        if not isinstance(value, str):
            return ''
        value = value.strip()
        p = urllib.parse.urlsplit(value)
        if p.scheme not in ('http', 'https') or not p.netloc or p.username or p.password:
            return ''
        return value

    @staticmethod
    def _safe_label(value):
        return re.sub(r'[$#\r\n]+', ' ', str(value or '')).strip()[:100] or '正片'

    @staticmethod
    def _media_safe_url(value):
        # 保留已编码签名，只消除宿主选集分隔符。
        return str(value).replace('#', '%23').replace('$', '%24')

    @staticmethod
    def _ep(t, idx=None):
        """集名统一「第N集」：站点第 2 集起 title 是剧情摘要，不能当集名"""
        t = str(t or '').strip()
        n = idx or 0
        if t and re.match(r'^第\s*\d+\s*[集话期]$', t):
            return t
        if n:
            return '第%d集' % n
        return t[:40] if t else '正片'

    def _clean(self, s, limit=1500):
        s = str(s or '')
        for a, b in (('&nbsp;', ' '), ('&amp;', '&'), ('&quot;', '"'),
                     ('&#39;', "'"), ('&lt;', '<'), ('&gt;', '>')):
            s = s.replace(a, b)
        s = re.sub(r'<br\s*/?>', '\n', s, flags=re.I)
        s = re.sub(r'<[^>]+>', '', s)
        s = re.sub(r'\n{3,}', '\n\n', s)
        s = re.sub(r'[ \t]+', ' ', s).strip()
        return s[:limit]

    def _pic(self, u):
        """封面：必须走代理 —— 图床 AES 加密，直连只会得到裂图"""
        u = str(u or '')
        if not u:
            return ''
        if not u.startswith('http'):
            if u.startswith('/upload'):
                u = 'https://pic.gwvoos.com' + u
            else:
                u = urllib.parse.urljoin(self.host + '/', u)
        # 保留 API 当前签名域；WebP/镜像仅由代理失败回退时选择。
        return self._proxy_proto() + urllib.parse.quote(u, safe='')

    @staticmethod
    def _year(s):
        m = re.match(r'(\d{4})', str(s or ''))
        return m.group(1) if m else ''

    @staticmethod
    def _num(v, d=0):
        try:
            return int(v)
        except Exception:
            return d

    @staticmethod
    def _hot_txt(n):
        n = int(n or 0)
        if n >= 100000000:
            return '%.1f亿' % (n / 100000000.0)
        if n >= 10000:
            return '%.1fw' % (n / 10000.0)
        return str(n)

    # ================= 分类树 =================
    def _tag_groups(self):
        if self._tgroups is not None:
            return self._tgroups
        groups = []
        d = self._req('/api/tags', ttl=3600)
        if d and (d.get('categories') or []):
            for g in d['categories']:
                tags = [str(t.get('name') or '').strip() for t in (g.get('tags') or [])]
                tags = [t for t in tags if t]
                if not tags:
                    continue
                groups.append({'code': str(g.get('code') or ''), 'name': str(g.get('name') or ''),
                               'tags': tags})
        if not groups:
            for name, tags in TAG_GROUPS_FALLBACK.items():
                groups.append({'code': '', 'name': name, 'tags': list(tags)})
        self._tgroups = groups
        return groups

    def _probe_tag(self, name):
        d = self._req('/api/videos/tag/%s?page=1' % urllib.parse.quote(name), ttl=1800)
        if not d:
            return 0
        return self._num(((d.get('pagination') or {}).get('total')), 0)

    # ---------- 标签存活：磁盘缓存 + 后台预热 ----------
    def _tag_cache_file(self):
        try:
            return os.path.join(tempfile.gettempdir(), 'hg_tag_alive.json')
        except Exception:
            return ''

    def _load_alive_disk(self):
        p = self._tag_cache_file()
        if not p or not os.path.exists(p):
            return
        try:
            with open(p, 'r') as f:
                obj = json.load(f)
            if isinstance(obj, dict) and time.time() - float(obj.get('_ts', 0)) < 21600:
                for k, v in (obj.get('tags') or {}).items():
                    _ALIVE_TAGS.setdefault(k, v)
        except Exception:
            pass

    def _save_alive_disk(self):
        p = self._tag_cache_file()
        if not p:
            return
        try:
            with open(p, 'w') as f:
                json.dump({'_ts': time.time(), 'tags': _ALIVE_TAGS}, f, ensure_ascii=False)
        except Exception:
            pass

    def _warm_tags(self, block=False):
        self._load_alive_disk()
        # 默认不全量扫标签；网络失败保持 unknown，不能缓存为永久空分类。
        if not self._tag_probe or self._tag_warming or self._stopped:
            return
        self._tag_warming = True
        def job():
            try:
                deadline = time.monotonic() + 16
                names = list(dict.fromkeys(t for g in self._tag_groups() for t in g['tags']))
                for name in names[:12]:
                    if self._stopped or deadline - time.monotonic() < 0.2:
                        break
                    d = self._req('/api/videos/tag/%s?page=1' % urllib.parse.quote(name),
                                  timeout=min(3, deadline - time.monotonic()), retries=0)
                    if isinstance(d, dict) and isinstance(d.get('pagination'), dict):
                        _ALIVE_TAGS[name] = self._num(d['pagination'].get('total'))
                self._save_alive_disk()
            finally:
                self._tag_warming = False
        if block:
            job()
        else:
            threading.Thread(target=job, daemon=True).start()

    def _tag_menu(self, tags):
        """二级选项必须是 {n:显示名, v:提交值} —— 缺 n/v 壳会渲染成空白圆圈"""
        snap = set()
        for g, arr in ALIVE_SNAPSHOT.items():
            snap.update(arr)
        out = []
        for t in tags:
            n = _ALIVE_TAGS.get(t)
            if n is not None:
                if n <= 0:
                    continue
            elif snap and t not in snap:
                continue
            out.append({'n': t, 'v': t})
        return out

    def _classes(self):
        """一级分类：严格 8 个以内；实测站点只有 4 条独立序列
        cat:ai-duanju ≡ sort:popular ≡ rec:home ≡ feed:recommend（同一序列）
        sort:new ≡ /api/home/latest；post:remen-chigua ⊂ post:all"""
        if self._cats:
            return self._cats
        cats = []
        v = self._req('/api/site/categories/video', ttl=1800)
        icon = {'ai-duanju': '🎭', 'ai-manju': '🎨', 'ai-mogai': '🌀', 'ai-huanlian': '🔄'}
        if v:
            for c in (v.get('items') or []):
                route = str(c.get('route') or '')
                if not route:
                    continue
                probe = self._req('/api/videos/category/%s?page=1' % urllib.parse.quote(route), ttl=1800)
                if not (probe and (probe.get('items') or [])):
                    continue
                cats.append({'type_id': 'cat:' + route,
                             'type_name': '%s %s' % (icon.get(route, '📺'), c.get('name') or route)})
        cats.append({'type_id': 'sort:new', 'type_name': '🆕 最近更新'})
        cats.append({'type_id': 'rank:hot', 'type_name': '🏆 热播榜'})
        cats.append({'type_id': 'post:all', 'type_name': '💬 全部吃瓜'})
        cats.append({'type_id': 'post:ai-yuanchuang', 'type_name': '💬 AI原创'})
        cats.append({'type_id': 'mirror', 'type_name': '🌐 线路自检'})
        if len(cats) > 8:
            cats = [c for c in cats if c['type_id'] != 'mirror']
        cats = cats[:8]
        self._cats = cats
        return cats

    def _filters(self, tid):
        """二级目录：宿主标准格式 filters[tid] = [{key,name,value:[{n,v}]}]"""
        tid = str(tid)
        groups = self._tag_groups()
        name2g = {g['name']: g for g in groups}
        if tid.startswith('cat:ai-duanju'):
            want = ['短剧题材', '短剧架空', '短剧男频', '短剧女频', '短剧伦理',
                    '短剧共用库', '成人外貌', '成人玩法', '成人场景']
        elif tid.startswith('cat:ai-manju'):
            want = ['短剧题材', '短剧架空', '短剧伦理', '成人场景']
        elif tid.startswith('post:'):
            return []
        else:
            want = ['短剧题材', '短剧伦理', '成人场景']
        out = []
        for idx, gname in enumerate(want):
            g = name2g.get(gname)
            if not g:
                continue
            items = self._tag_menu(g['tags'])
            if not items:
                continue
            out.append({'key': 'tag%d' % idx, 'name': gname,
                        'value': [{'n': '全部', 'v': ''}] + items})
        return out

    # ================= 首页 / 列表 =================
    def homeContent(self, filter=False):
        classes = self._classes()
        self._warm_tags(block=False)
        filters = {}
        for c in classes:
            tid = c['type_id']
            if tid.startswith('post:') or tid == 'mirror' or tid.startswith('tag:'):
                continue
            try:
                f = self._filters(tid)
                if f:
                    filters[tid] = f
            except Exception as e:
                self.log.warning('filters fail %s %s' % (tid, e))
        try:
            home_list = self._home_list()
        except Exception:
            home_list = []
        self._img_warm([c.get('vod_pic') for c in home_list], limit=6)
        return {'class': classes, 'filters': filters, 'list': home_list}

    def _home_list(self):
        """首页推荐：短剧热门 + 榜单 + 最近更新 混合去重"""
        out, seen = [], set()
        for path in ('/api/videos/category/ai-duanju?page=1&sort=hot',
                     '/api/ranks/hot',
                     '/api/videos/sort/new?page=1'):
            d = self._req(path, ttl=180) or {}
            for x in (d.get('items') or []):
                c = self._v_card(x)
                if not c or c['vod_id'] in seen:
                    continue
                seen.add(c['vod_id'])
                out.append(c)
                if len(out) >= 30:
                    return out
        return out

    def homeVideoContent(self):
        return {'list': self._home_list()}

    def _v_list(self, tid, pg, tag):
        # 分类接口不接受 tag 参数（400），二级目录直接走全局标签接口
        if tag:
            return self._req('/api/videos/tag/%s?page=%d' % (urllib.parse.quote(tag), pg)) or {}
        if tid.startswith('cat:'):
            route = tid[4:]
            return self._req('/api/videos/category/%s?page=%d&sort=hot'
                             % (urllib.parse.quote(route), pg)) or {}
        if tid.startswith('sort:'):
            return self._req('/api/videos/sort/%s?page=%d' % (tid[5:], pg)) or {}
        if tid.startswith('orig:'):
            return self._req('/api/videos?page=%d&is_original=1' % pg) or {}
        if tid.startswith('rank:'):
            if pg > 1:
                return {'items': [], 'pagination': {'page': pg, 'pages': 1, 'total': 0, 'size': 20}}
            d = dict(self._req('/api/ranks/%s' % tid[5:]) or {})
            n = len(d.get('items') or [])
            d['pagination'] = {'page': 1, 'pages': 1, 'total': n, 'size': n or 20}
            return d
        if tid.startswith('tag:'):
            return self._req('/api/videos/tag/%s?page=%d'
                             % (urllib.parse.quote(tid[4:]), pg)) or {}
        return self._req('/api/videos?page=%d' % pg) or {}

    def _v_card(self, it):
        rk = []
        ec = self._num(it.get('episode_count'))
        if ec:
            rk.append(('全%d集' if it.get('is_finished') else '更新至%d集') % ec)
        if it.get('score'):
            rk.append('%s分' % it['score'])
        if it.get('is_original'):
            rk.insert(0, '原创')
        title = str(it.get('title') or '').strip()
        if not title:
            return None
        return {'vod_id': 'v_' + str(it.get('id') or it.get('video_id') or ''),
                'vod_name': title,
                'vod_pic': self._pic(it.get('cover')),
                'vod_remarks': ' · '.join(rk),
                'vod_year': self._year(it.get('created_at') or it.get('publish_time'))}

    def _p_list(self, route, pg):
        if route in ('all', ''):
            return self._req('/api/posts?page=%d' % pg) or {}
        return self._req('/api/posts/category/%s?page=%d'
                         % (urllib.parse.quote(route), pg)) or {}

    def _p_card(self, it):
        hot = self._num(it.get('hot'))
        title = str(it.get('title') or '').strip()
        if not title:
            return None
        return {'vod_id': 'p_' + str(it.get('id') or ''),
                'vod_name': title,
                'vod_pic': self._pic(it.get('cover')),
                'vod_remarks': ('🔥 %s' % self._hot_txt(hot)) if hot else '💬 吃瓜',
                'vod_year': self._year(it.get('publish_time') or it.get('created_at'))}

    def categoryContent(self, tid, pg, filter, extend):
        tid = str(tid)
        pg = self._num(pg, 1) or 1
        extend = extend or {}
        if tid == 'mirror':
            cards = []
            res = {}

            def work(h):
                res[h] = self._probe(h, timeout=8)

            ths = []
            for h in self._pool:
                th = threading.Thread(target=work, args=(h,))
                th.daemon = True
                th.start()
                ths.append(th)
            for th in ths:
                th.join(10)
            for i, h in enumerate(self._pool):
                ok = res.get(h, False)
                cards.append({
                    'vod_id': 'm_%d' % i,
                    'vod_name': '线路 %d %s' % (i + 1, h.replace('https://', '')),
                    'vod_pic': '',
                    'vod_remarks': ('✅ 在线 · 当前' if h == self.host else '✅ 在线') if ok else '❌ 不可达',
                })
            return {'list': cards, 'page': 1, 'pagecount': 1,
                    'limit': len(cards), 'total': len(cards)}
        tag = ''
        for k, v in extend.items():
            if k in ('全部', ''):
                continue
            if v:
                tag = str(v)
                break
        if tid.startswith('post:'):
            d = self._p_list(tid[5:], pg)
            cards = [c for c in (self._p_card(x) for x in (d.get('items') or [])) if c]
        else:
            d = self._v_list(tid, pg, tag)
            cards = [c for c in (self._v_card(x) for x in (d.get('items') or [])) if c]
        pag = d.get('pagination') or {}
        if not pag and (d.get('total') or d.get('page')):
            total = self._num(d.get('total'), 0)
            size = self._num(d.get('size'), 20) or 20
            pag = {'page': pg, 'size': size, 'total': total,
                   'pages': max(1, (total + size - 1) // size) if total else 0}
        if not cards:
            return {'list': [], 'page': pg, 'pagecount': pg, 'limit': 20, 'total': 0}
        self._img_warm([c.get('vod_pic') for c in cards], limit=6)
        return {'list': cards, 'page': pg,
                'pagecount': self._num(pag.get('pages'), pg + 1) or (pg + 1),
                'limit': self._num(pag.get('size'), 20) or 20,
                'total': self._num(pag.get('total'), pg * 20) or (pg * 20)}

    # ================= 详情 =================
    def detailContent(self, ids):
        if not ids or (isinstance(ids, (list, tuple)) and not ids[0]):
            return {'list': []}
        raw = str(ids[0] if isinstance(ids, (list, tuple)) else ids).strip()
        if not re.fullmatch(r'(?:[vpm]_)?\d+', raw):
            return {'list': []}
        if raw.startswith('p_'):
            return self._detail_post(raw[2:])
        if raw.startswith('m_'):
            return self._detail_mirror(raw[2:])
        if raw.startswith('v_'):
            raw = raw[2:]
        return self._detail_video(raw)

    def _detail_video(self, vid):
        d = self._req('/api/videos/%s' % vid)
        if not d:
            return {'list': []}
        eps = sorted((d.get('episodes') or []), key=lambda x: self._num(x.get('ep_num')))
        parts, parts_h, seen = [], [], set()
        for e in eps:
            n = self._num(e.get('ep_num'))
            if n <= 0 or n in seen:
                continue
            seen.add(n)
            name = self._ep(e.get('title'), n)
            parts.append('%s$v_%s@@%d' % (name, vid, n))
            parts_h.append('%s$h_%s@@%d' % (name, vid, n))
        if not parts:
            parts = ['正片$v_%s@@1' % vid]
            parts_h = ['正片$h_%s@@1' % vid]

        meta = []
        au = (d.get('author') or {}).get('name')
        if au:
            meta.append('作者：' + str(au))
        if d.get('created_at'):
            meta.append('上线：' + str(d['created_at'])[:10])
        if d.get('tags'):
            meta.append('标签：' + '、'.join([str(x) for x in d['tags'][:6]]))
        if d.get('duration'):
            meta.append('单集时长：%s秒' % d['duration'])
        if d.get('score'):
            meta.append('评分：%s' % d['score'])
        counts = d.get('counts') or {}
        if counts.get('hot'):
            meta.append('热度：' + self._hot_txt(counts['hot']))
        content = (('📋 ' + '  |  '.join(meta) + '\n\n') if meta else '') + self._clean(d.get('description'))
        ec = len(parts)
        return {'list': [{
            'vod_id': 'v_' + vid,
            'vod_name': str(d.get('title') or ''),
            'vod_pic': self._pic(d.get('cover')),
            'vod_year': self._year(d.get('created_at')),
            'vod_area': '黄果短剧',
            'vod_remarks': ('全%d集' % ec) if d.get('is_finished') else ('更新至%d集' % ec),
            'vod_actor': ', '.join([str(a.get('name') or '') for a in (d.get('actors') or [])][:6]),
            'vod_director': str(au or ''),
            'vod_content': content.strip(),
            # 原画排第一：TS + H.264 全播放器兼容；HEVC 是 fMP4/H.265 仅部分支持
            'vod_play_from': '🎬原画(H.264)$$$🪶省流(HEVC)',
            'vod_play_url': '#'.join(parts) + '$$$' + '#'.join(parts_h),
        }]}

    def _detail_post(self, pid):
        d = self._req('/api/posts/%s' % pid)
        if not d:
            return {'list': []}
        html = str(d.get('content') or '')
        imgs, seen = [], set()
        for u in re.findall(r'(?:data-src|src)="(https?://[^"]+)"', html):
            if u in seen or 'cover-placeholder' in u:
                continue
            seen.add(u)
            imgs.append(u)
        text = self._clean(re.sub(r'<img[^>]*>', '', html))
        imgs = [self._media_safe_url(u) for u in imgs]
        pb = self._req('/api/posts/%s/playback' % pid, method='POST', ttl=60, retries=1, timeout=16) or {}
        vids = list(dict.fromkeys(self._media_safe_url(u) for u in
                    (self._stream_url(v) for v in (pb.get('videos') or [])) if u))
        fallback = self._stream_url(d.get('video_url'))
        if not vids and fallback:
            vids = [self._media_safe_url(fallback)]

        froms, urls = [], []
        if vids:
            eps = (['正片$' + vids[0]] if len(vids) == 1
                   else ['视频%02d$%s' % (i + 1, u) for i, u in enumerate(vids)])
            froms.append('🎬 帖子视频')
            urls.append('#'.join(eps))
        if imgs:
            proxied = [self._proxy_http(u) for u in imgs]
            if all(proxied):
                froms.append('🖼️ 帖子图集')
                urls.append('查看图集(%d张)$pics://%s' % (len(imgs), '&&'.join(proxied)))
            else:
                self.log.warning(self.last_diagnostic)
        if len(text) > 300:
            froms.append('📖 正文')
            urls.append('正文$novel://' + urllib.parse.quote(json.dumps(
                {'title': str(d.get('title') or ''), 'content': text[:30000]}, ensure_ascii=False)))
        if not froms:
            froms.append('📄 图文')
            urls.append('正文$novel://' + urllib.parse.quote(json.dumps(
                {'title': str(d.get('title') or ''), 'content': text or '暂无内容'},
                ensure_ascii=False)))

        meta = []
        if d.get('publish_time'):
            meta.append('发布：' + str(d['publish_time'])[:10])
        if (d.get('author') or {}).get('name'):
            meta.append('作者：' + str(d['author']['name']))
        if d.get('tags'):
            meta.append('标签：' + '、'.join([str(x) for x in d['tags'][:8]]))
        body = (('📋 ' + '  |  '.join(meta) + '\n\n') if meta else '') + text[:600]
        return {'list': [{
            'vod_id': 'p_' + pid,
            'vod_name': str(d.get('title') or ''),
            'vod_pic': self._pic(imgs[0] if imgs else d.get('cover')),
            'vod_year': self._year(d.get('publish_time') or d.get('created_at')),
            'vod_area': '黄果吃瓜',
            'vod_remarks': '🎬%d 🖼️%d' % (len(vids), len(imgs)),
            'vod_content': body.strip(),
            'vod_play_from': '$$$'.join(froms),
            'vod_play_url': '$$$'.join(urls),
        }]}

    def _detail_mirror(self, idx):
        i = self._num(idx, 0)
        hosts = self._pool
        if i >= len(hosts):
            return {'list': []}
        h = hosts[i]
        ok = self._probe(h, timeout=8)
        body = ('🌐 线路 %d / %d\n\n地址：%s\n状态：%s\n当前使用：%s\n\n'
                '自动切换：请求失败会自动轮换到下一个可用线路，无需手动干预。\n'
                '手动锁定：把该地址填进源配置的 ext 里 {"host":"%s"} 即可固定。\n'
                '泛解析后缀：%s（任意三字母子域均可用，如 abc.%s）'
                % (i + 1, len(hosts), h, '✅ 在线' if ok else '❌ 不可达',
                   self.host, h, '、'.join(WILD_SUFFIX), WILD_SUFFIX[0]))
        return {'list': [{
            'vod_id': 'm_' + str(i),
            'vod_name': '线路 %d %s' % (i + 1, h.replace('https://', '')),
            'vod_pic': '',
            'vod_year': '',
            'vod_area': '线路自检',
            'vod_remarks': '✅ 在线' if ok else '❌ 不可达',
            'vod_content': body,
            'vod_play_from': '🌐 线路',
            'vod_play_url': '使用该线路$mirror://%d' % i,
        }]}

    # ================= 搜索 =================
    def searchContent(self, key, quick, pg='1'):
        pg = max(1, self._num(pg, 1))
        key = str(key or '').strip()
        if not key:
            return {'list': [], 'page': pg, 'pagecount': pg}
        out, seen, pages = [], set(), []
        for suffix, card in (('', self._v_card), ('&type=post', self._p_card)):
            d = self._req('/api/search?q=%s&page=%d%s' % (
                urllib.parse.quote(key, safe=''), pg, suffix)) or {}
            for item in d.get('items') or []:
                c = card(item)
                if c and c['vod_id'] not in seen:
                    seen.add(c['vod_id'])
                    out.append(c)
            pag = d.get('pagination') or {}
            pages.append(self._num(pag.get('pages'), pg))
        return {'list': out, 'page': pg, 'pagecount': max([pg] + pages)}

    # ================= 代理基础 =================
    def _proxy_base(self):
        """只信任宿主提供的 HTTP 代理 URL，保留 do=py 与其它原始路由参数。"""
        try:
            b = str(self.getProxyUrl() or '').strip()
            p = urllib.parse.urlsplit(b)
        except Exception:
            return ''
        if p.scheme not in ('http', 'https') or not p.netloc or p.fragment:
            return ''
        fields = [s for s in p.query.split('&') if s and
                  urllib.parse.unquote(s.split('=', 1)[0]) not in ('url', 'type', 't')]
        if not any(s.split('=', 1)[0] == 'do' for s in fields):
            fields.append('do=py')
        root = urllib.parse.urlunsplit((p.scheme, p.netloc, p.path, '', ''))
        return root + '?' + '&'.join(fields) + '&'

    def _proxy_http(self, raw, typ='img'):
        base = self._proxy_base()
        if not base:
            self.last_diagnostic = '宿主未提供 getProxyUrl() HTTP 代理能力，图集不可加载；封面仍可用 proxy://。'
            return ''
        return base + 'type=' + typ + '&url=' + urllib.parse.quote(raw, safe='')

    @staticmethod
    def _proxy_proto():
        return 'proxy://do=py&type=img&url='

    def _fetch_bytes(self, url, referer=None, timeout=8):
        return self._http_raw(url, referer=referer, timeout=timeout, max_bytes=_IMG_WIRE_MAX)

    # ================= 图片 =================
    def _img_url(self, u):
        """图片地址换到可解密的 CDN 域（同签名跨域通用）"""
        m = re.match(r'https?://([^/]+)(/.*)$', str(u or ''))
        if not m:
            return str(u or '')
        host, path = m.group(1), m.group(2)
        if 'gwvoos.com' not in host and 'aluxvl' not in host:
            return u
        return 'https://%s%s' % (self._img_host(), path)

    def _img_url_to(self, u, host):
        m = re.match(r'https?://([^/]+)(/.*)$', str(u or ''))
        if not m:
            return u
        h, path = m.group(1), m.group(2)
        if 'gwvoos.com' not in h and 'aluxvl' not in h:
            return u
        return 'https://%s%s' % (host, path)

    def _img_host(self):
        """图片域择优：按实测平均耗时选，失败自动降级"""
        with _IMG_LOCK:
            best = None
            for h in _IMG_HOSTS:
                st = _IMG_STAT.get(h)
                if st and st[0] > 0:
                    avg = st[1] / st[0]
                    if best is None or avg < best[1]:
                        best = (h, avg)
            return best[0] if best else _IMG_HOSTS[0]

    @staticmethod
    def _img_cache_key(u):
        """只去已证实的易变 auth_key；保留尺寸/格式/其它查询，不解码签名。"""
        p = urllib.parse.urlsplit(str(u or ''))
        shared = p.hostname and (p.hostname.endswith('.gwvoos.com') or 'aluxvl' in p.hostname)
        query = '&'.join(x for x in p.query.split('&') if x and
                         urllib.parse.unquote(x.split('=', 1)[0]).lower() != 'auth_key')
        return 'hg-img-v31:' + ('' if shared else p.netloc.lower()) + p.path + ('?' + query if query else '')

    def _img_disk_path(self, k):
        try:
            d = os.path.join(tempfile.gettempdir(), 'hg_img_cache_v31')
            os.makedirs(d, exist_ok=True)
            return os.path.join(d, hashlib.sha256(k.encode('utf-8')).hexdigest() + '.bin')
        except Exception:
            return ''

    @staticmethod
    def _img_mem_put(k, b, expiry):
        with _IMG_LOCK:
            _IMG_CACHE[k] = (expiry, b)
            _IMG_CACHE.move_to_end(k)
            size = sum(len(v[1]) for v in _IMG_CACHE.values())
            while _IMG_CACHE and (len(_IMG_CACHE) > _IMG_CACHE_MAX or size > _IMG_CACHE_BYTES):
                _, old = _IMG_CACHE.popitem(last=False)
                size -= len(old[1])

    def _img_get(self, k):
        now = time.time()
        with _IMG_LOCK:
            hit = _IMG_CACHE.get(k)
            if hit and now < hit[0]:
                _IMG_CACHE.move_to_end(k)
                return hit[1]
            _IMG_CACHE.pop(k, None)
        p = self._img_disk_path(k)
        if not p:
            return None
        try:
            with _IMG_DISK_LOCK:
                st = os.stat(p)
                if st.st_mtime + _IMG_TTL <= now or not 0 < st.st_size <= _IMG_ITEM_MAX:
                    os.unlink(p)
                    return None
                with open(p, 'rb') as f:
                    b = f.read(_IMG_ITEM_MAX + 1)
            if b and len(b) <= _IMG_ITEM_MAX and _img_is_plain(b):
                self._img_mem_put(k, b, st.st_mtime + _IMG_TTL)
                return b
        except OSError:
            pass
        return None

    def _img_put(self, k, b):
        if not b or len(b) > _IMG_ITEM_MAX or not _img_is_plain(b):
            return
        self._img_mem_put(k, b, time.time() + _IMG_TTL)
        p = self._img_disk_path(k)
        if not p:
            return
        tmp = ''
        try:
            with _IMG_DISK_LOCK:
                with tempfile.NamedTemporaryFile(dir=os.path.dirname(p), suffix='.tmp', delete=False) as f:
                    tmp = f.name
                    f.write(b)
                    f.flush()
                os.replace(tmp, p)
                tmp = ''
                files, total = [], 0
                now = time.time()
                for ent in os.scandir(os.path.dirname(p)):
                    if not ent.name.endswith(('.bin', '.tmp')) or not ent.is_file(follow_symlinks=False):
                        continue
                    st = ent.stat(follow_symlinks=False)
                    if st.st_mtime + _IMG_TTL <= now or st.st_size > _IMG_ITEM_MAX:
                        os.unlink(ent.path)
                        continue
                    files.append((st.st_mtime, st.st_size, ent.path))
                    total += st.st_size
                files.sort()
                while files and (total > _IMG_DISK_MAX or len(files) > _IMG_DISK_COUNT):
                    _, size, old = files.pop(0)
                    os.unlink(old)
                    total -= size
        except OSError:
            pass
        finally:
            if tmp:
                try:
                    os.unlink(tmp)
                except OSError:
                    pass

    def _img_warm(self, urls, limit=6):
        """每实例至多一条后台队列；与壳请求完全共用 singleflight 和信号量。"""
        with self._lock:
            for u in urls[:limit]:
                raw = self._parse_proxy_param(u).get('url') or ''
                if raw:
                    self._warm_queue[self._img_cache_key(raw)] = raw
            while len(self._warm_queue) > 12:
                self._warm_queue.popitem(last=False)
            if self._warm_running or not self._warm_queue or self._stopped:
                return
            self._warm_running = True

        def job():
            while True:
                with self._lock:
                    if self._stopped or not self._warm_queue:
                        self._warm_running = False
                        return
                    _, raw = self._warm_queue.popitem(last=False)
                try:
                    self._p_img(raw)
                except Exception:
                    pass
        threading.Thread(target=job, daemon=True).start()

    def _img_resign(self, u, timeout=None):
        """续签不缓存；API 返回 URL 而非明文图像。"""
        try:
            txt = self._fetch(self.host.rstrip('/') + '/api/edge/image',
                              data={'url': u}, method='POST', timeout=min(4, timeout or 4)).strip()
            obj, _ = json.JSONDecoder().raw_decode(txt)
            nu = self._stream_url(obj.get('url') or (obj.get('data') or {}).get('url'))
            return nu or u
        except Exception as e:
            self.log.warning('image resign failed: %s' % type(e).__name__)
            return u

    @staticmethod
    def _img_response(b):
        ct = _img_mime(b)
        return [200, ct, {'Content-Type': ct, 'Content-Length': str(len(b)),
                          'Cache-Control': 'max-age=86400', 'Access-Control-Allow-Origin': '*'}, b]

    def _p_img(self, raw):
        # 参数解码只发生在 _parse_proxy_param；这里绝不再 unquote。
        deadline = time.monotonic() + self.img_budget
        u = self._stream_url(raw)
        if not u:
            return [400, 'text/plain', {}, b'invalid image URL']
        key = self._img_cache_key(u)
        hit = self._img_get(key)
        if hit is not None:
            return self._img_response(hit)
        with _IMG_LOCK:
            now = time.monotonic()
            for old in [k for k, v in _IMG_FLIGHTS.items() if v['event'].is_set() and now - v['done'] > 2]:
                _IMG_FLIGHTS.pop(old, None)
            flight = _IMG_FLIGHTS.get(key)
            leader = flight is None
            if leader:
                if len(_IMG_FLIGHTS) >= 64:
                    return [503, 'text/plain', {}, b'image queue full']
                flight = {'event': threading.Event(), 'done': 0, 'result': None}
                _IMG_FLIGHTS[key] = flight
        if not leader:
            if not flight['event'].wait(max(0, deadline - time.monotonic())):
                return [504, 'text/plain', {}, b'image wait deadline']
            return flight['result']
        result = [504, 'text/plain', {}, b'image deadline']
        acquired = False
        try:
            acquired = _IMG_SEM.acquire(timeout=max(0, deadline - time.monotonic()))
            if acquired and time.monotonic() < deadline and not self._stopped:
                hit = self._img_get(key)
                result = self._img_response(hit) if hit is not None else self._p_img_locked(u, key, deadline)
        except Exception as e:
            self.log.warning('image pipeline: %s' % type(e).__name__)
            result = [502, 'text/plain', {}, b'image pipeline failed']
        finally:
            if acquired:
                _IMG_SEM.release()
            with _IMG_LOCK:
                flight['result'] = result
                flight['done'] = time.monotonic()
                flight['event'].set()
                if result[0] == 200:
                    _IMG_FLIGHTS.pop(key, None)
        return result

    def _img_decode(self, b, deadline):
        if _img_is_plain(b):
            return b
        stripped = b.strip()
        # hex 只是传输形式检测；解密后仍必须验证，站点部分 hex 本身并非本协议。
        if len(stripped) >= 32 and len(stripped) % 2 == 0 and re.fullmatch(b'[0-9a-fA-F]+', stripped):
            b = binascii.unhexlify(stripped)
        if len(b) > _IMG_ITEM_MAX:
            raise ValueError('image too large')
        if not _IMG_AES_SEM.acquire(timeout=max(0, deadline - time.monotonic())):
            raise TimeoutError('AES queue deadline')
        try:
            if _FastAES is not None and not self._std:
                n = len(b)
                dec = _FastAES.new(IMG_KEY, _FastAES.MODE_CBC, IMG_IV).decrypt(b + b'\x00' * ((-n) % 16))[:n]
            else:
                dec = _aes_cbc_dec(b, deadline=deadline)
        finally:
            _IMG_AES_SEM.release()
        if time.monotonic() >= deadline:
            raise TimeoutError('image decrypt deadline')
        if not _img_is_plain(dec):
            raise ValueError('image plaintext invalid')
        return dec

    def _p_img_locked(self, u, key, deadline):
        """优先当前签名域的 WebP，再原图/已知镜像；总预算不因重签重置。"""
        def candidates(raw):
            # 当前主机证书/握手失败时先试 .webp 表示，再原图；只切同一签名的资源。
            p = urllib.parse.urlsplit(raw)
            known = p.hostname and (p.hostname.endswith('.gwvoos.com') or 'aluxvl' in p.hostname)
            out = []
            if known and re.search(r'\.(jpe?g|png)$', p.path, re.I):
                out.append(urllib.parse.urlunsplit((p.scheme, p.netloc, p.path + '.webp', p.query, '')))
            out.append(raw)
            if known:
                for h in ('pic.gwvoos.com', 'new2.gwvoos.com'):
                    alt = self._img_url_to(raw, h)
                    if alt not in out:
                        out.append(alt)
            return out
        todo, tried = candidates(u), set()
        resigned = False
        while todo and time.monotonic() < deadline:
            cand = todo.pop(0)
            if cand in tried:
                continue
            tried.add(cand)
            t0 = time.monotonic()
            try:
                b = self._fetch_bytes(cand, referer='https://%s/' % urllib.parse.urlsplit(cand).netloc,
                                      timeout=min(1.8, max(0.01, deadline - t0)))
                if not b:
                    raise ValueError('empty image')
                b = self._img_decode(b, deadline)
                if len(b) > _IMG_ITEM_MAX or time.monotonic() >= deadline:
                    raise TimeoutError('image deadline')
                self._img_put(key, b)
                return self._img_response(b)
            except urllib.error.HTTPError as e:
                if not resigned and e.code in (401, 403, 404, 410) and deadline - time.monotonic() > 0.2:
                    resigned = True
                    nu = self._img_resign(u, timeout=min(4, deadline - time.monotonic()))
                    if nu != u:
                        todo = candidates(nu) + todo
            except TimeoutError:
                if time.monotonic() >= deadline:
                    break
            except Exception:
                pass
        return [504 if time.monotonic() >= deadline else 502, 'text/plain', {}, b'image unavailable']

    # ================= 分片（m3u8 改写）=================
    @staticmethod
    def _seg_key(u):
        m = re.match(r'https?://[^/]+(/.*)$', str(u or ''))
        return m.group(1) if m else str(u or '')

    def _p_m3u8(self, raw):
        """取清单 → 分片/密钥全部改写回环代理（壳侧仍直连播放，不走这里）"""
        u = str(raw or '').strip()
        if not u.startswith('http'):
            return [404, 'text/plain', {}, b'no url']
        try:
            txt = self._fetch_bytes(u, timeout=25).decode('utf-8', 'ignore')
        except Exception as e:
            return [502, 'text/plain', {}, ('m3u8 fail ' + str(e)[:80]).encode('utf-8')]
        if '#EXTM3U' not in txt:
            return [404, 'text/plain', {}, b'not m3u8']
        base = u.rsplit('/', 1)[0] + '/'
        pb = self._proxy_base()
        if not pb:
            return [503, 'text/plain', {}, b'host proxy unavailable']
        out = []
        for ln in txt.splitlines():
            s = ln.strip()
            if not s:
                out.append(ln)
                continue
            if s.startswith('#'):
                if 'URI="' in s:
                    def repl(mo):
                        uri = mo.group(1)
                        full = uri if uri.startswith('http') else urllib.parse.urljoin(base, uri)
                        return 'URI="%s"' % self._proxy_http(full, 'ts')
                    s = re.sub(r'URI="([^"]+)"', repl, s)
                out.append(s)
                continue
            full = s if s.startswith('http') else urllib.parse.urljoin(base, s)
            out.append(self._proxy_http(full, 'm3u8' if '.m3u8' in full.split('?')[0] else 'ts'))
        body = ('\n'.join(out) + '\n').encode('utf-8')
        return [200, 'application/vnd.apple.mpegurl',
                {'Content-Type': 'application/vnd.apple.mpegurl',
                 'Access-Control-Allow-Origin': '*', 'Cache-Control': 'no-cache'}, body]

    def _p_ts(self, raw):
        u = str(raw or '').strip()
        if not u.startswith('http'):
            return [404, 'text/plain', {}, b'no url']
        try:
            b = self._fetch_bytes(u, timeout=40)
        except Exception as e:
            return [502, 'text/plain', {}, ('seg fail ' + str(e)[:80]).encode('utf-8')]
        ct = 'application/octet-stream' if len(b) < 64 else 'video/mp2t'
        if len(b) >= 8 and b[4:8] == b'ftyp':
            ct = 'video/mp4'
        elif '.m4s' in u.split('?')[0]:
            ct = 'video/iso.segment'
        return [200, ct, {'Content-Type': ct, 'Content-Length': str(len(b)),
                          'Access-Control-Allow-Origin': '*',
                          'Cache-Control': 'max-age=3600'}, b]

    @staticmethod
    def _parse_proxy_param(p):
        """Only decode the outer query envelope; preserve URL signatures byte-for-byte."""
        if isinstance(p, dict):
            return dict(p)
        if not isinstance(p, str):
            return {}
        s = p.strip()
        if not s:
            return {}
        if s.startswith('{'):
            try:
                obj = json.loads(s)
                return obj if isinstance(obj, dict) else {}
            except Exception:
                return {}
        if s.startswith(('http://', 'https://')):
            parsed = urllib.parse.urlsplit(s)
            fields = dict(urllib.parse.parse_qsl(parsed.query, keep_blank_values=True))
            if 'url' in fields and ('type' in fields or 'do' in fields or 't' in fields):
                return fields
            return {'url': s}
        for prefix in ('proxy://', 'local://', '/proxy?'):
            if s.startswith(prefix):
                s = s[len(prefix):]
                break
        s = s.lstrip('?&')
        if s.startswith(('http%3A', 'https%3A', 'http%3a', 'https%3a')):
            return {'url': urllib.parse.unquote(s)}
        return dict(urllib.parse.parse_qsl(s, keep_blank_values=True)) if '=' in s else {}

    def localProxy(self, param):
        """PeekPro 1.5.7: [status, mime, body, headers].

        宿主 proxy_handler.handle_proxy 只对 result[2] 的 bytes 做
        base64 编码，并自动追加 result[4]=1；正文必须放第三项。
        内部处理器仍保留 headers/body 布局，在唯一出口转换。
        """
        result = self._local_proxy_internal(param)
        if isinstance(result, (list, tuple)) and len(result) == 4:
            status, mime, headers, body = result
            return [status, mime, body, headers]
        return result

    def _local_proxy_internal(self, param):
        try:
            p = self._parse_proxy_param(param)
            if not p:
                return [400, 'text/plain', {}, b'bad param']
            url = p.get('url') or ''
            if isinstance(url, (list, tuple)):
                url = url[0] if url else ''
            typ = p.get('type') or p.get('t') or ''
            if isinstance(typ, (list, tuple)):
                typ = typ[0] if typ else ''
            typ = str(typ)
            if typ == 'img':
                return self._p_img(url)
            if typ == 'm3u8':
                return self._p_m3u8(url)
            if typ == 'ts':
                return self._p_ts(url)
            if str(url).startswith('http') and re.search(
                    r'\.(jpe?g|png|webp|gif|avif)(\?|$)', str(url), re.I):
                return self._p_img(url)
            return [404, 'text/plain', {}, b'unknown type']
        except Exception as e:
            return [500, 'text/plain', {}, ('err:' + str(e)[:120]).encode('utf-8')]

    # ================= 播放 =================
    def playerContent(self, flag, id, vipFlags=None):
        """parse=0 直连：壳播放器原生播 m3u8，比本地代理稳"""
        pid = str(id or '').strip()
        hdr = {'User-Agent': self.UA, 'Referer': self.host + '/'}

        if pid.startswith('mirror://'):
            i = self._num(pid[9:], 0)
            h = self._pool[i] if i < len(self._pool) else self.host
            self._dead.discard(h)
            self.host = h
            self._cache.clear()
            return {'parse': 1, 'url': h + '/', 'header': hdr}

        if pid.startswith('pics://'):
            urls = []
            base = self._proxy_base()
            for part in pid[7:].split('&&'):
                if not part:
                    continue
                if part.startswith(('http%3A', 'https%3A', 'http%3a', 'https%3a')):
                    part = urllib.parse.unquote(part)
                if base and part.startswith(base):
                    urls.append(part)
                elif part.startswith(('http://', 'https://')):
                    u = self._proxy_http(part)
                    if u:
                        urls.append(u)
            if not urls:
                return {'parse': 0, 'url': '', 'header': hdr,
                        'error': 'host image proxy unavailable', 'contentType': 'image'}
            return {'parse': 0, 'url': 'pics://' + '&&'.join(urls), 'header': hdr,
                    'contentType': 'image'}

        if pid.startswith('novel://'):
            return {'parse': 0, 'url': 'novel://' + urllib.parse.unquote(pid[9:]), 'header': hdr}

        if pid.startswith('http'):
            return {'parse': 0, 'url': pid, 'header': hdr}

        m = re.match(r'^([vh])_(\d+)@@(\d+)$', pid)
        if m:
            kind, vid, ep = m.group(1), m.group(2), m.group(3)
            d = self._req('/api/videos/%s/episodes/%s/playback' % (vid, ep),
                          method='POST', ttl=60, retries=2, timeout=20) or {}
            streams = d.get('streams') or {}
            key = 'hevc' if kind == 'h' else 'main'
            url = self._stream_url(streams.get(key))
            if not url:
                url = self._stream_url(streams.get('main'))
            if url:
                return {'parse': 0, 'url': url, 'header': hdr}
            self.log.warning('playback empty v=%s ep=%s' % (vid, ep))
            return {'parse': 0, 'url': '', 'header': hdr, 'error': 'playback unavailable'}

        if pid.startswith('m_'):
            return self.playerContent(flag, 'mirror://' + pid[2:], vipFlags)

        return {'parse': 1, 'url': self.host + '/' + (pid[1:] if pid.startswith('/') else pid),
                'header': hdr}

    def isVideoFormat(self, url):
        u = str(url or '')
        if u.startswith(('pics://', 'text://', 'proxy://', 'novel://')):
            return False
        return bool(re.search(r'\.(m3u8|mp4|flv|mkv|ts)(\?|$)', u))

    def manualVideoCheck(self):
        return False

    def _p_img_direct(self, raw):
        """Prewarm uses the same bounded singleflight path as foreground requests."""
        return self._p_img(raw)
