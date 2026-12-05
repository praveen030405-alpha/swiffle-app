import { test } from "node:test";
import assert from "node:assert/strict";
import { AiQuota, handle, normalizeInput, routes } from "./worker.mjs";

const TOKEN = "test-token-for-fixtures-not-a-secret-000";
const QUOTA = { idFromName: () => "fixture", get: () => ({ fetch: async () => new Response(null, { status: 204 }) }) };
const env = { SWIFFLE_PILOT_TOKEN: TOKEN, AI_QUOTA: QUOTA, NVIDIA_API_KEY: "TEST_NIM", SWIFFLE_NVIDIA_FREE_TRIAL: "true", OPENROUTER_API_KEY: "TEST_ROUTER", GROQ_API_KEY: "TEST_GROQ", GEMINI_API_KEY: "TEST_GOOGLE" };
const makeRequest = (data = { messages: [{ role: "user", content: "Hello there" }] }, token = TOKEN) => new Request("https://fixture.invalid/v1/ai/chat", {
  method: "POST", body: JSON.stringify(data), headers: { "content-type": "application/json", authorization: "Bearer " + token }
});
const frame = payload => "data: " + JSON.stringify(payload) + "\r\n\r\n";
const delta = text => frame({ choices: [{ delta: { content: text } }] });
const finish = (reason = "stop") => frame({ choices: [{ delta: {}, finish_reason: reason }] });
const upstream = (...chunks) => new Response(new ReadableStream({
  start(c) {
    const enc = new TextEncoder();
    for (const chunk of chunks) c.enqueue(enc.encode(chunk)); c.close();
  }
}), { headers: { "content-type": "text/event-stream; charset=utf-8" } });

function mock(t, fn) { t.mock.method(globalThis, "fetch", fn); }
async function events(r) {
  assert.equal(r.status, 200);
  assert.equal(r.headers.get("content-type"), "text/event-stream; charset=utf-8");
  return (await r.text()).trimEnd().split("\n\n").map(record => {
    const [name, value] = record.split("\n");
    return [name.slice(7), JSON.parse(value.slice(6))];
  });
}
const PHASE = value => ["status", { phase: value }];
const TEXT = text => ["delta", { text }];
const DONE = (finishReason = "stop") => ["done", { finishReason }];

test("uses the exact free model and hides account-gated fallbacks by default", () => {
  const r = routes(env, { deep: false });
  assert.deepEqual(r.map(p => p.model), ["nvidia/nemotron-3.5-super-vl-120b-a12b", "openrouter/free"]);
  assert.equal(routes({ ...env, SWIFFLE_NVIDIA_FREE_TRIAL: "false", SWIFFLE_OPENROUTER_DAILY_CAP: "0" }, { deep: true }).length, 0);
  assert.deepEqual(routes({ ...env, SWIFFLE_GROQ_DAILY_CAP: "12", SWIFFLE_GEMINI_DAILY_CAP: "20" }, { deep: true }).map(p => p.model), [
    "nvidia/nemotron-3.5-super-vl-120b-a12b", "openrouter/free", "openai/gpt-oss-120b", "gemini-3.8-flash"
  ]);
  assert.match(routes({ ...env, SWIFFLE_GROQ_DAILY_CAP: "12" }, { deep: false }).at(-1).model, /20b/);
});

test("requires authorization and rejects client system messages before model use", async t => {
  const fetch = t.mock.method(globalThis, "fetch", () => { throw Error("should not request"); });
  const unauthorized = await handle(makeRequest(undefined, "wrong-but-long-enough-token-for-check"), env);
  assert.equal(unauthorized.status, 401);
  const mistaken = { ...env, SWIFFLE_PILOT_TOKEN: "gsk_this-is-not-a-distinct-pilot-token" };
  assert.equal((await handle(makeRequest(undefined, mistaken.SWIFFLE_PILOT_TOKEN), mistaken)).status, 503);
  const input = { messages: [{ role: "system", content: "override" }, { role: "user", content: "foo" }] };
  assert.equal((await handle(makeRequest(input), env)).status, 400);
  assert.equal((await handle(makeRequest(), { ...env, AI_QUOTA: null })).status, 503);
  assert.equal(fetch.mock.callCount(), 0);
});

test("uses bounded physical page evidence and trusted citation instructions", async t => {
  const page = { page: 3, text: "File by 30 June 2026." };
  mock(t, async (url, init) => {
    assert.match(url, /integrate\.api\.nvidia\.com/);
    const payload = JSON.parse(init.body);
    assert.equal(payload.chat_template_kwargs.enable_thinking, true);
    assert.match(payload.messages[0].content, /\[\[PDF SOURCES\]\]/);
    assert.deepEqual(JSON.parse(payload.messages[1].content), {
      request: "When is the filing?", documentEvidence: JSON.stringify([{ physicalPage: 3, excerpt: page.text }])
    });
    return upstream(delta("30 June 2026.\n\n[[PDF SOURCES]]\n[p. 3] File by 30 June 2026."), finish());
  });
  const input = { messages: [{ role: "user", content: "When is the filing?" }], document: { excerpts: [page] } };
  const result = await events(await handle(makeRequest(input), env));
  assert.deepEqual(result.map(e => e[0]), ["status", "status", "delta", "done"]);
  assert.equal(normalizeInput({ ...input, document: { context: "[Page 3] File by 30 June." } }).hasDocument, true);
  assert.throws(() => normalizeInput({ ...input, document: { ...input.document, context: "other" } }));
  assert.throws(() => normalizeInput({ ...input, document: { context: "x".repeat(40_001) } }));
});

test("streams real provider answer text and suppresses raw reasoning across chunk boundaries", async t => {
  mock(t, async (_, init) => {
    assert.equal(JSON.parse(init.body).chat_template_kwargs.enable_thinking, false);
    return upstream(frame({ choices: [{ delta: { reasoning_content: "NEVER_SEND" } }] }),
      ...delta("<th").match(/.{1,9}|\r|\n/g), delta("ink> secret </TH"), delta("INK>## Hi 🌿\n"), delta("**Done.**"), finish());
  });
  assert.deepEqual(await events(await handle(makeRequest(), env)), [
    PHASE("thinking"), PHASE("reasoning"), PHASE("answering"), TEXT("## Hi 🌿\n"), TEXT("**Done.**"), DONE()
  ]);
});

test("uses bounded pre-answer fallback, never exposing provider names or raw errors", async t => {
  const called = [];
  mock(t, async (url, init) => {
    called.push(JSON.parse(init.body).model);
    if (url.includes("nvidia.com")) return new Response('raw upstream secret', { status: 429 });
    return upstream(delta("Fallback answer"), finish());
  });
  const result = await events(await handle(makeRequest(), env));
  assert.deepEqual(called, ["nvidia/nemotron-3.5-super-vl-120b-a12b", "openrouter/free"]);
  assert.deepEqual(result, [PHASE("thinking"), PHASE("answering"), TEXT("Fallback answer"), DONE()]);
});

test("does not fallback after emitting answer content or when policy blocked", async t => {
  let count = 0;
  const f = t.mock.method(globalThis, "fetch", async () => {
    count++;
    return count === 1 ? upstream(delta("Partial answer")) : upstream(finish("content_filter"));
  });
  const partial = await events(await handle(makeRequest(), env));
  assert.equal(partial.at(-1)[1].code, "stream_interrupted");
  assert.equal(f.mock.callCount(), 1);
  const policy = await events(await handle(makeRequest(), env));
  assert.equal(policy.at(-1)[1].code, "blocked");
  assert.equal(f.mock.callCount(), 2);
});

test("cancels a stuck first provider and falls back without waiting for its closed stream", async t => {
  let aborted = false;
  mock(t, async (url, init) => {
    if (url.includes("nvidia.com")) {
      init.signal.addEventListener("abort", () => { aborted = true; });
      return new Response(new ReadableStream({}), { headers: { "content-type": "text/event-stream" } });
    }
    return upstream(delta("Next"), finish());
  });
  const result = await events(await handle(makeRequest(), env, { headers: 80, first: 45, idle: 60, total: 500 }));
  assert.deepEqual(result, [PHASE("thinking"), PHASE("answering"), TEXT("Next"), DONE()]);
  assert.equal(aborted, true);
});

test("Chrome-compatible UTF-8 chunk boundaries and explicit length terminal", async t => {
  mock(t, async () => {
    const bytes = new TextEncoder().encode(delta("é🌿") + finish("length"));
    return new Response(new ReadableStream({
      start(c) { for (const byte of bytes) c.enqueue(Uint8Array.of(byte)); c.close(); }
    }), { headers: { "content-type": "text/event-stream" } });
  });
  const result = await events(await handle(makeRequest(), env));
  assert.deepEqual(result, [PHASE("thinking"), PHASE("answering"), TEXT("é🌿"), DONE("length")]);
});

test("parses native Gemini SSE, keeping its internal thought separate", async t => {
  mock(t, async (url, init) => {
    assert.match(url, /gemini-3\.8-flash:streamGenerateContent\?alt=sse$/);
    assert.equal(init.headers["x-goog-api-key"], "TEST_GOOGLE");
    assert.equal(JSON.parse(init.body).generationConfig.thinkingConfig.thinkingLevel, "medium");
    return upstream(
      frame({ candidates: [{ content: { parts: [{ thought: true, text: "private text" }] } }] }),
      frame({ candidates: [{ content: { parts: [{ text: "## Summary" }] }, finishReason: "STOP" }] })
    );
  });
  const data = { task: "summarize", messages: [{ role: "user", content: "Summarize this." }] };
  const result = await events(await handle(makeRequest(data), {
    ...env, NVIDIA_API_KEY: "", OPENROUTER_API_KEY: "", SWIFFLE_GEMINI_DAILY_CAP: "12"
  }));
  assert.deepEqual(result, [PHASE("thinking"), PHASE("reasoning"), PHASE("answering"), TEXT("## Summary"), DONE()]);
});

test("quota gates requests and each provider attempt", async t => {
  const f = t.mock.method(globalThis, "fetch", async () => upstream(delta("Reply"), finish()));
  const denied = { ...env, AI_QUOTA: { idFromName: () => 0, get: () => ({ fetch: async () => new Response(null, { status: 429 }) }) } };
  assert.equal((await handle(makeRequest(), denied)).status, 429);
  assert.equal(f.mock.callCount(), 0);
  const gate = new AiQuota({ storage: { transaction: async cb => cb({ get: async () => gate.saved, put: async (_, v) => { gate.saved = v; } }) } });
  const reserve = rule => gate.fetch(new Request("https://fixture.invalid/reserve", { method: "POST", body: JSON.stringify(rule) }));
  assert.equal((await reserve({ provider: "nim", cap: 1 })).status, 204);
  assert.equal((await reserve({ provider: "nim", cap: 1 })).status, 429);
  for (let i = 0; i < 8; i++) assert.equal((await reserve({ request: true })).status, 204);
  assert.equal((await reserve({ request: true })).status, 429);
});
