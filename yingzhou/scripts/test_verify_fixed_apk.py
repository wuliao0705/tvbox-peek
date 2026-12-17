import unittest

from verify_fixed_apk import (
    EXPECTED_CERT,
    require_fixed_signature,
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


if __name__ == "__main__":
    unittest.main()
