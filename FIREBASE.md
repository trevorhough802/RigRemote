# Turning on the online features (Firebase)

Google sign-in, cloud backup, and the live leaderboard and globe run on a free Firebase project in
your own Google account. All the code is in the app already; it switches on once the build contains
`app/google-services.json`. Until then the app is fully offline and the Social tab shows sample people.

Everything below fits in Firebase's free Spark plan, and no credit card is needed.

## 1. Create the project (about 5 minutes)

1. Open <https://console.firebase.google.com> and click **Create a project**. Name it `Rig Remote`.
   Turn **Google Analytics off** (the app doesn't use it), then **Create project**.
2. **Google sign-in:** go to **Build → Authentication → Get started → Sign-in method → Google**.
   Turn on **Enable**, choose your email as the support email, then **Save**.
3. **Firestore (backups and leaderboard):** go to **Build → Firestore Database → Create database**.
   Pick a location near you and **Start in production mode**. When it's ready, open the **Rules** tab,
   replace everything with the contents of [`firebase/firestore.rules`](firebase/firestore.rules), and click **Publish**.
4. **Realtime Database (live globe):** go to **Build → Realtime Database → Create database**.
   Pick a location and **Start in locked mode**. Open the **Rules** tab, replace everything with
   [`firebase/database.rules.json`](firebase/database.rules.json), and click **Publish**.
5. **Register the app twice** (the release build and the debug build have different IDs).
   Click the gear icon, then **Project settings → Your apps → Add app → Android**:
   - Package name `app.rigremote`, SHA-1 `FB:E4:EE:D8:A6:D6:D7:56:2B:44:A9:49:C6:06:59:BA:5B:70:6B:2D` → **Register app**. Skip the remaining steps.
   - Add another Android app: package name `app.rigremote.debug`, same SHA-1.

   The SHA-1 belongs to the project's shared signing key (`app/debug.keystore`). Google sign-in
   only works for apps signed with a key registered here.
6. Still in **Project settings**, download **google-services.json**. Download it *after*
   step 2 and step 5, so it includes the sign-in settings and both apps.

## 2. Put the file in the repository

On GitHub, open the repository, go into the **app** folder, then **Add file → Upload files**, drop in
`google-services.json`, and commit to `main`. The automatic build then publishes an app with the
online features on. (Or send the file to Claude and it will do this step.)

`google-services.json` isn't a password. It names your Firebase project, and the security rules from
steps 3–4 decide what anyone can do with it. It's normal to commit it.

## What's stored, and who can see it

| Where | What | Who can read it |
|---|---|---|
| Firestore `backups/{you}` | Your backup (presets, names, cycle log, preferences), gzipped | Only you |
| Firestore `leaderboard/{you}` | Display name and total dab count, while "Include me" is on | Signed-in users |
| Realtime DB `presence/{you}` | In a session yes/no, location rounded to about 25 km. Only while "Show me on the globe" is on and the rig is connected; removed when the app disconnects | Signed-in users |

Turning off "Include me" deletes your leaderboard entry. Hiding a section in Settings → Community
also takes you off it. The GitHub update token is never uploaded.

Dab counts come from your rig, but the app reports them, so a modified app could report a fake
number. That's fine among friends; a public competition would need server-side checks.
