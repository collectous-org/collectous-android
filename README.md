# Collectous for Android

In-app bug reports and feedback for native Android apps (Views and Jetpack Compose).
minSdk 21, no third-party dependencies.

```kotlin
// app/build.gradle.kts
dependencies { implementation("com.collectous:collectous-android:1.0.0") }

// App.kt
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Collectous.init(
            application = this,
            apiKey = "pk_live_xxxxxxxxxxxx",           // the project's PUBLIC key
            invocations = setOf(Invocation.SHAKE, Invocation.FLOATING_BUTTON),
            captureCrashes = true,
        )
    }
}

Collectous.show(ReportType.BUG)
Collectous.identify(id = user.id, email = user.email, name = user.name)
Collectous.setMetadata(mapOf("plan" to "pro"))
Collectous.reset()

cardView.collectousMask()                                   // Views
Text(cardNumber, modifier = Modifier.collectousMask())      // Compose
```

Add the app's `applicationId` to the project's allowed domains in the dashboard.

## Build / publish

```sh
./gradlew :collectous:assembleRelease          # → collectous/build/outputs/aar/
./gradlew :collectous:publishToMavenLocal      # test in another app with mavenLocal()
```

Gradle 8.13 does not run on JDK 25 — build with JDK 17 (`JAVA_HOME=…/temurin-17.jdk/Contents/Home`).

Publishing to Maven Central (signed, released automatically):

```sh
./gradlew :collectous:publishAndReleaseToMavenCentral
```

Credentials live in `~/.gradle/gradle.properties`, never in this repository:
`mavenCentralUsername` / `mavenCentralPassword` (Central Portal user token) and
`signingInMemoryKey` / `signingInMemoryKeyId` / `signingInMemoryKeyPassword` (GPG key
`304624596EA57F6E6D7FD44665C43D967A0EDAA9`, published on keyserver.ubuntu.com and keys.openpgp.org).
Bump the version in `collectous/build.gradle.kts` (`coordinates` and `SDK_VERSION`) — Central never
accepts the same version twice.
