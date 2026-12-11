You are a world-class product designer (think the best of Nothing, Teenage Engineering, Arc, Linear, Apple Design Award winners).
Design a COMPLETELY NEW, unique interface for **Dvoie** — a private Android messenger "for two": couples, family, the closest people.
End-to-end encrypted (Signal protocol), voice/video calls, video "circles" (round video notes), voice messages, live location,
shared notes / shopping lists / reminders, AI assistant. The UI language is **Ukrainian** (all visible text in Ukrainian).

## What the owner already rejected (do NOT repeat)
- Classic Telegram/WhatsApp list + bubbles look; anything that "looks like other messengers".
- Glassmorphism with neon gradients and glow ("too old").
- Bento / grid of square tiles on the home screen ("squares are garbage").
- Empty, decorative cards that show little information; full-bleed photos dimmed into mud.

## What the owner liked
- Call buttons (video + voice) right on every chat row in the list.
- One big card for "your person" with a "Відповісти" pill + video + call buttons.
- Dark AMOLED base, one bold accent colour, display typography with character.
- Simple chat list is fine — but it must feel premium and alive, not generic.

## Task
Propose ONE coherent design language (give it a short Ukrainian name and a 3–4 sentence rationale) and render it as
**8 separate phone screens**, each a self-contained HTML document in its own ```html code block:
1. Головна — список чатів (8+ chats with realistic Ukrainian names, previews, times, unread counts, call buttons on rows).
2. Чат 1:1 — conversation with text, a voice message, a photo, a reply, reactions, read status, the input bar.
3. Профіль співрозмовника (contact page: media, shared notes, safety settings).
4. Налаштування (settings root with profile on top and grouped items).
5. Вхідний дзвінок / активний дзвінок.
6. Спільне — notes, shopping list, reminders shared by the two people.
7. Меню дій над повідомленням (long-press sheet: reactions, reply, copy, forward, delete…).
8. Пошук / нова розмова.

## Technical rules for each HTML screen
- Exactly 390×844 px root `<div>` (phone frame), `overflow:hidden`, no scrolling, no external JS.
- Google Fonts via `<link>` allowed (pick fonts that support Cyrillic). Inline SVG icons only (no icon fonts, no images from the web;
  avatars = initials on colours or CSS gradients).
- Status bar at the top (time 9:41, icons) and a gesture bar at the bottom, like real Android.
- Production-realistic content and spacing; touch targets ≥ 44px; accessible contrast.
- Make it genuinely distinctive and beautiful — this is a competition against other designers. Surprise us, but keep it usable daily.
