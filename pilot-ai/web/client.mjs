const by = id => document.getElementById(id);
const transcript = [];
let running;
let lastImageUrl;
const access = () => {
  const token = by("invite").value.trim();
  if (!/^[A-Za-z0-9_-]{32,128}$/.test(token)) throw Error("Enter a valid pilot invite.");
  return token;
};
async function api(path, payload, signal) {
  const response = await fetch(path, {
    method: "POST", redirect: "error", signal,
    headers: { Authorization: "Bearer " + access(), "Content-Type": "application/json" },
    body: JSON.stringify({ requestId: crypto.randomUUID(), ...payload }),
  });
  if (!response.ok) {
    const data = await response.json().catch(() => ({}));
    throw Error(data.error || "The pilot server could not complete this request.");
  }
  return response;
}
function bubble(role, content) {
  const article = document.createElement("article");
  const name = document.createElement("strong");
  name.textContent = role === "user" ? "You" : "Swiffle";
  const text = document.createElement("p");
  text.textContent = content;
  article.append(name, text);
  by("messages").append(article);
  return text;
}
function priorTurns() {
  let size = 0;
  const recent = [];
  for (const turn of transcript.slice(-20).reverse()) {
    size += turn.content.length;
    if (size > 18000) break;
    recent.unshift(turn);
  }
  return recent;
}
by("clear").onclick = () => {
  if (running) return;
  transcript.length = 0;
  by("messages").replaceChildren();
  by("chat-status").textContent = "";
  by("prompt").focus();
};
by("stop").onclick = () => running?.abort();
by("chat").onsubmit = async event => {
  event.preventDefault();
  if (running) return;
  const content = by("prompt").value.trim();
  if (!content) return;
  try { access(); } catch (error) { by("chat-status").textContent = error.message; return; }
  running = new AbortController();
  by("stop").disabled = false;
  event.submitter.disabled = true;
  by("chat-status").textContent = "Waiting for Swiffle…";
  const user = { role: "user", content };
  bubble("user", content);
  const reply = bubble("assistant", "");
  by("prompt").value = "";
  let answer = "";
  try {
    const response = await api("/v1/chat", { messages: [...priorTurns(), user] }, running.signal);
    const reader = response.body.pipeThrough(new TextDecoderStream()).getReader();
    let pending = "";
    let finished = false;
    try {
      while (!finished) {
        const { value, done } = await reader.read();
        if (done) break;
        pending += value;
        if (pending.length > 262144) throw Error("Invalid chat response.");
        for (let end; (end = pending.indexOf("\n")) >= 0;) {
          const line = pending.slice(0, end).trim();
          pending = pending.slice(end + 1);
          if (!line.startsWith("data:")) continue;
          const data = line.slice(5).trim();
          if (data === "[DONE]") { finished = true; break; }
          const piece = JSON.parse(data).choices?.[0]?.delta?.content;
          if (typeof piece === "string" && piece) {
            answer += piece;
            reply.textContent = answer;
            by("chat-status").textContent = "Receiving reply…";
          }
        }
      }
    } finally { await reader.cancel().catch(() => {}); }
    if (!finished || !answer.trim()) throw Error("The reply was interrupted.");
    transcript.push(user, { role: "assistant", content: answer });
    by("chat-status").textContent = "";
  } catch (error) {
    if (error.name === "AbortError") {
      if (answer.trim()) transcript.push(user, { role: "assistant", content: answer });
      by("chat-status").textContent = "Stopped.";
    } else {
      by("chat-status").textContent = error.message;
      if (!answer) by("prompt").value = content;
    }
    if (!answer) reply.parentElement.remove();
  } finally {
    running = null;
    by("stop").disabled = true;
    event.submitter.disabled = false;
  }
};
by("image").onsubmit = async event => {
  event.preventDefault();
  const prompt = by("image-prompt").value.trim();
  if (!prompt) return;
  event.submitter.disabled = true;
  by("image-status").textContent = "Generating…";
  try {
    const response = await api("/v1/images", { prompt });
    const blob = await response.blob();
    if (!["image/jpeg", "image/png"].includes(blob.type) || !blob.size) throw Error("Invalid image response.");
    if (lastImageUrl) URL.revokeObjectURL(lastImageUrl);
    lastImageUrl = URL.createObjectURL(blob);
    const figure = document.createElement("figure");
    const image = document.createElement("img");
    image.src = lastImageUrl;
    image.alt = "Generated from: " + prompt;
    const save = document.createElement("a");
    save.className = "download";
    save.href = lastImageUrl;
    save.download = "swiffle-image." + (blob.type === "image/png" ? "png" : "jpg");
    save.textContent = "Save image";
    figure.append(image, save);
    by("images").replaceChildren(figure);
    by("image-status").textContent = "Image ready.";
  } catch (error) {
    by("image-status").textContent = error.message;
  } finally {
    event.submitter.disabled = false;
  }
};
