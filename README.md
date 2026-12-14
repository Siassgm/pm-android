# Project Manager (Android)

Open this folder in Android Studio (recent stable). If Studio asks, let it create the Gradle wrapper and run
the upgrade assistant: the plugin versions in build.gradle.kts are a starting point, not a requirement.

- `planner/`  pure Kotlin module (spec v0.1), tested separately in pm-planner.zip
- `app/data`  Room entities, DAOs, mappers, and `Repository` (the engine service)
- `app/ui`    Eligible tab (with a Completed section you can untick) and Projects tab (tree, add subtask, delete)

First run: add two or three tasks, tick one, restart the app (data should persist).
Not yet written: Room instrumented tests, timeline, weekly editor, widget, notifications.
