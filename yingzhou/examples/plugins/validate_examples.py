#!/usr/bin/env python3
"""玩功能扩展示例本地校验（不打包也能跑）：

1. 复刻 YzPluginManifestRules 关键规则校验两个可安装单 JSON；
2. 与 PluginExamples.kt 对账（id/插槽/脚本一致，防两处漂移）；
3. Node mock yz.storage 真跑 open/action，验页面描述与状态变化。
用法：python3 validate_examples.py（需 node 在 PATH）。
"""
import json
import pathlib
import re
import subprocess
import sys
import textwrap

HERE = pathlib.Path(__file__).resolve().parent
REPO = HERE.parents[1]
EXAMPLES = {
    "watch-challenge.json": ("com.yingzhou.demo.watch_challenge", "player_action",
                             ["draw", "done", "reset"]),
    "random-pick.json": ("com.yingzhou.demo.random_pick", "home_card",
                         ["spin", "again", "reset"]),
}
KNOWN_SLOTS = {"bottom_bar", "home_card", "settings", "player_action", "search_source"}
KNOWN_PERMISSIONS = {"network", "storage", "playback", "reading", "notify"}


def check_manifest(m, want_id, want_slot):
    errs = []
    if m.get("schema") != 1:
        errs.append("schema 必须为 1")
    if not re.fullmatch(r"[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+", m.get("id", "")):
        errs.append("id 须为反向域名")
    if m.get("id") != want_id:
        errs.append(f"id 应为 {want_id}")
    if not re.fullmatch(r"\d+\.\d+\.\d+", m.get("version", "")):
        errs.append("version 须为 x.y.z")
    if m.get("type") != "tool":
        errs.append("type 应为 tool")
    if "open" not in m.get("capabilities", []):
        errs.append("tool 缺最低能力 open")
    if set(m.get("permissions", [])) - KNOWN_PERMISSIONS:
        errs.append("未知权限")
    if m.get("permissions") != ["storage"]:
        errs.append("示例只应声明 storage")
    slots = m.get("slots", [])
    if [s.get("slot") for s in slots] != [want_slot]:
        errs.append(f"应只声明单插槽 {want_slot}")
    for s in slots:
        if s.get("slot") not in KNOWN_SLOTS:
            errs.append("未知插槽")
        if not 1 <= len(s.get("title", "")) <= 12:
            errs.append("插槽标题须为 1-12 字")
    if "zone" in m:
        errs.append("单插槽示例不应声明 zone")
    if m.get("minAppVersion") != "0.16.38":
        errs.append("minAppVersion 应为 0.16.38（版本协商示例）")
    return errs


def kotlin_scripts():
    src = (REPO / "app/src/main/java/dev/yingzhou/app/plugin/PluginExamples.kt").read_text()
    blocks = re.findall(r'"""(.*?)"""', src, re.S)
    assert len(blocks) == 3, f"PluginExamples.kt 脚本块应为 3，实际 {len(blocks)}"
    return [textwrap.dedent(b).strip("\n") for b in blocks[1:]]


NODE_HARNESS = r"""
const fs = require("fs");
const pkg = JSON.parse(fs.readFileSync(process.argv[1], "utf8"));
const kv = {};
global.yz = {
  storage: {
    get: (k) => (k in kv ? kv[k] : undefined),
    set: (k, v) => { kv[k] = String(v); },
  },
  log: () => {},
  settings: {},
};
eval(pkg.script);
const slot = pkg.manifest.slots[0].slot;
const pages = [JSON.parse(open(JSON.stringify({ slot })))];
for (const a of process.argv[2].split(",")) {
  pages.push(JSON.parse(action(JSON.stringify({ slot, action: a }))));
}
console.log(JSON.stringify({ pages, kv }));
"""


def main():
    failures = []
    scripts = kotlin_scripts()
    for (fn, (want_id, want_slot, actions)), kt_script in zip(EXAMPLES.items(), scripts):
        pkg = json.loads((HERE / fn).read_text())
        errs = check_manifest(pkg["manifest"], want_id, want_slot)
        if pkg["script"] != kt_script:
            errs.append("script 与 PluginExamples.kt 不一致（漂移）")
        if "yz.httpGet" in pkg["script"]:
            errs.append("未声明 network 却调用 yz.httpGet")
        if errs:
            failures += [f"{fn}: {e}" for e in errs]
            continue
        run = subprocess.run(
            ["node", "-e", NODE_HARNESS, str(HERE / fn), ",".join(actions)],
            capture_output=True, text=True)
        if run.returncode != 0:
            failures.append(f"{fn}: node 运行失败 {run.stderr.strip()}")
            continue
        out = json.loads(run.stdout)
        for page in out["pages"]:
            if not page.get("title") or not page.get("items") or not page.get("actions"):
                failures.append(f"{fn}: 页面描述缺 title/items/actions: {page}")
            if [a["id"] for a in page["actions"]] != actions:
                failures.append(f"{fn}: actions 应为 {actions}")
        # 中间态断言：第一动作后页面须有真实变化（抽卡/选中），不是假按钮。
        badges = [i.get("badge") for i in out["pages"][1]["items"]]
        if not any(b in ("挑战中", "今晚看它") for b in badges):
            failures.append(f"{fn}: 第一动作后无挑战中/今晚看它徽标 {badges}")
        print(f"{fn}: manifest OK, open/action x{len(actions)} OK, kv={out['kv']}")
    if failures:
        print("FAIL\n" + "\n".join(failures))
        return 1
    print("全部示例校验通过")
    return 0


if __name__ == "__main__":
    sys.exit(main())
