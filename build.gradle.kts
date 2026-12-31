plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.gradle) apply false
    alias(libs.plugins.compose)
}

// Two separately installed standalone Dev builds of the same applet.
val comparison = providers.gradleProperty("instagramSpike").orNull
require(comparison == null || comparison in setOf("001", "002"))

android {
    namespace = "applet.android"
    compileSdk = 37
    testBuildType = "developer"
    defaultConfig {
        applicationId = "app.moksha.a055878d4c9c9aa326800"
        versionCode = 1
        versionName = "0.1.0"
        ndk {
            abiFilters += "arm64-v8a"
            if (comparison == null) abiFilters += "x86_64"
        }
        minSdk = 26
        targetSdk = 37
        manifestPlaceholders["labelSuffix"] = ""
    }
    flavorDimensions += "runtime"
    productFlavors {
        create("standalone") { dimension = "runtime" }
        create("lite") { dimension = "runtime"; applicationIdSuffix = ".lite" }
    }
    for (variant in listOf("standaloneDeveloper", "standaloneRelease", "liteDeveloper", "liteRelease")) {
        if (comparison != null && variant != "standaloneDeveloper") continue
        sourceSets.maybeCreate(variant).assets.srcDir("build/generated/moksha/${variant}Assets")
    }
    buildTypes {
        create("developer") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".dev"
            manifestPlaceholders["labelSuffix"] = " (Dev)"
            matchingFallbacks.add("release")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    defaultConfig.buildConfigField("String", "COMPARISON", "\"" + comparison.orEmpty() + "\"")
    if (comparison != null) {
        buildTypes.getByName("developer") {
            applicationIdSuffix = ".s$comparison.dev"
            manifestPlaceholders["labelSuffix"] = " $comparison"
        }
        sourceSets.getByName("standalone").manifest.srcFile("spike/AndroidManifest.xml")
        sourceSets.getByName("standaloneDeveloper").kotlin.srcDir("spike/android")
        if (comparison == "001") packaging.jniLibs.excludes += setOf("**/libigpolicy.so", "**/libigbridge.so")
    }
    sourceSets.getByName("main").java.srcDir("build/generated/moksha/java")
    sourceSets.getByName("main").assets.srcDir("build/generated/moksha/assets")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
androidComponents.beforeVariants {
    it.enable = if (comparison != null) it.name == "standaloneDeveloper" else it.buildType in setOf("developer", "release")
}

dependencies {
    testImplementation(libs.junit)
    implementation("computer.nirvana.moksha:diagnostics:0.12.0")
    add("standaloneRuntimeOnly", "computer.nirvana.moksha:provider-embedded:0.12.0")
    add("liteRuntimeOnly", "computer.nirvana.moksha:provider-shared:0.12.0")
    implementation("computer.nirvana.moksha:sdk-kotlin:0.12.0")
    implementation(libs.androidx.activity)
    implementation(libs.compose.foundation)
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-transformer:1.11.2")
    implementation("androidx.media3:media3-effect:1.11.2")
}
