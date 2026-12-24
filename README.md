# YTDS-EDU-TECH
YTDS EDU TECH is an Android learning app for practice tests, study materials, previous questions and progress tracking. It is built with Kotlin and Jetpack Compose.

# App features
Splash, welcome, login, register and forgot password screens
Home screen with search, sliding banner and popular categories
Categories such as Test Pass, Exam Test, Book Test, Current Affairs and NCERT Test
Lessons, practice quiz, study materials, previous questions and progress for each category
Downloads, profile, settings, notifications and help screens

This version uses sample content stored in the app. Progress is kept only while the app is running. A backend and admin panel are planned.

Additional modules

These two files are not yet connected to the Android app.

Daily progress (daily_progress.py)

Tracks questions answered, accuracy and day streak. It uses only the Python standard library (the card window needs Tkinter).

bash
python daily_progress.py
python
from daily_progress import DailyProgress

progress = DailyProgress()
progress.record_answer(is_correct=True)
print(progress.summary())

Questions and accuracy reset each day. The streak counts consecutive days of practice. Data is saved in daily_progress.json.

Book scanner (book-scanner.js)

An ISBN barcode scanner for web frontends. The camera needs HTTPS or localhost.

html
<script src="book-scanner.js"></script>
<script>
  BookScanner.init({
    onFound: (book) => console.log(book.isbn, book.title)
  });
</script>
<button data-scan-book>Scan book</button>

Without an apiBaseUrl, book details are looked up on Open Library.

Project structure
YTDSEDUTECH/
├── app/                  Android app source
├── gradle/               Gradle wrapper and version catalog
├── book-scanner.js       Web barcode scanner
├── daily_progress.py     Daily progress tracker
├── build.gradle.kts
└── settings.gradle.kts
Run the Android app
Clone the repository.
Open the YTDSEDUTECH folder in Android Studio.
Wait for Gradle sync to finish.
Select an emulator or phone (Android 7.0 or later) and click Run.
Source code

Click a file name to see its code.

--daily_progress.py(https://github.com/BireenaInfotech/YTDS-EDU-TECH/blob/Froentend/daily_progress.py)

--book-scanner.js(https://github.com/BireenaInfotech/YTDS-EDU-TECH/blob/Froentend/book-scanner.js)

--app/src/main/java/com/ytdsedutech/app/MainActivity.kt()

--app/src/main/java/com/ytdsedutech/app/ui/theme/Color.kt

--app/src/main/java/com/ytdsedutech/app/ui/theme/Theme.kt

--app/src/main/java/com/ytdsedutech/app/ui/theme/Type.kt

--app/src/main/AndroidManifest.xml

--app/build.gradle.kts(https://github.com/BireenaInfotech/YTDS-EDU-TECH/blob/Froentend/gradlew)

--build.gradle.kts

--settings.gradle.kts

--gradle/libs.versions.toml
