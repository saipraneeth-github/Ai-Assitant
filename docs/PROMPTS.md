# PROMPTS (templates the app sends to models)
Keep these in `res/raw/` or Kotlin constants. ⚠ Verify the Gemini request shape in the current docs.

## 1. Gemini grounded search (online mode)
REST: POST `https://generativelanguage.googleapis.com/v1beta/models/{MODEL}:generateContent`
Header: `x-goog-api-key: <key>`, `Content-Type: application/json`
Body:
```json
{
  "contents": [{"parts": [{"text": "<PROMPT BELOW with the question inserted>"}]}],
  "tools": [{"google_search": {}}]
}
```
{MODEL}: a current Flash-class model that supports Search grounding (e.g. `gemini-2.5-flash`) ⚠ verify.
Prompt text:
```
Answer the question using current web results.
Reply in EXACTLY this format, no markdown, no extra text:
SUMMARY: <2 to 3 plain sentences suitable to be read aloud>
KEY POINTS:
- <most important point first>
- <up to 5 points, each under 20 words>
Question: {query}
```
Parse: text → `candidates[0].content.parts[*].text`; sources → `candidates[0].groundingMetadata.groundingChunks[*].web.{title,uri}` ⚠ verify the field names against your saved fixture.
[HUMAN] curl to produce the fixture:
```bash
curl -s "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent" \
  -H "x-goog-api-key: $GEMINI_API_KEY" -H "Content-Type: application/json" \
  -d '{"contents":[{"parts":[{"text":"Answer the question using current web results. Reply in EXACTLY this format...\nQuestion: latest news on electric cars"}]}],"tools":[{"google_search":{}}]}' \
  > app/src/test/resources/gemini_grounded_sample.json
```

## 2. Local LLM: summary + key points (private mode)
Input is pre-shrunk by TextRank to ≤ ~800 tokens. Use the model's chat template, with this as the user message.
```
You summarize web text for a voice assistant.
Use ONLY the text between <text> and </text>. If the text lacks the answer, say so.
Do not add facts. Keep it short.

<text>
{top_sentences_joined_by_newlines}
</text>

Reply in EXACTLY this format:
SUMMARY: <2 to 3 plain sentences, readable aloud>
KEY POINTS:
- <most important first>
- <3 to 5 points, each under 20 words>
```
Generation settings: temperature 0.2–0.4, max 200–250 tokens, stop on a blank line after the last bullet.
Parser must tolerate: missing SUMMARY label (use the first paragraph), bullets with `*` or `•` or numbers, extra whitespace.

## 3. Local LLM: question answering over fetched snippets (private search)
```
Question: {query}
Using ONLY these excerpts, answer in 2 to 3 sentences. Then list up to 4 key points.
Cite excerpt numbers like [1].
[1] {snippet1}
[2] {snippet2}
...
Format: SUMMARY: ... / KEY POINTS: - ...
```

## 4. Intent fallback (v1.5): the LLM outputs JSON only
Use a GBNF grammar (llama.cpp) or a strict "JSON only" prompt plus validation. Never execute an action unless JSON validates and the skill id is on the allow-list.
```
Classify the user's request for a phone assistant. Reply with JSON only.
Skills: timer, alarm, reminder, note, list, call, sms, navigate, weather, web, summarize, device, meta, unknown
Schema: {"skill": "<id>", "slots": {"<name>": "<value>"}, "confidence": <0..1>}
Request: "{utterance}"
```
Safety: calls and SMS always go through a Confirm even when the JSON is valid. Confidence < 0.6 → ask "Did you mean …?".
