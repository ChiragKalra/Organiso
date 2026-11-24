# Organiso 1.2 (1016): fix for the SMS declaration rejection

## Why 1013 was rejected

Google rejected the update with "Unable to verify core functionality of app" for the
Default SMS handler use case. Testing the Play-generated 1013 APK on a clean Android 16
emulator, set as the default SMS app, showed that a reviewer could not send an SMS:

- **Sending crashed.** `com.klinkerapps:android-smsmms:5.2.5` creates PendingIntents
  without `FLAG_IMMUTABLE`/`FLAG_MUTABLE`. Targeting Android 12+ makes that an
  `IllegalArgumentException` on the sender thread. The app's uncaught-exception handler
  only logs it, so every message stayed at "QUEUED" with no visible error.
- **The keyboard covered the message box.** The app draws edge-to-edge, and its inset
  handling ignored the IME. Opening the keyboard hid the composer, the Send button and
  the conversation.
- **Incoming SMS were not saved to the system SMS store on Android 16.** 1014 fixed this,
  but that build was never uploaded.

1015 still had the first two problems.

## What 1016 changes

- `buildSrc/.../PendingIntentFlagsFactory.java`: an AGP bytecode instrumentation step.
  It redirects the library's `PendingIntent.getBroadcast/getService/getActivity` calls
  to `core/.../sms/SafePendingIntent.kt`, which adds `FLAG_IMMUTABLE` when no
  mutability flag is given. This covers SMS send, delivery reports, MMS send and MMS
  download. `buildSrc/build.gradle` must keep the same AGP and Kotlin plugin versions as
  the root `build.gradle`.
- `BaseActivity`: the bottom padding now includes the IME inset, and the Conversation
  and New Conversation screens use `adjustResize`.
- `StartActivity`: declining the default-SMS prompt now shows a dialog with **Try again**,
  **Settings** (Default apps) and **Exit**. Previously the app requested SMS permissions
  directly as a non-default app and closed if any were denied. A denied contacts
  permission gets the same treatment.
- `versionCode` 1016. `versionName` stays 1.2.

Verified on a clean Android 16 emulator using the 1016 release build:

- Onboarding as the default SMS app works.
- A received SMS is saved to `content://sms` and shows a notification.
- Replies and new conversations reach SENT, then DELIVERED, and are stored as type 2.
- The composer stays above the keyboard.
- No crashes are logged.
- Unit tests pass.
- Declining the prompt shows the dialog, and Try again, Settings and Exit all work.

On a OnePlus Nord 6 (Android 16, Airtel):

- An SMS was sent and delivered.
- MMS reached Android's MMS service without a crash and showed "Failed, tap to retry"
  when the network failed. The Airtel MMS connection (APN airtelmms.com) never left
  CONNECTING, so end-to-end MMS delivery is unconfirmed.

## 1017: telephony made optional

Play Console refused to send 1016 for review: "Required hardware feature declarations are
restricting your app's availability", because of `android.hardware.telephony`. The
manifest declared it `required="true"`. 1017 changes that to `required="false"`.

Devices without SMS can now install the app. On them, `StartActivity` checks whether the
SMS role is available and, if not, explains that the device can't send or receive SMS,
with Exit, instead of repeating the default-SMS prompt. The dual-SIM lookup in the same
activity no longer assumes a `SubscriptionManager` exists.

A regression run of 1017 on the Android 16 emulator passed setup, receiving, sending to
DELIVERED, and the system SMS store, with no crashes. The demo video was recorded on 1016;
the SMS flows it shows are unchanged in 1017.

## Upload

The production release uses
`app/build/outputs/bundle/release/organiso-1.2-1017-play.aab` (versionCode 1017), replacing
1016, which was uploaded but never sent for review. It is signed with the upload key; the
SHA-256 matches `upload_cert.der`.

After a rejection, Play will not send API commits for review automatically. Commit
the edit with `changesNotSentForReview=true`, then press **Send for review** in
Publishing overview.

## SMS and Call Log permissions declaration

In App content > Sensitive app permissions > SMS and Call Log, keep **Default SMS handler**
as the core functionality. Add the review instructions and the video link.

Suggested description:

> Organiso is a full replacement SMS app that organises messages into categories
> (Priority, Personal, Transactions, Promotions) on the device. As the default SMS
> handler it receives, stores, displays and notifies for incoming SMS and MMS. It also
> sends SMS and MMS from conversations, new conversations and notification replies, and
> saves drafts. It lets users delete messages and schedule messages.

Suggested review instructions:

> No account or login is needed.
> 1. Install and open Organiso. The system dialog asks to make Organiso the default
>    SMS app. Select Organiso and tap "Set as default".
> 2. Tick the two boxes (privacy policy, terms) and tap CONTINUE. Existing SMS are
>    imported and sorted.
> 3. The bottom bar switches between the Priority, Personal and Transactions categories.
>    Messages from numbers that are not saved contacts usually appear under
>    Transactions; Promotions and Spam are under the ⋮ menu.
> 4. Send an SMS to the test device. Organiso shows a notification and adds it to a
>    conversation.
> 5. Open the conversation, type a reply and tap the send arrow. The message shows
>    SENT, then DELIVERED.
> 6. Tap the + button to start a new conversation with any number and send a message.
> A video of these steps on Android 16 is linked below.

Demonstration video:
`~/Downloads/Organiso-Play-SMS-Demo-1016/Organiso-Default-SMS-Handler-Demo-1016.mp4`
(145.9 s). It uses synthetic messages on a freshly wiped emulator. It is hosted on
YouTube at https://www.youtube.com/watch?v=ZeQMW0xJgCU (also https://youtube.com/shorts/ZeQMW0xJgCU).
YouTube's oEmbed endpoint returns it without signing in.

The Foreground service declaration and video from 1015 are unchanged. 1016 does not
alter either foreground service.

## Release notes

```text
<en-GB>
- Fixed sending messages on Android 12 and newer.
- The message box now stays above the keyboard.
- Received messages are saved correctly on Android 16.
- Improved compatibility and screen layouts on Android 16.
- Fixed confirmation-dialog readability in light and dark mode.
- Added optional SMS backups to your device and Google Drive, with daily, weekly and monthly schedules.
</en-GB>
```
