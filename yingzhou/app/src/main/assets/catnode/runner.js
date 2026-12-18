// 映舟猫源通用启动器：兼容各类 CatVod Node bundle 形态。
// - exports.start(config) / exports.default.start / 直接导出函数
// - require 时自动启动（argv[1]=bundle 路径，CATVOD_DISABLE_AUTOSTART 不设）
// - 同目录 index.config.js / config.json 用户配置合并（网盘凭据等）
// 端口由宿主经环境变量指定；bundle 若自选端口，以 /config 探活为准。
'use strict';
const fs = require('fs');
const path = require('path');
const bundlePath = process.argv[2] || process.env.YZ_CAT_BUNDLE;
const port = parseInt(process.argv[3] || process.env.YZ_CAT_PORT || '10723', 10);
process.on('uncaughtException', (e) => { console.error('[yz-cat] uncaught', e && e.stack || e); });
process.on('unhandledRejection', (e) => { console.error('[yz-cat] rejection', e && e.stack || e); });
let userConfig = {};
try { userConfig = JSON.parse(process.env.YZ_CAT_CONFIG || '{}'); } catch (_) {}
const dir = path.dirname(bundlePath);
for (const name of ['index.config.js', 'config.js', 'config.json']) {
  const p = path.join(dir, name);
  if (fs.existsSync(p)) {
    try {
      const loaded = require(p);
      const cfg = (loaded && loaded.default) || loaded;
      if (cfg && typeof cfg === 'object') userConfig = Object.assign({}, cfg, userConfig);
      console.log('[yz-cat] merged config', name);
    } catch (e) { console.error('[yz-cat] config load failed', name, e && e.message); }
    break;
  }
}
process.argv[1] = bundlePath;
process.chdir(dir);
const config = Object.assign({}, userConfig, {
  port: port,
  host: '127.0.0.1',
  hostname: '127.0.0.1',
  source: Object.assign({}, userConfig.source || {}),
});
if (!config.source.port) config.source.port = port;
(async () => {
  let mod;
  try { mod = require(bundlePath); } catch (e) {
    console.error('[yz-cat] require failed', e && e.stack || e);
    // 保持进程存活供宿主读日志；探活失败会报人话错误。
    setInterval(() => {}, 1 << 30); return;
  }
  const start = (mod && mod.start) || (mod && mod.default && mod.default.start) ||
    (typeof mod === 'function' ? mod : null) ||
    (mod && typeof mod.default === 'function' ? mod.default : null);
  if (start) {
    try {
      const r = start(config);
      if (r && typeof r.then === 'function') await r;
      console.log('[yz-cat] start() done, port', port);
    } catch (e) { console.error('[yz-cat] start failed', e && e.stack || e); }
  } else {
    console.log('[yz-cat] no start export; assuming autostart bundle');
  }
  setInterval(() => {}, 1 << 30);
})();
