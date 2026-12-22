import unittest

from verify_fixed_apk import (
    EXPECTED_CERT,
    MAX_DEX_BYTES,
    MAX_DEX_COUNT,
    require_fixed_signature,
    require_not_debuggable,
    require_release_shape,
    require_update_integrity,
    require_update_metadata,
)


class FixedApkAuditTest(unittest.TestCase):
    def report(self, number=1):
        return f"Signer #{number} certificate SHA-256 digest: {EXPECTED_CERT}\n"

    def test_valid_fixed_signer(self):
        require_fixed_signature(0, self.report())

    def test_nonzero_exit_rejected_even_with_expected_certificate(self):
        with self.assertRaises(ValueError):
            require_fixed_signature(1, self.report())

    def test_public_key_digest_is_not_certificate_digest(self):
        with self.assertRaises(ValueError):
            require_fixed_signature(
                0, self.report().replace("certificate", "public key")
            )

    def test_additional_signer_rejected(self):
        with self.assertRaises(ValueError):
            require_fixed_signature(0, self.report() + self.report(2))

    def test_metadata_matches_and_version_drift_is_rejected(self):
        badging = (
            "package: name='dev.yingzhou.app.debug' "
            "versionCode='56' versionName='0.16.22'\n"
        )
        config = {"latest": {"versionCode": 56, "versionName": "0.16.22"}}
        self.assertEqual((56, "0.16.22"), require_update_metadata(badging, config))
        config["latest"]["versionCode"] = 55
        with self.assertRaises(ValueError):
            require_update_metadata(badging, config)

    def test_release_package_is_not_this_debug_channel(self):
        badging = (
            "package: name='dev.yingzhou.app' "
            "versionCode='56' versionName='0.16.22'\n"
        )
        config = {"latest": {"versionCode": 56, "versionName": "0.16.22"}}
        with self.assertRaises(ValueError):
            require_update_metadata(badging, config)


    def test_update_checksum_gate(self):
        config = {'schema': 1, 'configVersion': 33, 'issuedAt': 1, 'expiresAt': 2, 'enabled': True, 'killMessage': '', 'minVersionCode': 0, 'latest': {'versionCode': 56, 'versionName': '0.16.22', 'apkUrl': 'https://github.com/wuliao0705/tvbox-peek/releases/latest/download/yingzhou.apk', 'sha256': '', 'force': False}, 'checksum': 'e61456f3e31e3ff4fd192789c4c816b804366f100c7b0ecd4054a8e8684e9327'}
        require_update_integrity(config)
        config["latest"]["versionCode"] = 57
        with self.assertRaises(ValueError):
            require_update_integrity(config)

    def test_update_integrity_rejects_bad_shapes(self):
        base = {'schema': 1, 'configVersion': 33, 'issuedAt': 1, 'expiresAt': 2,
                'enabled': True, 'killMessage': '', 'minVersionCode': 0,
                'latest': {'versionCode': 56, 'versionName': '0.16.22',
                           'apkUrl': 'https://github.com/x/y.apk', 'sha256': '', 'force': False},
                'checksum': 'x'}
        for mutate in (
            lambda c: c.update(enabled="yes"),
            lambda c: c.update(minVersionCode=99),
            lambda c: c["latest"].update(apkUrl="https://example.com/a.apk"),
            lambda c: c["latest"].update(force="yes"),
            lambda c: c.update(expiresAt=1),
        ):
            import copy
            config = copy.deepcopy(base); mutate(config)
            with self.assertRaises(ValueError):
                require_update_integrity(config)

    # ---- 2026-12-23 P0-1 正式包形态硬门 ----

    def xmltree(self, debuggable_line=""):
        return (
            "N: android=http://schemas.android.com/apk/res/android\n"
            "  E: manifest (line=1)\n"
            "    E: application (line=10)\n"
            + debuggable_line
        )

    def test_debuggable_true_rejected(self):
        # 0.16.37 debug 包形态：debuggable=true 必须挂。
        for value in ("0xffffffff", "0x1", "true"):
            with self.assertRaises(ValueError):
                require_not_debuggable(self.xmltree(
                    f"      A: android:debuggable(0x0101000f)="
                    f"(type 0x12){value}\n"))

    def test_debuggable_false_or_absent_passes(self):
        require_not_debuggable(self.xmltree(
            "      A: android:debuggable(0x0101000f)=(type 0x12)0x0\n"))
        require_not_debuggable(self.xmltree())

    def test_missing_application_element_rejected(self):
        with self.assertRaises(ValueError):
            require_not_debuggable("E: manifest (line=1)\n")

    def release_entries(self):
        return {
            "classes.dex": 8 * 1024 * 1024,
            "classes2.dex": 6 * 1024 * 1024,
            "assets/dexopt/baseline.prof": 4096,
            "assets/dexopt/baseline.profm": 512,
            "AndroidManifest.xml": 8192,
        }

    def test_release_shape_passes_and_reports_counts(self):
        count, total = require_release_shape(self.release_entries())
        self.assertEqual(count, 2)
        self.assertEqual(total, 14 * 1024 * 1024)

    def test_debug_shape_rejected(self):
        # 0.16.37 实测形态：39 dex、约 125MB、无 baseline profile。
        entries = {f"classes{i}.dex": 3_200_000 for i in range(1, 40)}
        entries["classes.dex"] = 3_200_000
        with self.assertRaises(ValueError):
            require_release_shape(entries)

    def test_dex_count_limit_rejected_even_when_small(self):
        entries = self.release_entries()
        for i in range(3, MAX_DEX_COUNT + 2):
            entries[f"classes{i}.dex"] = 1024
        with self.assertRaises(ValueError):
            require_release_shape(entries)

    def test_dex_bytes_limit_rejected(self):
        entries = self.release_entries()
        entries["classes.dex"] = MAX_DEX_BYTES
        with self.assertRaises(ValueError):
            require_release_shape(entries)

    def test_missing_or_empty_baseline_profile_rejected(self):
        entries = self.release_entries()
        del entries["assets/dexopt/baseline.prof"]
        del entries["assets/dexopt/baseline.profm"]
        with self.assertRaises(ValueError):
            require_release_shape(entries)
        entries["assets/dexopt/baseline.prof"] = 0
        with self.assertRaises(ValueError):
            require_release_shape(entries)

    def test_no_dex_rejected(self):
        with self.assertRaises(ValueError):
            require_release_shape({"assets/dexopt/baseline.prof": 10})


if __name__ == "__main__":
    unittest.main()
