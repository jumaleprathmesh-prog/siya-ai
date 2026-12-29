# Siya AI — Android Personal AI Assistant

**Siya AI** ek modern Kotlin + Jetpack Compose Android AI assistant hai jo **Gemini Interactions API** (`gemini-helium` default) se powered hai. Ye Hinglish, Hindi aur English mein naturally baat karti hai!

## Features

- **Smart Gemini Chat** (`gemini-helium`, `gemini-4-neon`, `gemini-3.5-flash-lite`) with stateful multi-turn context (`previous_interaction_id`), markdown rendering, copyable code blocks, aur local saved chat history.
- **Voice Mode (STT + TTS)** — Animated glowing **Siya Orb** jo mic audio ke saath react karta hai! `EN-IN` (Hinglish), `HI-IN` (Hindi), aur `EN-US` support.
- **Photo / Vision Analysis** — Camera ya Gallery se photo attach karke Gemini Vision se kuch bhi puchho (images automatically resized & EXIF-rotated).
- **Real Device Actions (Function Calling)** —
  - Alarm aur Timer set karna (`Clock` app)
  - Reminders & Notes save/manage/share karna
  - Apps & websites open karna (YouTube, Maps, WhatsApp, Spotify, Instagram, Gmail, Chrome, Camera, Settings, Calculator)
  - Google / YouTube search
  - Safe WhatsApp draft aur Phone dialer (user confirm karke send/call karta hai)
- **Offline Demo Mode** — Gemini API key daale bina bhi alarm, reminders, notes, app opens aur voice UI try kar sakte ho!
- **Secure API Key Storage** — API key Android Keystore (`AES-256-GCM`) se encrypted device par save hoti hai; koi secret repo mein hardcoded nahi hai.
- **Dark / Light / System Theme** + Personality modes (`Friendly Hinglish`, `Professional`, `Casual Dost`).

## Setup & Build

1. Repo clone karein aur **Android Studio** mein open karein.
2. Gradle sync complete hone dein (`compileSdk 35`, `minSdk 26`, Java 17).
3. Emulator ya Android phone par Run karein — ya terminal se debug APK banayein:
   ```bash
   ./gradlew assembleDebug
   ```
   APK path: `app/build/outputs/apk/debug/app-debug.apk`
4. App kholkar top-right **Settings (⚙)** mein jaayein aur [Google AI Studio](https://aistudio.google.com/apikey) se apna **Gemini API Key** paste karke **Save** aur **Test Key** dabayein.

## Tech Stack

- Kotlin `2.0.21` + Jetpack Compose BOM `2024.12.01` + Material 3
- Gemini Interactions REST API (`POST https://generativelanguage.googleapis.com/v1/interactions`) via OkHttp `4.12.0`
- Android `SpeechRecognizer` & `TextToSpeech`
- Android Keystore (`AES/GCM/NoPadding`) + Atomic JSON local persistence
- JUnit unit tests: `./gradlew testDebugUnitTest`. 
