const MODEL = "openai/gpt-oss-20b";
const IMAGE_MODEL = "@cf/black-forest-labs/flux-1-schnell";
const LIMITS = { chat: 10, images: 2 };
const MAX_BODY = 77_000;
const UUID = /^[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}$/i;

const error = (status, message, headers = {}) =>
  Response.json({ error: message }, { status, headers: { "Cache-Control": "no-store", ...headers } });

async function sha256(value) {
  const hash = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value));
  return Array.from(new Uint8Array(hash), n => n.toString(16).padStart(2, "0")).join("");
}

function checkInputs(kind, body) {
  if (!body || typeof body !== "object" || Array.isArray(body) || !UUID.test(body.requestId ?? "")) return false;
  if (kind === "images") return typeof body.prompt === "string" && body.prompt.trim().length > 0 && body.prompt.length <= 1000;
  const m = body.messages;
  return Array.isArray(m) && m.length >= 1 && m.length <= 25 && m.at(-1)?.role === "user" &&
    m.every((item, index) => item && ["system", "assistant", "user"].includes(item.role) &&
      (item.role !== "system" || index === 0) && typeof item.content === "string" &&
      item.content.trim().length > 0 && item.content.length <= 28000) &&
    m.reduce((sum, item) => sum + item.content.length, 0) <= 32000;
}

async function readBody(request) {
  const reader = request.body?.getReader();
  if (!reader) throw new Error("missing body");
  const decoder = new TextDecoder("utf-8", { fatal: true });
  let length = 0;
  let body = "";
  try {
    for (;;) {
      const { done, value } = await reader.read();
      if (done) break;
      length += value.byteLength;
      if (length > MAX_BODY) throw new RangeError("body too large");
      body += decoder.decode(value, { stream: true });
    }
    return JSON.parse(body + decoder.decode());
  } catch (cause) {
    await reader.cancel().catch(() => {});
    throw cause;
  }
}

export class PilotQuota {
  constructor(ctx) { this.storage = ctx.storage; }
  async fetch(request) {
    const { kind, requestId } = await request.json();
    if (!Object.hasOwn(LIMITS, kind) || !UUID.test(requestId ?? "")) return error(400, "Invalid quota request.");
    const now = new Date();
    const day = now.toISOString().slice(0, 10);
    const retry = Math.ceil((Date.parse(day) + 86400000 - +now) / 1000);
    return this.storage.transaction(async txn => {
      let state = await txn.get("day");
      if (!state || state.day !== day) state = { day, chat: [], images: [] };
      const bucket = state[kind];
      if (bucket.includes(requestId)) return error(409, "This request was already submitted.");
      if (bucket.length >= LIMITS[kind]) return error(429, "Daily pilot limit reached. Try again after 00:00 UTC.", { "Retry-After": String(retry) });
      bucket.push(requestId);
      await txn.put("day", state);
      return new Response(null, { status: 204 });
    });
  }
}

export async function handle(request, env, fetchChat = fetch) {
  const url = new URL(request.url);
  if (url.pathname === "/healthz" && request.method === "GET") return Response.json({ service: "swiffle-pilot" }, { headers: { "Cache-Control": "no-store" } });
  const kind = { "/v1/chat": "chat", "/v1/images": "images" }[url.pathname];
  if (!kind) return url.pathname.startsWith("/v1/") ? error(404, "Not found.") : env.ASSETS.fetch(request);
  if (request.method !== "POST") return error(405, "Use POST.", { Allow: "POST" });
  const origin = request.headers.get("Origin");
  if (origin && origin !== url.origin) return error(403, "This browser origin is not allowed.");
  const token = /^Bearer ([A-Za-z0-9_-]{32,128})$/.exec(request.headers.get("Authorization") ?? "")?.[1];
  if (!token) return error(401, "A valid Swiffle pilot invite is required.");
  let testers;
  try { testers = JSON.parse(env.PILOT_INVITES ?? "null"); } catch { testers = null; }
  if (!testers || typeof testers !== "object" || Object.values(testers).length < 1 || Object.values(testers).length > 3) return error(503, "Pilot access has not been configured.");
  const digest = await sha256(token);
  const tester = Object.hasOwn(testers, digest) ? testers[digest] : null;
  if (typeof tester !== "string" || !/^[a-z0-9_-]{1,40}$/.test(tester)) return error(401, "A valid Swiffle pilot invite is required.");
  if (kind === "chat" && !env.GROQ_API_KEY || kind === "images" && !env.AI) return error(503, "This model has not been configured.");
  if (!/^application\/json\s*(;|$)/i.test(request.headers.get("Content-Type") ?? "")) return error(415, "Expected a JSON request.");
  let body;
  try { body = await readBody(request); } catch (cause) {
    return cause instanceof RangeError ? error(413, "Request exceeds the size limit.") : error(400, "Invalid JSON.");
  }
  if (!checkInputs(kind, body)) return error(400, "Invalid request or input exceeds the pilot limits.");
  try {
    const quota = env.QUOTA.get(env.QUOTA.idFromName(tester));
    const allowed = await quota.fetch("https://quota.internal/reserve", {
      method: "POST", body: JSON.stringify({ kind, requestId: body.requestId })
    });
    if (!allowed.ok) return allowed;
    if (kind === "chat") {
      const upstream = await fetchChat("https://api.groq.com/openai/v1/chat/completions", {
        method: "POST", headers: { Authorization: "Bearer " + env.GROQ_API_KEY, "Content-Type": "application/json" },
        signal: request.signal,
        body: JSON.stringify({
          model: MODEL, stream: true, max_completion_tokens: 1400, reasoning_effort: "low",
          messages: body.messages.map(({ role, content }) => ({ role, content }))
        }),
      });
      if (upstream.status === 429) return error(429, "The model provider is currently rate limited.");
      if (!upstream.ok || !upstream.body || !upstream.headers.get("content-type")?.includes("text/event-stream")) {
        await upstream.body?.cancel();
        return error(502, "The chat model could not complete this request.");
      }
      return new Response(upstream.body, { headers: { "Content-Type": "text/event-stream; charset=utf-8", "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff" } });
    }
    const result = await env.AI.run(IMAGE_MODEL, { prompt: body.prompt.trim(), steps: 4 });
    if (typeof result?.image !== "string" || result.image.length > 7_000_000) return error(502, "The model returned no supported image.");
    const bytes = Uint8Array.from(atob(result.image), c => c.charCodeAt(0));
    const jpeg = bytes[0] === 255 && bytes[1] === 216 && bytes[2] === 255;
    const png = bytes[0] === 137 && bytes[1] === 80 && bytes[2] === 78 && bytes[3] === 71;
    if (!jpeg && !png) return error(502, "The model returned no supported image.");
    return new Response(bytes, { headers: { "Content-Type": jpeg ? "image/jpeg" : "image/png", "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff" } });
  } catch {
    return error(502, "Swiffle could not complete this request. Try again later.");
  }
}
export default { fetch: (request, env) => handle(request, env) };
