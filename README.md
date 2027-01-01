# When Do I Work 🚂 (Railway Time)

A widget-first 128bit app: a pixel railway clock for your home screen.

**Status:** landing page live. Product concept is Daniel's call — this README is a starter for Carlos to react to.

## The idea

Railways invented standard time. Railway Time puts it back where you can see it — a pixel railway clock designed as a **widget**, not an app you have to open. Glanceable, pixel-sharp, always on time.

Widget-first means the home-screen widget is the product. Any full app behind it is secondary.

## Open product questions (Daniel's call)

- What does the widget show besides the time? (Countdowns? Shift times? Family feed events?)
- iOS widget, Android widget, or both first?
- What sizes? (Small square? Medium rectangle?)

## Architecture notes

- **Shared 128bit event schema from day one.** One 128bit account, one shared event feed — Railway Time subscribes to `family_events` and can surface events from sibling apps on the widget. It can also emit its own events (e.g. `widget.viewed` is probably noise — don't emit that; meaningful events only).
- **Supabase backend.** The shared family event-feed SQL lives in [`supabase/family-feed.sql`](supabase/family-feed.sql) — run once in Supabase → SQL Editor. Same block as 128bitPlay's setup; keep them in step.
- **Monetization default:** 128bit Pro bundle subscription across all apps (not decided — Daniel's call).

## Android app (CN crew board widget)

`android/` is a native Android app + home-screen widget for CN crew. It shows:

- **Railtime clock**: local time plus an offset you set. By default it drops 1 hour at 02:00 on Nov 1, 2026 (the railway falls back; Alberta doesn't). Local time zone, offsets and the switch date are all in Settings.
- **Board position** and who's ahead: available (`A0`), hold turn (`HT`, also when shown as `** HT`: holds the spot, doesn't go ahead of you until the Return time) and spare turns (`**` on its own: a spare works it, so it goes out ahead of you).
- **Your rest** ("Rested 18 22:50 (in 7h06)") and the **next person off rest**.
- **Your likely train**: walks the pool lineup in order. Each train is ordered 2 h before planned (configurable) and goes to the first turn, top down, that's off rest by then (`**`-only spare turns go right away, `HT` waits for its Return time and keeps its spot); if you're still on rest it passes you. It's an estimate.
- **Board alerts**: a notification when the new board looks wrong compared with the last one: someone turns up ahead of you (or you move back on the board), or your rest / Expected Return is cut short or disappears while you should still be resting, or your likely train changes (a different train, a new time, or none left in the lineup). People ahead being called out is normal and isn't reported; nothing is checked while CATS says WORKING. On/off in Settings → ALERTS. Logic in `core/BoardWatch.kt`.
- **Reminders**: a heads-up before your likely call (60 min by default, with a Set Nap Stop button), "Rest's up" when your rest or Expected Return ends, "You're next out" when nobody who can go is ahead of you, and "Board not updated" when no fresh board has loaded for 3 h while off duty (alerts can't fire without one). Timed ones use exact alarms and are re-checked against the board when they go off; each is sent once. Logic in `core/Reminders.kt`; switches in Settings → ALERTS. With **Big screen** on, every alert fills the screen (`AlertActivity`): over the lock screen through a full-screen notification, and while the phone is in use too once "Display over other apps" is allowed (`FullScreen`).
- **Away from home**: when CATS says AWAY, the widget tag shows the location in one short word (ALTERNATE AWAY → AA) and the bottom line shows when you need to be called by, counted from tie-up: 18 h on a branch (on by default) and/or 14 h on the mainline (Settings → BOARD). Tie-up is the moment you switch to off duty; tap the AWAY card in the app to set it by hand. Logic in `core/AwayLimits.kt`.
- **Ask AI about my board**: writes the board out for an AI chat (rules, your CATS info, who's ahead, the pool lineup and this app's estimate; co-workers' initials left out) and hands it to the app you pick through Share, or copies it. Nothing is sent unless you tap it. Text built in `core/AiBrief.kt`.
- **Outlook** (`core/Outlook.kt`): earliest, likely and latest call, found by replaying the lineup with up to two people ahead dropping off, and with planned trains sliding or cancelled; graded solid / likely / shaky with the reasons.
- **Trip history** (`core/TripLog.kt`): how trains slide, the app's guesses, and which train you really got (asked once after a shift). Trains and times only, kept on the phone, cleared in Settings. Used only once there's enough of it.
- **Picasso** (`Picasso.kt`): the board as a cubist portrait. Straighter face = surer guess, eyes open as the call gets close, one bright shard per person ahead.
- **Reading CN**: a page is only taken once it has stopped changing (`core/BoardSettle.kt`); one read at a time; an empty read is retried once after 2 minutes; without signal nothing is tried until it returns.
- **Reset CN sign-in**: on the main screen and as START OVER on the sign-in screen. New browser pages, and all cookies, site data and remembered logins wiped, so Microsoft asks for everything again. Board, settings and history stay.
- **Sign-in alert**: a full screen when CN needs you to sign in again, with a SIGN IN NOW button that closes itself once the board loads. Never for lost signal, and a page that merely fails has to fail three times (`core/SignInCheck.kt`).
- **Just-ordered trains**: when a train turns Ordered between two reads and nobody ahead of you can take it, the alert and widget say it's yours, even on short notice inside the 2 hours (`core/OrderWatch.kt`). Several alerts at once share one full screen, most important first.
- **Live AI connection** (off by default): Settings → LIVE AI CONNECTION. Each new board is sent to the 128bit play Supabase project, where an AI you give the link to (Muse, Claude…) reads it, either by opening the link as a plain page or over MCP. Settings shows when your AI last read it. Same text as above: no names or initials. On duty it only says you're on duty; switching it off wipes the board and kills the link. Phones pair once with a code. Server: `supabase/crew-board.sql` and `supabase/functions/crew-board` (deploy with Verify JWT off).
- **128bit pixel art throughout**: pixel boxes, buttons and tick boxes in your colours (`PixelArt.kt`, `Themer.kt`), a freight train rolling past the mountains (day or night), and a pixel widget that fits itself to its size (`core/WidgetFit.kt`). Body font: VT323 (SIL OFL, `android/licenses`).
- **ON DUTY / OFF DUTY switch** on the widget. On duty: nothing is fetched from CN and board info is hidden, only the clocks show. Off duty: refreshes every 10 minutes (Settings), or tap ⟳ on the widget to refresh now.

### Colours

Settings → WIDGET → A−/A+ changes the widget's text size (about 10% a step).

Settings → COLOURS, 128bit-family style: presets (128bit, CN Red, Signal, Night Shift, Arcade, Amber CRT, Daylight) plus your own main and second accent. Applies at once to the widget (its card is drawn in your colours at its size), the app, Nap Stop's pixel clock and the alarm screen. Palettes live in `core/Theme.kt`; `Themer` swaps the 128bit layout colours for yours.

### Nap Stop ⏰🚂

The railtime alarm clock, for the nap after your call. Open the app → **NAP STOP**: a pixel station clock with a train running laps round it, quick buttons (20 · 30 · 45 · 1 HR · 90 min) and *Set a time…* (railtime). Alarms go through Android's alarm-clock system (`setAlarmClock`), so they ring on time with the screen off and the app closed, and show ⏰ in the status bar and on the widget. When it rings: full-screen **ALL ABOARD!** over the lock screen, a synthesised five-chime horn sounding the crossing pattern (long, long, short, long) or the phone's alarm sound, vibration, *One more stop* (+10 min) or *I'm on the train*. Rings for up to 10 minutes. Font: Press Start 2P (OFL).

### How the CN data gets in

You sign in yourself inside the app ("Sign in / refresh from IVRM"): it opens CN SharePoint, you sign in (Microsoft + Authenticator as usual) and tap **Mobile Crew**. As soon as the crew board shows, the app reads it, saves it **on the phone only**, and remembers that page's address. Links that open new windows and crew pages embedded in SharePoint are followed automatically; load errors show at the top of the screen.

Background refreshes go straight to the remembered page: an off-screen WebView with images blocked reads the board the moment it appears. Reading only: no files are downloaded, the browser cache is off and cleared after each visit, and the app doesn't disguise its browser as Chrome. What's kept is the text of the last board, so the widget has something to show. When CN signs you out, the widget says so and background refreshes stop until you sign in again. Your password is never stored and nothing goes anywhere except CN, unless you turn on the live AI connection.

Mobile Crew opens in its own window, so it gets a real second page on top of SharePoint (Back closes it).

`ivrm.cn.ca` sends its certificate without the intermediate that links it to a trusted root. Chrome fetches the missing piece; apps don't, which is why IVRM showed a certificate error in the app. The app bundles that intermediate (Sectigo Public Server Authentication CA OV R36, `res/raw/sectigo_ov_r36.pem`) and trusts it for `cn.ca` sites only (`res/xml/network_security_config.xml`); `IvrmCertTest` checks the chain. If CN ever changes certificate and that error comes back, the debug info will show it.

Sites that ask for a device certificate (as Chrome hands over automatically on company-set-up phones) get Android's certificate picker; the choice is remembered for background refreshes.

**Backup that always works:** open IVRM in Chrome, take a screenshot and Share → *Railway Time board* (or "Import IVRM screenshot" in the app). The screenshot is read on the phone with ML Kit text recognition — nothing is uploaded — and the widget updates. "Paste copied IVRM page" does the same with Select all → Copy from Chrome. The reader copes with what screenshots do to the page (lost spaces like `190559`, `AO` for `A0`, a dropped status or initials); `RealScreenshotTest` runs the text read from a real IVRM screenshot through it.

If anything doesn't work, "Share debug info" sends the sign-in steps (addresses without query strings, errors) and the last page text — no passwords or cookies.

### Install

Every push builds the APK in GitHub Actions and attaches it to the `app-latest` release:
https://github.com/hootywhooo86/railwaytime/releases/download/app-latest/railwaytime.apk
Open that on the phone, allow "install unknown apps" for your browser, install, then long-press the home screen → Widgets → Railway Time.

### Build locally

```
cd android
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

`android/debug.keystore` is a throwaway debug key, committed so every build installs over the last one.

## Landing page

Pixel-styled coming-soon page at the repo root, live via GitHub Pages: https://hootywhooo86.github.io/railwaytime/

Still needs a Formspree ID in `index.html` (search `YOUR_FORM_ID`).

## Repo layout

```
index.html              # coming-soon landing page (GitHub Pages)
README.md               # this file
android/                # Android app + widget (CN board, railtime clock)
  app/src/main/java/app/railwaytime/core/   # parser, predictor, railtime (pure Kotlin, unit tested)
supabase/
  family-feed.sql       # shared 128bit family event feed — run once in Supabase
```
