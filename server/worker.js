// Cloudflare Worker for Shelele. Secrets: GROQ_API_KEY, APP_TOKEN
const GROQ = "https://api.groq.com/openai/v1";
const SYSTEM = "You are Shelele, a friendly personal assistant. Your answers are read aloud, so reply in short plain sentences without markdown. You cannot control the phone or send messages from here, so never claim that you did.";
const json = (data, status = 200) => Response.json(data, { status });

export default {
  async fetch(request, env) {
    if (!env.APP_TOKEN || !env.GROQ_API_KEY) return json({ error: "server secrets missing" }, 500);
    if (request.headers.get("Authorization") !== `Bearer ${env.APP_TOKEN}`) return json({ error: "wrong app password" }, 401);
    const auth = { Authorization: `Bearer ${env.GROQ_API_KEY}` };

    if (request.method === "GET") {
      const r = await fetch(`${GROQ}/models`, { headers: auth });
      return r.ok ? json({ ok: true }) : json({ error: `Groq key check failed (${r.status})` }, 502);
    }
    if (request.method !== "POST") return json({ error: "use POST" }, 405);

    let messages;
    try { ({ messages } = await request.json()); } catch { return json({ error: "bad request" }, 400); }
    if (!Array.isArray(messages)) return json({ error: "bad request" }, 400);
    messages = messages.slice(-12)
      .filter(m => m && ["user", "assistant"].includes(m.role) && typeof m.content === "string")
      .map(m => ({ role: m.role, content: m.content.slice(0, 4000) }));

    const r = await fetch(`${GROQ}/chat/completions`, {
      method: "POST",
      headers: { ...auth, "Content-Type": "application/json" },
      body: JSON.stringify({
        model: env.MODEL || "openai/gpt-oss-120b",
        messages: [{ role: "system", content: SYSTEM }, ...messages],
        max_completion_tokens: 1500,
        reasoning_effort: "low"
      })
    });
    if (!r.ok) return json({ error: `AI service error ${r.status}` }, 502);
    const reply = (await r.json()).choices?.[0]?.message?.content?.trim();
    return reply ? json({ reply }) : json({ error: "empty AI reply" }, 502);
  }
};
