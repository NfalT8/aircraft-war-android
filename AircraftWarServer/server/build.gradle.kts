plugins {
    java
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

application {
    mainClass.set("edu.hitsz.server.ServerMain")
}

dependencies {
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("org.xerial:sqlite-jdbc:3.46.1.3")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

tasks.register<JavaExec>("mock") {
    group = "application"
    description = "启动两个模拟客户端，验证配对、分数同步与结算"
    mainClass.set("edu.hitsz.server.mock.MockClient")
    classpath = sourceSets["main"].runtimeClasspath
}
