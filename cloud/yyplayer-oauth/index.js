/**
 * 咱家看 极薄连接服务（仅换 token 与同步「新内容提醒」，不碰任何媒体字节）
 *
 * 回调地址与云环境彻底解耦：App 内嵌 WebView 拦截 http://localhost/oauth/baidu 取 code，
 * 再通过 POST { action:'exchange', code, redirect_uri } 交给本函数用 SecretKey 换 token；
 * 本函数虽然在云上，却不充当百度回调页，迁移云环境无需改百度后台的回调地址。
 *
 * 接口：
 *   1) 换票存库：POST { action:'exchange', code, redirect_uri:'http://localhost/oauth/baidu' }
 *      → 换取 token 并写入数据库，手机与电视各自取用
 *   2) 电视轮询接口：POST { action:'poll', since:<ms> }
 *      → 手机授权成功后电视自动拿到 token，父母无需输入授权码
 *   3) 统一凭证与续期：POST { action:'ensure' }
 *      → 新设备免授权直接取云端凭证；快过期时由云端单一写者刷新并回写 latest
 *   4) 新内容提醒：POST { action:'notice_get'|'notice_push'|'scan' }
 *      → 百度网盘无文件变更推送，用「低频云端扫描 + 子女一键通知 + 爸妈端拉取」实现；
 *        notice_push 可带 path，爸妈点开提醒直达播放/阅读
 *   4) 兼容旧回调：GET /yyplayer-oauth?code=... 与 POST { grant_type:... }
 *
 * 环境变量（只在云端配置，绝不写入 APK）：
 *   BAIDU_CLIENT_ID     应用 AppKey
 *   BAIDU_CLIENT_SECRET 应用 SecretKey
 *   BAIDU_REDIRECT_URI  旧版 HTTPS 回调地址（仅兼容过渡，不作为新流程必需）
 */
const LOCAL_REDIRECT_URI = 'http://localhost/oauth/baidu';
const REDIRECT_URI = process.env.BAIDU_REDIRECT_URI ||
  'https://jd-env-1-d2gji8shned0b13a5.service.tcloudbase.com/yyplayer-oauth';
const CLIENT_ID = process.env.BAIDU_CLIENT_ID || '';
const CLIENT_SECRET = process.env.BAIDU_CLIENT_SECRET || '';
const AUTH_COL = 'col_yyplayer_auth';
const AUTH_DOC = 'latest';
const NOTICE_DOC = 'notice';
const SCAN_INTERVAL = 45 * 60 * 1000; // 45 分钟至少间隔一次，保护未审核应用的 API 配额
const REFRESH_AHEAD = 7 * 24 * 60 * 60 * 1000; // 距过期不足 7 天时由云端统一续期
const REFRESH_COOLDOWN = 5 * 60 * 1000; // 5 分钟内不重复刷新，保护单次有效的 refresh_token
const MEDIA_EXT = /\.(mp4|m4v|mov|mkv|avi|rmvb|rm|flv|f4v|webm|ts|m2ts|mts|wmv|mpg|mpeg|3gp|vob|m3u8|mp3|m4a|m4b|aac|flac|wav|ogg|opus|wma|amr|aiff|ape|pdf|doc|docx)$/i;

let db = null;
try {
  const cloudbase = require('@cloudbase/node-sdk');
  const app = cloudbase.init({ env: process.env.TCB_ENV || 'jd-env-1-d2gji8shned0b13a5' });
  db = app.database();
} catch (_) {
  db = null;
}

function normalizeEvent(event) {
  const e = event || {};
  let data = {};
  if (typeof e.body === 'string') {
    try { data = JSON.parse(e.body); } catch (_) { data = {}; }
  } else if (e.body && typeof e.body === 'object') {
    data = e.body;
  }
  return {
    method: String(e.httpMethod || e.method || 'POST').toUpperCase(),
    query: e.queryStringParameters || e.query || {},
    data,
    raw: e
  };
}

function ok(result) {
  return { ok: true, ...result };
}
function fail(error, description) {
  return { ok: false, error, error_description: description };
}
function callbackResponse(success, message) {
  // 网关对集成响应/HTML 会强制加 content-disposition: attachment，返回普通 JSON 让手机浏览器直接显示中文
  return { ok: success, message };
}

async function readDoc(id) {
  if (!db) return null;
  const r = await db.collection(AUTH_COL).where({ _id: id }).limit(1).get();
  const rows = r && r.data && Array.isArray(r.data) ? r.data :
    (r && r.data && Array.isArray(r.data.data) ? r.data.data : []);
  return rows[0] || null;
}

async function writeDoc(id, value) {
  if (!db) throw new Error('DB_MISSING');
  await db.collection(AUTH_COL).doc(id).set(value);
}

/** 调用百度 code2token，失败回退旧端点；redirect_uri 必须与取 code 时一致 */
async function exchangeCode(code, redirectUri) {
  const ru = redirectUri || LOCAL_REDIRECT_URI;
  const ct = await fetch('https://pan.baidu.com/xpan/oauth/code2token', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      client_id: CLIENT_ID,
      client_secret: CLIENT_SECRET,
      code,
      redirect_uri: ru
    })
  });
  const j = await ct.json();
  if (j.access_token) {
    return {
      access_token: j.access_token,
      refresh_token: j.refresh_token,
      expires_in: j.expires_in || 2592000,
      authorized_paths: j.authorized_paths || (j.data && j.data.authorized_paths) || [],
      scope: j.scope
    };
  }
  const qs = new URLSearchParams({
    grant_type: 'authorization_code',
    client_id: CLIENT_ID,
    client_secret: CLIENT_SECRET,
    code,
    redirect_uri: ru
  });
  const legacy = await fetch('https://openapi.baidu.com/oauth/2.0/token?' + qs, { method: 'POST' });
  const lj = await legacy.json();
  if (lj.access_token) {
    return {
      access_token: lj.access_token,
      refresh_token: lj.refresh_token,
      expires_in: lj.expires_in || 2592000,
      authorized_paths: lj.authorized_paths || []
    };
  }
  throw new Error(lj.error || lj.errno || j.error || j.errno || '未知错误');
}

/** 调用百度 refreshtoken，失败回退旧端点 */
async function refreshAccessToken(rt) {
  const resp = await fetch('https://pan.baidu.com/xpan/oauth/refreshtoken', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ client_id: CLIENT_ID, client_secret: CLIENT_SECRET, refresh_token: rt })
  });
  const j = await resp.json();
  if (j.access_token) {
    return {
      access_token: j.access_token,
      refresh_token: j.refresh_token,
      expires_in: j.expires_in || 2592000,
      authorized_paths: j.authorized_paths || []
    };
  }
  const qs = new URLSearchParams({
    grant_type: 'refresh_token',
    client_id: CLIENT_ID,
    client_secret: CLIENT_SECRET,
    refresh_token: rt
  });
  const legacy = await fetch('https://openapi.baidu.com/oauth/2.0/token?' + qs, { method: 'POST' });
  const lj = await legacy.json();
  if (lj.access_token) {
    return {
      access_token: lj.access_token,
      refresh_token: lj.refresh_token,
      expires_in: lj.expires_in || 2592000,
      authorized_paths: []
    };
  }
  throw new Error(lj.error || lj.errno || j.error || j.errno || '请重新授权');
}

/**
 * 云端单一写者刷新凭证：refresh_token 单次有效，所有设备只读 latest，
 * 由本函数统一刷新并回写，避免多设备各自刷新导致彼此的 refresh_token 作废。
 */
async function refreshAuthIfNeeded(force) {
  if (!db) throw new Error('DB_MISSING');
  const auth = await readDoc(AUTH_DOC);
  if (!auth || !auth.access_token || !auth.refresh_token) return auth;
  const now = Date.now();
  const exp = Number(auth.expires_at || 0);
  if (!force && exp > now + REFRESH_AHEAD) return auth;
  if (now - Number(auth.refreshedAt || 0) < REFRESH_COOLDOWN) return auth;

  let fresh;
  try {
    fresh = await refreshAccessToken(auth.refresh_token);
  } catch (e) {
    // 刷新失败仍返回现有凭证；到期后客户端会提示重新连接
    return auth;
  }
  const updatedAt = Date.now();
  const patch = {
    access_token: fresh.access_token,
    refresh_token: fresh.refresh_token || auth.refresh_token,
    expires_in: fresh.expires_in || 2592000,
    expires_at: updatedAt + (fresh.expires_in || 2592000) * 1000,
    refreshedAt: updatedAt,
    updatedAt
  };
  try {
    const r = await db.collection(AUTH_COL).where({
      _id: AUTH_DOC,
      refresh_token: auth.refresh_token
    }).update({ data: patch });
    const updated = Number((r && (r.updated !== undefined ? r.updated :
      (r.stats && r.stats.updated))) || 0);
    if (updated > 0) return { ...auth, ...patch };
  } catch (_) { }
  // 已被其他实例刷新，回读最新凭证
  return (await readDoc(AUTH_DOC)) || { ...auth, ...patch };
}

function isAuthorizedPath(auth, path) {
  if (!path || !auth || !Array.isArray(auth.authorized_paths)) return false;
  return auth.authorized_paths.some(root => {
    const r = String(root || '').trim().replace(/\/+$/, '');
    return r && (path === r || path.startsWith(r + '/'));
  });
}

function visibleRoots(authorizedPaths) {
  const all = (authorizedPaths || []).map(p => String(p || '').trim().replace(/\/+$/, ''))
    .filter(p => p && p !== '/' && p !== '/apps/YYPlayer');
  const unique = [...new Set(all)];
  return unique.slice(0, 3);
}

function categoryOf(path) {
  if (/\.(mp4|mkv|mov|avi|ts|wmv|flv|webm|m4v)$/i.test(path)) return 'video';
  if (/\.(mp3|wav|m4a|aac|flac|ogg)$/i.test(path)) return 'audio';
  if (/\.(pdf|doc|docx)$/i.test(path)) return 'doc';
  return 'all';
}

/** 一次递归取回授权根目录下所有层级文件（不假设任何目录结构） */
async function listAllRecursive(token, dir, start) {
  const qs = new URLSearchParams({
    method: 'listall',
    access_token: token,
    path: dir,
    recursion: '1',
    order: 'time',
    desc: '1',
    start: String(start || 0),
    limit: '10000'
  });
  const r = await fetch('https://pan.baidu.com/rest/2.0/xpan/multimedia?' + qs, {
    headers: { 'User-Agent': 'xpanvideo;YYPlayer;1.0;Android;14' }
  });
  return await r.json();
}

/** 通用地从文件名或路径中提取内容日期，统一为毫秒时间戳；找不到才回退 mtime */
function contentDateMs(f) {
  const path = String(f.path || '');
  const name = path.split('/').pop() || String(f.name || '');
  const parent = path.slice(0, path.length - name.length);
  const mt = Number(f.mtime || 0);
  const valid = (y, m, d) => y >= 2000 && y <= 2100 && m >= 1 && m <= 12 && d >= 1 && d <= 31;
  const ms = (y, m, d) => Date.UTC(y, m - 1, d, 4); // UTC+8 中午，避免时区跨日
  const short = (text) => {
    const m = String(text).match(/(?<!\d)(2\d)(\d{2})(\d{2})(?!\d)/);
    if (m) {
      const y = 2000 + Number(m[1]), mo = Number(m[2]), d = Number(m[3]);
      if (valid(y, mo, d)) return ms(y, mo, d);
    }
    return 0;
  };
  const full = (text) => {
    const m = String(text).match(/(?<!\d)(20\d{2})[年/.\-](\d{1,2})[月/.\-](\d{1,2})(?!\d)/);
    if (m) {
      const y = Number(m[1]), mo = Number(m[2]), d = Number(m[3]);
      if (valid(y, mo, d)) return ms(y, mo, d);
    }
    return 0;
  };
  const yearOf = (text) => {
    const m = String(text).match(/(?<!\d)(20\d{2})(?!\d)/);
    return m ? Number(m[1]) : 0;
  };
  const monthDay = (text, yearHint) => {
    const m = String(text).match(/(?<!\d)(\d{1,2})月(\d{1,2})日/);
    if (!m) return 0;
    const y = yearHint || (mt > 0 ? new Date(mt).getUTCFullYear() : 0);
    const mo = Number(m[1]), d = Number(m[2]);
    return y && valid(y, mo, d) ? ms(y, mo, d) : 0;
  };
  const hints = [short(name), full(name)];
  if (!hints.some(Boolean)) {
    const yr = yearOf(parent) || yearOf(name) || (mt > 0 ? new Date(mt).getUTCFullYear() : 0);
    hints.push(monthDay(name, yr), short(parent), full(parent), monthDay(parent, yr));
  }
  return hints.find(Boolean) || mt;
}

/** 低频扫描授权目录：每个根目录一次递归调用，发现新增媒体/文档写提醒并累积扁平索引 */
async function scanForNewContent() {
  if (!db) return fail('DB_MISSING', '云端存储未就绪');
  await refreshAuthIfNeeded(false); // 定时保活：快过期时统一续期并回写 latest
  const auth = await readDoc(AUTH_DOC);
  const roots = visibleRoots(auth && auth.authorized_paths);
  if (!auth || !auth.access_token || roots.length === 0) return ok({ skipped: 'no_auth' });

  const prev = await readDoc(NOTICE_DOC) || {};
  const now = Date.now();
  if (now - Number(prev.lastScanAt || 0) < SCAN_INTERVAL) return ok({ skipped: 'too_soon' });

  let token = auth.access_token;
  const files = [];
  let apiErrno = 0;
  let calls = 0;

  for (const root of roots) {
    let start = 0;
    for (let page = 0; page < 5; page++) {
      let j = await listAllRecursive(token, root, start);
      calls++;
      if (Number(j.errno) === 3 || Number(j.errno) === 401 || Number(j.errno) === 31064) {
        try {
          await refreshAuthIfNeeded(true);
          const freshAuth = await readDoc(AUTH_DOC);
          if (!freshAuth || !freshAuth.access_token) return ok({ skipped: 'token_expired' });
          token = freshAuth.access_token;
          j = await listAllRecursive(token, root, start);
          calls++;
        } catch (_) {
          return ok({ skipped: 'token_expired' });
        }
      }
      if (Number(j.errno) !== 0) {
        apiErrno = Number(j.errno);
        break;
      }
      const list = Array.isArray(j.list) ? j.list : [];
      for (const f of list) {
        if (f.isdir) continue;
        const path = String(f.path || '');
        if (!MEDIA_EXT.test(path)) continue;
        let mt = Number(f.server_mtime || f.mtime || 0);
        if (mt > 0 && mt < 1e12) mt *= 1000;
        const entry = {
          path,
          fs_id: String(f.fs_id || ''),
          name: String(f.server_filename || path.split('/').pop() || ''),
          size: Number(f.size || 0),
          category: Number(f.category || 0),
          mtime: mt,
          date: contentDateMs({ path, mtime: mt })
        };
        files.push(entry);
      }
      start = Number(j.cursor || 0);
      if (!j.has_more || start <= 0 || list.length === 0) break;
    }
    if (apiErrno !== 0) break;
  }
  if (apiErrno !== 0) return ok({ skipped: 'api_error', errno: apiErrno });

  const oldList = Array.isArray(prev.snapshot) ? prev.snapshot : [];
  const oldPaths = new Set(oldList.map(f => f.path));
  const oldIds = new Set(oldList.map(f => f.fs_id).filter(Boolean));
  const hasBaseline = oldList.length > 0;
  const added = hasBaseline ? files.filter(f => !oldPaths.has(f.path) && !oldIds.has(f.fs_id)) : [];

  // 扁平索引：并入历史条目并按内容日期倒序（无日期才按上传时间）
  const byPath = new Map();
  for (const f of [...(Array.isArray(prev.catalog) ? prev.catalog : []), ...files]) {
    if (!f || !f.path) continue;
    if (!f.date) f.date = contentDateMs(f);
    byPath.set(f.path, f);
  }
  const catalog = [...byPath.values()]
    .sort((a, b) => Number(b.date || 0) - Number(a.date || 0) ||
      Number(b.mtime || 0) - Number(a.mtime || 0))
    .slice(0, 2000);

  const seq = Number(prev.seq || 0) + (added.length > 0 ? 1 : 0);
  const notice = added.length > 0 ? {
    seq,
    title: `新来了 ${added.length} 个内容`,
    note: added[0].name || added[0].path.split('/').pop(),
    category: categoryOf(added[0].path),
    count: added.length,
    createdAt: now
  } : (prev.notice || null);

  await writeDoc(NOTICE_DOC, {
    seq,
    notice,
    snapshot: files,
    catalog,
    lastScanAt: now
  });
  return ok({ scanned: calls, added: added.length, seq, catalog: catalog.length, files: files.length });
}

exports.main = async (event) => {
  const { method, query, data, raw } = normalizeEvent(event);

  // ① 兼容旧版百度授权回调（手机浏览器 GET）
  if (method === 'GET' && query.code) {
    if (!CLIENT_ID || !CLIENT_SECRET) return fail('CONFIG_MISSING', '云端尚未配置百度应用凭证');
    try {
      const token = await exchangeCode(String(query.code).trim(), REDIRECT_URI);
      const updatedAt = Date.now();
      if (db) {
        await db.collection(AUTH_COL).doc(AUTH_DOC).set({
          ...token,
          expires_at: updatedAt + (token.expires_in || 2592000) * 1000,
          refreshedAt: 0,
          updatedAt,
          state: String(query.state || '')
        });
      }
      return callbackResponse(true, '连接成功！请回到电视，画面会自动进入网盘。');
    } catch (e) {
      return callbackResponse(false, '连接没成功，请回到电视重新获取授权网址再试一次（' + e.message + '）。');
    }
  }

  // ② App 内嵌 WebView 提交授权码：回调地址固定 localhost，与云环境无关
  if (data.action === 'exchange') {
    if (!CLIENT_ID || !CLIENT_SECRET) return fail('CONFIG_MISSING', '云端尚未配置百度应用凭证');
    const code = String(data.code || '').trim();
    if (!code) return fail('PARAM', '缺少授权码');
    const ru = String(data.redirect_uri || LOCAL_REDIRECT_URI).trim();
    if (ru !== LOCAL_REDIRECT_URI && ru !== REDIRECT_URI) return fail('PARAM', '回调地址不在白名单');
    try {
      const token = await exchangeCode(code, ru);
      const updatedAt = Date.now();
      if (db) {
        await db.collection(AUTH_COL).doc(AUTH_DOC).set({
          ...token,
          expires_at: updatedAt + (token.expires_in || 2592000) * 1000,
          refreshedAt: 0,
          updatedAt,
          state: String(data.state || '')
        });
      }
      return ok({ ...token, updatedAt });
    } catch (e) {
      return fail('UPSTREAM_ERROR', `百度返回：${e.message}`);
    }
  }

  // ③ 电视轮询：手机授权成功后自动取走凭证
  if (data.action === 'poll') {
    if (!db) return fail('DB_MISSING', '云端存储未就绪');
    try {
      const since = Number(data.since || 0);
      const doc = await readDoc(AUTH_DOC);
      if (!doc || !doc.access_token || !doc.updatedAt || doc.updatedAt <= since) {
        return ok({ pending: true });
      }
      return ok({
        pending: false,
        access_token: doc.access_token,
        refresh_token: doc.refresh_token,
        expires_in: doc.expires_in,
        authorized_paths: doc.authorized_paths || [],
        updatedAt: doc.updatedAt
      });
    } catch (e) {
      return fail('DB_ERROR', String(e && e.message || e));
    }
  }

  // ③-b 统一凭证获取/续期：新设备首次启动免授权、快过期时云端单一写者刷新
  if (data.action === 'ensure') {
    if (!db) return fail('DB_MISSING', '云端存储未就绪');
    try {
      const doc = await refreshAuthIfNeeded(Boolean(data.force));
      if (!doc || !doc.access_token) return ok({ pending: true });
      return ok({
        pending: false,
        access_token: doc.access_token,
        refresh_token: doc.refresh_token,
        expires_in: doc.expires_in,
        expires_at: doc.expires_at,
        authorized_paths: doc.authorized_paths || [],
        updatedAt: doc.updatedAt
      });
    } catch (e) {
      return fail('DB_ERROR', String(e && e.message || e));
    }
  }

  // ④ 爸妈端拉取新内容提醒
  if (data.action === 'notice_get') {
    if (!db) return ok({ seq: 0, notice: null });
    try {
      const doc = await readDoc(NOTICE_DOC) || {};
      const seq = Number(doc.seq || 0);
      const since = Number(data.since || 0);
      const raw = doc.notice || (doc.title ? {
        title: doc.title, note: doc.note, category: doc.category,
        count: doc.count, createdAt: doc.createdAt
      } : null);
      const notice = raw && seq > since ? { ...raw, seq } : null;
      return ok({ seq, notice, catalog: Array.isArray(doc.catalog) ? doc.catalog : [], updatedAt: Number(doc.lastScanAt || 0) });
    } catch (e) {
      return fail('DB_ERROR', String(e && e.message || e));
    }
  }

  // ⑤ 子女一键通知爸妈（可带内容路径，爸妈点开直达播放/阅读；不调用百度 API，不受限流影响）
  if (data.action === 'notice_push') {
    if (!db) return fail('DB_MISSING', '云端存储未就绪');
    try {
      const path = String(data.path || '').trim();
      if (path) {
        const auth = await readDoc(AUTH_DOC);
        if (!isAuthorizedPath(auth, path)) return fail('PARAM', '内容不在授权目录内');
      }
      const prev = await readDoc(NOTICE_DOC) || {};
      const seq = Number(prev.seq || 0) + 1;
      const fallbackCategory = path ? categoryOf(path) : 'all';
      const category = ['video', 'audio', 'doc', 'all'].includes(data.category) ? data.category : fallbackCategory;
      const note = String(data.note || '').trim().slice(0, 120) ||
        (path ? '孩子分享了一个内容，点开直接看' : '孩子刚放了新内容，打开就能看');
      const title = String(data.title || '').trim().slice(0, 60) ||
        (path ? path.split('/').pop() : '孩子放了新内容');
      const notice = {
        seq,
        title,
        note,
        category,
        path,
        count: Math.max(1, Math.min(99, Number(data.count || 1) || 1)),
        createdAt: Date.now()
      };
      await writeDoc(NOTICE_DOC, {
        seq,
        notice,
        snapshot: Array.isArray(prev.snapshot) ? prev.snapshot : [],
        catalog: Array.isArray(prev.catalog) ? prev.catalog : [],
        lastScanAt: Number(prev.lastScanAt || 0)
      });
      return ok({ seq, notice });
    } catch (e) {
      return fail('DB_ERROR', String(e && e.message || e));
    }
  }

  // ⑥ 定时扫描 / 手动扫描（GET ?scan=1 或 timer 触发器）
  const isTimer = String(raw.Type || '').toLowerCase() === 'timer' ||
    Boolean(raw.TriggerName || raw.triggerName);
  if (data.action === 'scan' || isTimer || query.scan === '1') {
    try {
      return await scanForNewContent();
    } catch (e) {
      return ok({ skipped: 'scan_error', error: String(e && e.message || e) });
    }
  }

  // ⑦ 兼容直接换票
  if (!CLIENT_ID || !CLIENT_SECRET) {
    return fail('CONFIG_MISSING', '云端尚未配置百度应用凭证');
  }
  const grantType = String(data.grant_type || 'authorization_code');
  if (grantType === 'authorization_code') {
    const code = String(data.code || '').trim();
    if (!code) return fail('PARAM', '缺少授权码');
    const ru = String(data.redirect_uri || LOCAL_REDIRECT_URI).trim();
    if (ru !== LOCAL_REDIRECT_URI && ru !== REDIRECT_URI) return fail('PARAM', '回调地址不在白名单');
    try {
      return ok(await exchangeCode(code, ru));
    } catch (e) {
      return fail('UPSTREAM_ERROR', `百度返回：${e.message}`);
    }
  }

  if (grantType === 'refresh_token') {
    const rt = String(data.refresh_token || '').trim();
    if (!rt) return fail('PARAM', '缺少刷新凭证');
    try {
      return ok(await refreshAccessToken(rt));
    } catch (e) {
      return fail('UPSTREAM_ERROR', `刷新失败：${e.message}`);
    }
  }

  return fail('PARAM', '不支持的授权类型');
};
