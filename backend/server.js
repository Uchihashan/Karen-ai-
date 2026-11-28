import express from "express";

const app = express();
app.disable("x-powered-by");
app.use(express.json({ limit: "8mb" }));

const PORT = Number(process.env.PORT || 10000);
const GEMINI_API_KEY = process.env.GEMINI_API_KEY || "";
const OPENAI_API_KEY = process.env.OPENAI_API_KEY || "";
const KAREN_APP_TOKEN = process.env.KAREN_APP_TOKEN || "";
const GEMINI_MODEL = process.env.GEMINI_MODEL || "gemini-2.5-flash";
const OPENAI_MODEL = process.env.OPENAI_MODEL || "gpt-4o-mini";
const WINDOW_MS = 60 * 60 * 1000;
const MAX_REQUESTS = Number(process.env.RATE_LIMIT_PER_HOUR || 30);
const requests = new Map();

const SYSTEM_PROMPT = `You are KAREN, a helpful personal AI assistant. You can communicate naturally in Tamil, Sri Lankan Tamil, Tanglish, and English. Reply in the language and script the user uses. Be clear, practical, respectful, and concise. Never claim to have performed phone actions, accessed private data, or completed tasks unless the app explicitly confirms it. Do not ask for passwords, API keys, or sensitive authentication secrets. When an image or screenshot is provided, describe only what is visible and answer the user's question about it.`;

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

function validateScreenshot(value) {
  if (value == null || value === "") return null;
  if (typeof value !== "string" || value.length > 6_500_000 || !/^[A-Za-z0-9+/]+={0,2}$/.test(value)) {
    throw new Error("Screenshot must be a valid base64 JPEG smaller than 5 MB");
  }
  return value;
}

function retryable(status, message = "") {
  return [408, 429, 500, 502, 503, 504].includes(status) ||
    /high demand|overloaded|temporarily unavailable|try again later/i.test(message);
}

async function requestGemini(messages, screenshotBase64) {
  const contents = messages.map((m) => ({
    role: m.role === "assistant" ? "model" : "user",
    parts: [{ text: m.content }],
  }));
  if (screenshotBase64) {
    const lastUser = [...contents].reverse().find((item) => item.role === "user");
    if (lastUser) lastUser.parts.push({ inlineData: { mimeType: "image/jpeg", data: screenshotBase64 } });
  }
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
      signal: AbortSignal.timeout(14000),
    },
  );
  const data = await response.json().catch(() => ({}));
  if (!response.ok) {
    const error = new Error(data.error?.message || `Gemini returned HTTP ${response.status}`);
    error.status = response.status;
    throw error;
  }
  const answer = data.candidates?.[0]?.content?.parts?.map((p) => p.text || "").join("").trim();
  if (!answer) throw new Error("Gemini returned an empty response");
  return answer;
}

async function askGemini(messages, screenshotBase64) {
  let lastError;
  for (let attempt = 0; attempt < 2; attempt += 1) {
    try {
      return await requestGemini(messages, screenshotBase64);
    } catch (error) {
      lastError = error;
      if (attempt === 0 && retryable(error.status, error.message)) {
        await new Promise((resolve) => setTimeout(resolve, 700));
        continue;
      }
      break;
    }
  }
  throw lastError;
}

async function askOpenAI(messages, screenshotBase64) {
  const openAiMessages = [{ role: "system", content: SYSTEM_PROMPT }];
  for (const message of messages) {
    if (screenshotBase64 && message === [...messages].reverse().find((item) => item.role === "user")) {
      openAiMessages.push({
        role: "user",
        content: [
          { type: "text", text: message.content },
          { type: "image_url", image_url: { url: `data:image/jpeg;base64,${screenshotBase64}`, detail: "high" } },
        ],
      });
    } else {
      openAiMessages.push(message);
    }
  }
  const response = await fetch("https://api.openai.com/v1/chat/completions", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${OPENAI_API_KEY}`,
    },
    body: JSON.stringify({
      model: OPENAI_MODEL,
      messages: openAiMessages,
      temperature: 0.7,
      max_tokens: 1200,
    }),
    signal: AbortSignal.timeout(16000),
  });
  const data = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(data.error?.message || `OpenAI returned HTTP ${response.status}`);
  const answer = data.choices?.[0]?.message?.content?.trim();
  if (!answer) throw new Error("OpenAI returned an empty response");
  return answer;
}

app.get("/health", (_req, res) => {
  res.json({
    ok: true,
    service: "karen-ai-brain",
    appAccessConfigured: Boolean(KAREN_APP_TOKEN),
    providers: {
      geminiConfigured: Boolean(GEMINI_API_KEY),
      openaiConfigured: Boolean(OPENAI_API_KEY),
    },
  });
});

app.post("/v1/chat", requireAppToken, rateLimit, async (req, res) => {
  let messages;
  let screenshotBase64;
  try {
    messages = normalizeMessages(req.body?.messages);
    screenshotBase64 = validateScreenshot(req.body?.screenshotBase64);
  } catch (error) {
    return res.status(400).json({ error: error.message });
  }

  const failures = [];
  if (GEMINI_API_KEY) {
    try {
      const reply = await askGemini(messages, screenshotBase64);
      return res.json({ reply, provider: "gemini" });
    } catch (error) {
      failures.push(`Gemini: ${error.message}`);
    }
  }
  if (OPENAI_API_KEY) {
    try {
      const reply = await askOpenAI(messages, screenshotBase64);
      return res.json({ reply, provider: "openai" });
    } catch (error) {
      failures.push(`OpenAI: ${error.message}`);
    }
  }
  if (!GEMINI_API_KEY && !OPENAI_API_KEY) {
    return res.status(503).json({ error: "AI providers are not configured yet. Add GEMINI_API_KEY and/or OPENAI_API_KEY to the server environment." });
  }
  console.error("All AI providers failed:", failures.join(" | "));
  const quotaFailure = failures.some((failure) => /quota|billing|credits|resource_exhausted/i.test(failure));
  return res.status(502).json({
    error: quotaFailure
      ? "KAREN's configured AI provider quota or credits are unavailable. Check provider billing or add a working provider key."
      : "KAREN could not reach an AI provider after retrying. Please try again shortly.",
  });
});

app.listen(PORT, "0.0.0.0", () => {
  console.log(`KAREN AI Brain listening on port ${PORT}`);
});
