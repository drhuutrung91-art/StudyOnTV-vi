# Học Trước Xem Sau · StudyOnTV-vi

An Android learning-first and screen-time management application for tablets, phones, and Android TVs, localized in Vietnamese with a built-in Grade 2 Vietnam question bank and Offline Local-Only builds. Tablets and phones use the Mobile APK; TVs use a dedicated remote-friendly TV APK; parents can also use the lightweight Parent Companion APK for LAN discovery and wireless ADB setup. All question banks, rules, progress, and usage logs stay locally on the controlled device.

[Trang chủ (Tiếng Việt)](./README.md) · [Tiếng Việt (Chi tiết)](./README.vi.md) · [GitHub Releases](https://github.com/drhuutrung91-art/StudyOnTV-vi/releases/latest) · [GitHub Actions (APK Artifacts)](https://github.com/drhuutrung91-art/StudyOnTV-vi/actions/workflows/build-apk.yml) · [Installation Guide](./docs/install.md)

## APK Builds & Offline Local-Only Edition

Every push to `main` runs the [**Build Vietnamese APK**](https://github.com/drhuutrung91-art/StudyOnTV-vi/actions/workflows/build-apk.yml) GitHub Actions workflow, running `npm test`, Android unit tests, and producing the **`StudyOnTV-Vietnamese-APKs`** artifact containing:

- `HocTruocXemSau-AndroidTV-vi.apk`: Standard Android TV / TV Box APK (D-pad remote navigation).
- `HocTruocXemSau-Mobile-vi.apk`: Standard Android phone & tablet APK (touch, handwriting, system voice input).
- `HocTruocXemSau-PhuHuynh-vi.apk`: Lightweight Parent Companion APK (auto-discovers TV/mobile devices on LAN, wireless ADB installer; strictly requests only `INTERNET` and `ACCESS_NETWORK_STATE`).
- `HocTruocXemSau-AndroidTV-Offline-vi.apk` & `HocTruocXemSau-Mobile-Offline-vi.apk`: **Offline Local-Only (`-PlocalOnly=true`)** builds with zero public internet access (disables online update checks, remote banks, and cloud AI/TTS while retaining LAN parent management and bundled Vietnamese holidays).

## Vietnamese Grade 2 Question Bank (GDPT 2018)

The app bundles a Vietnamese Grade 2 seed bank in [`data/seed.json`](./data/seed.json) (packaged directly into APK `assets/questions.json`), an expanded Grade 2 bank in [`data/lop2-vietnam.json`](./data/lop2-vietnam.json), and localized starter banks in [`data/banks/`](./data/banks/):

- **Math (Toán Lớp 2)**: addition/subtraction within 100–1000, multiplication/division tables (2 & 5), geometry, clock & calendar reading, word problems, and Trạng Nguyên / Violympic-style reasoning.
- **Vietnamese (Tiếng Việt Lớp 2)**: spelling (`s/x`, `ch/tr`, `r/d/gi`, `l/n`), parts of speech, Vietnamese idioms/proverbs/folk verses, sentence patterns, and Trạng Nguyên Tiếng Việt questions.
- **English (Tiếng Anh Lớp 2)**: foundational vocabulary, greetings, numbers, colors, family, school, and animals (IOE Grade 2 style).
- **Nature & Society + Ethics / Life Skills**: family, school, community, plants & animals, human body, hygiene, and safety.
- **Practical Everyday Math & Life**: Vietnamese currency (VNĐ) & change calculation, daily schedules, length/weight conversions, traffic signs, saving electricity/water, and waste sorting.

## Learning

- Five question types: single choice (`single`), multiple choice (`multiple`), true/false (`boolean`), short answer (`text`), and subjective (`subjective`).
- Offline LaTeX formulas through bundled KaTeX and fonts.
- Keyboard input, system speech-to-text, and handwriting canvas on mobile/tablet.
- Round-based tasks, correct-answer streaks, unrestricted practice, and target-count mode.
- Configurable 1–5 star rewards per question.
- Inline answer feedback below each question: right/wrong, correct answer, and explanation; the child advances when ready.
- Remote-friendly TV interface with D-pad navigation, dark/light modes, and automatic background media pause / mute fallback during learning overlays.
- Optional spaced repetition (simplified SM-2) and persistent extra-practice pool across restarts and day boundaries.

## Parent Management

The controlled device hosts a local HTTP admin panel on port `8099`. Parents connect over the same Wi-Fi LAN (or via `HocTruocXemSau-PhuHuynh-vi.apk`) and authenticate with the management password set during onboarding. Tap the application title five times, or press D-pad Up five times while focus is at the top, to reopen the password-protected connection screen.

The panel manages screen-time rules, question banks (including browser-side JSON, DOCX, text PDF, and TXT import), subjective review, and usage logs. All management APIs require authentication.

Subjective submissions can be graded manually by a parent, by an authenticated LAN Agent, or via an optional OpenAI-compatible AI endpoint (DeepSeek, Qwen, local Ollama, etc.; cloud endpoints are disabled in Offline Local-Only builds).

[Question-bank and grading API](./docs/ai-api.md) · [Gameplay rules](./docs/gameplay.md) · [Example question bank](./data/banks/open-play.json) · [Question format reference](./docs/question-format.md)

## Screenshots

![Tablet learning](./docs/screenshots/v0.3.0/tablet-quiz.png)
![Tablet handwriting](./docs/screenshots/v0.3.0/tablet-handwriting.png)
<table><tr>
<td align="center"><img src="./docs/screenshots/v0.3.0/phone-quiz.png" width="280" alt="Phone learning"><br><sub>Phone learning</sub></td>
<td align="center"><img src="./docs/screenshots/v0.3.0/parent-review.png" width="280" alt="Parent review"><br><sub>Parent review and AI settings</sub></td>
</tr></table>
![Parent dashboard](./docs/screenshots/v0.3.0/parent-desktop.png)
![TV learning](./docs/screenshots/v0.3.0/tv-quiz.png)

## Screen-Time Limits

Native Android code validates answers and awards usage minutes. Only foreground usage of controlled apps consumes the persisted balance; study, launcher, lock-screen, and screen-off time are never deducted.

Weekly schedules (30-minute slots) support allow-only windows or study-required windows (leaving other hours unrestricted). Bundled Vietnamese holidays (`assets/holidays/`) can optionally follow Sunday schedules.

All system permissions (Accessibility, Display over other apps, Usage access, optional Device Admin uninstall protection) are optional and configurable after onboarding.

## License

Source available for personal, non-commercial household use under [LICENSE](./LICENSE). The project is not MIT-licensed. Third-party components retain their own licenses; see [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md).
