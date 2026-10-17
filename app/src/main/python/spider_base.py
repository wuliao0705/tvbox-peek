# -*- coding: utf-8 -*-
"""
TVBox 标准 csp_Spider 基类
对齐 webhtv/PeekPro 的 Chaquopy Python 源引擎

从零重写，只吸收 TVBox 生态的标准契约。
作者: 无聊
"""

import json
import re
import urllib.request
import urllib.parse
import gzip
import zlib


class SpiderBase:
    """TVBox 源基类。用户写的 .py 源继承此类。"""

    def init(self, extend=""):
        """初始化，extend 为扩展配置（JSON 字符串）"""
        return {}

    def homeContent(self, filter=False):
        """首页。返回 {class, filters}"""
        return {}

    def homeVideoContent(self):
        """首页推荐位"""
        return {}

    def categoryContent(self, tid, pg=1, filter=False, extend=None):
        """分类列表。tid=分类ID, pg=页码, filter=二级筛选"""
        return {}

    def detailContent(self, ids):
        """详情。ids 为视频ID列表"""
        return {}

    def searchContent(self, key, quick=False, pg=1):
        """搜索"""
        return {}

    def playerContent(self, flag, id, vipFlags=None):
        """播放。flag=线路名, id=地址"""
        return {}

    # ============ 工具方法（TVBox 标准） ============

    def fetch(self, url, headers=None):
        """HTTP GET，自动处理 gzip/编码"""
        if headers is None:
            headers = {}
        headers.setdefault("User-Agent",
            "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36")
        req = urllib.request.Request(url, headers=headers)
        try:
            resp = urllib.request.urlopen(req, timeout=15)
            data = resp.read()
            encoding = resp.headers.get("Content-Encoding", "")
            if encoding == "gzip":
                data = gzip.decompress(data)
            elif encoding == "deflate":
                data = zlib.decompress(data)
            # 编码兜底
            try:
                return data.decode("utf-8")
            except UnicodeDecodeError:
                try:
                    return data.decode("gbk")
                except UnicodeDecodeError:
                    return data.decode("utf-8", errors="ignore")
        except Exception as e:
            return ""

    def post(self, url, data=None, headers=None):
        """HTTP POST"""
        if headers is None:
            headers = {}
        headers.setdefault("User-Agent",
            "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36")
        body = None
        if data is not None:
            if isinstance(data, dict):
                body = urllib.parse.urlencode(data).encode("utf-8")
                headers.setdefault("Content-Type",
                    "application/x-www-form-urlencoded")
            elif isinstance(data, str):
                body = data.encode("utf-8")
            else:
                body = data
        req = urllib.request.Request(url, data=body, headers=headers)
        try:
            resp = urllib.request.urlopen(req, timeout=15)
            data = resp.read()
            return data.decode("utf-8", errors="ignore")
        except Exception as e:
            return ""

    def regStr(self, text, reg):
        """正则取第一个匹配组"""
        m = re.search(reg, text, re.S)
        return m.group(1).strip() if m else ""

    def regAll(self, text, reg):
        """正则取所有匹配"""
        return re.findall(reg, text, re.S)

    def html(self, text):
        """简易 HTML 解析（返回 BeautifulSoup 或降级）"""
        try:
            from bs4 import BeautifulSoup
            return BeautifulSoup(text, "html.parser")
        except ImportError:
            return text

    def localProxy(self, url):
        """本地代理（防盗链用），默认直返"""
        return url
