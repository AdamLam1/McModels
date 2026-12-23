plugins {
    java
}

group = "pl.mcmodels"
version = "1.0.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.4.build.71-alpha")
    compileOnly("com.google.code.gson:gson:2.11.0")
    // tylko do podpiecia sie pod polaczenie gracza (BodyMask); biblioteke daje serwer
    compileOnly("io.netty:netty-transport:4.2.19.Final")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
}

tasks.processResources {
    // licencje modeli innych autorow jada razem z pluginem
    from("LICENCJE-MODELI.md")
    filesMatching("plugin.yml") {
        expand("version" to project.version)
    }
}

tasks.jar {
    archiveBaseName.set("McModels")
    archiveVersion.set("")
}
