# Blink — Random Video Calling

Android app for one-tap random video chats. Uses **WebRTC** for media and a small **Socket.IO** server for matchmaking + signaling.

## Project layout

```
Blink/
├── app/                 # Kotlin + Jetpack Compose Android client
└── signaling-server/    # Node.js matchmaking server
```

## Quick start

### 1. Start the signaling server

```bash
cd signaling-server
npm install
npm start
```

Server listens on `http://0.0.0.0:3000`.

### 2. Point the app at the server

Default URL in `app/build.gradle.kts`:

| Device | `SIGNALING_URL` |
|--------|-----------------|
| Android emulator | `http://10.0.2.2:3000` (default) |
| Physical phone | `http://YOUR_LAN_IP:3000` |

Example for a phone on Wi‑Fi:

```kotlin
buildConfigField("String", "SIGNALING_URL", "\"http://192.168.1.42:3000\"")
```

### 3. Run the Android app

Open the project in Android Studio and run on **two devices/emulators** (random match needs a second person in the queue).

## Features

- Random 1:1 video matchmaking
- Next / End call
- Mute mic, toggle camera, flip camera
- STUN via Google public servers

## Notes

- Debug build allows cleartext HTTP for local signaling.
- For production, put signaling behind HTTPS/WSS and add TURN servers for restrictive NATs.
- Be respectful: this is a demo without moderation, auth, or reporting.
