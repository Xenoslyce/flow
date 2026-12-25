import org.gradle.api.plugins.JavaApplication
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.testing.Test
import org.gradle.language.jvm.tasks.ProcessResources
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

apply(plugin = "org.jetbrains.kotlin.jvm")
apply(plugin = "application")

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
    add("implementation", project(":resolver-native"))
    add("implementation", "org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    add("testImplementation", "junit:junit:4.13.2")
}

configure<JavaApplication> {
    mainClass.set("io.github.aedev.flow.data.video.resolution.cli.ResolverCliKt")
}

tasks.named<Test>("test") {
    useJUnit()
}

tasks.named<ProcessResources>("processResources") {
    from(rootProject.file("resolver-fixtures")) {
        into("fixtures")
    }
}

configurations.configureEach {
    if (name.startsWith("kotlinCompilerPluginClasspath")) {
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-scripting-compiler-embeddable")
    }
}
