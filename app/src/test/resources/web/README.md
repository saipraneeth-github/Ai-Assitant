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

## programmable_search_sample.json (T-057)

**SYNTHETIC placeholder** shaped like a Custom Search JSON API response (verified 2026-11-29 against
Google's discovery document: googleapis/google-api-go-client customsearch/v1/customsearch-api.json).
Hits are `items[].{title, link, snippet}`; URLs are example.com placeholders.

**[HUMAN] action (T-057):** once you have a key + engine id, capture a real response and replace this file:

```bash
curl -s "https://customsearch.googleapis.com/customsearch/v1?key=$SEARCH_API_KEY&cx=$SEARCH_ENGINE_ID&q=flood+barrier&num=6"
```

## brave_search_sample.json (T-057)

**SYNTHETIC placeholder** shaped like a Brave web-search response (verified 2026-11-29 against
Brave's official brave/brave-search-skills docs). Hits are `web.results[].{title, url, description?}`;
the third result intentionally omits `description` (optional field).

**[HUMAN] action (T-057):** with a Brave token, capture and replace:

```bash
curl -s "https://api.search.brave.com/res/v1/web/search?q=flood+barrier&count=6" \
  -H "Accept: application/json" -H "X-Subscription-Token: $BRAVE_API_KEY"
```
