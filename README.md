# rSHELL v1.0 — Command App
Made by JerronTech. Shell command runner over Shizuku with a simple mobile UI.

## Build the APK (GitHub Actions)
1. Create a new GitHub repo, upload ALL files from this folder.
2. On GitHub: Add file -> Create new file. In the name box type `.github/workflows/build.yml` (typing the slashes makes the folders), paste the contents of `build.yml` from this zip, and commit.
3. Open the Actions tab -> "Build rSHELL APK" -> Run workflow.
4. When it finishes, download the artifact `rSHELL-v1.0-apk`, unzip, install the APK.

## Use
1. Install Shizuku and start it (Wireless debugging or root).
2. Open rSHELL, tap the status line, grant permission.
3. Run commands. Tabs: Shell, Presets, Recent, Saved, Apps, Session.

## Root / Reboot rules
- Root: if Shizuku runs as root, commands run as root. If it runs as adb shell and a command needs root, rSHELL wraps it with `su -c` (needs a rooted phone). rSHELL cannot root a phone by itself.
- Reboot: commands flagged/detected as needing boot (example: deviceLevelList) ask to reboot after success. Normal commands never reboot.
