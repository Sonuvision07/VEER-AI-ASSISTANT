package app.shilex.android.coding

/** Pure parts of "Jarvis writes small apps": names, the template files, prompts and reading Gemini's and the build's answers. */
object CodeRules {
    const val MAX_CODE = 60_000
    const val WORKFLOW_PATH = ".github/workflows/build-app.yml"

    /** "My Notes App" → "mynotesapp". Null when nothing usable is left. */
    fun slug(name: String): String? {
        val s = name.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }.take(20)
        return s.takeIf { it.isNotEmpty() && it[0] in 'a'..'z' }
    }

    fun packageName(slug: String) = "app.jarvis.$slug"

    fun label(name: String): String = name.trim().replace(Regex("[<>&\"']"), "").take(30).ifEmpty { "My App" }

    /** The code from Gemini's answer: a fenced kotlin block, or the whole text when it is plain code. */
    fun extractKotlin(answer: String): String? {
        val fence = Regex("```(?:kotlin|kt)?\\s*\\n(.*?)```", RegexOption.DOT_MATCHES_ALL).find(answer)
        val code = (fence?.groupValues?.get(1) ?: answer).trim()
        return code.takeIf { "class MainActivity" in it }
    }

    private val BANNED = listOf("Runtime.getRuntime", "ProcessBuilder", "DexClassLoader", "PathClassLoader", "System.exit")

    /** Why [code] can't be used, or null when it looks fine. */
    fun problem(code: String, pkg: String): String? = when {
        code.length > MAX_CODE -> "The code is too long."
        !Regex("^\\s*package\\s+${Regex.escape(pkg)}\\s*$", RegexOption.MULTILINE).containsMatchIn(code) -> "The package line must be: package $pkg"
        "class MainActivity" !in code -> "There is no MainActivity."
        BANNED.any { it in code } -> "The code uses something that isn't allowed."
        else -> null
    }

    fun templateFiles(slug: String, label: String): Map<String, String> = mapOf(
        "apps/$slug/settings.gradle.kts" to """
            pluginManagement {
                repositories { google(); mavenCentral(); gradlePluginPortal() }
            }
            dependencyResolutionManagement {
                repositories { google(); mavenCentral() }
            }
            rootProject.name = "$slug"
        """.trimIndent() + "\n",
        "apps/$slug/build.gradle.kts" to """
            plugins {
                id("com.android.application") version "8.13.2"
                id("org.jetbrains.kotlin.android") version "2.2.21"
            }

            android {
                namespace = "${packageName(slug)}"
                compileSdk = 36
                defaultConfig {
                    applicationId = "${packageName(slug)}"
                    minSdk = 26
                    targetSdk = 36
                    versionCode = 1
                    versionName = "1.0"
                }
                compileOptions {
                    sourceCompatibility = JavaVersion.VERSION_17
                    targetCompatibility = JavaVersion.VERSION_17
                }
            }

            kotlin {
                compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
            }

            dependencies {
                implementation("androidx.core:core-ktx:1.15.0")
            }
        """.trimIndent() + "\n",
        "apps/$slug/src/main/AndroidManifest.xml" to """
            <?xml version="1.0" encoding="utf-8"?>
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <uses-permission android:name="android.permission.INTERNET" />
                <application
                    android:label="$label"
                    android:theme="@android:style/Theme.Material.Light.NoActionBar">
                    <activity android:name=".MainActivity" android:exported="true">
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                    </activity>
                </application>
            </manifest>
        """.trimIndent() + "\n",
    )

    fun sourcePath(slug: String) = "apps/$slug/src/main/java/app/jarvis/$slug/MainActivity.kt"

    val WORKFLOW = """
        name: Build app
        run-name: Build ${'$'}{{ inputs.project }}

        on:
          workflow_dispatch:
            inputs:
              project:
                description: App folder name under apps/
                required: true

        permissions:
          contents: write

        jobs:
          build:
            runs-on: ubuntu-latest
            timeout-minutes: 30
            env:
              PROJECT: ${'$'}{{ inputs.project }}
              GH_TOKEN: ${'$'}{{ github.token }}
            steps:
              - name: Check the folder name
                run: |
                  echo "${'$'}PROJECT" | grep -Eq '^[a-z][a-z0-9]{0,19}${'$'}'
              - uses: actions/checkout@v4
              - uses: actions/setup-java@v4
                with:
                  distribution: temurin
                  java-version: "17"
              - uses: gradle/actions/setup-gradle@v4
                with:
                  gradle-version: "8.14.3"
              - name: Install Android platform
                run: |
                  yes | "${'$'}ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --licenses > /dev/null || true
                  "${'$'}ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" "platforms;android-36"
              - name: Build the APK
                working-directory: apps/${'$'}{{ inputs.project }}
                run: gradle --no-daemon assembleDebug
              - name: Publish the APK
                run: |
                  APK=${'$'}(ls "apps/${'$'}PROJECT/build/outputs/apk/debug/"*.apk | head -n 1)
                  cp "${'$'}APK" "${'$'}PROJECT.apk"
                  gh release create "${'$'}PROJECT-v${'$'}{{ github.run_number }}" "${'$'}PROJECT.apk" \
                    --repo "${'$'}GITHUB_REPOSITORY" --title "${'$'}PROJECT build ${'$'}{{ github.run_number }}" \
                    --notes "Built by Jarvis. Open this page on your phone and tap the APK to install."
    """.trimIndent() + "\n"

    fun creationPrompt(idea: String, pkg: String): String =
        "Write a small Android app as ONE Kotlin file, MainActivity.kt.\n" +
            "App idea: $idea\n" +
            "Rules: first line must be exactly `package $pkg`. One class MainActivity : android.app.Activity (not AppCompat, not Compose). " +
            "Build the whole screen in code with android.widget views; no XML layouts, no resources, no third-party libraries. " +
            "Only use Android SDK and Kotlin standard library. Keep state in SharedPreferences if it must be saved. " +
            "Make it clean, large touch targets, readable text. Output only the Kotlin file in one ```kotlin block."

    fun changePrompt(current: String, request: String, errors: List<String>, pkg: String): String =
        "Here is an Android app, one Kotlin file (MainActivity.kt):\n```kotlin\n$current\n```\n" +
            "Change request: $request\n" +
            (if (errors.isNotEmpty()) "The last build failed with these compiler errors; fix them:\n" + errors.joinToString("\n") + "\n" else "") +
            "Keep `package $pkg` as the first line, one class MainActivity : android.app.Activity, views built in code, no libraries. " +
            "Output the complete new Kotlin file in one ```kotlin block."

    /** Compiler errors from a build log, shortened and de-duplicated. */
    fun buildErrors(log: String): List<String> =
        log.lineSequence().map { it.substringAfter("Z ", it).trim() }
            .filter { it.startsWith("e: ") }
            .map { it.replace(Regex("file:///\\S*/"), "") }
            .distinct().take(8).toList()
}
