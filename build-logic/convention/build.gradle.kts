plugins {
    `kotlin-dsl`
}

// Warnings are errors here too, from the same property as the main build (see its build.gradle.kts).
kotlin {
    compilerOptions {
        allWarningsAsErrors.set(
            providers
                .gradleProperty("warningsAsErrors")
                .map { it.toBoolean() }
                .orElse(true),
        )
    }
}

// compileOnly: the root build puts these plugins on the classpath (`apply false`), at the
// versions in libs.versions.toml; here they are only compiled against.
dependencies {
    compileOnly(libs.android.gradlePlugin)
    compileOnly(libs.compose.gradlePlugin)
    compileOnly(libs.kotlin.gradlePlugin)
    compileOnly(libs.vanniktech.gradlePlugin)
}

gradlePlugin {
    plugins {
        register("kikoLibrary") {
            id = "kiko.library"
            implementationClass = "KikoLibraryPlugin"
        }
        register("kikoComposeLibrary") {
            id = "kiko.compose-library"
            implementationClass = "KikoComposeLibraryPlugin"
        }
    }
}
