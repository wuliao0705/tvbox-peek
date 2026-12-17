// 作者：无聊
// 映舟音乐专区 JS 宿主垫片：让 MusicFree 插件与洛雪 LX 音源脚本跑在隐藏 WebView 里。
// 原生桥 YzNative：http(id,method,url,headersJson,body,responseType) 异步回 __yz_http_done；
// crypto(op,dataB64,keyB64,ivB64,mode) 同步返回 base64；result(id,ok,payload) 回调用结果；log(msg)。
// 只提供插件生态常用模块：axios / he / qs / dayjs / crypto-js / cheerio(DOMParser) / big-integer(BigInt)。
(function () {
  'use strict';
  var YZ = window.__yz = {
    plugins: {},        // pluginId -> {kind, exports, lxHandler, lxSources, userVariables}
    httpPending: {},    // id -> {resolve, reject, responseType}
    seq: 0,
  };
  function nextId(p) { return p + (++YZ.seq) + '_' + Date.now(); }
  function b64ToBytes(b64) {
    var bin = atob(b64 || ''); var out = new Uint8Array(bin.length);
    for (var i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out;
  }
  function bytesToB64(bytes) {
    var bin = ''; var chunk = 0x8000;
    for (var i = 0; i < bytes.length; i += chunk) {
      bin += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
    }
    return btoa(bin);
  }
  function utf8ToB64(s) { return bytesToB64(new TextEncoder().encode(String(s))); }
  function b64ToUtf8(b64) { return new TextDecoder('utf-8').decode(b64ToBytes(b64)); }
  function bytesToHex(bytes) {
    return Array.prototype.map.call(bytes, function (b) {
      return ('0' + b.toString(16)).slice(-2);
    }).join('');
  }
  function hexToBytes(hex) {
    hex = String(hex || '').replace(/[^0-9a-fA-F]/g, '');
    if (hex.length % 2) hex = '0' + hex;
    var out = new Uint8Array(hex.length / 2);
    for (var i = 0; i < out.length; i++) out[i] = parseInt(hex.substr(i * 2, 2), 16);
    return out;
  }
  YZ.b64ToBytes = b64ToBytes; YZ.bytesToB64 = bytesToB64;

  // ---------- HTTP 桥 ----------
  window.__yz_http_done = function (id, status, headersJson, bodyB64, error) {
    var p = YZ.httpPending[id]; if (!p) return; delete YZ.httpPending[id];
    if (error) { p.reject(new Error(error)); return; }
    var headers = {};
    try { headers = JSON.parse(headersJson || '{}'); } catch (e) { headers = {}; }
    var data;
    if (p.responseType === 'arraybuffer') {
      data = b64ToBytes(bodyB64).buffer;
    } else {
      var text = b64ToUtf8(bodyB64);
      data = text;
      if (p.responseType !== 'text') {
        var t = text.trim();
        if ((t.charAt(0) === '{' && t.charAt(t.length - 1) === '}') ||
            (t.charAt(0) === '[' && t.charAt(t.length - 1) === ']')) {
          try { data = JSON.parse(t); } catch (e) { data = text; }
        }
      }
    }
    var resp = { data: data, status: status, statusText: '', headers: headers, config: p.config };
    if (status >= 200 && status < 400) p.resolve(resp);
    else {
      var err = new Error('Request failed with status code ' + status);
      err.response = resp; err.config = p.config; p.reject(err);
    }
  };
  function httpRequest(config) {
    config = config || {};
    var method = String(config.method || 'get').toUpperCase();
    var url = String(config.url || '');
    if (config.baseURL && !/^https?:\/\//i.test(url)) {
      url = String(config.baseURL).replace(/\/$/, '') + '/' + url.replace(/^\//, '');
    }
    if (config.params && typeof config.params === 'object') {
      var qs = Object.keys(config.params).filter(function (k) {
        return config.params[k] !== undefined && config.params[k] !== null;
      }).map(function (k) {
        return encodeURIComponent(k) + '=' + encodeURIComponent(config.params[k]);
      }).join('&');
      if (qs) url += (url.indexOf('?') >= 0 ? '&' : '?') + qs;
    }
    var headers = {};
    var src = config.headers || {};
    Object.keys(src).forEach(function (k) { headers[k] = String(src[k]); });
    var body = '';
    if (config.data !== undefined && config.data !== null) {
      if (typeof config.data === 'string') body = config.data;
      else if (config.data instanceof URLSearchParams) body = config.data.toString();
      else {
        body = JSON.stringify(config.data);
        var hasCt = Object.keys(headers).some(function (k) {
          return k.toLowerCase() === 'content-type';
        });
        if (!hasCt) headers['Content-Type'] = 'application/json';
      }
    }
    var id = nextId('h');
    return new Promise(function (resolve, reject) {
      YZ.httpPending[id] = {
        resolve: resolve, reject: reject,
        responseType: config.responseType || '', config: config,
      };
      if (config.timeout > 0) {
        setTimeout(function () {
          if (YZ.httpPending[id]) {
            delete YZ.httpPending[id];
            reject(new Error('请求超时'));
          }
        }, config.timeout);
      }
      try {
        YzNative.http(id, method, url, JSON.stringify(headers), body,
          config.responseType || '');
      } catch (e) { delete YZ.httpPending[id]; reject(e); }
    });
  }
  function makeAxios(defaults) {
    defaults = defaults || {};
    function axios(config) {
      if (typeof config === 'string') config = { url: config };
      var merged = Object.assign({}, defaults, config || {});
      merged.headers = Object.assign({}, defaults.headers || {}, (config || {}).headers || {});
      return httpRequest(merged);
    }
    ['get', 'delete', 'head', 'options'].forEach(function (m) {
      axios[m] = function (url, config) {
        return axios(Object.assign({}, config || {}, { method: m, url: url }));
      };
    });
    ['post', 'put', 'patch'].forEach(function (m) {
      axios[m] = function (url, data, config) {
        return axios(Object.assign({}, config || {}, { method: m, url: url, data: data }));
      };
    });
    axios.create = function (cfg) { return makeAxios(Object.assign({}, defaults, cfg || {})); };
    axios.defaults = defaults;
    axios.all = function (ps) { return Promise.all(ps); };
    axios.spread = function (fn) { return function (arr) { return fn.apply(null, arr); }; };
    axios.isAxiosError = function () { return false; };
    axios.default = axios;
    return axios;
  }
  var axiosShim = makeAxios({});

  // ---------- he ----------
  var heShim = {
    decode: function (s) {
      s = String(s == null ? '' : s);
      var ta = document.createElement('textarea');
      ta.innerHTML = s.replace(/&/g, '&amp;').replace(/&amp;(#\d+|#x[0-9a-fA-F]+|[a-zA-Z]+);/g, '&$1;');
      return ta.value;
    },
    encode: function (s) {
      return String(s == null ? '' : s).replace(/&/g, '&amp;').replace(/</g, '&lt;')
        .replace(/>/g, '&gt;').replace(/"/g, '&quot;').replace(/'/g, '&#39;');
    },
  };

  // ---------- qs ----------
  var qsShim = {
    stringify: function (obj) {
      if (!obj || typeof obj !== 'object') return '';
      return Object.keys(obj).filter(function (k) {
        return obj[k] !== undefined && obj[k] !== null;
      }).map(function (k) {
        var v = obj[k];
        if (Array.isArray(v)) {
          return v.map(function (x) {
            return encodeURIComponent(k) + '=' + encodeURIComponent(x);
          }).join('&');
        }
        return encodeURIComponent(k) + '=' + encodeURIComponent(v);
      }).join('&');
    },
    parse: function (s) {
      var out = {};
      String(s || '').replace(/^\?/, '').split('&').forEach(function (pair) {
        if (!pair) return;
        var i = pair.indexOf('=');
        var k = decodeURIComponent(i < 0 ? pair : pair.slice(0, i));
        out[k] = i < 0 ? '' : decodeURIComponent(pair.slice(i + 1).replace(/\+/g, ' '));
      });
      return out;
    },
  };

  // ---------- dayjs ----------
  function dayjsShim(input) {
    var d = input === undefined ? new Date() : new Date(input);
    return {
      format: function (pattern) {
        pattern = pattern || 'YYYY-MM-DD HH:mm:ss';
        function pad(n) { return ('0' + n).slice(-2); }
        return pattern.replace('YYYY', String(d.getFullYear()))
          .replace('MM', pad(d.getMonth() + 1)).replace('DD', pad(d.getDate()))
          .replace('HH', pad(d.getHours())).replace('mm', pad(d.getMinutes()))
          .replace('ss', pad(d.getSeconds()));
      },
      valueOf: function () { return d.getTime(); },
      unix: function () { return Math.floor(d.getTime() / 1000); },
    };
  }
  dayjsShim.unix = function (sec) { return dayjsShim(Number(sec) * 1000); };
  dayjsShim.default = dayjsShim;

  // ---------- big-integer（WebView 原生 BigInt） ----------
  function bigIntShim(value, radix) {
    var v;
    if (typeof value === 'bigint') v = value;
    else if (radix === 16) v = BigInt('0x' + String(value).replace(/^0x/i, ''));
    else if (radix) v = BigInt(parseInt(String(value), radix));
    else v = BigInt(String(value).split('.')[0]);
    var self = {
      _v: v,
      modPow: function (exp, mod) {
        var e = exp && exp._v !== undefined ? exp._v : BigInt(exp);
        var m = mod && mod._v !== undefined ? mod._v : BigInt(mod);
        var base = ((v % m) + m) % m, result = 1n;
        while (e > 0n) {
          if (e & 1n) result = (result * base) % m;
          base = (base * base) % m; e >>= 1n;
        }
        return bigIntShim(result);
      },
      toString: function (r) { return v.toString(r || 10); },
      valueOf: function () { return Number(v); },
    };
    return self;
  }
  bigIntShim.default = bigIntShim;

  // ---------- crypto-js（原生桥同步加解密） ----------
  function WordArray(bytes) { this._bytes = bytes; this.sigBytes = bytes.length; }
  WordArray.prototype.toString = function (enc) {
    if (enc === cryptoShim.enc.Base64) return bytesToB64(this._bytes);
    if (enc === cryptoShim.enc.Utf8) return new TextDecoder('utf-8').decode(this._bytes);
    if (enc === cryptoShim.enc.Latin1) {
      var s = ''; for (var i = 0; i < this._bytes.length; i++)
        s += String.fromCharCode(this._bytes[i]); return s;
    }
    return bytesToHex(this._bytes); // CryptoJS 默认 Hex，MD5().toString() 靠它
  };
  function aesArgs(modeOrKey, keyOrIv, iv) {
    if (typeof modeOrKey === 'string' && /^aes-/i.test(modeOrKey)) {
      var m = modeOrKey.toLowerCase();
      return { key: keyOrIv, iv: iv || null,
        mode: (m.indexOf('ecb') >= 0 ? 'ECB' : 'CBC') + '/Pkcs7' };
    }
    return { key: modeOrKey, iv: keyOrIv || null,
      mode: keyOrIv ? 'CBC/Pkcs7' : 'ECB/Pkcs7' };
  }
  function toBytes(x) {
    if (x instanceof WordArray) return x._bytes;
    if (x instanceof Uint8Array) return x;
    if (x instanceof ArrayBuffer) return new Uint8Array(x);
    if (x && x._bytes) return x._bytes;
    return new TextEncoder().encode(String(x == null ? '' : x));
  }
  function nativeCrypto(op, dataBytes, keyBytes, ivBytes, mode) {
    var out = YzNative.crypto(op, bytesToB64(dataBytes),
      keyBytes ? bytesToB64(keyBytes) : '', ivBytes ? bytesToB64(ivBytes) : '', mode || '');
    if (out == null || String(out).indexOf('ERR:') === 0) {
      throw new Error('crypto ' + op + ' 失败: ' + String(out).slice(4));
    }
    return b64ToBytes(String(out));
  }
  var cryptoShim = {
    enc: {
      Utf8: { parse: function (s) { return new WordArray(new TextEncoder().encode(String(s))); },
              stringify: function (wa) { return new TextDecoder('utf-8').decode(toBytes(wa)); } },
      Hex: { parse: function (s) { return new WordArray(hexToBytes(s)); },
             stringify: function (wa) { return bytesToHex(toBytes(wa)); } },
      Base64: { parse: function (s) { return new WordArray(b64ToBytes(s)); },
                stringify: function (wa) { return bytesToB64(toBytes(wa)); } },
      Latin1: { parse: function (s) {
                  var out = new Uint8Array(String(s).length);
                  for (var i = 0; i < out.length; i++) out[i] = String(s).charCodeAt(i) & 0xff;
                  return new WordArray(out);
                },
                stringify: function (wa) {
                  return Array.prototype.map.call(toBytes(wa), function (b) {
                    return String.fromCharCode(b);
                  }).join('');
                } },
    },
    mode: { ECB: 'ECB', CBC: 'CBC', CFB: 'CFB', OFB: 'OFB', CTR: 'CTR' },
    pad: { Pkcs7: 'Pkcs7', ZeroPadding: 'ZeroPadding', NoPadding: 'NoPadding' },
    MD5: function (x) { return new WordArray(nativeCrypto('md5', toBytes(x))); },
    SHA1: function (x) { return new WordArray(nativeCrypto('sha1', toBytes(x))); },
    SHA256: function (x) { return new WordArray(nativeCrypto('sha256', toBytes(x))); },
    HmacSHA256: function (msg, key) {
      return new WordArray(nativeCrypto('hmac256', toBytes(msg), toBytes(key)));
    },
    HmacSHA1: function (msg, key) {
      return new WordArray(nativeCrypto('hmac1', toBytes(msg), toBytes(key)));
    },
    AES: {
      encrypt: function (data, key, opts) {
        opts = opts || {};
        var mode = String(opts.mode || 'CBC');
        var pad = String(opts.padding || 'Pkcs7');
        var cipher = nativeCrypto('aes-enc', toBytes(data), toBytes(key),
          opts.iv ? toBytes(opts.iv) : null, mode + '/' + pad);
        var wa = new WordArray(cipher);
        return { ciphertext: wa, key: key, iv: opts.iv || null,
                 toString: function () { return bytesToB64(cipher); } };
      },
      decrypt: function (data, key, opts) {
        opts = opts || {};
        var mode = String(opts.mode || 'CBC');
        var pad = String(opts.padding || 'Pkcs7');
        var cipherBytes = (data && data.ciphertext) ? toBytes(data.ciphertext)
          : (typeof data === 'string' ? b64ToBytes(data) : toBytes(data));
        var plain = nativeCrypto('aes-dec', cipherBytes, toBytes(key),
          opts.iv ? toBytes(opts.iv) : null, mode + '/' + pad);
        return new WordArray(plain);
      },
    },
  };
  cryptoShim.default = cryptoShim;

  // ---------- cheerio（DOMParser 子集） ----------
  function wrapElements(elements) {
    var arr = Array.prototype.slice.call(elements || []);
    var self = { length: arr.length };
    arr.forEach(function (el, i) { self[i] = el; });
    self.text = function () {
      return arr.map(function (el) { return el.textContent || ''; }).join('');
    };
    self.html = function () { return arr.length ? arr[0].innerHTML : null; };
    self.attr = function (name) {
      return arr.length ? arr[0].getAttribute(name) : undefined;
    };
    self.children = function (sel) {
      var out = [];
      arr.forEach(function (el) {
        Array.prototype.forEach.call(el.children, function (c) {
          if (!sel || c.matches(sel)) out.push(c);
        });
      });
      return wrapElements(out);
    };
    self.find = function (sel) {
      var out = [];
      arr.forEach(function (el) {
        if (el.querySelectorAll) {
          Array.prototype.forEach.call(el.querySelectorAll(sel), function (c) { out.push(c); });
        }
      });
      return wrapElements(out);
    };
    self.each = function (fn) {
      arr.forEach(function (el, i) { fn.call(el, i, el); });
      return self;
    };
    self.map = function (fn) {
      var out = arr.map(function (el, i) { return fn.call(el, i, el); });
      return { toArray: function () { return out; }, get: function () { return out; },
               length: out.length };
    };
    self.toArray = function () { return arr; };
    self.get = function (i) { return i === undefined ? arr : arr[i]; };
    self.first = function () { return wrapElements(arr.slice(0, 1)); };
    self.eq = function (i) { return wrapElements(arr.slice(i, i + 1)); };
    // 迭代协议：for (let c of children)
    self[Symbol.iterator] = function () { return arr[Symbol.iterator](); };
    return self;
  }
  function cheerioLoad(html) {
    var doc = new DOMParser().parseFromString(String(html || ''), 'text/html');
    function $(input) {
      if (typeof input === 'string') return wrapElements(doc.querySelectorAll(input));
      if (input && input.nodeType) return wrapElements([input]);
      if (input && input.length !== undefined) return wrapElements(input.toArray ? input.toArray() : input);
      return wrapElements([]);
    }
    $.html = function () { return doc.documentElement.outerHTML; };
    $.text = function () { return doc.body ? doc.body.textContent : ''; };
    return $;
  }
  var cheerioShim = { load: cheerioLoad, default: { load: cheerioLoad } };

  // ---------- Buffer 子集 ----------
  function bufferFrom(input, enc) {
    var bytes;
    if (typeof input === 'string') {
      if (enc === 'base64') bytes = b64ToBytes(input);
      else if (enc === 'hex') bytes = hexToBytes(input);
      else if (enc === 'latin1' || enc === 'binary') {
        bytes = new Uint8Array(input.length);
        for (var i = 0; i < input.length; i++) bytes[i] = input.charCodeAt(i) & 0xff;
      }
      else bytes = new TextEncoder().encode(input);
    } else if (input instanceof Uint8Array) bytes = input;
    else if (Array.isArray(input)) bytes = new Uint8Array(input);
    else bytes = new TextEncoder().encode(String(input || ''));
    var buf = new Uint8Array(bytes);
    buf.toString = function (e) {
      if (e === 'base64') return bytesToB64(bytes);
      if (e === 'hex') return bytesToHex(bytes);
      return new TextDecoder('utf-8').decode(bytes);
    };
    return buf;
  }
  var BufferShim = {
    from: bufferFrom,
    alloc: function (n) { return bufferFrom(new Uint8Array(n)); },
    concat: function (list) {
      var total = list.reduce(function (a, b) { return a + b.length; }, 0);
      var out = new Uint8Array(total); var off = 0;
      list.forEach(function (b) { out.set(b, off); off += b.length; });
      return bufferFrom(out);
    },
    isBuffer: function (x) { return x instanceof Uint8Array; },
    byteLength: function (input, enc) {
      if (typeof input === 'string') {
        if (enc === 'base64') return b64ToBytes(input).length;
        if (enc === 'hex') return hexToBytes(input).length;
        return new TextEncoder().encode(input).length;
      }
      return (input && input.length) || 0;
    },
    allocUnsafe: function (n) { return bufferFrom(new Uint8Array(n)); },
  };
  window.Buffer = BufferShim;
  window.process = { env: {}, platform: 'android', version: 'v18.0.0' };

  var MODULES = {
    'axios': axiosShim, 'he': heShim, 'qs': qsShim, 'dayjs': dayjsShim,
    'crypto-js': cryptoShim, 'cheerio': cheerioShim, 'big-integer': bigIntShim,
  };
  function makeRequire() {
    return function (name) {
      if (MODULES[name]) return MODULES[name];
      throw new Error('映舟暂不支持模块 ' + name);
    };
  }

  // ---------- 插件加载 ----------
  // kind: MUSICFREE / LX_SCRIPT；userVariablesJson: {key:value}
  window.__yz_load_plugin = function (pluginId, kind, script, userVariablesJson) {
    var userVariables = {};
    try { userVariables = JSON.parse(userVariablesJson || '{}'); } catch (e) { userVariables = {}; }
    var record = { kind: kind, exports: null, lxHandler: null, lxSources: null,
                   userVariables: userVariables };
    YZ.plugins[pluginId] = record;
    var consoleShim = {
      log: function () { try { YzNative.log(Array.prototype.join.call(arguments, ' ').slice(0, 500)); } catch (e) {} },
      warn: function () {}, error: function () {}, info: function () {},
      debug: function () {}, trace: function () {}, table: function () {},
      group: function () {}, groupEnd: function () {}, groupCollapsed: function () {},
      time: function () {}, timeEnd: function () {}, count: function () {},
      assert: function () {}, clear: function () {},
    };
    if (kind === 'LX_SCRIPT') {
      var lx = {
        EVENT_NAMES: { request: 'request', inited: 'inited', updateAlert: 'updateAlert' },
        version: '2.0.0', env: 'android',
        // rawScript 须是脚本原文：星澜/杰翔等会解析自己文件头的 @name/@version。
        currentScriptInfo: (function () {
          function tag(n) {
            var m = new RegExp('@' + n + '\\s+(.+)').exec(script);
            return m ? m[1].trim().replace(/\*\/$/, '').trim() : '';
          }
          return { name: tag('name') || pluginId, description: tag('description'),
                   version: tag('version'), author: tag('author'),
                   homepage: tag('homepage'), rawScript: script };
        })(),
        on: function (name, handler) { if (name === 'request') record.lxHandler = handler; },
        send: function (name, data) {
          if (name === 'inited') record.lxSources = (data && data.sources) || data || {};
          else if (name === 'updateAlert') {
            try { YzNative.log('音源有更新提示，可在音源页重新导入最新版'); } catch (e) {}
          }
        },
        request: function (url, options, callback) {
          if (typeof options === 'function') { callback = options; options = {}; }
          options = options || {};
          var headers = Object.assign({}, options.headers || {});
          var data = options.body;
          // 洛雪协议 options.form 是表单对象，须 urlencoded 发送，
          // 不能当 JSON（网易/酷狗类接口对 content-type 敏感）。
          if (options.form && typeof options.form === 'object') {
            data = qsShim.stringify(options.form);
            if (!Object.keys(headers).some(function (k) {
              return k.toLowerCase() === 'content-type';
            })) headers['Content-Type'] = 'application/x-www-form-urlencoded';
          }
          httpRequest({
            method: options.method || 'get', url: url,
            headers: headers, data: data,
            responseType: 'text', timeout: options.timeout || 0,
          }).then(function (resp) {
            var body = resp.data;
            try { body = JSON.parse(resp.data); } catch (e) { body = resp.data; }
            callback(null, { statusCode: resp.status, headers: resp.headers, body: body }, body);
          }).catch(function (err) {
            if (err.response) {
              var body = err.response.data;
              try { body = JSON.parse(body); } catch (e) {}
              callback(null, { statusCode: err.response.status, headers: err.response.headers, body: body }, body);
            } else callback(err, null, null);
          });
        },
        utils: {
          crypto: {
            md5: function (s) { return bytesToHex(nativeCrypto('md5', toBytes(s))); },
            // LX 标准签名 (buffer, 'aes-128-cbc', key, iv)；兼容旧三参 (buffer, key, iv)。
            aesEncrypt: function (buffer, modeOrKey, keyOrIv, iv) {
              var a = aesArgs(modeOrKey, keyOrIv, iv);
              return bufferFrom(nativeCrypto('aes-enc', toBytes(buffer),
                toBytes(a.key), a.iv ? toBytes(a.iv) : null, a.mode));
            },
            aesDecrypt: function (buffer, modeOrKey, keyOrIv, iv) {
              var a = aesArgs(modeOrKey, keyOrIv, iv);
              return bufferFrom(nativeCrypto('aes-dec', toBytes(buffer),
                toBytes(a.key), a.iv ? toBytes(a.iv) : null, a.mode));
            },
            rsaEncrypt: function (buffer, key) {
              var keyBytes = typeof key === 'string'
                ? new TextEncoder().encode(key) : toBytes(key);
              return bufferFrom(nativeCrypto('rsa-enc', toBytes(buffer), keyBytes));
            },
            randomBytes: function (n) {
              var out = new Uint8Array(n);
              (window.crypto || {}).getRandomValues ? crypto.getRandomValues(out)
                : out.forEach(function (_, i) { out[i] = Math.floor(Math.random() * 256); });
              return bufferFrom(out);
            },
          },
          buffer: {
            from: bufferFrom,
            bufToString: function (buf, enc) { return bufferFrom(buf).toString(enc || 'utf8'); },
          },
        },
      };
      window.lx = lx;
      if (!window.globalThis) window.globalThis = window;
      globalThis.lx = lx;
      new Function('console', 'Buffer', 'setTimeout', 'setInterval', 'clearTimeout',
        script)(consoleShim, BufferShim, setTimeout, setInterval, clearTimeout);
      // 独家音源类脚本先拉远程配置再异步注册 handler + send inited
      // （2026-12-16 实测约 1-3 秒），同步判失败会误杀；这里不抛，
      // __yz_call 调用时等 handler 就绪（最长 15 秒）再执行。
      return JSON.stringify({ ok: true, sources: record.lxSources || {},
        pendingHandler: !record.lxHandler });
    }
    // MusicFree CommonJS
    var moduleObj = { exports: {} };
    var env = {
      os: 'android', appVersion: 'yingzhou',
      getUserVariables: function () { return userVariables; },
    };
    new Function('module', 'exports', 'require', 'console', 'Buffer', 'process', 'env',
      'setTimeout', 'setInterval', 'clearTimeout', script)(
      moduleObj, moduleObj.exports, makeRequire(), consoleShim, BufferShim,
      window.process, env, setTimeout, setInterval, clearTimeout);
    record.exports = moduleObj.exports;
    if (!record.exports || typeof record.exports !== 'object') {
      throw new Error('MusicFree 插件未导出 module.exports');
    }
    return JSON.stringify({
      ok: true,
      platform: record.exports.platform || '',
      capabilities: Object.keys(record.exports).filter(function (k) {
        return typeof record.exports[k] === 'function';
      }),
    });
  };

  // ---------- 插件调用 ----------
  // argsJson: JSON 数组字符串；结果经 YzNative.result(callId, ok, jsonOrError) 回原生。
  window.__yz_call = function (callId, pluginId, fnName, argsJson) {
    function done(ok, payload) {
      try { YzNative.result(callId, ok, String(payload)); } catch (e) {}
    }
    try {
      var record = YZ.plugins[pluginId];
      if (!record) throw new Error('音源未加载：' + pluginId);
      var args = JSON.parse(argsJson || '[]');
      var promise;
      if (record.kind === 'LX_SCRIPT') {
        // args[0] = {source, action, info}；异步注册 handler 的脚本
        // （独家音源类）等它拉完远程配置再调，最长等 15 秒。
        promise = (function waitHandler(deadline) {
          if (record.lxHandler) return Promise.resolve(record.lxHandler(args[0]));
          if (Date.now() > deadline) {
            return Promise.reject(new Error('洛雪脚本未注册 request 处理器（远程配置拉取超时）'));
          }
          return new Promise(function (resolve) { setTimeout(resolve, 200); })
            .then(function () { return waitHandler(deadline); });
        })(Date.now() + 15000);
      } else {
        var fn = record.exports[fnName];
        if (typeof fn !== 'function') throw new Error('音源不支持 ' + fnName);
        promise = Promise.resolve(fn.apply(record.exports, args));
      }
      promise.then(function (value) {
        done(true, JSON.stringify(value === undefined ? null : value));
      }).catch(function (err) {
        done(false, (err && err.message) ? err.message : String(err));
      });
    } catch (e) {
      done(false, (e && e.message) ? e.message : String(e));
    }
  };

  window.__yz_unload_plugin = function (pluginId) { delete YZ.plugins[pluginId]; };

  // 洛雪运行时能力（inited sources 原样 JSON）；异步 inited 到达后也能查到。
  window.__yz_lx_sources = function (pluginId) {
    var record = YZ.plugins[pluginId];
    return JSON.stringify((record && record.lxSources) || {});
  };
})();
