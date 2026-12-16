package dev.yingzhou.app.update

/** Update artifact admission (Obtainium idea): monotonic version, trusted host, sha256 shape. Pure logic. */
object UpdateArtifactPolicy {
    private val sha256 = Regex("^[0-9a-fA-F]{64}$")
    private val trustedHosts = setOf("github.com", "objects.githubusercontent.com", "raw.githubusercontent.com")
    fun hostOf(url: String): String =
        url.substringAfter("://", "").substringBefore("/").substringBefore(":").lowercase()
    fun isTrustedUrl(url: String): Boolean =
        url.startsWith("https://") && hostOf(url) in trustedHosts
    fun isValidSha256(value: String): Boolean = sha256.matches(value.trim())
    /** Accept only strictly newer versions from trusted https hosts; sha256 may be blank (legacy) but never malformed. */
    fun admit(currentVersionCode: Int, candidateVersionCode: Int, apkUrl: String, sha256Value: String): Boolean {
        if (candidateVersionCode <= currentVersionCode) return false
        if (!isTrustedUrl(apkUrl)) return false
        if (sha256Value.isNotBlank() && !isValidSha256(sha256Value)) return false
        return true
    }
}
