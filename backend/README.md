# KAREN AI Brain

Private-key server for KAREN Android. Gemini is tried first; OpenAI is used as fallback when configured.

## Environment

- `GEMINI_API_KEY` — optional Gemini API key
- `OPENAI_API_KEY` — optional OpenAI API key
- `KAREN_APP_TOKEN` — required private token checked by the chat endpoint
- `GEMINI_MODEL` — optional, defaults to `gemini-2.5-flash`
- `OPENAI_MODEL` — optional, defaults to `gpt-4o-mini`
- `RATE_LIMIT_PER_HOUR` — optional per-IP request limit, defaults to 30

Never place provider keys or `KAREN_APP_TOKEN` in source code. Configure them only in the Render service environment. The Android app stores the access token encrypted with Android Keystore.

## Endpoints

- `GET /health` — service and provider-configuration status (never returns keys)
- `POST /v1/chat` — requires the `x-karen-token` header and accepts `{ "messages": [{ "role": "user|assistant", "content": "..." }] }`

The Android client retains a short conversation history locally and sends only the recent messages required for the current answer. The server does not persist chat messages.

## Render

Runtime: Node. Build command: `npm install --prefix backend`. Start command: `npm start --prefix backend`. Set the root directory to the repository root.
