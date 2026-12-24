# Two of Us: setup

This code has not been compiled or tested yet. Expect to fix a few errors on the first build.

## You need
- A computer with Android Studio (free)
- A Google account for Firebase (free plan)
- Two phones with Android 10 or newer, and a USB cable

## 1. Firebase
1. At console.firebase.google.com, create a project.
2. Add an Android app with the package name `com.twoofus.app`.
3. Download `google-services.json` and put it in the `app` folder.
4. Under Authentication, enable the **Anonymous** sign-in method.
5. Create a Firestore database (production mode).
6. In Firestore > Rules, paste everything from `firestore.rules` and publish. Do not skip this.

## 2. Install
1. Unzip, then open the `TwoOfUs` folder in Android Studio and let it sync.
2. On each phone, turn on Developer options and USB debugging.
3. Plug in the phone and press Run. Repeat for the second phone.

## 3. Connect the two phones
1. One person taps **Create a pairing code**.
2. The other types the code and taps **Connect**.
3. Each person switches on sharing on their own phone and allows location, notifications and usage access.

If usage access is greyed out, open Settings > Apps > Two of Us, tap the menu in the corner, choose **Allow restricted settings**, and try again.

Set the app's battery setting to **Unrestricted** on both phones, or Android may stop the updates.

## Good to know
- Sharing stops after a restart. Open the app and switch it on again.
- App time is sampled every 30 seconds, so totals are approximate. History starts when you first share.
- Uninstalling the app or clearing its data creates a new account, so you would need to pair again.
- Google Play does not accept partner-tracking apps, so this is for your two phones only. Play Protect may warn about it or block it.

## Version 1.3: battery, check-in and SOS
- Install on **both** phones.
- A notification reaches your partner only while their sharing is on. The SOS does not call or text anyone.
- Check that it works: send "I'm okay" from each phone. Singapore emergency numbers are 999 (police) and 995 (ambulance, fire).

## Version 1.4: place alerts
- Install on **both** phones.
- Stand at the place, switch sharing on, type a name under "My places" and save.
- Alerts need both people's sharing to be on. They can be a few minutes late.
