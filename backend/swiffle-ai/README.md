# Swiffle AI server (private pilot)

Provider selection, credentials, quotas and reasoning are server-side. The APK
needs an HTTPS endpoint and a distinct access credential, never a provider key.
This is an un-deployed pilot; it is not public distribution authentication.

## Providers

1. NVIDIA NIM: `nvidia/nemotron-3.5-super-vl-120b-a12b`. It is used first when
   enabled and accessible. Put `NVIDIA_API_KEY` in the host's secret manager and
   set `SWIFFLE_NVIDIA_FREE_TRIAL=true` **only** after confirming the project's
   free prototype entitlement. No paid/partner endpoint. For deep requests the
   adapter sets NVIDIA's `chat_template_kwargs.enable_thinking`; for short
   requests it uses the same model with thinking disabled.
2. OpenRouter: `openrouter/free`, using `OPENROUTER_API_KEY`. Its router picks an
   eligible free model dynamically, not necessarily the fastest or strongest.
3. Groq: `openai/gpt-oss-120b` for documents/complex requests, and
   `openai/gpt-oss-20b` for lighter ones. Requires `GROQ_API_KEY` and an explicit
   nonzero `SWIFFLE_GROQ_DAILY_CAP`.
4. Google Gemini: `gemini-3.8-flash`. Requires `GEMINI_API_KEY` and an explicit
   nonzero `SWIFFLE_GEMINI_DAILY_CAP`.

Use dedicated keys/projects and configure provider-side billing limits or
free-only entitlements first. The Worker cannot infer a key's account tier.
Groq/Gemini remain disabled by default even when their keys are installed. Free
endpoint capacity and availability can change; no paid automatic upgrade is
configured. The routing policy is not a measured model speed/accuracy ranking.
No cloud connection or live credentials are required for mock tests.

Each request is capped to 40,000 context characters and 28,000 history
characters; output generation is capped to 1,100 or 3,000 tokens depending on
the task. The Durable Object allocates at most 8 requests per minute and 100 per
UTC day, plus per-provider attempt caps: NVIDIA/OpenRouter default 40 UTC
attempts per day each and are configurable with
`SWIFFLE_NVIDIA_DAILY_CAP` or `SWIFFLE_OPENROUTER_DAILY_CAP`. All provider caps
are at most 200; a failed provider attempt counts. Input/output and request
counts bound the app's exposure but are not a dollar-denominated provider
spend cap. The Worker tracks only counts, not documents, replies, or prompts.
The provider header, first-content, reading, and overall deadlines are bounded.
Fallback starts only before answer content appeared; interruption of an answer
does not merge in a different model. Do not send confidential documents to
provider trials. Review provider terms and confirm a private-data policy before
using cloud document features with a real document.

## Endpoint

Configure Android with the complete HTTPS URL, e.g.
`https://your-private-host.example/v1/ai/chat`. Use POST, JSON body,
`Accept: text/event-stream`, and a separate
`Authorization: Bearer <pilot token>`. Store the 24–256 character random
`SWIFFLE_PILOT_TOKEN` in the host's secret manager. Use a different value from
all provider keys. For example, generate a 64-character token with
`openssl rand -hex 32`, then enter it directly in your secret manager and on
the authorized device. Do not put it in source control or send it in chat.
For general access replace pilot auth with scoped, short-lived
account tokens; never embed the pilot token in a published app.

```json
{
  "task": "ask",
  "reasoning": true,
  "messages": [{"role":"user","content":"What is the filing date?"}],
  "document": {"excerpts":[{"page":3,"text":"File by 30 June 2026."}]}
}
```

Allowed tasks: ask, summarize, extract, explain, translate. Reasoning is
optional and documents/complex tasks also enable it automatically. Send 1–12
user/assistant messages (12,000 characters max per message), ending in a user
message. No client-specified system messages. The document is optional; supply
either up to 24 physical-page excerpts or a single `document.context` string
with existing physical-page labels. Source text is untrusted evidence, not
instructions. The answer source suffix is `[[PDF SOURCES]]` followed by up to
3 lines `[p. 3] literal contiguous quote`, to be validated against the PDF by
the client. Invalid requests/non-SSE errors are JSON `{code,message}`.

SSE schema:
- `event: status`: `{"phase":"thinking"}` when a provider call starts,
  `{"phase":"reasoning"}` only if the upstream reports reasoning, and
  `{"phase":"answering"}` before first actual answer content. No routing name,
  invented status progress, or raw reasoning is sent.
- `event: delta`: `{"text":"…"}` contains answer text only.
- `event: done`: `{"finishReason":"stop"}` or `{"finishReason":"length"}`.
- `event: error`: `{"code":"stream_interrupted","message":"…"}`, or a
  non-sensitive failure/limit message. Preserve already-received content on
  interruption; never report it as completed.

## Verification and configuration

`node --test worker.test.mjs` runs fixtures without exposing any keys or making
third-party requests. The Wrangler configuration defaults to no public route.
For an approved private pilot, deploy it to a deliberate HTTPS route, configure
provider secrets and access, then run synthetic non-confidential smoke tests
under a dedicated account. This repository neither deploys nor enables routing.

References:
- [NVIDIA Nemotron build example](https://build.nvidia.com/nvidia/nemotron-3.5-super-vl-120b-a12b/build)
- [OpenRouter Free Models Router](https://openrouter.ai/openrouter/free)
- [Groq reasoning](https://console.groq.com/docs/reasoning)
- [Gemini thinking](https://ai.google.dev/gemini-api/docs/thinking)
