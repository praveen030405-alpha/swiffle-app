import test from "node:test";
import assert from "node:assert/strict";
import { createHash, randomUUID } from "node:crypto";
import { handle, PilotQuota } from "../worker.mjs";

const token = "pilot-test-token-never-used-in-prod-123";
const digest = createHash("sha256").update(token).digest("hex");
function fixture() {
  const map = new Map();
  let tail = Promise.resolve();
  const quota = new PilotQuota({ storage: {
    transaction(fn) {
      const next = tail.then(() => fn({ get: k => structuredClone(map.get(k)), put: (k,v) => map.set(k, structuredClone(v)) }));
      tail = next.catch(() => {});
      return next;
    },
  } });
  const env = {
    PILOT_INVITES: JSON.stringify({ [digest]: "tester1" }),
    GROQ_API_KEY: "test-server-key",
    QUOTA: { idFromName: n => n, get: () => ({ fetch: (url, options) => quota.fetch(new Request(url, options)) }) },
    ASSETS: { fetch: async () => new Response("web") },
  };
  const request = (kind, data, overridden = {}) => new Request("https://swiffle.example/v1/" + kind, {
    method: "POST", headers: { Authorization: "Bearer " + token, "Content-Type": "application/json", ...overridden },
    body: JSON.stringify({ requestId: randomUUID(), ...data }),
  });
  return { env, request };
}
const question = { messages: [{ role: "user", content: "How do I read page 87?" }] };
test("streams upstream tokens, not credentials or caller-selected models", async () => {
  const { env, request } = fixture();
  const res = await handle(request("chat", { ...question, model: "unapproved", max_completion_tokens: 100000 }), env, async (url, opts) => {
    assert.equal(url, "https://api.groq.com/openai/v1/chat/completions");
    assert.equal(opts.headers.Authorization, "Bearer test-server-key");
    const body = JSON.parse(opts.body);
    assert.equal(body.model, "openai/gpt-oss-20b");
    assert.equal(body.max_completion_tokens, 1400);
    return new Response('data: {"choices":[{"delta":{"content":"Page 87"}}]}\n\ndata: [DONE]\n\n', { headers: { "Content-Type": "text/event-stream" } });
  });
  assert.equal(res.status, 200);
  assert.match(await res.text(), /Page 87.*\n\ndata: \[DONE\]/);
  assert.equal(res.headers.get("Cache-Control"), "no-store");
});
test("rejects invalid invite, cross-origin and oversized JSON without using provider", async () => {
  const { env, request } = fixture();
  const noFetch = () => assert.fail("provider called");
  assert.equal((await handle(request("chat", question, { Authorization: "Bearer invalid" }), env, noFetch)).status, 401);
  assert.equal((await handle(request("chat", question, { Origin: "https://different.example" }), env, noFetch)).status, 403);
  assert.equal((await handle(request("chat", { ...question, filler: "x".repeat(77_001) }), env, noFetch)).status, 413);
  assert.equal((await handle(request("chat", { messages: [{ role: "developer", content: "bad role" }] }), env, noFetch)).status, 400);
});
test("two accepted image calls per tester per UTC day; duplicate/concurrent calls do not re-run generation", async () => {
  const { env, request } = fixture();
  let calls = 0;
  env.AI = { run: async (model, payload) => {
    calls++;
    assert.equal(model, "@cf/black-forest-labs/flux-1-schnell");
    assert.equal(payload.prompt, "an open book");
    return { image: btoa(String.fromCharCode(255, 216, 255, 0)) };
  } };
  const requestId = randomUUID();
  const duplicate = () => handle(request("images", { requestId, prompt: "an open book" }), env);
  const duplicates = await Promise.all([duplicate(), duplicate()]);
  assert.deepEqual(duplicates.map(r => r.status).sort(), [200, 409]);
  const first = duplicates.find(r => r.ok);
  assert.equal(first.headers.get("Content-Type"), "image/jpeg");
  assert.deepEqual([...new Uint8Array(await first.arrayBuffer())], [255, 216, 255, 0]);
  assert.equal((await handle(request("images", { prompt: "an open book" }), env)).status, 200);
  const blocked = await handle(request("images", { prompt: "an open book" }), env);
  assert.equal(blocked.status, 429);
  assert.ok(+blocked.headers.get("Retry-After") > 0);
  assert.equal(calls, 2);
});
test("rejects oversized text and normalizes upstream errors", async () => {
  const { env, request } = fixture();
  assert.equal((await handle(request("chat", { messages: [{ role: "user", content: "x".repeat(28_001) }] }), env)).status, 400);
  const upstreamFail = await handle(request("chat", question), env, async () => new Response("internal provider secret", { status: 503 }));
  assert.equal(upstreamFail.status, 502);
  assert.doesNotMatch(await upstreamFail.text(), /internal provider secret/);
});
test("chat and image quotas are independent and the eleventh chat is blocked", async () => {
  const { env, request } = fixture();
  const stub = async () => new Response('data: {"choices":[{"delta":{"content":"Test answer"}}]}\n\ndata: [DONE]\n\n', { headers: { "Content-Type": "text/event-stream" } });
  const results = await Promise.all(Array.from({ length: 11 }, () => handle(request("chat", question), env, stub)));
  assert.equal(results.filter(r => r.ok).length, 10);
  assert.equal(results.filter(r => r.status === 429).length, 1);
  env.AI = { run: async () => ({ image: btoa(String.fromCharCode(137,80,78,71)) }) };
  assert.equal((await handle(request("images", { prompt: "book" }), env)).status, 200);
});

const sse = body => new Response(body, { headers: { "Content-Type": "text/event-stream" } });
const answer = text => 'data: ' + JSON.stringify({ choices: [{ delta: { content: text } }] }) + '\n\ndata: [DONE]\n\n';

test("uses the OpenRouter free router first and ignores caller model and provider overrides", async () => {
  const { env, request } = fixture();
  env.OPENROUTER_API_KEY = "openrouter-fixture-only";
  const res = await handle(request("chat", { ...question, model: "paid", provider: { allow_fallbacks: true } }), env, async (url, opts) => {
    assert.equal(url, "https://openrouter.ai/api/v1/chat/completions");
    assert.equal(opts.headers.Authorization, "Bearer openrouter-fixture-only");
    const body = JSON.parse(opts.body);
    assert.equal(body.model, "openrouter/free");
    assert.equal(body.provider, undefined);
    assert.equal(body.max_tokens, 1400);
    assert.equal(opts.redirect, "error");
    return sse(answer("Free response"));
  });
  assert.equal(res.status, 200);
  assert.match(await res.text(), /Free response/);
});

test("falls back to configured Groq after HTTP rate limiting or an empty OpenRouter stream", async () => {
  for (const response of [
    () => new Response("private upstream details", { status: 429 }),
    () => sse(': heartbeat\n\ndata: {"choices":[{"delta":{"role":"assistant"}}]}\n\ndata: [DONE]\n\n'),
  ]) {
    const { env, request } = fixture();
    env.OPENROUTER_API_KEY = "openrouter-fixture-only";
    const attempted = [];
    const res = await handle(request("chat", question), env, async (url, options) => {
      attempted.push(url);
      if (attempted.length === 1) return response();
      assert.equal(options.headers.Authorization, "Bearer test-server-key");
      return sse(answer("Groq response"));
    });
    assert.deepEqual(attempted, [
      "https://openrouter.ai/api/v1/chat/completions",
      "https://api.groq.com/openai/v1/chat/completions",
    ]);
    assert.equal(res.status, 200);
    assert.match(await res.text(), /Groq response/);
  }
});

test("never retries policy refusals or replaces a mid-stream response", async () => {
  const { env, request } = fixture();
  env.OPENROUTER_API_KEY = "openrouter-fixture-only";
  let calls = 0;
  const blocked = await handle(request("chat", question), env, async () => {
    calls++;
    return sse('data: {"choices":[{"finish_reason":"content_filter"}]}\n\n');
  });
  assert.equal(blocked.status, 502);
  assert.equal(calls, 1);
  const partial = await handle(request("chat", question), env, async () => {
    calls++;
    return sse('data: {"choices":[{"delta":{"content":"Partial answer"}}]}\n\ndata: {"error":{"code":503,"message":"private detail"}}\n\n');
  });
  assert.equal(partial.status, 200);
  const content = await partial.text();
  assert.match(content, /Partial answer/);
  assert.doesNotMatch(content, /private detail|\[DONE\]/);
  assert.equal(calls, 2);
});

test("without a fallback key a rate-limited OpenRouter request does not contact Groq", async () => {
  const { env, request } = fixture();
  delete env.GROQ_API_KEY;
  env.OPENROUTER_API_KEY = "openrouter-fixture-only";
  let calls = 0;
  const res = await handle(request("chat", question), env, async () => {
    calls++;
    return new Response(null, { status: 429 });
  });
  assert.equal(res.status, 429);
  assert.equal(calls, 1);
});
