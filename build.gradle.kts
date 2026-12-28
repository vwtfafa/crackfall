plugins {
    java
    alias(libs.plugins.run.paper)
    alias(libs.plugins.resource.factory)
    alias(libs.plugins.spotless)
}

group = "dev.vwtfafa"
version = "1.0.0"

dependencies {
    compileOnly(libs.paper.api)
    compileOnly(libs.jspecify)
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = 25
}

bukkitPluginYaml {
    name = "CrackFall"
    main = "dev.vwtfafa.crackfall.CrackFallPlugin"
    apiVersion = "26.4"
    authors.add("vwtfafa")

    commands.register("crackfall") {
        description = "CrackFall arena and minigame commands"
    }

    permissions.register("crackfall.admin") {
        default = xyz.jpenilla.resourcefactory.bukkit.Permission.Default.OP
    }
}

spotless {
    java {
        target("src/**/*.java")
        palantirJavaFormat(libs.versions.palantirJavaFormat.get())
        removeUnusedImports()
    }
}

tasks.named("check") {
    dependsOn("spotlessCheck")
}

tasks.runServer {
    minecraftVersion("26.4.1")
}
