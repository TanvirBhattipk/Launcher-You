plugins {
    id("com.android.application") version "8.10.1" apply false
    id("org.jetbrains.kotlin.android") version "2.1.21" apply false
    // Kotlin 2's Compose compiler ships as a plugin of the same version as Kotlin
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.21" apply false
}
