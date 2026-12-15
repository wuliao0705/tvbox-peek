"""Read an imported rule as data. No eval or loading source-owned Python modules."""


def dispatch(source, args):
    if not isinstance(source, dict) or args.get('op') not in ('home', 'category', 'search', 'detail', 'content'):
        raise ValueError('阅读请求或书源格式有误')
    if source.get('bookSourceUrl') == 'https://fanqienovel.com/wuliao-legado-independent' and 'FQ22_NAV' in (source.get('jsLib') or ''):
        from . import fanqie_read as engine
    else:
        from . import declarative_books as engine
    return engine.dispatch(source, args)
