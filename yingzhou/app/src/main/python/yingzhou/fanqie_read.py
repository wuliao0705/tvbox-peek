"""映舟 · 番茄 v31（公开阅读）。仅解析 JSON 数据，不运行书源或网页脚本。"""

import html
import json
import re
from urllib.parse import urlsplit

import requests
from bs4 import BeautifulSoup

_SITE = 'https://fanqienovel.com'
_NAV = re.compile(r'\bFQ22_NAV\s*=\s*(?=\{)')
_STATE = re.compile(r'window\.__INITIAL_STATE__\s*=\s*(?=\{)')
_DIGITS = re.compile(r'[1-9][0-9]{0,20}')
_CHANNELS = (('male', '男生', '1'), ('female', '女生', '0'), ('publication', '出版', '2'))
_DIMS = {'1048576': '主题', '3145728': '角色', '2097152': '情节'}
_FILTERS = (
    ('creation_status', '状态', (('-1', '全部'), ('1', '连载中'), ('0', '已完结'))),
    ('word_count', '字数', (('-1', '全部'), ('0', '30万字以下'), ('1', '30–50万字'),
                          ('2', '50–100万字'), ('3', '100–200万字'), ('4', '200万字以上'))),
)
# Public /rank links: gender + list type + genre. Names come from FQ22_NAV.web.
_RANK_GENRES = {
    '1': '1141 1140 8 261 124 1014 273 27 263 258 272 539 262 257 751 504 746 718 1016'.split(),
    '0': '1139 8 746 1015 248 23 79 267 246 539 253 24 749 745 747 750 748 1017'.split(),
}
_RANK_TYPES = {'108': ('新书榜', '1'), '111': ('阅读榜', '2')}


class _Error(ValueError):
    """Only messages from this module may cross the bridge."""


def _id(value):
    value = str(value)
    if not _DIGITS.fullmatch(value):
        raise _Error('书籍或章节编号无效')
    return value


def _object(text, pattern, message):
    match = pattern.search(text)
    if match:
        try:
            return json.JSONDecoder().raw_decode(text, match.end())[0]
        except (ValueError, RecursionError):
            pass
    raise _Error(message)


def _menu(source):
    js = source.get('jsLib')
    if not isinstance(js, str) or len(js) > 2_000_000:
        raise _Error('缺少可用的番茄书源规则')
    nav = _object(js, _NAV, '无法读取番茄书源的静态导航')
    menu = {}

    def add(tid, name, section, channel, block):
        if (isinstance(name, str) and 0 < len(name.strip()) <= 40
                and not re.search(r'[<>\x00-\x1f]', name)):
            menu[tid] = dict(type_id=tid, type_name=name.strip(), section=section,
                             channel=channel, block=block)

    for group in nav.get('ranks', []):
        if str(group.get('id')) != '2' or group.get('name') != '小说':
            continue
        for item in group['items']:
            if item.get('name') == '推荐榜' and str(item.get('id')) == '101':
                add('rank:101', item['name'], '小说 · 排行榜', '全部', '榜单')
            rid = str(item.get('id'))
            if rid in _RANK_TYPES and item['name'] == _RANK_TYPES[rid][0]:
                for _, channel, gender in _CHANNELS[:2]:
                    add(f'rank:{rid}:{gender}', item['name'], '小说 · 排行榜', channel, '榜单')

    seen = set()
    for key, channel, gender in _CHANNELS:
        tags = nav.get(key, [])
        for dim in ('标签总览', '主题', '角色', '情节', '其他'):
            for tag in tags:
                cid = str(tag.get('id'))
                if not _DIGITS.fullmatch(cid):
                    continue
                if dim != '标签总览' and _DIMS.get(str(tag.get('dim')), '其他') != dim:
                    continue
                seen.add(cid)
                scope = 'all' if dim == '标签总览' else 'tag'
                add(f'{scope}:{gender}:{cid}', tag.get('name'), f'{channel} · {dim}', channel, '分类')
    for tag in nav.get('web', []):
        cid, label = str(tag.get('id')), tag.get('label')
        if cid not in seen and _DIGITS.fullmatch(cid) and label in ('主分类', '主题', '角色', '情节'):
            add(f'tag:-1:{cid}', tag.get('name'), '扩展 · ' + label, '全部', '分类')
    if not menu:
        raise _Error('书源中没有可用的番茄导航')
    names = {str(x.get('id')): x['name'] for x in nav.get('web', [])
             if x.get('label') == '主分类' and isinstance(x.get('name'), str)}
    ranks = {g: [dict(n=names[c], v=c) for c in ids if c in names]
             for g, ids in _RANK_GENRES.items()}
    return menu, ranks


def _home(menu, ranks):
    groups = [dict(key=k, name=n, value=[dict(n=name, v=v) for v, name in values])
              for k, n, values in _FILTERS]
    filters = {k: groups for k, v in menu.items() if v['block'] == '分类'}
    for key in menu:
        if key.startswith('rank:') and key != 'rank:101':
            filters[key] = [dict(key='category_id', name='题材', value=ranks[key[-1]])]
    return {'class': list(menu.values()), 'list': [], 'filters': filters}


def _get(url, params=None):
    # URLs are built exclusively from constants and validated decimal IDs.
    # One standalone, non-redirecting GET; no imported headers, credentials or cookies.
    with requests.get(url, params=params, timeout=(5, 12), allow_redirects=False, stream=True) as r:
        if r.status_code == 429:
            raise _Error('番茄请求过于频繁，请稍后再试')
        if r.status_code in (401, 403, 451) or 300 <= r.status_code < 400:
            raise _Error('站点要求登录、验证或限制访问，无法公开读取')
        if r.status_code == 404:
            raise _Error('公开页面不存在或已下架')
        if r.status_code != 200:
            raise _Error('公开阅读服务暂不可用，请稍后再试')
        data = bytearray()
        for chunk in r.iter_content(65536):
            data.extend(chunk)
            if len(data) > 12 * 1024 * 1024:
                raise _Error('公开页面过大，暂不能读取')
        return data.decode('utf-8-sig').strip()


def _json(url, params=None):
    text = _get(url, params)
    if not text.startswith('{'):
        raise _Error('站点未提供公开数据，可能需要登录或验证')
    obj = json.loads(text)
    if obj.get('code', 0) not in (0, '0') or obj.get('success') is False:
        raise _Error('站点拒绝公开读取，可能需要登录或验证')
    if not isinstance(obj.get('data'), dict):
        raise _Error('未取得有效的公开数据')
    return obj['data']


def _text(value):
    return ' '.join(html.unescape(re.sub(r'<[^>]{1,256}>', '', str(value or ''))).split())


def _cover(value):
    url = str(value or '').strip()
    if url.startswith('//'):
        url = 'https:' + url
    if url.startswith('http://'):
        url = 'https:' + url[5:]
    parts = urlsplit(url)
    if (parts.scheme == 'https' and parts.netloc.endswith(('.byteimg.com', '.bytecdn.cn',
            '.fanqienovel.com', '.toutiaoimg.com', '.pstatp.com')) and '@' not in parts.netloc):
        return url
    return ''


def _vod(book, category=''):
    def val(*keys):
        return next((book[k] for k in keys if book.get(k) not in (None, '')), '')

    tags = []
    status = str(val('creation_status', 'creationStatus'))
    if status in ('0', '1'):
        tags.append('完结' if status == '0' else '连载')
    words = str(val('word_count', 'wordNumber', 'word_number'))
    if words.isdecimal() and int(words):
        tags.append((f'{int(words)/10000:.1f}'.removesuffix('.0') + '万字')
                    if int(words) >= 10000 else words + '字')
    score = str(val('score'))
    if re.fullmatch(r'\d{1,2}(?:\.\d+)?', score) and 0 < float(score) <= 10:
        tags.append(score + '分')
    genre = _text(val('category', 'category_name'))
    raw = val('categoryV2')
    if not genre and raw:
        try:
            items = json.loads(raw) if isinstance(raw, str) else raw
            genre = ' · '.join(_text(x['Name']) for x in items if x.get('Name'))
        except (ValueError, AttributeError, TypeError):
            pass
    return dict(vod_id=_id(val('book_id', 'bookId')),
                vod_name=_text(val('book_name', 'bookName', 'title')),
                vod_pic=_cover(val('thumb_url', 'thumbUrl', 'thumbUri', 'thumb_uri')),
                vod_actor=_text(val('author', 'authorName')), type_name=genre or category,
                vod_latest=_text(val('last_chapter_title', 'lastChapterTitle')),
                vod_content=_text(val('abstract', 'description'))[:400],
                vod_remarks=' · '.join(tags), contentType='novel')


def _results(rows, page, limit, pages, category=''):
    if not isinstance(rows, list):
        raise _Error('公开书单格式已变化或需要登录')
    books = {}
    for row in rows:
        if not isinstance(row, dict) or not _DIGITS.fullmatch(str(row.get('book_id') or row.get('bookId'))):
            continue
        book = _vod(row, category)
        if book['vod_name']:
            books.setdefault(book['vod_id'], book)
    if rows and not books:
        raise _Error('未能识别书单中的书籍信息')
    return dict(list=list(books.values()), page=page, pagecount=max(1, pages), limit=limit)


def _category(menu, ranks, tid, page, filters):
    if tid not in menu:
        raise _Error('书源中没有这个分类或公开榜单')
    if tid == 'rank:101':
        if page > 1:
            return _results([], page, 9, 1)
        rows = _json(_SITE + '/api/rank/recommend/list')['list']
        return _results(rows, page, len(rows) or 9, 1)
    prefix, key, cid = tid.split(':')
    if prefix == 'rank':
        if page > 10:
            return _results([], page, 10, 10)
        options = {x['v']: x['n'] for x in ranks[cid]}
        genre = str(filters.get('category_id', '-1'))
        if genre == '-1':
            genre = next(iter(options), '')
        if genre not in options:
            raise _Error('当前榜单不支持该题材')
        data = _json(_SITE + '/api/rank/category/list', dict(
            app_id=2503, rank_list_type=3, offset=(page-1)*10, limit=10,
            category_id=genre, rank_version='', gender=cid, rankMold=_RANK_TYPES[key][1]))
        pages = min(10, (int(data['total_num']) + 9) // 10)
        return _results(data['book_list'], page, 10, pages, options[genre])
    if page > 99:
        return _results([], page, 18, 99)
    params = dict(page_count=18, page_index=page-1, gender=key, category_id=cid)
    for name, _, choices in _FILTERS:
        value = str(filters.get(name, '-1'))
        if value not in dict(choices):
            raise _Error('不支持该书库筛选条件')
        params[name] = value
    params.update(book_type=-1, sort=0)
    data = _json(_SITE + '/api/library/book_list', params)
    pages = min(99, (int(data['total_count']) + 17) // 18)
    if not data.get('has_more') or not data['book_list']:
        pages = min(pages, page)
    return _results(data['book_list'], page, 18, pages, menu[tid]['type_name'])


def _search(keyword, page):
    if not isinstance(keyword, str) or not 1 <= len(keyword.strip()) <= 128:
        raise _Error('请输入有效的书名或作者名')
    # Source search link: only public catalogue ID, offset and literal query.
    data = _json('https://novel.snssdk.com/api/novel/channel/homepage/search/search/v1/',
                 dict(aid=1967, offset=(page-1)*10, q=keyword.strip()))
    rows = data.get('ret_data')
    more = bool(rows and data.get('has_more') in (True, '1', 'true'))
    return _results(rows, page, 10, page + int(more))


def _free(row):
    # Unknown or missing access information is never an affirmative grant.
    return all(row.get(k) in (0, '0', 'false') for k in
               ('needPay', 'isChapterLock', 'isPaidPublication', 'isPaidStory'))


def _state(path, key):
    return _object(_get(_SITE + path), _STATE, '页面未公开，可能需要登录或验证')[key]


def _detail(bid):
    data = _state('/page/' + bid, 'page')
    if str(data.get('bookId')) != bid or not data.get('bookName'):
        raise _Error('书籍不存在或未公开')
    book = _vod(data)
    episodes = {}
    for volume in data.get('chapterListWithVolume') or []:
        for row in volume:
            if not _free(row):
                continue
            cid = _id(row['itemId'])
            title = _text(row['title']).replace('#', '＃').replace('$', '＄')
            if title:
                episodes.setdefault(cid, title + '$' + cid)
    if not episodes:
        raise _Error('没有可公开免费阅读的章节，可能需登录或付费')
    book.update(vod_play_from='正文', vod_play_url='#'.join(episodes.values()))
    return {'list': [book]}


def _content(cid, bid):
    # Verify a current public free chapter, even for direct calls outside the TOC.
    chapter = _state('/reader/' + cid, 'reader').get('chapterData') or {}
    if (str(chapter.get('itemId')) != cid or not _DIGITS.fullmatch(str(chapter.get('bookId')))
            or (bid and str(chapter['bookId']) != _id(bid))):
        raise _Error('未找到该书的公开章节')
    if not _free(chapter):
        raise _Error('该章需要登录、付费或未获公开阅读许可')
    # Original rule's public article, no device headers, font decoding or login.
    data = _json('https://m.toutiao.com/i' + cid + '/info/')
    if str(data.get('gid')) != cid or not data.get('content'):
        raise _Error('该章未提供公开文本')
    body = BeautifulSoup(data['content'], 'html.parser')
    if body.select_one('[data-fanqie-type="pay_tag"]'):
        raise _Error('该章需付费，不能公开阅读')
    for tag in body.select('script,style,noscript,iframe'):
        tag.decompose()
    for br in body.select('br'):
        br.replace_with('\n')
    for p in body.select('p,div'):
        p.insert_after('\n')
    text = '\n'.join(line.strip() for line in body.get_text().splitlines() if line.strip())
    if not text or re.search('[\ue000-\uf8ff\ufffd]', text):
        raise _Error('该章没有可直接阅读的公开文字')
    title = _text(chapter['title'])
    return dict(url='novel://' + json.dumps(dict(title=title, content=text), ensure_ascii=False),
                contentType='novel', parse=0)


def dispatch(source: dict, args: dict) -> dict:
    """Public bridge entry point; no state, content cache or imported execution."""
    try:
        op = args.get('op')
        key = args.get('id')
        menu, ranks = _menu(source)
        if op == 'home':
            return _home(menu, ranks)
        if op == 'detail':
            return _detail(_id(key or args.get('bookId')))
        if op == 'content':
            return _content(_id(key), args.get('bookId'))
        page = int(args.get('page', 1))
        if not 1 <= page <= 10000:
            raise _Error('页码无效')
        if op == 'category':
            return _category(menu, ranks, key, page, args.get('filters') or {})
        if op == 'search':
            return _search(args.get('keyword'), page)
        raise _Error('不支持该阅读操作')
    except _Error:
        raise
    except requests.Timeout:
        raise ValueError('番茄公开阅读请求超时，请稍后再试') from None
    except requests.RequestException:
        raise ValueError('无法连接公开阅读服务，请检查网络') from None
    except Exception:
        raise ValueError('书源参数或公开页面格式异常，无法读取') from None
