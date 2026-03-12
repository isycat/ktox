import com.isycat.publishing.MavenLicense

plugins {
    `java-library`
    `maven-publish`
    signing
}

class MavenLicenseImpl : MavenLicense {
    override var name: String = ""
    override var url: String = ""
}

abstract class MavenCentralPublishingExtensionImpl : com.isycat.publishing.MavenCentralPublishingExtension {
    override var groupId: String = ""
    override var artifactId: String = ""
    override var name: String = ""
    override var description: String = ""
    override var url: String = ""
    override var developerId: String = ""

    val licenseMetadata = MavenLicenseImpl()

    override fun license(action: Action<in MavenLicense>) {
        action.execute(licenseMetadata)
    }
}

val extension = extensions.create("mavenCentralPublishing", MavenCentralPublishingExtensionImpl::class.java)

// Set conventions for automatic derivation
extension.scmUrl.convention(
    project.provider {
        "scm:git:git://${extension.url.removePrefix("https://")}.git"
    },
)
extension.scmDevUrl.convention(
    project.provider {
        "scm:git:ssh://${extension.url.removePrefix("https://")}.git"
    },
)
extension.developerName.convention(project.provider { extension.developerId })

java {
    withSourcesJar()
    withJavadocJar()
}

configure<PublishingExtension> {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])

            // Use project.version, falling back to what's provided via ORG_GRADLE_PROJECT_version or -Pversion
            version = project.version.toString()

            pom {
                name.set(project.provider { extension.name })
                description.set(project.provider { extension.description })
                url.set(project.provider { extension.url })
                licenses {
                    license {
                        val metadata = extension.licenseMetadata
                        name.set(project.provider { metadata.name })
                        url.set(project.provider { metadata.url })
                    }
                }
                developers {
                    developer {
                        id.set(project.provider { extension.developerId })
                        name.set(extension.developerName)
                    }
                }
                scm {
                    connection.set(extension.scmUrl)
                    developerConnection.set(extension.scmDevUrl)
                    url.set(project.provider { extension.url })
                }
            }
        }
    }

    afterEvaluate {
        // Validate required properties
        val missing = mutableListOf<String>()
        if (extension.groupId.isEmpty()) missing.add("groupId")
        if (extension.artifactId.isEmpty()) missing.add("artifactId")
        if (extension.name.isEmpty()) missing.add("name")
        if (extension.description.isEmpty()) missing.add("description")
        if (extension.url.isEmpty()) missing.add("url")
        if (extension.developerId.isEmpty()) missing.add("developerId")

        val metadata = extension.licenseMetadata
        if (metadata.name.isEmpty()) missing.add("license.name")
        if (metadata.url.isEmpty()) missing.add("license.url")

        if (missing.isNotEmpty()) {
            throw GradleException(
                "mavenCentralPublishing { ... } is missing required properties in ${project.path}: ${
                    missing.joinToString(", ")
                }",
            )
        }

        val mavenPublication = publications.named<MavenPublication>("maven").get()
        mavenPublication.artifactId = extension.artifactId
        mavenPublication.groupId = extension.groupId

        configure<SigningExtension> {
            val gpgKey = project.findProperty("gpgKey")?.toString()
            val gpgPassphrase = project.findProperty("gpgPassphrase")?.toString()
            if (!gpgKey.isNullOrEmpty()) {
                useInMemoryPgpKeys(gpgKey, gpgPassphrase)
                sign(mavenPublication)
            }
        }
    }

    repositories {
        maven {
            name = "SonatypeCentral"
            val releasesRepoUrl = uri("https://central.sonatype.com/api/v1/publish/deployments/maven2/")
            val snapshotsRepoUrl = uri("https://s01.oss.sonatype.org/content/repositories/snapshots/")
            url = if (version.toString().endsWith("SNAPSHOT")) snapshotsRepoUrl else releasesRepoUrl
            credentials {
                username = project.findProperty("centralUsername")?.toString()
                password = project.findProperty("centralPassword")?.toString()
            }
        }
    }
}
