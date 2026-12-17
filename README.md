# EarAlarm

English | [日本語](README_JA.md)

An Android alarm clock that rings only through your earphones.

Most alarm apps play through the speaker even when earphones are plugged in. EarAlarm plays the alarm as media audio and routes it to your earphones, so you can wake up without waking anyone else. It raises the volume only while the alarm is ringing and restores it when you stop the alarm.

## Features

- Multiple alarms (each repeats every day while it is on)
- Per-alarm settings:
  - Volume (starts low and rises to the set level over 15 seconds)
  - Vibration
  - Snooze (off / 5 / 10 / 15 minutes)
  - Alarm sound (the device's alarm sound, or any audio file on the device)
  - Whether to ring through the speaker when no earphones are connected (if off, it only vibrates)
  - Test (rings right now with that alarm's settings)
- Works with wired, USB and Bluetooth earphones
- Does not switch to the speaker if the earphones are unplugged while ringing (unless the speaker setting is on)
- Stop and snooze screen shown over the lock screen
- Stops automatically after ringing for 10 minutes
- Alarms are restored after a reboot or a change of time or time zone
- English and Japanese (follows the device language, or choose one in the app)

## Requirements

Android 9 or later

## Install

1. Download `EarAlarm-*.apk` from [Releases](https://github.com/sora0116/EarAlarm/releases).
2. Open it on your device and install it (you will be asked to allow installs from unknown sources).

To install from a PC:

```sh
adb install -r EarAlarm-1.0.0.apk
```

On first launch the app asks for notification permission. If a required permission is missing, a message appears at the bottom of the screen; tap it to open the matching settings page.

| Permission | Used for |
| --- | --- |
| Notifications | The ringing notification and its stop and snooze buttons |
| Full-screen notifications | Showing the ringing screen over the lock screen |
| Alarms & reminders | Ringing at the exact time |

## Usage

- **+ Add**: pick a time to add an alarm
- **Tap the time**: change it
- **Switch**: turn the alarm on or off
- **▾**: open that alarm's settings (volume, vibration, snooze, sound, speaker fallback, test, delete)
- **Language**: choose System default, English or 日本語 (on Android 13 or later this is the same setting as the system's per-app language)

## Notes

- An alarm with both vibration and the speaker setting turned off makes no sound and no vibration when no earphones are connected.
- Some devices (for example those sold in the EU) warn when earphone volume is set high, and apps may not be able to raise the volume above that limit.
- If Do Not Disturb is set to mute media, the alarm will not be heard.

## Build

Only Docker is needed. First build an image with JDK 17, Android SDK 35 and Gradle 8.9:

```sh
docker build -t earalarm-build docker
```

Create a signing key (first time only):

```sh
docker run --rm -v "$PWD:/project" earalarm-build \
  keytool -genkeypair -keystore /project/signing.keystore -storepass android -keypass android \
  -alias earalarm -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=EarAlarm"
```

Build the APK:

```sh
docker run --rm -v "$PWD:/project" -v earalarm-gradle:/root/.gradle earalarm-build \
  gradle --no-daemon assembleRelease
```

The APK is written to `app/build/outputs/apk/release/app-release.apk`. You can also open the project in Android Studio and build it there.

### About the signing key

`signing.keystore` is not in Git. Android refuses to update an app with an APK signed by a different key, so if you create a new key you must uninstall the installed app before you can update it. An APK you build yourself is signed differently from the one on Releases.

## Project layout

| File | Role |
| --- | --- |
| `MainActivity.kt` | Alarm list and settings panels |
| `RingActivity.kt` | Ringing screen (stop and snooze) |
| `AlarmService.kt` | Ringing: routes audio to the earphones, raises and restores the volume, vibrates |
| `Scheduler.kt` | Schedules alarms and snoozes with `AlarmManager.setAlarmClock` |
| `AlarmReceiver.kt` | Starts the ringing service at the alarm time and schedules the next day |
| `BootReceiver.kt` | Restores alarms after a reboot or a time change |
| `Prefs.kt` | Stores alarms and their settings |
