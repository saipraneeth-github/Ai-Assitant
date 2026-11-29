# Test fixtures

## gemini_grounded_sample.json

**SYNTHETIC placeholder** shaped exactly like a Gemini `generateContent` response with the
`google_search` tool (verified against ai.google.dev/gemini-api/docs/google-search on 2026-11-28).
The URLs are `example.com` placeholders, not real grounding links.

**[HUMAN] action required (T-040):** replace this file with a real captured response. Run the curl
in `docs/PROMPTS.md §1` with your `GEMINI_API_KEY` and save the output here:

```bash
curl -s "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent" \
  -H "x-goog-api-key: $GEMINI_API_KEY" -H "Content-Type: application/json" \
  -d '{"contents":[{"parts":[{"text":"Answer the question using current web results. Reply in EXACTLY this format, no markdown, no extra text:\nSUMMARY: <2 to 3 plain sentences suitable to be read aloud>\nKEY POINTS:\n- <most important point first>\n- <up to 5 points, each under 20 words>\nQuestion: latest news on electric cars"}]}],"tools":[{"google_search":{}}]}' \
  > app/src/test/resources/web/gemini_grounded_sample.json
```

`GeminiResponseParserTest` reads this file. It runs under Gradle (which adds the real
`org.json:json` test dependency); the sandbox harness only runs the pure text-parser tests.
