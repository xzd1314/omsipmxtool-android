// Cloudflare Worker：只验签 + 记账，私钥永远不进 Cloudflare。
// 需要绑定的环境变量（用 wrangler secret put 设置，不要写进代码）：
//   ADMIN_TOKEN        管理密钥，签发后台/你自己调用
//   LICENSE_PUBLIC_KEY RSA-2048 公钥（SPKI base64，一行）
// 需要绑定的 D1：DB

const enc = new TextEncoder();

function b64urlToBytes(value) {
  const padded = value.replace(/-/g, "+").replace(/_/g, "/") + "=".repeat((4 - (value.length % 4)) % 4);
  const raw = atob(padded);
  const bytes = new Uint8Array(raw.length);
  for (let i = 0; i < raw.length; i += 1) bytes[i] = raw.charCodeAt(i);
  return bytes;
}

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json; charset=utf-8" },
  });
}

async function importPublicKey(pemlessB64) {
  const binary = Uint8Array.from(atob(pemlessB64), (c) => c.charCodeAt(0));
  return crypto.subtle.importKey(
    "spki",
    binary,
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["verify"],
  );
}

/** 校验激活码，返回 payload；失败返回 null。 */
async function verifyCode(env, code) {
  const parts = String(code || "").trim().split(".");
  if (parts.length !== 2) return null;
  const payloadBytes = b64urlToBytes(parts[0]);
  const signature = b64urlToBytes(parts[1]);
  const key = await importPublicKey(env.LICENSE_PUBLIC_KEY);
  const ok = await crypto.subtle.verify("RSASSA-PKCS1-v1_5", key, signature, payloadBytes);
  if (!ok) return null;
  let payload;
  try {
    payload = JSON.parse(new TextDecoder().decode(payloadBytes));
  } catch (exc) {
    return null;
  }
  if (!payload || typeof payload.serial !== "string") return null;
  const now = Math.floor(Date.now() / 1000);
  if (payload.exp && payload.exp > 0 && payload.exp < now) return { expired: true, payload };
  return { payload };
}

function adminOk(request, env) {
  const token = request.headers.get("x-admin-token") || "";
  return token.length > 0 && token === env.ADMIN_TOKEN;
}

async function register(request, env) {
  if (!adminOk(request, env)) return json({ error: "unauthorized" }, 401);
  const body = await request.json().catch(() => null);
  if (!body || !body.code) return json({ error: "code required" }, 400);
  const verified = await verifyCode(env, body.code);
  if (!verified || verified.expired) return json({ error: "invalid code" }, 400);

  const p = verified.payload;
  const total = Number.isFinite(p.uses) ? p.uses : 2;
  await env.DB.prepare(
    `INSERT INTO licenses (serial, device, total, used, exp, plan, created, note)
     VALUES (?, ?, ?, 0, ?, ?, ?, ?)
     ON CONFLICT(serial) DO UPDATE SET
       total = excluded.total, exp = excluded.exp, plan = excluded.plan, note = excluded.note`,
  )
    .bind(p.serial, p.device || "any", total, p.exp || 0, p.plan || "pro", Math.floor(Date.now() / 1000), body.note || null)
    .run();

  const row = await env.DB.prepare("SELECT serial, device, total, used, exp, plan FROM licenses WHERE serial = ?")
    .bind(p.serial)
    .first();
  return json({ ok: true, license: row });
}

async function consume(request, env) {
  const body = await request.json().catch(() => null);
  if (!body || !body.code) return json({ error: "code required" }, 400);
  const verified = await verifyCode(env, body.code);
  if (!verified) return json({ error: "invalid code" }, 403);
  if (verified.expired) return json({ error: "expired" }, 403);

  const p = verified.payload;
  if (body.device && p.device && p.device !== "any" && body.device !== p.device) {
    return json({ error: "device mismatch" }, 403);
  }

  const row = await env.DB.prepare("SELECT serial, total, used FROM licenses WHERE serial = ?")
    .bind(p.serial)
    .first();
  if (!row) return json({ error: "not registered" }, 404);
  if (row.used >= row.total) return json({ error: "exhausted", left: 0, total: row.total }, 409);

  const updated = await env.DB.prepare("UPDATE licenses SET used = used + 1 WHERE serial = ? AND used < total")
    .bind(p.serial)
    .run();
  if (!updated.meta || updated.meta.changes !== 1) {
    return json({ error: "exhausted", left: 0, total: row.total }, 409);
  }

  const after = await env.DB.prepare("SELECT total, used FROM licenses WHERE serial = ?")
    .bind(p.serial)
    .first();
  return json({ ok: true, left: after.total - after.used, total: after.total });
}

async function status(request, env) {
  const url = new URL(request.url);
  const code = url.searchParams.get("code");
  const verified = await verifyCode(env, code);
  if (!verified) return json({ error: "invalid code" }, 403);
  const p = verified.payload;
  const row = await env.DB.prepare("SELECT serial, total, used, exp FROM licenses WHERE serial = ?")
    .bind(p.serial)
    .first();
  if (!row) return json({ registered: false, total: p.uses || 2, used: 0 });
  return json({ registered: true, total: row.total, used: row.used, left: row.total - row.used, exp: row.exp });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "GET" && url.pathname === "/health") return json({ ok: true });
    if (request.method === "POST" && url.pathname === "/register") return register(request, env);
    if (request.method === "POST" && url.pathname === "/consume") return consume(request, env);
    if (request.method === "GET" && url.pathname === "/status") return status(request, env);
    return json({ error: "not found" }, 404);
  },
};