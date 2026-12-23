# Published materials integration

Open a category, choose **Study Materials**, and tap **Refresh materials** after publishing or unpublishing a file in the admin web. **Open** previews PDFs, supported images, and UTF-8 text inside the app. Drafts are unavailable from the student API.

## Test on a USB-connected Android phone

Start the admin project's Python API on the PC at `127.0.0.1:8000`. Run these commands with Android platform-tools available:

```powershell
adb -d reverse tcp:8000 tcp:8000
.\gradlew.bat :app:assembleDebug -PmaterialsTestInstall=true
adb -d install -r app\build\outputs\apk\debug\app-debug.apk
```

Open **YTDS Materials Test** on the phone. This debug option adds the `.materialstest` app ID suffix so the regular YTDS installation can stay in place. The debug build uses the forwarded loopback API by default.

Release builds have no default materials URL. For an HTTPS deployment, set `-PmaterialsApiUrl=https://your-api-host` when building. The service must publish the same `/api/materials` routes. Use the original Android SDK and Gradle toolchain declared by the project.
