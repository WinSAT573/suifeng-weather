import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.winset.weather"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    buildToolsVersion = "37.0.0"
    defaultConfig {
        applicationId = "com.winset.weather"
        minSdk = 31
        targetSdk = 37
        versionCode = 32
        versionName = "0.6.0"
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "1536m"
                it.systemProperty("roborazzi.test.record", "true")
                // Robolectric resolves android-all from the seeded local
                // repo instead of downloading it at test runtime.
                it.systemProperty("robolectric.offline", "true")
                it.systemProperty(
                    "robolectric.dependency.dir",
                    rootProject.file(
                        ".local-maven/org/robolectric/android-all-instrumented/" +
                            "14-robolectric-10818077-i7",
                    ).absolutePath,
                )
            }
        }
    }
    signingConfigs {
        // Fixed release keystore (signing/, kept out of the source zip) so
        // every future build shares one signature and installs as an
        // in-place upgrade. Falls back to debug if the keystore is absent.
        create("releaseFixed") {
            val propsFile = rootProject.file("signing/signing.properties")
            if (propsFile.exists()) {
                val props = Properties().apply {
                    propsFile.inputStream().use { load(it) }
                }
                storeFile = rootProject.file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            // Slim build: R8 code shrinking + resource shrinking, fixed signature.
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = if (rootProject.file("signing/signing.properties").exists())
                signingConfigs.getByName("releaseFixed")
            else signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        // The Glasmio SFCompose catalog (~76MB of .sfc slices) is never read:
        // a custom GlasmioIconResolver supplies every icon as a hand-drawn
        // vector (see ui/WeatherIcons.kt), so drop the assets entirely.
        // The keep/sourceRoots trimming only applies to source dependencies,
        // not to the published Maven AAR, hence the packaging exclude.
        resources {
            excludes += "assets/glasmio/sfcompose/**"
            excludes += "glasmio/sfcompose/**"
        }
        // Phones/tablets are ARM; x86 native libs only bloat the APK.
        jniLibs {
            excludes += "lib/x86/**"
            excludes += "lib/x86_64/**"
        }
    }
}

dependencies {
    // UI: Glasmio (Liquid Glass). Animation parameters borrowed from mochi-compose
    // (see WeatherMotion) to avoid dual-theme/backdrop conflicts.
    implementation("io.github.neoruaa.glasmio:glasmio-scaffold:0.1.7")
    implementation("io.github.neoruaa.glasmio:glasmio-preference:0.1.7")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.glance:glance-appwidget:1.2.0")
    implementation("androidx.work:work-runtime-ktx:2.11.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.12.1")
    // README screenshots rendered on the JVM (test-only, never in the APK).
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.82.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.82.0")
}

// AGP's packaging resources.excludes does not cover library assets, so drop
// the SFCompose catalog right after asset merging. It is never read at
// runtime: WeatherIconResolver supplies every icon (see ui/WeatherIcons.kt).
tasks.matching { it.name.matches(Regex("merge(Debug|Release)Assets")) }.configureEach {
    val variant = name.removePrefix("merge").removeSuffix("Assets")
    doLast {
        delete(
            layout.buildDirectory.dir(
                "intermediates/assets/${variant.lowercase()}/merge${variant}Assets/glasmio"
            )
        )
    }
}
