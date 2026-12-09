# PlusKey Utility: Stitch prompts

How to use: open Stitch, choose **Mobile app**. Paste PROMPT 0 first. Then paste prompts 1 to 6 one at a time, each as a new screen in the same project. Keep each prompt separate, because long prompts make Stitch drop components. After each screen, fix only one or two things per follow-up prompt.

Design only. Do not add features that are not listed here.

---

## PROMPT 0: Master brief (paste first)

```
Design a clean Android app called "PlusKey Utility". It remaps one hardware button on a phone to actions, for three gestures: short press, double press, press and hold. It is a small utility, not a social or media app.

Style: Material 3 (Material You), calm and utilitarian, lots of whitespace, rounded cards (16 dp corners), one accent color (deep teal, seed #00796B), neutral surfaces. Roboto font. Provide both light and dark themes. Edge-to-edge, status bar transparent. All touch targets at least 48 dp. Phone portrait, 1080 x 2400.

Reusable components: top app bar, card, list row with leading icon and trailing chevron, switch, slider with value label, status chip (green Ready, amber Needs setup, red Problem), banner (info and warning), primary and text buttons.

Tone of text: short, honest, plain. Every error says what happened and one fix. No marketing text, no emojis.

Create the design system first, then wait for screen prompts.
```

---

## PROMPT 1: Home

```
Screen "Home" for PlusKey Utility.

Top app bar: title "PlusKey Utility", a light/dark theme toggle icon button, overflow menu icon.

1. Master card: title "Remapping", subtitle "Turn off to restore the stock button", a switch on the right (on).
2. Status card: a green chip "Ready", line "Backend: Shizuku", line "Connected and listening", and a text button "Change backend". Also design this card's other states as small variants beside the main screen: amber "Needs setup" with the line "Shizuku is not running. Open Shizuku and start it." and red "Problem" with the line "Backend stopped. Tap to restart."
3. Section label "Button actions". Three list rows inside one card: "Short press" (assigned action "Open Camera"), "Double press" (assigned action "Not set", muted), "Press and hold" (assigned action "Flashlight"). Each row has a leading icon, a two-line label, and a chevron.
4. Two quiet text buttons at the bottom: "Timing" and "Diagnostics".

Bottom area has no tab bar. Show light theme.
```

---

## PROMPT 2: Action picker

```
Screen "Choose action" for the gesture "Short press", opened from Home.

Top app bar with a back arrow and title "Short press".

1. A search field "Search apps".
2. Section "Actions": rows "None", "Play / pause", "Next track", "Previous track", "Flashlight", "Do not disturb", "Lock screen", "Screenshot", "Open link". Show one row greyed out with the small text "Not available with this backend".
3. Section "Apps": a scrollable list of app rows, each with a round app icon, app name, and a radio on the right. One row is selected.
4. When "Open link" is chosen, show a text field "Link or intent URI" with an inline error state "That link is not valid. Use a full link such as https://example.com."
5. A switch row "Also run when the phone is locked", with the helper text "Only for media and flashlight actions". Show it enabled for "Flashlight", and hidden for normal apps.
6. A sticky bottom button "Save".

Design also an empty state for search with no results: "No apps match your search."
```

---

## PROMPT 3: Backend

```
Screen "Backend" in PlusKey Utility.

Top app bar with back arrow and title "Backend".

Two selectable cards, only one can be chosen.

Card A, "Shizuku" (selected): subtitle "Reads the button directly. Needs USB debugging on." A checklist of requirements, each with a green check or red cross: "Shizuku installed", "Shizuku running", "Permission granted", "Button found". Show one red cross with the fix line "Start Shizuku, then return here." Every check after a failed one is greyed with the text "Waiting", never green.

Card B, "Logcat": subtitle "Reads the system log. Grants full log access to this app." A checklist: "Log permission granted", "Log access allowed this session". A warning banner inside the card: "Android asks for consent after every restart of the app. Remapping stays off until you allow it."

A text button at the bottom: "How to set up".

Design it so the warning banners are readable but not alarming.
```

---

## PROMPT 4: Timing

```
Screen "Timing" in PlusKey Utility.

Top app bar with back arrow and title "Timing".

Two setting blocks, each with a title, a one-line explanation, a slider with a visible value label, and the default value shown in small text:
1. "Press and hold", explanation "How long to hold before it counts as a hold", value 500 ms, default 500 ms.
2. "Double press window", explanation "Maximum gap between two presses", value 300 ms, default 300 ms.

An outlined button "Reset to defaults" at the bottom.

Keep the screen short and airy. No other controls.
```

---

## PROMPT 5: Diagnostics

```
Screen "Diagnostics" in PlusKey Utility.

Top app bar with back arrow and title "Diagnostics".

1. A warning banner (shown in this design as an example): "Some presses were dropped. The system clock may have jumped."
2. A counters card with three lines: "Events received 42", "Events dropped as stale 2", "Presses ignored (screen off) 5".
3. Section "Recent events": a monospace list of about 8 rows, each showing a time like "21:04:12.481", the word DOWN or UP, and the gesture result such as "short" or "double". Keep it compact.
4. A card "Versions": app version, Android version, backend name and version.
5. A filled button "Copy report" at the bottom, and small helper text "The report contains no raw log lines."

Use a monospace font for the event list only.
```

---

## PROMPT 6: How to set up (guided checklist)

```
Screen "Set up" in PlusKey Utility. A live checklist, not a swipe-through tutorial.

Top app bar with back arrow and title "Set up". Under it a segmented button with two options, "Shizuku" (selected) and "Logcat", and a thin progress bar with the label "2 of 4 steps done".

First card "Before you start": a checkbox "I set the stock Plus Key action to None in system settings", helper text "Otherwise Mind Space opens too."

Then a vertical list of step cards. Each card has a numbered circle, a status icon (green check = done, filled accent = current, grey = waiting, amber = blocked), a bold title, one short sentence, and one button.
1. "Turn on USB debugging", done. Button: "Open developer options".
2. "Start Shizuku or Nightzuku", done. Button: "Open Shizuku".
3. "Allow PlusKey Utility", current. Sentence: "Tap the button. A Shizuku window appears. Choose Allow all the time." Button: "Grant permission".
4. "Press the Plus Key once", waiting. Sentence: "This checks that the app can see the button." No button.

Also design these variants next to the main screen:
- Step 3 blocked: amber text "Permission was denied. Open Shizuku, find PlusKey Utility in the allowed apps list, and switch it on." Button: "Open Shizuku".
- The Logcat tab: step 1 "Give log access once" with two monospace command lines, each with a copy icon: "adb shell pm grant dev.spearhead.pluskey android.permission.READ_LOGS" and "adb shell am force-stop dev.spearhead.pluskey", step 2 "Reopen the app", step 3 "Allow log access" with the sentence "Keep this screen open and tap Allow when Android asks.", step 4 "Press the Plus Key once".
- All done: a green card "All set. The Plus Key now runs your actions."

Keep the wording short and calm. No links to websites.
```

---

## After the screens are done (for Antigravity, not Stitch)

```
Read AGENTS.md and the Stitch project "PlusKey Utility" through the Stitch MCP. Use the Stitch DESIGN.md for colors, type and spacing. Rebuild the Home screen as Jetpack Compose with Material 3. Do not copy HTML or Tailwind. Keep the layout, spacing and wording from the design. Do only the milestone I name, and follow AGENTS.md for everything else.
```

Notes:
- Stitch exports HTML and Tailwind. The agent must translate the design to Compose, not paste the code.
- Do not let Stitch decide behavior. Behavior comes from AGENTS.md.
