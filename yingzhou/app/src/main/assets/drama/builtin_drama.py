# 作者：无聊
"""映舟内置短剧 · 精选（公开免费源）。

内容为 Blender Foundation 开放电影（CC BY），经 Internet Archive 公开直链播放，
不内置任何第三方凭据、不绕付费墙。导入红果等自备短剧源后可在来源里切换。
"""
from base.spider import Spider as BaseSpider

# (id, 中文名, 原名, 分类, 备注, 简介, 海报, 正片直链)
_SERIES = [
    ("bbb", "大兔子班尼", "Big Buck Bunny", "animation", "全集 · 喜剧动画",
     "温顺的大兔子被三只小动物捉弄后展开反击。Blender 开放电影，CC BY。",
     "https://archive.org/services/img/BigBuckBunny_124",
     "https://archive.org/download/BigBuckBunny_124/Content/big_buck_bunny_720p_surround.mp4"),
    ("sintel", "辛特尔寻龙记", "Sintel", "animation", "全集 · 奇幻动画",
     "少女辛特尔穿越荒漠寻找幼龙伙伴。Blender 开放电影，CC BY。",
     "https://archive.org/services/img/Sintel",
     "https://archive.org/download/Sintel/sintel-2048-surround_512kb.mp4"),
    ("tos", "钢铁之泪", "Tears of Steel", "scifi", "全集 · 科幻短片",
     "四十年后，一群科学家重演阿姆斯特丹的往事试图拯救未来。Blender 开放电影，CC BY。",
     "https://archive.org/services/img/Tears-of-Steel",
     "https://archive.org/download/Tears-of-Steel/tears_of_steel_720p.mp4"),
    ("ed", "大象之梦", "Elephants Dream", "scifi", "全集 · 奇幻动画",
     "普罗格与伊莫在无尽机器中的旅程，首部开源电影。Blender 开放电影，CC BY。",
     "https://archive.org/services/img/ElephantsDream",
     "https://archive.org/download/ElephantsDream/ed_hd_512kb.mp4"),
    ("cosmos", "宇宙洗衣店", "Cosmos Laundromat", "animation", "全集 · 奇幻动画",
     "想结束一切的维克多遇见神秘推销员，得到重活一遍的机会。Blender 开放电影，CC BY。",
     "https://archive.org/services/img/CosmosLaundromatFirstCycle",
     "https://archive.org/download/CosmosLaundromatFirstCycle/Cosmos%20Laundromat%20-%20First%20Cycle%20(1080p).mp4"),
]

_CATEGORIES = [
    {"type_id": "featured", "type_name": "精选"},
    {"type_id": "animation", "type_name": "动画短剧"},
    {"type_id": "scifi", "type_name": "科幻短剧"},
]


class Spider(BaseSpider):
    def getName(self):
        return "映舟内置短剧 · 精选"

    def init(self, extend=""):
        pass

    def _card(self, row):
        sid, name, origin, _cat, remarks, intro, poster, _url = row
        return {"vod_id": sid, "vod_name": name, "vod_pic": poster,
                "vod_remarks": remarks, "vod_content": intro,
                "vod_actor": origin, "type_name": "内置精选"}

    def _rows(self, tid=""):
        if tid in ("", "featured"):
            return list(_SERIES)
        return [r for r in _SERIES if r[3] == tid]

    def homeContent(self, filter):
        return {"class": _CATEGORIES, "list": [self._card(r) for r in _SERIES]}

    def homeVideoContent(self):
        return {"list": [self._card(r) for r in _SERIES]}

    def categoryContent(self, tid, pg, filter, extend):
        rows = self._rows(str(tid or ""))
        return {"page": 1, "pagecount": 1, "limit": len(rows), "total": len(rows),
                "list": [self._card(r) for r in rows]}

    def searchContent(self, key, quick=False, pg="1"):
        word = str(key or "").strip().lower()
        rows = [r for r in _SERIES if word in (r[1] + r[2]).lower()] if word else []
        return {"page": 1, "pagecount": 1, "limit": len(rows), "total": len(rows),
                "list": [self._card(r) for r in rows]}

    def detailContent(self, ids):
        row = next((r for r in _SERIES if r[0] == str(ids[0])), None)
        if row is None:
            return {"list": []}
        card = self._card(row)
        card.update(vod_play_from="映舟精选", vod_play_url="全集$" + row[0])
        return {"list": [card]}

    def playerContent(self, flag, id, vipFlags):
        row = next((r for r in _SERIES if r[0] == str(id)), None)
        if row is None:
            raise ValueError("未知剧集：" + str(id))
        return {"parse": 0, "url": row[7], "format": "mp4", "header": {}}
