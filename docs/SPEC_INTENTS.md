# SPEC_INTENTS
Matching text is lowercase with `,!?` and non-decimal periods stripped (see `Utterance.text`).
Every row below becomes a unit-test case. Add rows before implementing a skill.

## Skill IDs and slots
| Skill id | Slots | Notes |
|---|---|---|
| greeting | raw | instant local conversational greeting (`< 1 ms`, bypasses LLM load) |
| timer | seconds | pure duration, sums "1 hour 30 minutes" |
| alarm | hour, minute, label? , dayOffset? | 24h internally |
| reminder | text, triggerAtEpochMs | time may be relative or absolute |
| note | text | |
| memory | op(save/read/clear), entry?, keyword? | Explicit local memory in `memory.md` |
| list | listName, item, op(add/remove/read/clear) | default list "shopping" |
| call | name | |
| sms | name, body? | body missing → multi-turn dictation |
| navigate | place, app?, trafficOnly? | GPS launch + live Maps traffic check |
| weather | when(today/tomorrow), city? | |
| web | query | catch-all, score 0.3 to 0.7 |
| summarize | target(url/clipboard/page) | |
| device | action(flashlight_on/off, vol_up/vol_down/vol_max/mute, open_app), arg? | |
| media | action(next/previous/pause/resume/search), query?, app? | Search uses the original title and optionally a named music app. |
| whatsapp | op(message/search), contact?, message?, group? | contact link or group share after confirmation |
| whatsapp_reply | contact, message | replies to active replyable WhatsApp notification after confirmation |
| notifications | query? | reads up to 5 active notifications when access granted |
| ir_remote | command?, category? | IR blaster command dispatch, IR macro execution, or opens IR Lab |
| routine | kind(commute/driving/morning/focus/bedtime/movie/custom_*/save_place) | built-in & custom encrypted voice routines |
| calculator | expr | local arithmetic or bounded Gemma expression extraction |
| unit_convert | amount, from, to | deterministic offline unit conversion |
| undo | | reverses last undoable action log write |
| capability | op(check/open) | inspects assistant & permission readiness |
| activity_patterns | | read-only summary of repeated activity patterns |
| meta | action(private_on/private_off/stop/cancel) | |
| capture | statement + reminder clause | statement + "remind me …"; one AM/PM question max; single confirm; writes via note + reminder |
| personal_search | topic, mode(recall/ask) | pure-Kotlin keyword recall; ask-mode optionally uses matched excerpts only |
| write_assist | op(rewrite/draft/cleanup), style?, text? | tool-free local drafts; never auto-sent; cleanup saves a new note after confirm |

## Cases
| Utterance | Skill | Slots | Spoken reply (success) |
|---|---|---|---|
| set a timer for 5 minutes | timer | seconds=300 | "Timer set for 5 minutes." |
| timer 1 hour 30 minutes | timer | seconds=5400 | "Timer set for 1 hour 30 minutes." |
| start a 45 second timer | timer | seconds=45 | "Timer set for 45 seconds." |
| give me five minutes to stretch | local fallback → timer | seconds=300 | "Timer set for 5 minutes." |
| half an hour timer | timer | seconds=1800 | "Timer set for 30 minutes." |
| wake me at 6:30 am | alarm | hour=6, minute=30 | "Alarm set for 6:30 AM." |
| set an alarm for 7 pm | alarm | hour=19, minute=0 | "Alarm set for 7 PM." |
| remind me in 20 minutes to stretch | reminder | text=stretch | "Okay, I'll remind you in 20 minutes." |
| remind me to call dad at 6 pm | reminder | text=call dad | "Okay, I'll remind you at 6 PM." |
| nudge me to bring my charger at seven | local fallback → reminder | text=bring my charger, hour=7 | "A.M. or P.M.?" |
| P.M. | pending reminder | hour=19 | schedules the pending reminder |
| clear conversation context | local fallback | | clears recent fallback requests in RAM |
| note buy milk | note | text=buy milk | "Saved." |
| take a note call the bank tomorrow | note | text=call the bank tomorrow | "Saved." |
| read my notes | note | op=read | reads the last 5 |
| remember that my bike warranty ends in March | memory | op=save | "Saved to memory." |
| what do you remember about bike | memory | op=read, keyword=bike | reads matching saved entries |
| clear my memory | memory | op=clear | asks for confirmation before deletion |
| add eggs to my shopping list | list | item=eggs, listName=shopping, op=add | "Added eggs." |
| what's on my shopping list | list | op=read | reads the items |
| call mom | call | name=mom | "Call Mom on mobile?" → yes |
| phone dr smith | call | name=dr smith | confirm, then call |
| text mom saying i'm running late | sms | name=mom, body=i'm running late | "Opening a message to Mom." |
| message john | sms | name=john | "What should I say?" |
| navigate to the airport | navigate | place=the airport | "Starting navigation." |
| take me to central station | navigate | place=central station | same |
| what's the weather | weather | when=today | temp, conditions, high/low |
| will it rain tomorrow | weather | when=tomorrow | rain chance |
| search for electric cars | web | query=electric cars | summary + key points |
| who is the prime minister of canada | web | query=… | summary |
| latest news on spacex | web | query=latest news on spacex | summary |
| summarize this page | summarize | target=page | shows a hint to use Share |
| summarize my clipboard | summarize | target=clipboard | summary |
| turn on the flashlight | device | action=flashlight_on | "Flashlight on." |
| volume up | device | action=vol_up | "Volume up." |
| open spotify | device | action=open_app, arg=spotify | "Opening Spotify." |
| change the song / skip this track | media | action=next | silent, shows "Playback command sent." |
| previous song | media | action=previous | same |
| pause the music | media | action=pause | same |
| play music | media | action=resume | same |
| play Take On Me on Spotify | media | action=search, query=Take On Me, app=Spotify | silent when handed to a compatible app |
| play Adele in app My Player | media | action=search, query=Adele, app=My Player | same |
| play | media | action=search, no query | "What would you like to play?" |
| stop / cancel | meta | action=stop | silent stop |
| the bike service is friday at ten remind me thursday evening to check the warranty | capture | statement + reminder clause | preview → yes → note + reminder saved |
| the meeting is at ten remind me at nine to prepare | capture | ambiguous clock | "A.M. or P.M.?" (one question) → preview |
| what did i say about the bike | personal_search | topic=bike, mode=recall | matched notes/reminders/memory with timestamps |
| search my notes for warranty | personal_search | topic=warranty, mode=recall | matched entries |
| ask my notes about the bike warranty | personal_search | topic=…, mode=ask | local answer from matched excerpts (model optional) |
| rewrite this politely: send the report | write_assist | op=rewrite, style=politely | reviewable draft, nothing sent |
| draft a short reply saying i will be late | write_assist | op=draft | reviewable draft, nothing sent |
| clean up my last note | write_assist | op=cleanup | cleaned draft → confirm → saved as a NEW note |
| save my home address as 12 mg road hyderabad | routine | kind=save_place, label=home | "Saved home." (address casing preserved) |
| save place gym as anytime fitness kukatpally | routine | kind=save_place, label=gym | "Saved gym." |
| take me home | navigate | destination=home → saved address | navigation to saved home; unsaved → save hint |
| start my commute | routine | kind=commute | per-step keyPoints: navigation + music + ETA draft offer |
| (commute ETA reply) priya | routine pending | contact name | SMS draft prepared for review — nothing sent |
| focus mode for 25 minutes | routine | kind=focus, seconds=1500 | mute + timer, per-step status |
| good night | routine | kind=bedtime | mute + torch off + next reminder |
| hello jarvis | greeting | raw=hello jarvis | personalized local greeting (`< 1 ms`) |
| check traffic to work | navigate | place=work, traffic=true | opens driving directions to the saved work address |
| traffic ahead | navigate | traffic=true | reads the latest active Maps traffic alert if available |
| open driving mode | routine | kind=driving | opens high-contrast `CommuteModeScreen` |
| turn on the tv | ir_remote | command=power | transmits saved IR code or opens IR Lab sweep |
| (custom routine) "my workout routine" | routine | kind=custom_run | executes user-defined steps via orchestrator |

## Negative / conflict cases (must NOT mis-route)
| Utterance | Expected | Why |
|---|---|---|
| "what is a timer" | local answer | the timer skill requires a parseable duration |
| "note that I need to call mom" | note (not call) | note patterns outrank the bare "call" |
| "remind me to call mom at 5" | reminder (not call) | the reminder pattern outranks "call" |
| "call" (no name) | call, asks "Who should I call?" | missing slot → PendingAction dictation |
| gibberish | no match → "Want me to search the web for that?" | the fallback Confirm |

## Failure replies (spoken)
- Permission denied: "I need permission to {do X}. Tap allow, then ask me again."
- Offline: "I'm offline right now. I can still do timers, notes, and calls."
- Not found: "I couldn't find {X}."
- Unexpected: "Sorry, something went wrong with {skill}."

## Offline agenda and shopping check-off

“Plan my day” and “plan tomorrow” read up to three pending assistant reminders in local time order and display the full day's list. An empty day gets a spoken response.

“I'm at the store” reads unchecked shopping items. “Check off brown rice on my shopping list” marks the first open matching item as done. Missing and already checked items get a spoken explanation.
