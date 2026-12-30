# Minimal known-good Android project (Kotlin)

Validated stack: AGP 8.5.2 / Kotlin 1.9.24 / Gradle 8.9 / compileSdk 34 / minSdk 24 / JDK 17.
Replace `<pkg>` (e.g. `com.aurel.myapp`), project name and app label.
Layout: sources in `app/src/main/java/<pkg path>/`, resources in `app/src/main/res/`.

## settings.gradle.kts

```kotlin
pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}

rootProject.name = "<Project>"
include(":app")
```

## build.gradle.kts (root)

```kotlin
plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "1.9.24" apply false
}
```

## gradle.properties

```
org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
android.useAndroidX=true
android.nonTransitiveRClass=true
```

## local.properties

```
sdk.dir=D:/IA/Android/sdk
```

## app/build.gradle.kts

```kotlin
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "<pkg>"
    compileSdk = 34

    defaultConfig {
        applicationId = "<pkg>"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
}
```

## app/src/main/AndroidManifest.xml

```xml
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application
        android:allowBackup="true"
        android:icon="@mipmap/ic_launcher"
        android:roundIcon="@mipmap/ic_launcher_round"
        android:label="@string/app_name"
        android:supportsRtl="true"
        android:theme="@style/Theme.App">
        <activity android:name=".MainActivity" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
```

## Theme (values/themes.xml)

```xml
<style name="Theme.App" parent="Theme.Material3.DayNight.NoActionBar" />
```

Generate the launcher PNG fallbacks with `scripts/gen_launcher_icons.py` (needed for minSdk < 26), plus adaptive-icon XMLs in `mipmap-anydpi-v26/` referencing a background color and a foreground vector drawable.
