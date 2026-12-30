# Unslop visit: home, history, settings (treat, light case)

Verdict: Clean screens, but every button felt dead under the thumb and two deletes fired without asking.
Stack: Android Views, Java only, no dependencies. Profile: native app.
Reviewed: home (generate/download), History, Settings. Code only, no device.
Score before: 16/24 Outpatient. Task path 3, Truth 3, Native fit ~2, States ~3, Access ~2, Specificity 3.
Score after: 19/24 Outpatient. Task path 3, Truth 4, Native fit ~3, States ~3, Access ~3, Specificity 3.
Performance: Not profiled. Static lead: History builds every card up front in a ScrollView (unvirtualized); preview reads are now bounded to 1 KB and full text loads on tap, off the main thread.

Critical (fixed)
- History Delete and Settings API-key Delete removed data with no confirmation or undo. Both now confirm, naming the consequence.

Noticeable (fixed)
- No pressed state anywhere: custom GradientDrawable buttons gave no touch feedback. Buttons now use a RippleDrawable background (MainActivity, ScreenActivity); cards and inputs unchanged.
- Header History/Settings and the Back button were 44dp, under the 48dp Android floor. Now 48dp.
- Accent orange was spent on Settings, the release button and every History Play, so Generate had no bright spot. Accent now marks Generate, the home player Play, selected theme and Save; the rest are quiet outline buttons.
- History text was truncated with no way to read the whole script. Tap expands and loads the full text; tap again collapses.

Minor (fixed)
- Back label carried a typed arrow ("← Back"); now "Back".

Worth keeping
- Orange accent matches the launcher icon (brand, not a template accent). Contrast checked: white on accent 5.18:1, muted text 5.3:1 light / 8.6:1 dark.
- Errors name a cause and a next step. Empty history state exists. Edge-to-edge insets handled on all three screens.

Not checked
- No device/emulator screenshots (light, dark, largest text). Native fit, States and Access scores are estimated from code.
- Detector and wiring recorder do not support Java source; both checked nothing. Wiring compared by hand: click handlers 10/5/3/1 before, 10/5/4/1 after (the new one is preview expand).
- Performance not profiled.
- Story mode screen was out of scope; its buttons still have no ripple.

Rewritten
- ScreenActivity.java "← Back" -> "Back" (template-punctuation)
