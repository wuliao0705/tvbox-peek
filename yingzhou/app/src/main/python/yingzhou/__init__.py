"""映舟 Python 桥接包。

对外只有 yingzhou.bridge.dispatch(method, args_json) 一个入口，
由 Kotlin 通过 Chaquopy 调用，参数与返回值均为 JSON 字符串。
"""
__version__ = "0.1.0"
