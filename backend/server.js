import express from "express";

const app = express();
app.disable("x-powered-by");
app.use(express.json({ limit: "6mb" }));

const PORT = Number(process.env.PORT || 10000);
const GEMINI_API_KEY = process.env.GEMINI_API_KEY || "";
const OPENAI_API_KEY = process.env.OPENAI_API_KEY || "";
const KAREN_APP_TOKEN = process.env.KAREN_APP_TOKEN || "";
const GEMINI_MODEL = process.env.GEMINI_MODEL || "gemini-2.5-flash";
const OPENAI_MODEL = process.env.OPENAI_MODEL || "gpt-4o-mini";
const WINDOW_MS = 60 * 60 * 1000;
const MAX_REQUESTS = Number(process.env.RATE_LIMIT_PER_HOUR || 30);
const requests = new Map();

const SYSTEM_PROMPT = `You are KAREN, a helpful personal AI assistant. You can communicate naturally in Tamil, Sri Lankan Tamil, Tanglish, and English. Reply in the language and script the user uses. Be clear, practical, respectful, and concise. Never claim to have performed phone actions, accessed private data, or completed tasks unless the app explicitly confirms it. Do not ask for passwords, API keys, or sensitive authentication secrets.`;

function requireAppToken(req, res, next) {
  if (!KAREN_APP_TOKEN) return res.status(503).json({ error: "KAREN app access is not configured yet." });
  const supplied = req.get("x-karen-token") || "";
  if (supplied.length !== KAREN_APP_TOKEN.length || supplied !== KAREN_APP_TOKEN) {
    return res.status(401).json({ error: "KAREN app token is invalid." });
  }
  next();
}

function rateLimit(req, res, next) {
  const key = req.ip || req.socket.remoteAddress || "unknown";
  const now = Date.now();
  const current = requests.get(key);
  if (!current || now - current.start >= WINDOW_MS) {
    requests.set(key, { start: now, count: 1 });
    return next();
  }
  if (current.count >= MAX_REQUESTS) {
    return res.status(429).json({ error: "Too many requests. Please try again later." });
  }
  current.count += 1;
  if (requests.size > 5000) {
    for (const [ip, item] of requests) if (now - item.start >= WINDOW_MS) requests.delete(ip);
  }
  next();
}

function normalizeMessages(messages) {
  if (!Array.isArray(messages) || messages.length === 0) throw new Error("messages must be a non-empty array");
  return messages.slice(-20).map((item) => {
    if (!item || !["user", "assistant"].includes(item.role) || typeof item.content !== "string") {
      throw new Error("Each message needs a user/assistant role and text content");
    }
    const content = item.content.trim();
    if (!content || content.length > 6000) throw new Error("Message text must be 1-6000 characters");
    return { role: item.role, content };
  });
}

async function askGemini(messages) {
  const contents = messages.map((m) => ({
    role: m.role === "assistant" ? "model" : "user",
    parts: [{ text: m.content }],
  }));
  const response = await fetch(
    `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(GEMINI_MODEL)}:generateContent?key=${encodeURIComponent(GEMINI_API_KEY)}`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        systemInstruction: { parts: [{ text: SYSTEM_PROMPT }] },
        contents,
        generationConfig: { temperature: 0.7, maxOutputTokens: 1200 },
      }),
      signal: AbortSignal.timeout(25000),
    },
  );
  const data = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(data.error?.message || `Gemini returned HTTP ${response.status}`);
  const answer = data.candidates?.[0]?.content?.parts?.map((p) => p.text || "").join("").trim();
  if (!answer) throw new Error("Gemini returned an empty response");
  return answer;
}

async function askOpenAI(messages) {
  const response = await fetch("https://api.openai.com/v1/chat/completions", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${OPENAI_API_KEY}`,
    },
    body: JSON.stringify({
      model: OPENAI_MODEL,
      messages: [{ role: "system", content: SYSTEM_PROMPT }, ...messages],
      temperature: 0.7,
      max_tokens: 1200,
    }),
    signal: AbortSignal.timeout(25000),
  });
  const data = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(data.error?.message || `OpenAI returned HTTP ${response.status}`);
  const answer = data.choices?.[0]?.message?.content?.trim();
  if (!answer) throw new Error("OpenAI returned an empty response");
  return answer;
}


async function askGeminiScreen(imageBase64, prompt) {
  const response = await fetch(
    `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(GEMINI_MODEL)}:generateContent?key=${encodeURIComponent(GEMINI_API_KEY)}`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        systemInstruction: { parts: [{ text: SYSTEM_PROMPT }] },
        contents: [{ role: "user", parts: [
          { text: prompt },
          { inline_data: { mime_type: "image/jpeg", data: imageBase64 } },
        ] }],
        generationConfig: { temperature: 0.4, maxOutputTokens: 1200 },
      }),
      signal: AbortSignal.timeout(30000),
    },
  );
  const data = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(data.error?.message || `Gemini returned HTTP ${response.status}`);
  const answer = data.candidates?.[0]?.content?.parts?.map((p) => p.text || "").join("").trim();
  if (!answer) throw new Error("Gemini returned an empty screen analysis");
  return answer;
}

async function askOpenAIScreen(imageBase64, prompt) {
  const response = await fetch("https://api.openai.com/v1/chat/completions", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${OPENAI_API_KEY}`,
    },
    body: JSON.stringify({
      model: OPENAI_MODEL,
      messages: [{ role: "system", content: SYSTEM_PROMPT }, {
        role: "user",
        content: [
          { type: "text", text: prompt },
          { type: "image_url", image_url: { url: `data:image/jpeg;base64,${imageBase64}`, detail: "high" } },
        ],
      }],
      temperature: 0.4,
      max_tokens: 1200,
    }),
    signal: AbortSignal.timeout(30000),
  });
  const data = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(data.error?.message || `OpenAI returned HTTP ${response.status}`);
  const answer = data.choices?.[0]?.message?.content?.trim();
  if (!answer) throw new Error("OpenAI returned an empty screen analysis");
  return answer;
}

app.get("/health", (_req, res) => {
  res.json({
    ok: true,
    service: "karen-ai-brain",
    appAccessConfigured: Boolean(KAREN_APP_TOKEN),
    providers: { geminiConfigured: Boolean(GEMINI_API_KEY), openaiConfigured: Boolean(OPENAI_API_KEY) },
  });
});

app.post("/v1/chat", requireAppToken, rateLimit, async (req, res) => {
  let messages;
  try {
    messages = normalizeMessages(req.body?.messages);
  } catch (error) {
    return res.status(400).json({ error: error.message });
  }

  const failures = [];
  if (GEMINI_API_KEY) {
    try {
      const reply = await askGemini(messages);
      return res.json({ reply, provider: "gemini" });
    } catch (error) {
      failures.push(`Gemini: ${error.message}`);
    }
  }
  if (OPENAI_API_KEY) {
    try {
      const reply = await askOpenAI(messages);
      return res.json({ reply, provider: "openai" });
    } catch (error) {
      failures.push(`OpenAI: ${error.message}`);
    }
  }
  if (!GEMINI_API_KEY && !OPENAI_API_KEY) {
    return res.status(503).json({ error: "AI providers are not configured yet. Add GEMINI_API_KEY and/or OPENAI_API_KEY to the server environment." });
  }
  console.error("All AI providers failed:", failures.join(" | "));
  return res.status(502).json({ error: "KAREN could not reach an AI provider. Please try again shortly." });
});


app.post("/v1/screen/analyze", requireAppToken, rateLimit, async (req, res) => {
  const imageBase64 = typeof req.body?.imageBase64 === "string" ? req.body.imageBase64 : "";
  const prompt = typeof req.body?.prompt === "string" ? req.body.prompt.trim().slice(0, 1000) : "";
  if (imageBase64.length < 100 || imageBase64.length > 5_500_000 || !/^[A-Za-z0-9+/]+={0,2}$/.test(imageBase64)) {
    return res.status(400).json({ error: "A valid JPEG image is required (maximum 4 MB encoded)." });
  }
  const instruction = prompt || "Describe the visible screen and help the user understand it. Do not claim to take actions.";
  const failures = [];
  if (GEMINI_API_KEY) {
    try {
      const reply = await askGeminiScreen(imageBase64, instruction);
      return res.json({ reply, provider: "gemini" });
    } catch (error) {
      failures.push(`Gemini: ${error.message}`);
    }
  }
  if (OPENAI_API_KEY) {
    try {
      const reply = await askOpenAIScreen(imageBase64, instruction);
      return res.json({ reply, provider: "openai" });
    } catch (error) {
      failures.push(`OpenAI: ${error.message}`);
    }
  }
  if (!GEMINI_API_KEY && !OPENAI_API_KEY) {
    return res.status(503).json({ error: "AI providers are not configured on the KAREN server." });
  }
  console.error("All screen-analysis providers failed:", failures.join(" | "));
  return res.status(502).json({ error: "KAREN could not analyze the screen right now. Please try again shortly." });
});

app.listen(PORT, "0.0.0.0", () => {
  console.log(`KAREN AI Brain listening on port ${PORT}`);
});
