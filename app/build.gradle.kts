import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import com.android.build.api.variant.ApplicationVariant

plugins {
    id("com.android.application")
    kotlin("plugin.serialization") version "2.4.0"
    kotlin("plugin.compose") version "2.4.0"
}

/**
 * The swipe harness, used by both the JVM replay and the on-device measurement — the point of the
 * on-device run being that it is the same harness, not a second implementation of it. Only the
 * zstd batch reader stays JVM-only, since zstd-jni ships desktop native libraries.
 *
 * Registered with the Android source sets *and* the Kotlin ones: since Kotlin 2.x the Kotlin
 * compilation no longer inherits extra `java` source dirs added to an Android source set, so the
 * Android registration alone compiles none of this.
 */
val SHARED_TEST_SRC = "src/sharedTest/java"

/**
 * The `versionCode`, taken from when the commit was made rather than typed in.
 *
 * It has to rise with every build that goes out. Five releases in a row shipped `4301` because
 * nothing bumped it, and both Android and Obtainium then read the new APK as the version already
 * installed -- no update offered, and the only visible symptom is that nothing happens.
 *
 * It used to count commits since the anchor, which rises along one line of history but not across
 * two. Branches cut from the same base produce the same count, and a branch with fewer commits
 * produces a lower number than an older branch with more -- on 2026-12-16,
 * `fix/backup-excludes-personal-data` was 39 minutes newer than `docs/strip-personal-paths` and
 * numbered 4324 against 4325, so Android refused to install the newer one over the older. Working
 * on two branches at once meant uninstalling between them, and uninstalling takes the keyboard's
 * settings, snippets and learned dictionaries with it.
 *
 * Minutes since the anchor commit's own timestamp order the same way the work did, whichever
 * branch it happened on. Two builds minutes apart differ; the same commit built twice does not,
 * which keeps a build reproducible. At 1440 a day it reaches 52 million in a century, against
 * Android's ceiling of 2 100 000 000.
 *
 * The timestamp read is the *committer* date, so a rebase, an amend or a cherry-pick produces a
 * new number for what is genuinely a new commit, and a merge -- whose committer date is the
 * moment of the merge -- always outnumbers both sides.
 *
 * **The anchor's timestamp is a constant here, not a lookup.** That is deliberate: `git log -1`
 * reads HEAD, which a depth-1 clone has, so a shallow CI checkout now numbers itself correctly
 * where counting commits could not see the anchor at all. Only a tree with no git -- a source
 * tarball, or no `git` on PATH -- falls back, and it falls back to the floor, which is below
 * anything already installed. That is a throwaway artifact that cannot be installed over a real
 * build, not a bad release: releases are cut locally.
 */
/**
 * Which ABIs the native decoder is built and packaged for.
 *
 * The phone this fork exists for is arm64, and so is every Android device sold for years; the
 * other three are 1.3 MB of the APK that it can never load. Phase 0 measured all four at
 * 1 722 205 B, of which 1 282 548 B is the three that go unused here.
 *
 * `-PallAbis` puts them back, for CI artifacts and for an emulator, which is usually x86_64.
 */
val ALL_ABIS = listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
val buildsEveryAbi = providers.gradleProperty("allAbis").isPresent

/**
 * The dictionaries the `optimized` APK keeps.
 *
 * Eighteen are bundled and they are two thirds of the APK -- 14 968 417 B compressed at phase 0,
 * of which 12 233 225 B is the sixteen below. This build is installed on one phone, which types
 * Czech and English; its Czech dictionary is imported rather than bundled, so the two English ones
 * are the whole of what the assets need to carry.
 *
 * Nothing is deleted: the files stay in `assets/`, every other variant still ships all eighteen,
 * and keeping one again is a line here rather than a `git revert`. The list of what to drop is
 * read from the asset directory so that a dictionary added upstream is excluded by default rather
 * than silently shipped.
 */
val KEPT_DICTIONARIES = setOf("main_en-US.dict", "main_en-GB.dict")
val droppedDictionaries: List<String> = file("src/main/assets/dicts")
    .listFiles { candidate -> candidate.isFile && candidate.name.endsWith(".dict") }
    .orEmpty()
    .map { it.name }
    .filterNot { it in KEPT_DICTIONARIES }
    .sorted()
// 29d786b9, 2026-12-14 15:00:41 +0100 -- the merge that shipped 4301.
val VERSION_CODE_ANCHOR_EPOCH = 1_797_256_841L
val VERSION_CODE_FLOOR = 4301
val commitEpoch: Long? = runCatching {
    providers.exec {
        commandLine("git", "log", "-1", "--format=%ct", "HEAD")
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim().toLongOrNull()
}.getOrNull()
val tactusVersionCode = VERSION_CODE_FLOOR + (commitEpoch
    // Clamped because a checkout older than the anchor would otherwise go negative.
    ?.let { ((it - VERSION_CODE_ANCHOR_EPOCH) / 60).coerceAtLeast(0L).toInt() }
    ?: 0)

/**
 * The `versionName`: upstream's, and then the same moment the `versionCode` counts to, in UTC.
 *
 * Upstream's name alone stood in the About screen and in the name of every APK, and more than a
 * dozen releases of this fork were all "4.3-beta2". Nobody could say which one a phone had.
 */
val tactusVersionName = "4.3-beta2" + commitEpoch?.let {
    DateTimeFormatter.ofPattern("-yyyyMMdd.HHmm").format(Instant.ofEpochSecond(it).atOffset(ZoneOffset.UTC))
}.orEmpty()

android {
    compileSdk = 37

    defaultConfig {
        applicationId = "cz.olda.keyboard"
        // Raised from 21 on 2026-12-07 for Material 3 1.5.0, which the settings' expressive
        // theme and large flexible app bar need and which declares minSdk 24. That drops Android
        // 5.0 through 6.0, which this fork is never going to meet: it runs on one phone, on
        // Android 16. Several other dependencies here are also held back by minSdk and could now
        // move; none of them was touched.
        minSdk = 24
        targetSdk = 37
        versionCode = tactusVersionCode
        versionName = tactusVersionName
        ndk {
            abiFilters.clear()
            abiFilters.addAll(if (buildsEveryAbi) ALL_ABIS else listOf("arm64-v8a"))
        }
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Instrumented tests need an unminified, signed APK -- and pointedly NOT a debuggable
    // one. AGP derives the native build type from isDebuggable, not isJniDebuggable, so a
    // debuggable variant gets NDK_DEBUG=1 and a -O0 decoder: about 15x slower, measured,
    // which makes every latency figure from such a run unusable. "debug" is minified to fit
    // GitHub's 25 MB limit, which strips the test hooks, and "runTests" is unsigned and carries the
    // known-failure skips, so the host is a build type of its own -- unminified, not debuggable,
    // signed, and defined below.
    //
    // Overridable so CI can ask for "runTests", whose BUILD_TYPE the known-failure skips in
    // app/src/test are keyed to. Those skips have never fired in this fork -- main had
    // testBuildType = "debugNoMinify" -- which is the whole reason a green local run here is eight
    // failures rather than none. CI passes -PtestBuildType=runTests and gets the suite upstream
    // meant it to run; everything else keeps the instrumentation host.
    testBuildType = (findProperty("testBuildType") as String?) ?: "instrumented"

    sourceSets {
        getByName("test") {
            java.srcDir(SHARED_TEST_SRC)
            kotlin.srcDir(SHARED_TEST_SRC)
        }
        getByName("androidTest") {
            java.srcDir(SHARED_TEST_SRC)
            kotlin.srcDir(SHARED_TEST_SRC)
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = false
            isDebuggable = false
            isJniDebuggable = false
        }
        create("nouserlib") { // same as release, but does not allow the user to provide a library
            isMinifyEnabled = true
            isShrinkResources = false
            isDebuggable = false
            isJniDebuggable = false
        }
        debug {
            // "normal" debug has minify for smaller APK to fit the GitHub 25 MB limit when zipped
            // and for better performance in case users want to install a debug APK
            isMinifyEnabled = true
            isJniDebuggable = false
            applicationIdSuffix = ".debug"
        }
        create("runTests") { // build variant for running tests on CI that skips tests known to fail
            isMinifyEnabled = false
            isJniDebuggable = false
        }
        create("instrumented") { // the host for instrumented tests: see testBuildType above
            // isDebuggable stays at its default of false, which is the whole point: AGP derives the
            // native build type from it, so this one gets NDK_DEBUG=0 and an optimised decoder.
            // Unminified, so the test hooks survive. The debug key and the same applicationId
            // suffix as `debug` let it install *over* the keyboard already on the phone rather
            // than beside it, exactly as `optimized` does.
            //
            // It is a build type of its own rather than a second job for `runTests` because this
            // AGP creates unit tests only for the testBuildType: pointing testBuildType at
            // "runTests" would make its known-failure skips -- the ones keyed off
            // BUILD_TYPE == "runTests" in app/src/test -- the only unit suite there is, and those
            // tests could then never be run here at all.
            isMinifyEnabled = false
            isJniDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".debug"
        }
        create("debugNoMinify") { // for faster builds in IDE
            isDebuggable = true
            isMinifyEnabled = false
            isJniDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".debug"
            //isDefault = true // would be nice as default, but breaks unit test handling in Android Studio
        }
        create("optimized") { // what `debug` would be if it were not debuggable
            // The build to actually live with. `debug` is android:debuggable="true" and the variant
            // hook below swaps its proguard config for dontoptimize.pro, so R8 shrinks it but does
            // not optimize it -- it is built for a small APK and a fast edit cycle, not for speed.
            // This one takes release's settings and the real proguard-android-optimize config.
            isMinifyEnabled = true
            isShrinkResources = false // as in release: shrinking resources here is an untested risk
            isDebuggable = false
            isJniDebuggable = false
            // The debug key, and the same applicationId suffix as `debug`, so this installs *over*
            // the build already on the phone and keeps its settings, snippets and dictionaries.
            // Without the suffix it would be a different package: a second keyboard beside the
            // first, with the first's data orphaned.
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".debug"
        }

        androidComponents.onVariants { variant: ApplicationVariant ->
            if (variant.buildType == "optimized") {
                // Two thirds of this APK is dictionaries for languages the one phone it goes on
                // does not type. The files stay in `assets/`; every other variant still ships all
                // eighteen.
                variant.androidResources.ignoreAssetsPatterns = droppedDictionaries
            }
            if (variant.buildType == "debug") {
                // got a little too big for GitHub after some dependency upgrades, so we remove the largest dictionary
                variant.androidResources.ignoreAssetsPatterns = listOf("main_ro.dict")
                variant.proguardFiles = emptyList()
                //noinspection ProguardAndroidTxtUsage we intentionally use the "normal" file here
                variant.proguardFiles.add(project.layout.buildDirectory.file(project.buildFile.parent + "/dontoptimize.pro"))
                variant.proguardFiles.add(project.layout.buildDirectory.file(project.buildFile.parent + "/proguard-rules.pro"))
            }
            variant.outputs.forEach { output ->
                if (output is com.android.build.api.variant.impl.VariantOutputImpl) {
                    output.outputFileName = "TactusKeyboard_${defaultConfig.versionName}-${variant.buildType}.apk"
                }
            }
        }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
        compose = true
    }

    externalNativeBuild {
        ndkBuild {
            path = File("src/main/jni/Android.mk")
        }
    }
    ndkVersion = "28.0.13004108"

    packaging {
        jniLibs {
            // shrinks APK by 3 MB, zipped size unchanged
            useLegacyPackaging = true
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // see https://github.com/HeliBorg/HeliBoard/issues/477
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    namespace = "helium314.keyboard.latin"
    lint {
        abortOnError = true

        // A baseline, so lint can gate without first demanding a cleanup that is not this fork's
        // to do. Phase 0 counted 78 errors, 112 warnings and 2 hints; 77 of the errors are in
        // upstream code -- 68 MissingTranslation on accessibility strings, 7
        // LocalContextGetResourceValueCall, 2 RememberReturnType -- and exactly one is this
        // fork's: RememberInComposition at theming/settings/ThemeEditorScreen.kt:72, where
        // `remember { }` is used for a side effect on purpose and the comment there says why.
        //
        // Everything in the file is from before this was turned on. A new error is not in it and
        // fails the build, which is the point. Delete an entry to make lint demand that one be
        // fixed; regenerate the whole file only on purpose, never to make a red run go away.
        baseline = file("lint-baseline.xml")

        // The report belongs in CI output, not only in an HTML file nobody opens.
        textReport = true
        warningsAsErrors = false
    }
}

dependencies {
    // androidx
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.autofill:autofill:1.3.0")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    implementation("androidx.dynamicanimation:dynamicanimation:1.1.0") // springs for the motion layer

    // kotlin
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")

    // compose
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    // Not the newest BOM: 2026.11.01 and 2026.12.00 pull in compose animation 1.13.x, whose AAR
    // metadata demands compileSdk 37.1 or later, and this project compiles against 37.0. Raising
    // compileSdk is a decision of its own, not a dependency bump. The old comment here blamed
    // minSdk 23, which stopped being the reason when minSdk went to 24.
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    // Pinned past the BOM's 1.4.0 on purpose. Material 3 Expressive ships in 1.4.0 as well, but
    // MaterialExpressiveTheme, MotionScheme and their opt-in annotation are `internal` there --
    // the classes are in the artifact and the compiler refuses them. 1.5.0 makes them public,
    // which is what the settings theme uses for its motion scheme.
    implementation("androidx.compose.material3:material3:1.5.0")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    "debugNoMinifyImplementation"("androidx.compose.ui:ui-tooling")
    implementation("androidx.navigation:navigation-compose:2.10.2")
    implementation("sh.calvin.reorderable:reorderable:3.1.0") // for easier re-ordering
    implementation("com.github.skydoves:colorpicker-compose:1.3.0") // for user-defined colors

    // test
    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit")
    testImplementation("org.mockito:mockito-core:5.23.0")
    // Test scope only, so it never reaches the APK: the swipe harness reads the gesture-data
    // project's .zst files directly rather than expanding them on disk. Approved by Olda on
    // 2026-11-29 as an exception to the swipe plan's "no new dependencies" constraint.
    testImplementation("com.github.luben:zstd-jni:1.5.7-29")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.test:runner:1.7.0")
    testImplementation("androidx.test:core:1.7.0")

    // Instrumented tests: the swipe decoder's latency budget is a phone budget, so the one number
    // that settles it has to be measured on the phone.
    androidTestImplementation("junit:junit:4.13.2")
    androidTestImplementation(kotlin("test"))
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:core:1.7.0")
}

// Robolectric refuses to emulate Android SDK 36 on Java 17 ("requires Java 21"), which made every
// Robolectric test class fail to initialise. The app itself still compiles against Java 17
// (compileOptions above) and CI only runs assembleDebug, so only the unit-test JVM moves to 21.
tasks.withType<Test>().configureEach {
    javaLauncher = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(21)
    }

    // XLinkTest opens real HttpURLConnections to Codeberg and to every heli- link in README.md,
    // and only skips itself when BUILD_TYPE is "runTests". Running the suite repeatedly during
    // development spams those hosts -- as its own comment warns -- and once they throttle, the
    // run hangs on sockets rather than failing. Opt in with -PskipNetworkTests to leave it out.
    // Default behaviour is unchanged, so CI and a plain ./gradlew test still include it.
    if (providers.gradleProperty("skipNetworkTests").isPresent) {
        filter { excludeTestsMatching("*XLinkTest*") }
    }

    // One JVM per test class. Without it the suite hangs: `App.onCreate` ends in
    // `runBlocking { jobs.joinAll() }`, and once several Robolectric sandboxes have each stood up
    // their own `App` in the same JVM, that join never returns -- a thread dump shows four
    // "SDK <n> Main Thread"s parked in `joinBlocking` with every DefaultDispatcher worker idle.
    // Each test class passes on its own; it is the shared JVM that breaks them. Reproduced on
    // fa800387, before the settings-UI work, so this is not something that change introduced.
    // The cost is a JVM start per class -- the theming package goes from hanging to 1m49s.
    forkEvery = 1

    // Reproduces the CI hang on a machine with more cores than a runner.
    //
    // `Dispatchers.Default` sizes its pool from `availableProcessors`. A GitHub runner has four,
    // and the suite used to kill all four workers and then block forever in
    // `App.onCreate`'s `runBlocking { jobs.joinAll() }` -- six hours, until the job timed out.
    // A 22-core machine kept replacing the dead workers and finished in eight minutes, so the
    // hang was invisible here. `-PfourCores` makes the test JVM report four, which reproduced it
    // in twenty minutes and made the fix (a CoroutineExceptionHandler in App.onCreate) testable
    // without pushing to CI. Keep it: the next pool-starvation bug will need it too.
    if (providers.gradleProperty("fourCores").isPresent) jvmArgs("-XX:ActiveProcessorCount=4")

    // The Czech next-word dictionary is counted out of a multi-gigabyte corpus by BuildCzechDict,
    // which holds a chunk's words and pairs in maps; the default test heap cannot take one. Opt-in,
    // so the ordinary suite is untouched. See tools/dict/README.md.
    if (providers.gradleProperty("bigHeap").isPresent) maxHeapSize = "10g"

    // -D on the Gradle command line sets a property on the Gradle JVM, not on the test JVM, so the
    // dictionary build's own switches have to be handed across explicitly. Without this the
    // documented command runs and silently skips, which is worse than failing.
    listOf(
        "corpus.dir", "out.dir", "history",
        "mix", "top.k", "min.unigram.count", "unigram.f", "min.file.count",
    ).forEach { name ->
        providers.systemProperty(name).orNull?.let { systemProperty(name, it) }
    }
}
