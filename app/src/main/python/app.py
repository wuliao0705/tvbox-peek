# -*- coding: utf-8 -*-
"""
源加载器：动态加载用户导入的 .py 源文件
对齐 webhtv 的 app.py 结构，从零重写
作者: 无聊
"""

import os
import sys
import json
import importlib.util
import traceback


class SpiderLoader:
    """动态加载 .py 源文件"""

    def __init__(self):
        self._modules = {}   # 缓存已加载的模块
        self._instances = {} # 缓存已实例化的 spider

    def load(self, py_path, key="default"):
        """加载一个 .py 源文件，返回 spider 实例"""
        if key in self._instances:
            return self._instances[key]

        module_name = f"spider_{key}"
        spec = importlib.util.spec_from_file_location(module_name, py_path)
        module = importlib.util.module_from_spec(spec)
        try:
            spec.loader.exec_module(module)
        except Exception as e:
            return {"error": f"加载失败: {traceback.format_exc()}"}

        # 找继承自 SpiderBase 的类
        spider_cls = None
        for attr in dir(module):
            obj = getattr(module, attr)
            if isinstance(obj, type) and obj.__name__.lower() != "spiderbase":
                spider_cls = obj
                break

        if spider_cls is None:
            return {"error": "未找到 spider 类"}

        instance = spider_cls()
        self._instances[key] = instance
        return instance

    def call(self, key, method, *args):
        """调用 spider 方法，返回 JSON 字符串"""
        inst = self._instances.get(key)
        if inst is None:
            return json.dumps({"error": "源未加载"})
        try:
            fn = getattr(inst, method)
            result = fn(*args)
            return json.dumps(result, ensure_ascii=False)
        except Exception as e:
            return json.dumps({"error": traceback.format_exc()}, ensure_ascii=False)


# 全局加载器单例
loader = SpiderLoader()


def bridge(py_path, method, args_json):
    """Chaquopy 桥接入口：Java 调用此函数"""
    import importlib
    # 从 JSON 解析参数
    args = json.loads(args_json) if args_json else []

    # 加载源
    inst = loader.load(py_path)
    if isinstance(inst, dict) and "error" in inst:
        return json.dumps(inst, ensure_ascii=False)

    # 调用方法
    fn = getattr(inst, method, None)
    if fn is None:
        return json.dumps({"error": f"方法 {method} 不存在"}, ensure_ascii=False)

    try:
        result = fn(*args)
        return json.dumps(result, ensure_ascii=False)
    except Exception as e:
        return json.dumps({"error": traceback.format_exc()}, ensure_ascii=False)
