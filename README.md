# RPA Panel - Android keyboard

Your RPA_TPP11MNT.ahk panel as an Android keyboard (tabs, buttons, Points/C, work/pay timer, GO button, auto-GATE).

## Get the APK (GitHub does the build)
1. Create a new GitHub repo, upload everything in this folder (keep `.github/workflows/build.yml`).
2. Open the repo > **Actions** > **Build APK** > wait ~3 min > download artifact **RPA-Panel-apk**.
   (Or push a tag like `v1` and the APK appears under **Releases**.)
   Easier: after the build, open **Releases > Latest build** and download **RPA-Panel.apk** there.
3. Install the APK, open **RPA Panel**, do steps 1-4 on the screen.

## Files
`RPA_Panel.ini` and `RPA_Layout.txt` (same format as on PC) live in the folder shown at the bottom of the app.
Every change in the app is written to the ini/layout right away.

## Updating
Builds are signed with the key in `app/rpa-sign.jks`, so a new APK installs over the old one and keeps your points and settings.
(The very first build after switching to this key needs the old app uninstalled once - export the ini from the app first.)

## Copy settings to / from the PC
In the app: Export / Import RPA_Panel.ini and RPA_Layout.txt (system file picker, e.g. Downloads or Drive).
Importing the ini takes points, C and the last station from it and sets the timer to idle.

## Timer safety
The timer also sets a backup alarm for the end of each period, so if the phone kills the background service the alarm still wakes it, and it re-arms after a reboot. While a timer runs, Android shows its alarm icon in the status bar.
