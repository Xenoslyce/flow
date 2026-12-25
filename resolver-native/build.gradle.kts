import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.testing.Test
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

apply(plugin = "org.jetbrains.kotlin.jvm")

configure<JavaPluginExtension> {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

configure<KotlinJvmProjectExtension> {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

dependencies {
    add("implementation", "org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    add("implementation", "org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    add("testImplementation", "junit:junit:4.13.2")
    add("testImplementation", "org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
}

tasks.named<Test>("test") {
    useJUnit()
}

configurations.configureEach {
    if (name.startsWith("kotlinCompilerPluginClasspath")) {
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-scripting-compiler-embeddable")
    }
}
