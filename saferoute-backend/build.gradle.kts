import java.util.zip.GZIPOutputStream

plugins {
    java
    id("org.springframework.boot") version "4.1.1"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "com.saferoute"
version = "0.1.0"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    maven("https://maven-central.storage-download.googleapis.com/maven2/") // see settings.gradle.kts
    mavenCentral()
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    // Jackson 2 data binding (version managed by Spring Boot), used by our own
    // clients that parse OSRM / Photon / Overpass / MiMo responses.
    // Spring MVC keeps its default JSON mapper for API responses.
    implementation("com.fasterxml.jackson.core:jackson-databind")
    // Database: MongoDB. With MONGODB_URI set (e.g. a free MongoDB Atlas cluster) the app uses it;
    // without it, a small MongoDB-compatible server runs inside the app and keeps its data in
    // ./data, so there is nothing to install for local use.
    implementation("org.mongodb:mongodb-driver-sync")
    implementation("de.bwaldvogel:mongo-java-server-h2-backend:1.47.0")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// One runnable jar with a fixed name (used by the Dockerfile); no extra "-plain" jar.
tasks.named<org.springframework.boot.gradle.tasks.bundling.BootJar>("bootJar") {
    archiveFileName.set("saferoute-backend.jar")
}
tasks.named<Jar>("jar") {
    enabled = false
}

tasks.withType<Test> {
    useJUnitPlatform()
}

// Rebuilds src/main/resources/seed/civic-reports.json.gz from BBMP's citizen complaints (see README).
tasks.register<JavaExec>("civicReports") {
    group = "data"
    description = "Builds the citizen-complaints grid used by the Community factor."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.saferoute.tools.CivicReportsBuilder")
    args = listOf("tools/civic-data", "src/main/resources/seed/civic-reports.json.gz", "data/localities.json")
}

// Packs the local data files into src/main/resources/seed (gzipped), so a deployed backend starts
// with the city's OpenStreetMap data, locality names and NASA night lights without downloading them.
// Files in ./data still win at run time. Run after refreshing ./data, then commit the seeds.
val seedFiles = mapOf(
    "data/osm/roads.json" to "src/main/resources/seed/osm/roads.json.gz",
    "data/osm/places.tsv" to "src/main/resources/seed/osm/places.tsv.gz",
    "data/localities.json" to "src/main/resources/seed/localities.json.gz",
    "data/nightlights.csv" to "src/main/resources/seed/nightlights.csv.gz",
).map { (from, to) -> file(from) to file(to) }

tasks.register("updateSeeds") {
    group = "data"
    description = "Copies ./data files into src/main/resources/seed for deployment."
    doLast {
        seedFiles.forEach { (from, to) ->
            if (!from.isFile) {
                logger.warn("Skipped ${from.name}: not found")
            } else {
                to.parentFile.mkdirs()
                GZIPOutputStream(to.outputStream()).use { out -> from.inputStream().use { it.copyTo(out) } }
                logger.lifecycle("${from.name} -> ${to.name} (${to.length() / 1024} KB)")
            }
        }
    }
}
