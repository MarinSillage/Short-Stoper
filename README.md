<div align="center">

<img src=".github/assets/logo.svg" width="128" alt="Short-Stoper logo" />

# Short-Stoper

**Keep your apps. Lose the doomscroll.**

Short-Stoper is a free Android app that instantly closes YouTube Shorts, Instagram Reels, Facebook Reels, TikTok and Snapchat Spotlight, so you can still use the rest of each app.

**English** · [Français](README.fr.md)

[![Latest release](https://img.shields.io/github/v/release/MarinSillage/Short-Stoper?style=flat-square&color=8B5CF6&label=release)](https://github.com/MarinSillage/Short-Stoper/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/MarinSillage/Short-Stoper/total?style=flat-square&color=22D3EE)](https://github.com/MarinSillage/Short-Stoper/releases)
[![Android 7.0+](https://img.shields.io/badge/Android-7.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white)](#-quick-start)
[![Kotlin](https://img.shields.io/badge/Kotlin-100%25-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](app/src/main/java/com/shortstoper/app)
[![No internet permission](https://img.shields.io/badge/internet_permission-none-34D399?style=flat-square)](#-privacy)
[![License: MIT](https://img.shields.io/badge/license-MIT-B8B4C9?style=flat-square)](LICENSE)
[![Stars](https://img.shields.io/github/stars/MarinSillage/Short-Stoper?style=flat-square&color=FACC15)](https://github.com/MarinSillage/Short-Stoper/stargazers)

<br />

<a href="https://github.com/MarinSillage/Short-Stoper/releases/latest/download/Short-Stoper.apk">
  <img src="https://img.shields.io/badge/Download_the_APK-8B5CF6?style=for-the-badge&logo=android&logoColor=white" alt="Download the APK" height="44" />
</a>

<br /><br />

<a href="https://marinsillage.github.io/Short-Stoper/"><img src=".github/assets/demo.gif" width="320" alt="Demo: Short-Stoper closes YouTube Shorts, Instagram Reels and Snapchat Spotlight as soon as they open" /></a>

<sub><a href="https://marinsillage.github.io/Short-Stoper/">Full demo and installation guide on the website →</a></sub>

</div>

---

## 🤔 Why?

Short-form feeds are built to keep you scrolling. Deleting YouTube or Instagram also means losing tutorials, messages and friends. **Short-Stoper removes only the infinite feed** and leaves everything else working.

| | Short-Stoper | App timers (Digital Wellbeing…) | Uninstalling the app |
|---|:---:|:---:|:---:|
| Blocks only Shorts / Reels / TikTok / Spotlight | ✅ | ❌ blocks the whole app | ❌ blocks the whole app |
| Keeps regular videos, DMs and stories | ✅ | ⏳ until the timer runs out | ❌ |
| Works instantly, no time budget to burn | ✅ | ❌ | ✅ |
| Instagram and TikTok open straight on your messages | ✅ | ❌ | ❌ |
| 100% offline, no account, no ads | ✅ | ✅ | ✅ |
| Free and open source | ✅ | ❌ | — |

## ✨ Features

- 🛑 **Instant blocking**: YouTube Shorts, Instagram Reels (and the Explore grid), Facebook Reels, TikTok videos and Snapchat Spotlight close as soon as they open.
- 💬 **TikTok goes straight to Messages**: the video feed switches to your inbox, so chats and your profile stay usable.
- 💬 **Instagram goes straight to Messages**: the Home feed opens your DMs instead.
- 🔒 **Private by design**: the app has no internet permission. Nothing is stored and nothing leaves your phone.
- 🔔 **Self-monitoring**: if Android disables a required permission (after an update or a phone cleaner), you get a notification to fix it in one tap.
- 🔁 **Starts on boot**: protection resumes automatically after a restart.
- 🪶 **Lightweight**: native Kotlin, no third-party UI library, minified release build.

## 🚀 Quick start

1. **[Download the latest APK](https://github.com/MarinSillage/Short-Stoper/releases/latest)** and install it.
2. Open **Settings › Apps › Short-Stoper › ⋮ › Allow restricted settings**.
3. Open Short-Stoper and turn on the **Accessibility service**.
4. Set **Battery** to **Unrestricted** so Android doesn't kill the blocker in the background.

That's it. Open a Short to see it close.

<details>
<summary><b>Why is "Allow restricted settings" needed?</b></summary>

<br />

Android 13+ hides the accessibility toggle for apps installed outside the Play Store. That's a safety feature, not an error. Step 2 unlocks it for Short-Stoper only. If you don't see the ⋮ menu, open the Accessibility toggle once first; the menu appears afterwards.

</details>

<details>
<summary><b>The blocker stops working after a while</b></summary>

<br />

This is almost always battery optimization. Set **Settings › Apps › Short-Stoper › Battery** to **Unrestricted**. On Xiaomi, Huawei, Oppo and similar phones, also enable **Auto-start** (the app has a button for it). Short-Stoper sends a notification whenever one of these settings is turned off again.

</details>

## ⚙️ How it works

```mermaid
flowchart LR
    A[Screen changes in<br/>YouTube / Instagram / Facebook<br/>TikTok / Snapchat] --> B{Short-form<br/>screen detected?}
    B -- No --> C[Do nothing]
    B -- Yes --> D[Press Back]
    D --> E{Still on the feed?}
    E -- Yes, after 3 tries --> F[Go to Home screen]
    E -- No --> G[✅ You're back where you were]
```

Short-Stoper uses Android's **accessibility service** to read the *structure* of the screen (UI identifiers, element types, selected tab), not its content. Each app has its own detector:

| App | What gets blocked | Detector |
|---|---|---|
| YouTube | Shorts player | [`YouTubeShortsDetector.kt`](app/src/main/java/com/shortstoper/app/detection/YouTubeShortsDetector.kt) |
| Instagram | Reels tab · full-screen Reels · Explore grid · Home feed → Messages | [`InstagramReelsDetector.kt`](app/src/main/java/com/shortstoper/app/detection/InstagramReelsDetector.kt) |
| Snapchat | Spotlight · public Discover videos | [`SnapchatSpotlightDetector.kt`](app/src/main/java/com/shortstoper/app/detection/SnapchatSpotlightDetector.kt) |
| TikTok | For You / Following / Friends feeds · any video → Messages | [`TikTokDetector.kt`](app/src/main/java/com/shortstoper/app/detection/TikTokDetector.kt) |
| Facebook | Reels tab · fullscreen Reels | [`FacebookReelsDetector.kt`](app/src/main/java/com/shortstoper/app/detection/FacebookReelsDetector.kt) |

<details>
<summary><b>Instagram: what exactly happens on the Home tab?</b></summary>

<br />

As soon as the Instagram Home feed is displayed (at launch or when you tap Home), Short-Stoper opens **Messages**. It retries as long as the feed stays on screen, even while you scroll. If Instagram ignores accessibility clicks, it sends a direct tap on the Messages tab. Only the Home and Messages navigation tabs are checked; message contents are never read. Full-screen Reels stay blocked.

</details>

## 🔒 Privacy

- **No `INTERNET` permission** in the [manifest](app/src/main/AndroidManifest.xml): the app physically can't send data anywhere.
- No account, no analytics, no ads.
- Screen information is processed in real time, on the device, and never saved.
- The whole source code is here, so you can check it yourself.

## 🛠️ Build from source

```bash
git clone https://github.com/MarinSillage/Short-Stoper.git
cd Short-Stoper
./gradlew assembleDebug   # APK in app/build/outputs/apk/debug/
```

Requires JDK 17 and the Android SDK (or just open the folder in Android Studio).

## 🤝 Contributing

Shorts, Reels, TikTok and Spotlight change their layout regularly, and a detector can break after an app update. Help is welcome:

- 🐛 **Something isn't blocked anymore?** [Open an issue](https://github.com/MarinSillage/Short-Stoper/issues/new) with the app, its version and your phone model.
- 💡 **Want another app supported** (Pinterest, Twitch clips, LinkedIn videos…)? Open an issue to discuss it.
- 🔧 **Pull requests** are welcome: each app has its own small detector in [`detection/`](app/src/main/java/com/shortstoper/app/detection).

If Short-Stoper gave you some time back, **a ⭐ helps other people find it.**

## 📄 License

[MIT](LICENSE): free to use, modify and share.

## 📈 Star history

<a href="https://star-history.com/#MarinSillage/Short-Stoper&Date">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=MarinSillage/Short-Stoper&type=Date&theme=dark" />
    <source media="(prefers-color-scheme: light)" srcset="https://api.star-history.com/svg?repos=MarinSillage/Short-Stoper&type=Date" />
    <img src="https://api.star-history.com/svg?repos=MarinSillage/Short-Stoper&type=Date" alt="Star history chart" width="600" />
  </picture>
</a>
