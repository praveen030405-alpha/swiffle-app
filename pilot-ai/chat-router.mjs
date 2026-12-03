const CHAT_ROUTES = [
  {
    key: "OPENROUTER_API_KEY",
    endpoint: "https://openrouter.ai/api/v1/chat/completions",
    payload: { model: "openrouter/free", max_tokens: 1400 },
  },
  {
    key: "GROQ_API_KEY",
    endpoint: "https://api.groq.com/openai/v1/chat/completions",
    payload: { model: "openai/gpt-oss-20b", max_completion_tokens: 1400, reasoning_effort: "low" },
  },
];
const ENCODER = new TextEncoder();
const STREAM_HEADERS = {
  "Content-Type": "text/event-stream; charset=utf-8",
  "Cache-Control": "no-store",
  "X-Content-Type-Options": "nosniff",
};
const eligibleStatus = status => [401, 402, 404, 408, 429].includes(status) || status >= 500;

export const hasChatProvider = env => CHAT_ROUTES.some(route => Boolean(env[route.key]?.trim()));

function readerFor(body) {
  const reader = body.getReader();
  const decoder = new TextDecoder();
  let buffer = "", ended = false;
  return {
    cancel: () => reader.cancel().catch(() => {}),
    async next() {
      for (;;) {
        const boundary = /\r?\n\r?\n/.exec(buffer);
        if (boundary) {
          const frame = buffer.slice(0, boundary.index);
          buffer = buffer.slice(boundary.index + boundary[0].length);
          return frame;
        }
        if (ended) {
          if (!buffer) return null;
          const last = buffer;
          buffer = "";
          return last;
        }
        const chunk = await reader.read();
        ended = chunk.done;
        buffer += ended ? decoder.decode() : decoder.decode(chunk.value, { stream: true });
        if (buffer.length > 256_000) throw new Error("Oversized provider frame.");
      }
    }
  };
}

function parseFrame(frame) {
  const data = frame.split(/\r?\n/).filter(line => line.startsWith("data:"))
    .map(line => line.slice(5).trimStart()).join("\n").trim();
  if (!data) return { kind: "ignore" };
  if (data === "[DONE]") return { kind: "done" };
  let event;
  try { event = JSON.parse(data); } catch { return { kind: "error", status: 502 }; }
  if (event?.error) return { kind: "error", status: Number(event.error.code) || 502 };
  const choice = event?.choices?.[0];
  if (["content_filter", "safety"].includes(choice?.finish_reason)) return { kind: "error", status: 403 };
  const text = choice?.delta?.content;
  if (typeof text === "string" && text.length > 0) return { kind: "text", text };
  if (choice?.finish_reason === "stop") return { kind: "done" };
  return { kind: "ignore" };
}

function downstream(source, firstText) {
  const encodeText = text => ENCODER.encode(
    "data: " + JSON.stringify({ choices: [{ delta: { content: text } }] }) + "\n\n");
  let first = firstText;
  return new Response(new ReadableStream({
    async pull(controller) {
      if (first !== null) {
        controller.enqueue(encodeText(first));
        first = null;
        return;
      }
      try {
        for (;;) {
          const frame = await source.next();
          if (frame === null) break;
          const event = parseFrame(frame);
          if (event.kind === "text") {
            controller.enqueue(encodeText(event.text));
            return;
          }
          if (event.kind === "done") {
            controller.enqueue(ENCODER.encode("data: [DONE]\n\n"));
            controller.close();
            await source.cancel();
            return;
          }
          if (event.kind === "error") break;
        }
      } catch {
        // Never forward raw provider errors or restart after text has been sent.
      }
      controller.close();
      await source.cancel();
    },
    cancel: () => source.cancel(),
  }), { headers: STREAM_HEADERS });
}

export async function routeChat({ env, messages, requestSignal, fetchChat }) {
  let last = 502;
  for (const route of CHAT_ROUTES) {
    const key = env[route.key]?.trim();
    if (!key) continue;
    if (requestSignal.aborted) return { status: 502 };
    const controller = new AbortController();
    const signal = AbortSignal.any([controller.signal, requestSignal]);
    const timer = setTimeout(() => controller.abort(), 13_000);
    let source, passedThrough = false;
    try {
      const upstream = await fetchChat(route.endpoint, {
        method: "POST",
        headers: { Authorization: "Bearer " + key, "Content-Type": "application/json" },
        // Fixed hosts, no redirected requests that could carry private content.
        redirect: "error",
        signal,
        body: JSON.stringify({ ...route.payload, stream: true, messages }),
      });
      if (!upstream.ok) {
        await upstream.body?.cancel().catch(() => {});
        if (!eligibleStatus(upstream.status)) return { status: 502 };
        last = upstream.status === 429 ? 429 : 502;
        continue;
      }
      if (!upstream.body || !upstream.headers.get("content-type")?.includes("text/event-stream")) {
        await upstream.body?.cancel().catch(() => {});
        last = 502;
        continue;
      }
      source = readerFor(upstream.body);
      let leadingWhitespace = "";
      for (;;) {
        const frame = await source.next();
        if (frame === null) { last = 502; break; }
        const event = parseFrame(frame);
        if (event.kind === "ignore") continue;
        if (event.kind === "text") {
          if (!event.text.trim()) {
            leadingWhitespace = (leadingWhitespace + event.text).slice(0, 1024);
            continue;
          }
          passedThrough = true;
          return { response: downstream(source, leadingWhitespace + event.text) };
        }
        if (event.kind === "error" && !eligibleStatus(event.status)) return { status: 502 };
        last = event.kind === "error" && event.status === 429 ? 429 : 502;
        break;
      }
    } catch {
      last = 502;
    } finally {
      clearTimeout(timer);
      if (!passedThrough && source) await source.cancel();
    }
  }
  return { status: last };
}
