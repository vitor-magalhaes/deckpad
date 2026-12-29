# 005: Plain Android views, no Compose or AppCompat

## Context
The target device runs Android 4.4 (API 19). Jetpack Compose and current AppCompat and Material versions need Android 5.0 or newer.

## Decision
The tablet app is written in Java with the platform's own views, and its only dependency is OkHttp 3.12, which still supports Android 4.x.

## Consequences
- The app runs on a 2013 tablet.
- The UI is built in code. Icons, tiles, press feedback and the blurred background are drawn by small classes in the app (`Style`, `Glyph`, `BackdropView`, `Images`), because ripples, elevation and vector drawables need Android 5.0.
- Moving to Kotlin and Compose becomes possible if the minimum Android version is raised.
