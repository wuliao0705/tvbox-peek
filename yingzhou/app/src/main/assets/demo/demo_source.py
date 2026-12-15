# 作者：无聊
"""映舟首方离线自检源：验证分页、筛选、token、图片/视频/字幕代理。"""
from pathlib import Path
from urllib.parse import urlencode
from base.spider import Spider as BaseSpider

class Spider(BaseSpider):
    def getName(self):
        return '映舟离线自检'

    def init(self, extend=''):
        self.root = Path(__file__).resolve().parent

    def _url(self, kind):
        return self.getProxyUrl() + urlencode({'type': kind})

    def _items(self):
        return [{'vod_id': 'demo-' + str(i), 'vod_name': '离线自检 ' + str(i),
                 'vod_pic': self._url('poster'), 'vod_remarks': '首方测试片 · 8秒',
                 'vod_content': '本片为映舟自生成测试图与音频，用于检查分类、封面、选集、字幕和播放。'}
                for i in range(1, 5)]

    def homeContent(self, filter):
        return {'class': [{'type_id': 'demo', 'type_name': '离线测试'}],
                'list': self._items()[:2],
                'filters': {'demo': [{'key': 'partition', 'name': '分区', 'value': [
                    {'n': '全部', 'v': ''}, {'n': '分区零', 'v': '0'}, {'n': '分区一', 'v': '1'}]}]}}

    def homeVideoContent(self):
        return {'list': self._items()}

    def categoryContent(self, tid, pg, filter, extend):
        data = self._items()
        partition = str((extend or {}).get('partition', ''))
        if partition in ('0', '1'):
            data = [v for i, v in enumerate(data) if str(i % 2) == partition]
        page = max(1, int(pg)); start = (page - 1) * 2
        return {'page': page, 'pagecount': (len(data) + 1) // 2, 'limit': 2,
                'total': len(data), 'list': data[start:start + 2]}

    def searchContent(self, key, quick=False, pg='1'):
        data = [v for v in self._items() if str(key).lower() in v['vod_name'].lower() or key == '测试']
        page = max(1, int(pg)); start = (page - 1) * 2
        return {'page': page, 'pagecount': (len(data) + 1) // 2, 'limit': 2,
                'total': len(data), 'list': data[start:start + 2]}

    def detailContent(self, ids):
        video = next((v for v in self._items() if v['vod_id'] == ids[0]), None)
        if video is None:
            return {'list': []}
        video.update(vod_play_from='本机二进制代理',
                     vod_play_url='第1集$opaque:demo:v1#第2集$opaque:demo:v2')
        return {'list': [video]}

    def playerContent(self, flag, id, vipFlags):
        if id not in ('opaque:demo:v1', 'opaque:demo:v2'):
            raise ValueError('选集原始 token 发生变化：' + str(id))
        return {'parse': 0, 'url': self._url('media'), 'format': 'mp4',
                'subtitle': self._url('subtitle'), 'danmaku': self._url('danmaku'), 'header': {}}

    def localProxy(self, param):
        files = {'media': ('demo.mp4', 'video/mp4'),
                 'poster': ('poster.jpg', 'image/jpeg'),
                 'danmaku': ('demo.xml', 'application/xml; charset=utf-8'),
                 'subtitle': ('demo.srt', 'application/x-subrip; charset=utf-8')}
        choice = files.get(param.get('type'))
        if choice is None:
            return [404, 'text/plain', b'missing', {}]
        name, mime = choice
        raw = (self.root / name).read_bytes()
        headers = {'Accept-Ranges': 'bytes', 'Content-Length': str(len(raw))}
        range_value = str(param.get('range') or param.get('Range') or '')
        if range_value.startswith('bytes='):
            first, last = range_value[6:].split(',', 1)[0].split('-', 1)
            start = int(first) if first else max(0, len(raw) - int(last))
            end = min(len(raw) - 1, int(last)) if last and first else len(raw) - 1
            if start >= len(raw) or end < start:
                return [416, mime, b'', {'Content-Range': 'bytes */' + str(len(raw))}]
            data = raw[start:end + 1]
            headers.update({'Content-Range': 'bytes %d-%d/%d' % (start, end, len(raw)),
                            'Content-Length': str(len(data))})
            return [206, mime, data, headers]
        return [200, mime, raw, headers]
