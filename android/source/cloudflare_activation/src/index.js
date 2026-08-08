const JSON_HEADERS = {
  "content-type": "application/json; charset=utf-8",
  "cache-control": "no-store",
  "x-content-type-options": "nosniff",
  "referrer-policy": "no-referrer",
};

function response(body, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: JSON_HEADERS });
}

function normalizeCode(value) {
  if (typeof value !== "string") return "";
  const compact = value.toUpperCase().replace(/[^A-Z2-9]/g, "");
  if (!/^JUMP[A-HJ-NP-Z2-9]{20}$/.test(compact)) return "";
  return `JUMP-${compact.slice(4, 9)}-${compact.slice(9, 14)}-${compact.slice(14, 19)}-${compact.slice(19, 24)}`;
}

function validDeviceHash(value) {
  return typeof value === "string" && /^[a-f0-9]{64}$/.test(value);
}

async function sha256Hex(value) {
  const bytes = new TextEncoder().encode(value);
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return [...new Uint8Array(digest)]
    .map((byte) => byte.toString(16).padStart(2, "0"))
    .join("");
}

async function parseJson(request) {
  const contentLength = Number(request.headers.get("content-length") || "0");
  if (contentLength > 4096) throw new Error("request_too_large");
  return request.json();
}

async function activate(request, env) {
  if (!env.CODE_PEPPER || env.CODE_PEPPER.length < 32) {
    return response({ ok: false, error: "server_not_configured", message: "激活服务器尚未完成配置" }, 503);
  }

  let payload;
  try {
    payload = await parseJson(request);
  } catch {
    return response({ ok: false, error: "invalid_request", message: "请求格式不正确" }, 400);
  }

  const code = normalizeCode(payload.code);
  const deviceHash = String(payload.device_id || "").toLowerCase();
  const productId = String(payload.product_id || "");
  const appVersion = String(payload.app_version || "").slice(0, 40);
  const versionCode = Number(payload.version_code || 0);

  if (!code || !validDeviceHash(deviceHash) || productId !== env.PRODUCT_ID) {
    return response({ ok: false, error: "invalid_request", message: "激活信息不完整" }, 400);
  }
  if (!Number.isInteger(versionCode) || versionCode < Number(env.MIN_APP_VERSION_CODE || 0)) {
    return response({ ok: false, error: "upgrade_required", message: "当前应用版本过旧，请安装最新版" }, 426);
  }

  const codeHash = await sha256Hex(`${env.CODE_PEPPER}:${code}`);
  const now = new Date().toISOString();
  const receipt = crypto.randomUUID() + crypto.randomUUID().replaceAll("-", "");

  const claimed = await env.DB.prepare(
    `UPDATE activation_codes
       SET device_hash = ?, receipt = ?, activated_at = ?, last_seen_at = ?, app_version = ?
     WHERE code_hash = ? AND disabled = 0 AND device_hash IS NULL
     RETURNING serial, receipt, activated_at`
  ).bind(deviceHash, receipt, now, now, appVersion, codeHash).first();

  if (claimed) {
    return response({
      ok: true,
      status: "activated",
      serial: claimed.serial,
      receipt: claimed.receipt,
      activated_at: claimed.activated_at,
      message: "激活成功，本机可永久使用",
    });
  }

  const existing = await env.DB.prepare(
    `SELECT serial, device_hash, receipt, activated_at, disabled
       FROM activation_codes WHERE code_hash = ?`
  ).bind(codeHash).first();

  if (!existing) {
    return response({ ok: false, error: "invalid_code", message: "激活码无效" }, 404);
  }
  if (Number(existing.disabled) === 1) {
    return response({ ok: false, error: "disabled_code", message: "激活码已停用" }, 403);
  }
  if (existing.device_hash !== deviceHash) {
    return response({ ok: false, error: "code_used", message: "激活码已被其他设备使用" }, 409);
  }

  await env.DB.prepare(
    "UPDATE activation_codes SET last_seen_at = ?, app_version = ? WHERE code_hash = ?"
  ).bind(now, appVersion, codeHash).run();

  return response({
    ok: true,
    status: "already_activated",
    serial: existing.serial,
    receipt: existing.receipt,
    activated_at: existing.activated_at,
    message: "此激活码已绑定本机，认证已恢复",
  });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "GET" && url.pathname === "/v1/health") {
      return response({ ok: true, service: "wechat-jump-activation", version: 1 });
    }
    if (request.method === "POST" && url.pathname === "/v1/activate") {
      return activate(request, env);
    }
    return response({ ok: false, error: "not_found" }, 404);
  },
};

export { normalizeCode, sha256Hex };
