import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.composeMultiplatform)
}

// Plays a cart with kiko-compose, to try the library without an app of your own. Not published.
//   Desktop: ./gradlew :demo:run, or ./gradlew :demo:run --args="<cart>"
//   Browser: ./gradlew :demo:wasmJsBrowserDevelopmentRun (the Pages workflow publishes it)
//   Android: ./gradlew :demo-android:installDebug (the app module around this one)
//   iOS:     open demo/ios/KikoDemo.xcodeproj in Xcode, which builds the DemoKit framework here
kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    android {
        namespace = "com.vitorpamplona.kiko.demo.shared"
        compileSdk {
            version =
                release(
                    libs.versions.android.compileSdk
                        .get()
                        .toInt(),
                ) {
                    minorApiLevel =
                        libs.versions.android.compileSdkMinor
                            .get()
                            .toInt()
                }
        }
        minSdk =
            libs.versions.android.minSdk
                .get()
                .toInt()

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }

        // The bundled games are Compose resources.
        androidResources.enable = true
    }

    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "DemoKit"
            isStatic = true
        }
    }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser {
            commonWebpackConfig {
                outputFileName = "demo.js"
            }
        }
        binaries.executable()
    }

    sourceSets {
        commonMain {
            dependencies {
                implementation(project(":kiko-compose"))
                implementation(libs.compose.runtime)
                implementation(libs.compose.ui)
                implementation(libs.compose.foundation)
                // The bundled games (composeResources/files/carts; see demo/CREDITS.md).
                implementation(libs.compose.components.resources)
                // For the examples/KeepTheGame example only.
                implementation(libs.lifecycle.viewmodel.compose)
            }
        }

        androidMain {
            dependencies {
                // SystemBack: the Back gesture opens the game's pause menu first.
                implementation(libs.androidx.activity.compose)
            }
        }

        jvmMain {
            dependencies {
                implementation(compose.desktop.currentOs)
            }
        }

        jvmTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }
    }
}

// The iOS shared-metadata compile sees both the JetBrains forks and the androidx originals of a
// few Compose dependencies (savedstate, collection, annotation, navigationevent) and warns
// "KLIB loader: The same 'unique_name=…' found in more than one library". That comes from the
// dependency graph, not this code, and the compiler has no strategy that stays silent
// (-Xklib-duplicated-unique-name-strategy is deny or allow-*-with-warning), so these tasks alone
// keep warnings as warnings. Every other compilation, this module's included, treats them as errors.
tasks.withType<KotlinCompilationTask<*>>().configureEach {
    if (name in setOf("compileIosMainKotlinMetadata", "compileAppleMainKotlinMetadata", "compileNativeMainKotlinMetadata")) {
        compilerOptions.allWarningsAsErrors.set(false)
    }
}

compose.resources {
    packageOfResClass = "com.vitorpamplona.kiko.demo.resources"
}

compose.desktop {
    application {
        mainClass = "com.vitorpamplona.kiko.demo.MainKt"
    }
}
