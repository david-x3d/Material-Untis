import java.security.KeyStore
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}

// Both Android modules use this identity. Check it before building either release.
System.getenv("RELEASE_KEYSTORE")?.let { releaseStore ->
    val store = KeyStore.getInstance("PKCS12")
    val password = requireNotNull(System.getenv("RELEASE_KEYSTORE_PASSWORD")).toCharArray()
    file(releaseStore).inputStream().use { store.load(it, password) }
    val alias = requireNotNull(System.getenv("RELEASE_KEY_ALIAS"))
    check(store.isKeyEntry(alias)) { "Missing release key" }
    val digest = MessageDigest.getInstance("SHA-256").digest(store.getCertificate(alias).encoded)
    val fingerprint = digest.joinToString("") { "%02x".format(it) }
    check(fingerprint == "c740b4e808126e4735c03e8a873309cf725ea2a97ec1091def8ede638b8458fc") {
        "Unexpected Material-Untis signing certificate"
    }
} ?: check(System.getenv("GITHUB_WORKFLOW") != "Release") {
    "Missing release keystore. Configure signing secrets before publishing."
}
