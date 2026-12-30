# Published study materials

Open a category and select **Study Materials**. The list loads published items for that category from the admin API. Use **Refresh materials** after publishing or unpublishing. **Open** previews PDFs, images and UTF-8 text in the app.

## Local testing

Start the admin API in the web admin folder:

```powershell
.\.venv\Scripts\python.exe -m uvicorn backend.main:app --host 127.0.0.1 --port 8002
```

For a USB-connected phone or Android emulator, forward the app's loopback port to the PC:

```powershell
adb reverse tcp:8000 tcp:8002
```

Build and run the Android debug app. Its default API address is `http://127.0.0.1:8000`. Publish a material in the admin panel using a matching category, then open that category in the app. Drafts and unpublished files are excluded.

For a deployed HTTPS server, build with `-PmaterialsApiUrl=https://your-api-host`. Release builds require this setting. The server must be configured for its public host and HTTPS before deployment.

`ytds backend/run_admin.ps1` starts the same server, and `ytds backend/run_dev.ps1` starts the student backend and sets both `adb reverse` rules.

# Login and tests

Login, registration, profile, Exam Test, Book Test, Current Affairs, General Knowledge, Science, Reasoning, Hindi and English use the student backend in `ytds backend` (debug default `http://127.0.0.1:8001`; deployed: `-PapiBaseUrl=https://your-api-host`). Publish a file in the matching Admin Panel category; the backend imports it within `ADMIN_SYNC_SECONDS`. See `ytds backend/API_CONTRACT.md`.
