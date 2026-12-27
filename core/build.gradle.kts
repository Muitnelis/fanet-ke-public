plugins {
    kotlin("jvm")
}

kotlin {
    // Java 17 — совместимо с Android (ART) и с JDK, встроенным в Android Studio
    jvmToolchain(17)
}

sourceSets {
    test {
        kotlin.srcDir("src/test/kotlin")
    }
}

// Самопроверка ядра: арифметика против BigInteger, X25519/Ed25519 против RFC и JDK
tasks.register<JavaExec>("selfTest") {
    group = "verification"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("ru.spbpu.fanet.core.CoreSelfTest")
}
