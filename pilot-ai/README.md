# Swiffle AI private pilot
One HTTPS worker serves the browser pilot and the Android API. Android keeps its existing chat history and PDF retrieval. This pilot does not sync conversations or expose an unauthenticated model endpoint. The browser pilot keeps messages in the current tab; it does not yet attach or inspect PDFs.

## Test
From the repository root: `node --test pilot-ai/test/*.test.mjs`. The tests use synthetic inputs and in-process providers; they do not consume any inference quota.

## Deploy on free-only accounts
1. Sign in to Wrangler with an approved Cloudflare Workers Free account and use a Groq Free account with no paid fallback. Do not enable an automatically billed upgrade. The per-invite limits below are an additional guard, not a billing setting.
2. From this directory run `npx wrangler deploy`.
3. Set the Worker secret `GROQ_API_KEY` through `npx wrangler secret put GROQ_API_KEY`. Never add it to the client, git, or a shared config file.
4. Generate a distinct invite for each of up to three testers using `openssl rand -hex 24`; share each token privately with its intended tester. For each token, calculate its SHA-256 digest without a trailing newline. Set `PILOT_INVITES` with `npx wrangler secret put PILOT_INVITES` as a JSON mapping from digest to a stable tester identifier, e.g. `{"<64-character sha256 digest>":"tester1"}`. Remove a digest to revoke access; leave the tester identifier unchanged when rotating their invite.
5. Visit `/healthz` and open the base URL in a browser. On Android, under **AI Providers & Cloud Integrations → Swiffle AI Pilot**, enter the same HTTPS base URL and your pilot invite. Disconnect to restore your existing provider settings. Android sends the selected text excerpts and bounded chat history, not the PDF file, when asking about PDFs.

Each tester gets up to 10 chat attempts and 2 image attempts per UTC day. A request is reserved before inference; duplicates do not contact the provider, and an unsuccessful provider attempt can still count. The backend uses Groq `openai/gpt-oss-20b` and Cloudflare Workers AI `@cf/black-forest-labs/flux-1-schnell`. No alternate provider is used automatically.

## Live acceptance before inviting testers
- Stream a chat reply in the browser and Android; use Stop mid-reply and check that visible text remains.
- Create an image in the browser and Android, save the output, and reopen the saved Android chat. If a completed text reply precedes the image, save the illustrated reply as PDF and verify the appended page.
- On Android attach a synthetic 100-page text PDF with a unique balloon repayment amount and due date on page 87. Ask about the balloon repayment without naming the page, verify both facts and the citation, tap **Open source page**, then confirm reader page 87. Reopen the conversation and repeat. Do not use a client or taxpayer document.
