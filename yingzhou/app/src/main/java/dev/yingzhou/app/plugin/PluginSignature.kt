package dev.yingzhou.app.plugin

import java.security.KeyFactory
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

// 作者：无聊
// 路5 签名验签（优化25 预留位、28 信任分级条文的落地）：
// signature 字段格式 "ec256:<base64url 公钥 X.509>:<base64url ECDSA 签名>"，
// 签名对象是规范载荷（id/版本/入口/脚本哈希/权限/域名/插槽/能力），
// 改脚本、加权限、换入口都会让验签失败。minSdk 24 无 java.util.Base64
// （API 26+），故自带 base64url 编解码，单测与真机同口径。
//
// 信任口径（与 PluginGuardRules 分级一致，不冒充）：
// - 无签名 = 未签名本地包；
// - 验签通过但公钥不在官方钉扎名单 = 已签名·来源未验证（只能证明
//   「同一签名者、内容未改」，可查更新连续性，禁止自动更新）；
// - 验签通过且指纹在 OFFICIAL_FINGERPRINTS = 官方仓库已验签，
//   才允许自动更新。官方仓库密钥尚未建立，名单为空（恒不自动更新）。

object PluginSignature {
    const val PREFIX = "ec256"

    /** 官方仓库签名公钥指纹（sha256 hex 小写）。官方密钥建立前为空。 */
    val OFFICIAL_FINGERPRINTS: Set<String> = emptySet()

    enum class Status { UNSIGNED, VERIFIED_SELF, VERIFIED_OFFICIAL, INVALID }

    data class Result(
        val status: Status,
        /** 签名者公钥指纹（sha256 hex）；无签名/解析失败为空。 */
        val fingerprint: String = "",
        val tier: PluginGuardRules.TrustTier,
        val autoUpdateAllowed: Boolean,
        /** 管理页/安装确认展示文案。 */
        val label: String,
        val detail: String,
    )

    /** REJECT=签名无效拒装（总案第 11 节），不进确认页、不可手动放行。 */
    enum class UpdateMode { AUTO, CONFIRM, REJECT }

    data class UpdateDecision(val mode: UpdateMode, val reason: String)

    /** 规范载荷：字段顺序与分隔固定，签名与验签共用这一份。 */
    fun canonicalPayload(manifest: YzPluginManifest, scriptSha256: String): String =
        listOf(
            "yz-plugin-sig-v1",
            manifest.id,
            manifest.version,
            manifest.versionCode.toString(),
            manifest.entry,
            scriptSha256.lowercase(),
            manifest.permissions.sorted().joinToString(","),
            manifest.networkDomains.sorted().joinToString(","),
            manifest.capabilities.sorted().joinToString(","),
            manifest.slots.sortedWith(compareBy({ it.slot }, { it.title }))
                .joinToString(",") { "${it.slot}:${it.title}:${it.icon}:${it.order}" },
            manifest.zone?.let { "zone:${it.id}:${it.title}:${it.icon}:${it.order}" } ?: "zone:",
        ).let { lines ->
            // 扩展点声明（共享键/事件主题）进签名载荷防篡改；仅非空时
            // 追加，旧签名包（无此声明）载荷不变、不误判失效。
            val extra = listOf(
                "sharedKeys:" + manifest.sharedKeys.sorted().joinToString(","),
                "publishes:" + manifest.publishes.sorted().joinToString(","),
                "subscribes:" + manifest.subscribes.sorted().joinToString(","),
                // 宿主能力协商声明同样防篡改降级；默认声明不追加，旧包载荷不变。
                if (manifest.hostApiMin != 1 || manifest.hostApiMax != 0 ||
                    manifest.hostCapabilities.isNotEmpty())
                    "hostapi:${manifest.hostApiMin}:${manifest.hostApiMax}:" +
                        manifest.hostCapabilities.sorted().joinToString(",")
                            .ifBlank { "-" }
                else "hostapi:",
                // 数据型载荷种类进签名载荷，防把脚本包改标数据包绕沙箱；
                // 普通脚本包不追加，旧签名载荷不变。
                if (manifest.dataKind.isNotBlank()) "dataKind:" + manifest.dataKind
                else "dataKind:",
            ).filter { !it.endsWith(":") }
            (lines + extra).joinToString("\n")
        }

    fun fingerprint(publicKeyBytes: ByteArray): String = PluginPackage.sha256(publicKeyBytes)

    /** 只解析签名者指纹（不验签），供更新连续性比对。 */
    fun signerFingerprint(manifest: YzPluginManifest): String {
        val parts = manifest.signature.split(":")
        if (parts.size != 3 || parts[0] != PREFIX) return ""
        val key = decode(parts[1]) ?: return ""
        return fingerprint(key)
    }

    fun sameSigner(old: YzPluginManifest, new: YzPluginManifest): Boolean {
        val a = signerFingerprint(old)
        return a.isNotEmpty() && a == signerFingerprint(new)
    }

    fun verify(
        manifest: YzPluginManifest,
        scriptSha256: String,
        pinned: Set<String> = OFFICIAL_FINGERPRINTS,
    ): Result {
        if (manifest.signature.isBlank()) return Result(
            Status.UNSIGNED, "",
            PluginGuardRules.TrustTier.UNSIGNED_LOCAL, false,
            PluginGuardRules.trustLabel(PluginGuardRules.TrustTier.UNSIGNED_LOCAL),
            "来源未验证，禁止自动更新；更新须手动导入新包确认。",
        )
        val parts = manifest.signature.split(":")
        val keyBytes = if (parts.size == 3 && parts[0] == PREFIX) decode(parts[1]) else null
        val sigBytes = if (parts.size == 3 && parts[0] == PREFIX) decode(parts[2]) else null
        val print = keyBytes?.let { fingerprint(it) } ?: ""
        val valid = keyBytes != null && sigBytes != null && runCatching {
            val key = KeyFactory.getInstance("EC")
                .generatePublic(X509EncodedKeySpec(keyBytes))
            Signature.getInstance("SHA256withECDSA").apply {
                initVerify(key)
                update(canonicalPayload(manifest, scriptSha256).toByteArray(Charsets.UTF_8))
            }.verify(sigBytes)
        }.getOrDefault(false)
        if (!valid) return Result(
            Status.INVALID, print,
            PluginGuardRules.TrustTier.SIGNED_UNVERIFIED, false,
            "签名无效",
            "签名与当前脚本/清单对不上，内容可能被改过；已拒绝安装，不可手动放行。",
        )
        val official = print in pinned
        val tier = PluginGuardRules.trustTier(manifest, signatureVerified = official)
        return Result(
            if (official) Status.VERIFIED_OFFICIAL else Status.VERIFIED_SELF,
            print, tier, PluginGuardRules.autoUpdateAllowed(tier),
            PluginGuardRules.trustLabel(tier),
            if (official) "官方仓库验签通过，可自动更新（仍须版本递增）。"
            else "验签通过（签名者 ${print.take(12)}…），来源未验证，禁止自动更新。",
        )
    }

    /**
     * 更新判定：只有官方验签 + 同签名者 + 版本递增才自动装；
     * 签名无效直接拒装（REJECT，不进确认页）；签名者变更走确认
     * 强提醒；其余走安装确认，不静默覆盖。
     */
    fun updateDecision(
        old: InstalledPlugin,
        newManifest: YzPluginManifest,
        newScriptSha256: String,
        pinned: Set<String> = OFFICIAL_FINGERPRINTS,
    ): UpdateDecision {
        val result = verify(newManifest, newScriptSha256, pinned)
        val same = sameSigner(old.manifest, newManifest)
        return when {
            result.status == Status.INVALID -> UpdateDecision(
                UpdateMode.REJECT, "新包签名无效，内容可能被改过，已拒绝更新。")
            signerFingerprint(old.manifest).isNotEmpty() && !same -> UpdateDecision(
                UpdateMode.CONFIRM, "签名者与已装版本不同，可能不是同一作者发布，确认来源后再装。")
            result.autoUpdateAllowed && same &&
                YzPluginManifestRules.isUpgrade(old.manifest, newManifest) ->
                UpdateDecision(UpdateMode.AUTO, "官方验签通过且签名者一致，自动更新。")
            else -> UpdateDecision(
                UpdateMode.CONFIRM, "${result.label}：更新须手动确认。")
        }
    }

    /** 插件作者签名工具（与 verify 同格式）；私钥不进 App，只供制作端/单测。 */
    fun sign(manifest: YzPluginManifest, scriptSha256: String,
             publicKey: PublicKey, privateKey: PrivateKey): String {
        val sig = Signature.getInstance("SHA256withECDSA").apply {
            initSign(privateKey)
            update(canonicalPayload(manifest, scriptSha256).toByteArray(Charsets.UTF_8))
        }.sign()
        return "$PREFIX:${encode(publicKey.encoded)}:${encode(sig)}"
    }

    // ---- base64url（无填充）纯实现，API 24 与 JVM 单测同口径 ----
    private const val ALPHABET =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    fun encode(bytes: ByteArray): String {
        val out = StringBuilder((bytes.size + 2) / 3 * 4)
        var i = 0
        while (i + 3 <= bytes.size) {
            val n = (bytes[i].toInt() and 255 shl 16) or
                (bytes[i + 1].toInt() and 255 shl 8) or (bytes[i + 2].toInt() and 255)
            out.append(ALPHABET[n shr 18 and 63]).append(ALPHABET[n shr 12 and 63])
                .append(ALPHABET[n shr 6 and 63]).append(ALPHABET[n and 63])
            i += 3
        }
        when (bytes.size - i) {
            1 -> {
                val n = bytes[i].toInt() and 255 shl 16
                out.append(ALPHABET[n shr 18 and 63]).append(ALPHABET[n shr 12 and 63])
            }
            2 -> {
                val n = (bytes[i].toInt() and 255 shl 16) or
                    (bytes[i + 1].toInt() and 255 shl 8)
                out.append(ALPHABET[n shr 18 and 63]).append(ALPHABET[n shr 12 and 63])
                    .append(ALPHABET[n shr 6 and 63])
            }
        }
        return out.toString()
    }

    fun decode(text: String): ByteArray? {
        val clean = text.trim().trimEnd('=')
        if (clean.isEmpty() || clean.length % 4 == 1) return null
        val out = java.io.ByteArrayOutputStream(clean.length * 3 / 4)
        var buffer = 0
        var bits = 0
        for (ch in clean) {
            val value = ALPHABET.indexOf(ch)
            if (value < 0) return null
            buffer = buffer shl 6 or value
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write(buffer shr bits and 255)
            }
        }
        return out.toByteArray()
    }
}
