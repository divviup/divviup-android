import com.android.build.gradle.internal.api.DefaultAndroidLibrarySourceSet
import org.gradle.api.internal.FactoryNamedDomainObjectContainer

plugins {
    id("com.android.library")
    id("org.mozilla.rust-android-gradle.rust-android")
    id("maven-publish")
    signing
}

android {
    namespace = "org.divviup.android"
    compileSdk = 37

    ndkVersion = findProperty("ndkVersion") as String

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        minSdk = 21

        version = "0.2.2-SNAPSHOT"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")

        buildConfigField("String", "VERSION", "\"" + version.toString() + "\"")
    }

    testOptions {
        targetSdk = 23
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_9
        targetCompatibility = JavaVersion.VERSION_1_9
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
            withJavadocJar()
        }
    }
}

val documentation: Configuration by configurations.creating

dependencies {
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    documentation("com.squareup.okhttp3:okhttp:5.5.1") {
        attributes {
            attribute(
                TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE,
                objects.named(TargetJvmEnvironment::class, TargetJvmEnvironment.STANDARD_JVM)
            )
        }
    }
    testImplementation(project(":divviup:commontest"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver3:5.5.1")
    testImplementation("com.squareup.okhttp3:mockwebserver3-junit4:5.5.1")
    testImplementation("org.testcontainers:testcontainers:2.0.5")
    testImplementation("com.fasterxml.jackson.core:jackson-databind:2.23.1")
    testImplementation("ch.qos.logback:logback-core:1.6.10")
    testImplementation("ch.qos.logback:logback-classic:1.6.10")
    testImplementation("commons-io:commons-io:2.22.0")
    testImplementation("org.mockito:mockito-core:5.25.0")
    androidTestImplementation(project(":divviup:commontest"))
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("com.squareup.okhttp3:mockwebserver3:5.5.1")
    androidTestImplementation("com.squareup.okhttp3:mockwebserver3-junit4:5.5.1")

    constraints {
        // Avoid https://github.com/advisories/GHSA-j288-q9x7-2f5v
        api("org.apache.commons:commons-lang3:3.22.0")
        // Avoid https://github.com/advisories/GHSA-wg6q-6289-32hp
        api("org.bouncycastle:bcpkix-jdk18on:1.87")
        api("org.bouncycastle:bcprov-jdk18on:1.87")
        api("org.bouncycastle:bcutil-jdk18on:1.87")
        androidLintTool("org.bouncycastle:bcpkix-jdk18on:1.87")
        androidLintTool("org.bouncycastle:bcprov-jdk18on:1.87")
        androidLintTool("org.bouncycastle:bcutil-jdk18on:1.87")
    }
}

val rustTargets: List<String> by rootProject.extra
val hostRustTarget: String by rootProject.extra

cargo {
    module = "./rust"
    libname = "divviup_android"
    targets = rustTargets
    profile = "release"
    pythonCommand = "python3"
}

tasks.matching { it.name.matches(Regex("merge.*JniLibFolders")) }.configureEach {
    inputs.dir(layout.buildDirectory.dir("rustJniLibs/android"))
    dependsOn(tasks.named("cargoBuild"))
}

tasks.withType<Test>().matching { it.name.matches(Regex("test.*UnitTest"))}.configureEach {
    systemProperty("java.library.path", layout.buildDirectory.dir("rustJniLibs/desktop/${hostRustTarget}").get().toString())
    val capitalizedHostRustTarget = hostRustTarget.replaceFirstChar { it.uppercase() }
    dependsOn(tasks.named("cargoBuild${capitalizedHostRustTarget}"))
}

afterEvaluate {
    android.libraryVariants.forEach { variant ->
        val capitalizedVariantName = variant.name.replaceFirstChar { it.uppercase() }
        tasks.register<Javadoc>("generate${capitalizedVariantName}Javadoc") {
            description = "Generate documentation pages"

            // Workaround for https://issuetracker.google.com/issues/550220873:
            @Suppress("UNCHECKED_CAST")
            var sourceSets = android.sourceSets as FactoryNamedDomainObjectContainer<DefaultAndroidLibrarySourceSet>
            source = sourceSets["main"].java.getSourceFiles()

            classpath += files(android.bootClasspath)
            classpath += files(variant.compileConfiguration)
            classpath += files(documentation)
        }
    }
}

publishing {
    publications {
        register<MavenPublication>("release") {
            groupId = "org.divviup.android"
            artifactId = "divviup-android"

            afterEvaluate {
                from(components["release"])
            }

            pom {
                name.set("divviup-android")
                description.set("An Android client library for the Distributed Aggregation Protocol.")
                url.set("https://divviup.org/")
                licenses {
                    license {
                        name.set("Mozilla Public License 2.0")
                        url.set("https://www.mozilla.org/MPL/2.0/")
                    }
                }
                developers {
                    developer {
                        email.set("sre@divviup.org")
                    }
                }
                scm {
                    connection.set("scm:git:https://github.com/divviup/divviup-android.git")
                    developerConnection.set("scm:git:https://github.com/divviup/divviup-android.git")
                    url.set("https://github.com/divviup/divviup-android/tree/main")
                }
            }
        }
    }

    repositories {
        maven {
            name = "CentralPortal"

            val releasesRepoUrl = uri("https://ossrh-staging-api.central.sonatype.com/service/local/staging/deploy/maven2/")
            val snapshotsRepoUrl = uri("https://central.sonatype.com/repository/maven-snapshots/") // TODO: it seems like this doesn't work
            url = if (version.toString().endsWith("SNAPSHOT")) snapshotsRepoUrl else releasesRepoUrl

            credentials {
                val portalUsername: String? by project
                val portalPassword: String? by project
                username = portalUsername
                password = portalPassword
            }
        }
    }
}

signing {
    sign(publishing.publications["release"])

    val signingKey: String? by project
    val signingPassword: String? by project
    if (signingKey != null && signingPassword != null) {
        useInMemoryPgpKeys(signingKey, signingPassword)
    } else {
        useGpgCmd()
    }
}
