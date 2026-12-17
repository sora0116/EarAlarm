# EarAlarm

[English](README.md) | 日本語

イヤホンからだけ鳴る、Android 用の目覚まし時計です。

一般的なアラームはイヤホンを挿していてもスピーカーから鳴ります。EarAlarm はアラームをメディア音として再生し、出力先をイヤホンに指定するので、周りの人を起こさずに自分だけ起きられます。鳴っている間だけ音量を上げ、止めると元の音量に戻します。

## 機能

- 複数のアラーム（オンの間は毎日鳴ります）
- アラームごとに設定できる項目
  - 音量（鳴り始めは小さく、15 秒かけて設定値まで上げます）
  - バイブレーション
  - スヌーズ（オフ / 5 / 10 / 15 分）
  - アラーム音（端末のアラーム音、または端末内の音声ファイル）
  - イヤホン未接続時にスピーカーで鳴らすかどうか（オフなら振動のみ）
  - テスト（その設定のまま今すぐ鳴らす）
- 有線・USB・Bluetooth のイヤホンに対応
- 鳴動中にイヤホンが抜けてもスピーカーに切り替わりません（スピーカー設定がオフの場合）
- ロック画面の上に「停止」「スヌーズ」を表示
- 10 分鳴り続けると自動で停止
- 再起動や時刻・タイムゾーン変更の後も予約を復元
- 英語・日本語に対応（端末の言語設定に従うか、アプリ内で選べます）

## 動作環境

Android 9 以上

## インストール

1. [Releases](https://github.com/sora0116/EarAlarm/releases) から `EarAlarm-*.apk` をダウンロードします。
2. 端末で開いてインストールします（「提供元不明のアプリ」の許可を求められます）。

PC から入れる場合:

```sh
adb install -r EarAlarm-1.0.0.apk
```

初回起動時に通知の許可を求められます。必要な許可が足りないときは画面下部に表示され、タップすると設定画面が開きます。

| 許可 | 用途 |
| --- | --- |
| 通知 | 鳴動中の通知と停止・スヌーズボタン |
| 全画面通知 | ロック画面の上に鳴動画面を表示 |
| アラームとリマインダー | 指定時刻ちょうどに鳴らす |

## 使い方

- **＋ 追加**: 時刻を選んでアラームを追加
- **時刻をタップ**: 時刻を変更
- **スイッチ**: オン / オフ
- **▾**: そのアラームの設定パネルを開く（音量・振動・スヌーズ・アラーム音・スピーカー設定・テスト・削除）
- **言語**: 端末の設定 / English / 日本語 から選ぶ（Android 13 以降は端末の「アプリの言語」設定と連動）

## 注意

- 振動もスピーカー設定もオフにしたアラームは、イヤホン未接続時に音も振動も出ません。
- EU 向けなど一部の端末では、イヤホンで大きな音量にすると警告が出る機能があり、アプリからはその上限を超えて音量を上げられないことがあります。
- 「サイレントモード」でメディア音を消す設定にしていると鳴りません。

## ビルド

Docker だけでビルドできます（JDK 17 / Android SDK 35 / Gradle 8.9 入りのイメージを作ります）。

```sh
docker build -t earalarm-build docker
```

署名キーを用意します（初回のみ）。

```sh
docker run --rm -v "$PWD:/project" earalarm-build \
  keytool -genkeypair -keystore /project/signing.keystore -storepass android -keypass android \
  -alias earalarm -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=EarAlarm"
```

APK をビルドします。

```sh
docker run --rm -v "$PWD:/project" -v earalarm-gradle:/root/.gradle earalarm-build \
  gradle --no-daemon assembleRelease
```

`app/build/outputs/apk/release/app-release.apk` ができます。Android Studio でプロジェクトを開いてビルドすることもできます。

### 署名キーについて

`signing.keystore` は Git に含めていません。Android は署名の異なる APK での上書き更新を拒否するので、キーを作り直すと、インストール済みのアプリを一度アンインストールしないと更新できなくなります。自分でビルドした APK は Releases の APK とは署名が異なります。

## 構成

| ファイル | 役割 |
| --- | --- |
| `MainActivity.kt` | アラーム一覧と設定パネル |
| `RingActivity.kt` | 鳴動画面（停止・スヌーズ） |
| `AlarmService.kt` | 鳴動。イヤホンへの出力指定、音量の上げ下げ、振動 |
| `Scheduler.kt` | `AlarmManager.setAlarmClock` による予約・スヌーズ |
| `AlarmReceiver.kt` | 予約時刻に鳴動サービスを起動し、翌日分を予約 |
| `BootReceiver.kt` | 再起動・時刻変更後に予約を復元 |
| `Prefs.kt` | アラームと設定の保存 |
